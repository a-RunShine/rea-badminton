package cn.edu.swun.badminton.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/** 一轮里某个账号提交的那一单。 */
data class RoundSubmission(
    val account: EngineAccount,
    val block: List<VenueSession>,
    val attempt: BookingAttempt,
)

/** 一轮的结果；顺序与账号名单一致。 */
data class RoundReport(val submissions: List<RoundSubmission>) {
    val bookedCount: Int
        get() = submissions.count { it.attempt is BookingAttempt.Booked }

    val retiredAccountIds: List<String>
        get() = submissions
            .filter { it.attempt is BookingAttempt.Retired }
            .map { it.account.id }

    val dailyLimitAccountIds: List<String>
        get() = submissions
            .filter { it.attempt is BookingAttempt.DailyLimitReached }
            .map { it.account.id }

    val authExpiredAccountIds: List<String>
        get() = submissions
            .filter { it.attempt is BookingAttempt.AuthExpired }
            .map { it.account.id }

    val throttledAccountIds: List<String>
        get() = submissions
            .filter { it.attempt is BookingAttempt.Throttled }
            .map { it.account.id }
}

/**
 * 一轮并行下单。
 *
 * - 按账号名单顺序给每个空闲账号分一组互不重叠的连场：分配在同一把锁里完成，
 *   后分配的账号看得见前面已分走的场次，所以两个人不会抢同一场。
 * - 分完后所有账号同一时刻发起（`supervisorScope` 隔离，单个账号抛异常不影响别人）：
 *   错开只会让靠后的账号出手更晚，严格劣于同时打（issue #17、ADR-0003）。
 * - 一轮最多等于传进来的账号数；同一个账号一轮只拿一单。
 * - 每个账号的 5.6 秒冷却从请求回包完成时刻算起（在途由 `inflight` 占住）：
 *   12-18 日志里按发出时刻算，10 秒慢响应一回来就被当成「已冷却」立刻重发，
 *   3 个账号收到 THROTTLED；按回包算就不会。
 * - 失败分类沿用 #9：已约满标场次、限流跳过本轮、停用整晚退出、登录失效退出轮换、
 *   5xx 稍后重试。
 * - 上一轮还有账号在途时，下一轮的分配仍可进行：在途账号、在途场次和它们占用的
 *   额度都先记着，同一账号同一时刻最多一单，不同账号可以先后发起。
 *
 * 时钟、接口、订单存储全部注入，单测不连学校。
 */
class ParallelRoundBooker(
    private val clock: EngineClock,
    api: VenueApi,
    private val orders: OrderStore,
    private val gapMillis: Long = SessionsQueryScheduler.DEFAULT_GAP_MILLIS,
    private val accountLocks: AccountLocks = AccountLocks(),
    private val submitter: OrderSubmitter = OrderSubmitter(clock, api, orders),
    /** 值守运行日志：这一轮分了几个账号、每个账号那一单结果如何。 */
    private val runLog: RunLog = RunLog.NONE,
) {
    private val roundMutex = Mutex()
    private val stateMutex = Mutex()

    private var loadedDate: String? = null
    private val booked = mutableSetOf<String>()
    private val bookedAnchors = mutableListOf<SessionAnchor>()
    private val accountBookedCount = mutableMapOf<String, Int>()
    private val localBookedByAccount = mutableMapOf<String, MutableMap<String, SessionAnchor>>()
    private val accountDailyLimited = mutableSetOf<String>()
    private val failed = ExpiringSet<String>(MARK_TTL_MILLIS, clock)
    private val tried = ExpiringSet<List<String>>(MARK_TTL_MILLIS, clock)
    private val lastReserveAt = mutableMapOf<String, Long>()
    private val inflight = mutableSetOf<String>()
    private val inflightSessionIds = mutableSetOf<String>()
    private var pendingSessionCount = 0

    /** 空轮日志的节流点：有候选却分不出去时才写，最多每 [EMPTY_ROUND_LOG_GAP_MILLIS] 一行。 */
    private var lastEmptyRoundLogAt: Long? = null

    /** 这一轮开始时，这个账号是否还在自己的 5.6 秒冷却里。 */
    suspend fun isCoolingDown(accountId: String, nowMillis: Long = clock.nowMillis()): Boolean =
        stateMutex.withLock {
            val last = lastReserveAt[accountId] ?: return@withLock false
            nowMillis - last < gapMillis
        }

    suspend fun bookedSessionIds(): Set<String> = stateMutex.withLock { booked.toSet() }

    /**
     * 18:05 停止发新单后，等在途提交全部回包并落库。
     * 正常运行下 [runRound] 返回时已经在途为零，这里主要兜住取消/收尾时的边界。
     */
    suspend fun awaitIdle() {
        while (stateMutex.withLock { inflight.isNotEmpty() }) {
            delay(50L)
        }
    }

    suspend fun failedSessionIds(): Set<String> = stateMutex.withLock { failed.live() }

    /**
     * [totalBudget] 是一轮总共还能订几场（抢场上限的剩余额度）；各账号分到的场次
     * 合计不超过它。默认不限，原有调用不受影响。
     * [accountDailyLimit] 是单个账号当天的最大预约场次数（学校规则上限，通常为 3）；
     * 抢满后该账号不再分配下单，仍可留在外层继续轮换查场。
     */
    suspend fun runRound(
        accounts: List<EngineAccount>,
        date: String,
        maxSessions: Int,
        sessions: List<VenueSession>,
        totalBudget: Int = Int.MAX_VALUE,
        preference: BookingPreference = BookingPreference.Default,
        accountDailyLimit: Int = maxSessions,
    ): RoundReport {
        val started = startRound(
            accounts = accounts,
            date = date,
            maxSessions = maxSessions,
            sessions = sessions,
            totalBudget = totalBudget,
            preference = preference,
            accountDailyLimit = accountDailyLimit,
        ) ?: return RoundReport(emptyList())
        return started.await()
    }

    /**
     * 只做分配和登记，不等提交回包：调用方在 [StartedRound.await] 里等这一轮结算。
     * 分配给谁、哪些账号/场次/额度在途都在返回前落定，所以下一拍可以立刻再分配，
     * 不会把同一个账号或同一场次分给两单。
     *
     * 没有可分配的账号或场次时返回 null（与 [runRound] 的空报告一致）。
     */
    suspend fun startRound(
        accounts: List<EngineAccount>,
        date: String,
        maxSessions: Int,
        sessions: List<VenueSession>,
        totalBudget: Int = Int.MAX_VALUE,
        preference: BookingPreference = BookingPreference.Default,
        accountDailyLimit: Int = maxSessions,
    ): StartedRound? = roundMutex.withLock {
        loadDay(date)

        val now = clock.nowMillis()
        val assignments = stateMutex.withLock {
            // 上一轮还没回来的单已经占掉的场次和额度也算进来，避免并发两轮超发。
            val remainingBudget = totalBudget - pendingSessionCount
            val picked = assign(
                accounts = accounts,
                date = date,
                maxSessions = maxSessions,
                sessions = sessions,
                now = now,
                totalBudget = remainingBudget,
                preference = preference,
                accountDailyLimit = accountDailyLimit,
            )
            picked.forEach { reserve(it) }
            picked
        }
        if (assignments.isEmpty()) {
            // 有候选却一个都没分出去，说明账号都在冷却或在途——正是 #17 说的盲区。
            // 每 500 毫秒一拍都写会淹掉日志，所以最多每 5 秒留一行。
            val last = lastEmptyRoundLogAt
            if (sessions.isNotEmpty() && (last == null || now - last >= EMPTY_ROUND_LOG_GAP_MILLIS)) {
                lastEmptyRoundLogAt = now
                safeLog(RunLogFormat.round(now, accounts.size, 0, sessions.size))
            }
            return@withLock null
        }
        lastEmptyRoundLogAt = null
        safeLog(RunLogFormat.round(now, accounts.size, assignments.size, sessions.size))
        StartedRound(this, date, maxSessions, assignments)
    }

    internal suspend fun execute(round: StartedRound): RoundReport {
        val startedCount = AtomicInteger(0)
        try {
            return supervisorScope {
                round.assignments.map { assignment ->
                    // UNDISPATCHED：分到不同场地的账号立刻依次发出去，各自在第一次挂起
                    // （网络请求）处让出，请求同时在途；没有错开等待。
                    async(start = CoroutineStart.UNDISPATCHED) {
                        startedCount.incrementAndGet()
                        submitOne(assignment, round.date, round.maxSessions)
                    }
                }.map { it.await() }.let(::RoundReport)
            }
        } finally {
            // 还没轮到启动就被取消的分配（极少见）：把在途登记还回去，别让 awaitIdle 卡死。
            val started = startedCount.get()
            if (started < round.assignments.size) {
                withContext(NonCancellable) {
                    stateMutex.withLock { round.assignments.drop(started).forEach { release(it) } }
                }
            }
        }
    }

    private fun assign(
        accounts: List<EngineAccount>,
        date: String,
        maxSessions: Int,
        sessions: List<VenueSession>,
        now: Long,
        totalBudget: Int = Int.MAX_VALUE,
        preference: BookingPreference = BookingPreference.Default,
        accountDailyLimit: Int = maxSessions,
    ): List<Assignment> {
        val assignments = mutableListOf<Assignment>()
        val reservedNow = mutableSetOf<String>()
        val pendingAnchors = mutableListOf<SessionAnchor>()
        // 剩余额度按名单顺序递减：前面的账号先拿，后面的账号只拿装得下的部分。
        var budget = totalBudget

        // 规格：一轮最多同时 20 单。名单顺序就是优先级，第 21 个及以后这一轮不下单。
        for (account in accounts.take(MAX_ACCOUNTS_PER_ROUND)) {
            if (budget <= 0) break
            if (account.id in inflight) continue
            if (account.id in accountDailyLimited) continue

            val accountRemaining = accountDailyLimit - (accountBookedCount[account.id] ?: 0)
            if (accountRemaining <= 0) continue

            val last = lastReserveAt[account.id]
            if (last != null && now - last < gapMillis) continue

            val block = BlockPicker.pick(
                sessions = sessions,
                date = date,
                maxSessions = minOf(maxSessions, budget, accountRemaining),
                preference = preference,
                excludedSessionIds = booked + failed.live(now) + reservedNow + inflightSessionIds,
                triedBlockKeys = tried.live(now),
                bookedAnchors = bookedAnchors,
                pendingAnchors = pendingAnchors,
            ) ?: break

            reservedNow += block.map { it.id }
            pendingAnchors += block.map(SessionAnchor::fromSession)
            budget -= block.size
            assignments += Assignment(account, block)
        }
        return assignments
    }

    /**
     * 提交一单。在途标记已在 [reserve] 里随分配打上，这里只负责发请求和收尾时还回去。
     */
    private suspend fun submitOne(
        assignment: Assignment,
        date: String,
        maxSessions: Int,
    ): RoundSubmission {
        try {
            return accountLocks.withAccount(assignment.account.id) {
                val startedAt = clock.nowMillis()
                try {
                    val result = submitter.submit(assignment.account, date, assignment.block, maxSessions)
                    // 冷却从回包完成时刻算：学校按处理/响应时刻计 5 秒窗口。
                    val finishedAt = clock.nowMillis()
                    stateMutex.withLock {
                        lastReserveAt[assignment.account.id] = finishedAt
                        remember(assignment.account.id, assignment.block, result.outcome)
                    }
                    safeLog(
                        RunLogFormat.submit(
                            nowMillis = finishedAt,
                            accountName = assignment.account.name,
                            block = assignment.block,
                            outcome = result.outcome,
                            costMillis = finishedAt - startedAt,
                        ),
                    )
                    RoundSubmission(assignment.account, assignment.block, result.attempt)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    val finishedAt = clock.nowMillis()
                    stateMutex.withLock { lastReserveAt[assignment.account.id] = finishedAt }
                    // 单个账号异常只影响它自己：不标场次，下一轮再试。也要留一行，
                    // 否则这一单像没发生过。
                    safeLog(
                        RunLogFormat.submitError(
                            nowMillis = finishedAt,
                            accountName = assignment.account.name,
                            block = assignment.block,
                            errorType = t.javaClass.simpleName,
                            costMillis = finishedAt - startedAt,
                        ),
                    )
                    RoundSubmission(
                        assignment.account,
                        assignment.block,
                        BookingAttempt.Transient(assignment.block),
                    )
                }
            }
        } finally {
            stateMutex.withLock { release(assignment) }
        }
    }

    private fun reserve(assignment: Assignment) {
        inflight += assignment.account.id
        inflightSessionIds += assignment.block.map { it.id }
        pendingSessionCount += assignment.block.size
    }

    private fun release(assignment: Assignment) {
        inflight -= assignment.account.id
        inflightSessionIds -= assignment.block.map { it.id }.toSet()
        pendingSessionCount -= assignment.block.size
    }

    private suspend fun loadDay(date: String) {
        val existingIds = orders.bookedSessionIds(date)
        val existingOrders = orders.bookedOrders(date)
        stateMutex.withLock {
            if (loadedDate != date) {
                loadedDate = date
                localBookedByAccount.clear()
                accountDailyLimited.clear()
                failed.clearAll()
                tried.clearAll()
                lastReserveAt.clear()
            }
            val snapshot = BookedDaySnapshot.merge(existingIds, existingOrders, localBookedByAccount)
            booked.clear()
            booked += snapshot.sessionIds
            bookedAnchors.clear()
            bookedAnchors += snapshot.anchors
            accountBookedCount.clear()
            accountBookedCount += snapshot.countByAccount
        }
    }

    /** 与 #9 单账号下单的处置一致：成功记场次与账号已订数；已约满标场次；满额只停该账号下单。 */
    private fun remember(accountId: String, block: List<VenueSession>, outcome: ReserveOutcome) {
        when (outcome) {
            is ReserveOutcome.Booked -> {
                tried.add(BlockPicker.blockKey(block))
                val accountMap = localBookedByAccount.getOrPut(accountId) { mutableMapOf() }
                block.forEach { session ->
                    val anchor = SessionAnchor.fromSession(session)
                    if (accountMap.put(session.id, anchor) == null) {
                        accountBookedCount[accountId] = (accountBookedCount[accountId] ?: 0) + 1
                        bookedAnchors += anchor
                    }
                    booked += session.id
                }
            }

            is ReserveOutcome.Rejected -> {
                tried.add(BlockPicker.blockKey(block))
                val namedMinutes = outcome.sessionStart?.let { TimeText.minutesOfDay(it) }
                if (namedMinutes == null) {
                    block.forEach { failed.add(it.id) }
                } else {
                    block.filter { it.startMinutes == namedMinutes }.forEach { failed.add(it.id) }
                }
            }

            ReserveOutcome.DailyLimitReached -> {
                // 该账号当天已满额：后续不再给它派单，但场次本身可能仍空着，不标 failed 也不标 tried。
                accountDailyLimited += accountId
            }

            // 限流只跳过本轮，临时错误稍后重试，停用/失效由调用方处理；都不标场次。
            ReserveOutcome.Throttled,
            ReserveOutcome.Transient,
            ReserveOutcome.Retired,
            ReserveOutcome.AuthExpired,
            -> Unit
        }
    }

    /** 日志实现出问题不能反过来影响下单。 */
    private fun safeLog(line: String) {
        runCatching { runLog.write(line) }
    }

    internal data class Assignment(
        val account: EngineAccount,
        val block: List<VenueSession>,
    )

    /** 已经分好、在途登记已打上的一轮；[await] 等它的提交全部回包。 */
    class StartedRound internal constructor(
        private val booker: ParallelRoundBooker,
        internal val date: String,
        internal val maxSessions: Int,
        internal val assignments: List<Assignment>,
    ) {
        suspend fun await(): RoundReport = booker.execute(this)
    }

    private companion object {
        const val MAX_ACCOUNTS_PER_ROUND = 20
        const val EMPTY_ROUND_LOG_GAP_MILLIS = 5_000L

        /** 已约满/试过的标记只屏蔽这么久，过期后重新进入候选，等退订或补放。 */
        const val MARK_TTL_MILLIS = 120_000L
    }
}
