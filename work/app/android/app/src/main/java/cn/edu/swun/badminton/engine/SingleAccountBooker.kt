package cn.edu.swun.badminton.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 一次下单尝试的结果。账号层面的处置（停用/移出/重试）由调用方决定。 */
sealed interface BookingAttempt {
    data class Booked(
        val orderId: String,
        val block: List<VenueSession>,
        val persisted: Boolean,
    ) : BookingAttempt

    data class Rejected(
        val block: List<VenueSession>,
        val sessionStart: String?,
        val message: String?,
    ) : BookingAttempt

    data class Throttled(val block: List<VenueSession>) : BookingAttempt

    data class Retired(val block: List<VenueSession>) : BookingAttempt

    data class DailyLimitReached(val block: List<VenueSession>) : BookingAttempt

    data class AuthExpired(val block: List<VenueSession>) : BookingAttempt

    data class Transient(val block: List<VenueSession>) : BookingAttempt

    data object NoCandidate : BookingAttempt
}

/**
 * 单账号下单：从最新快照挑一组连场，提交，分类，成功立即落库。
 *
 * - 一个实例代表一晚（或一个目标日）的下单状态：已订、已确认约满、试过的连场都留着，
 *   所以满额失败会自然退到 2 场、再退到 1 场，重跑也不会重复提交。
 * - 每次 `attempt` 最多发一单；调用方按自己的节拍反复调用。
 * - 同一个账号两次下单至少隔 5.6 秒（服务端按账号限流）。
 * - 时钟、学校接口、订单存储全部注入，单测不连学校。
 */
class SingleAccountBooker(
    private val clock: EngineClock,
    api: VenueApi,
    private val orders: OrderStore,
    private val gapMillis: Long = SessionsQueryScheduler.DEFAULT_GAP_MILLIS,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()
    private val submitter = OrderSubmitter(clock, api, orders)

    private var loadedDate: String? = null
    private var booked = mutableSetOf<String>()
    private val bookedAnchors = mutableListOf<SessionAnchor>()
    private val accountBookedCount = mutableMapOf<String, Int>()
    private val localBookedByAccount = mutableMapOf<String, MutableMap<String, SessionAnchor>>()
    private val accountDailyLimited = mutableSetOf<String>()
    private var failed = mutableSetOf<String>()
    private val tried = mutableSetOf<List<String>>()
    private var lastReserveAt: Long? = null

    suspend fun attempt(
        account: EngineAccount,
        date: String,
        maxSessions: Int,
        sessions: List<VenueSession>,
        preference: BookingPreference = BookingPreference.Default,
        accountDailyLimit: Int = maxSessions,
    ): BookingAttempt = mutex.withLock {
        loadDay(date)

        if (account.id in accountDailyLimited) return@withLock BookingAttempt.NoCandidate
        val accountRemaining = accountDailyLimit - (accountBookedCount[account.id] ?: 0)
        if (accountRemaining <= 0) return@withLock BookingAttempt.NoCandidate

        val block = BlockPicker.pick(
            sessions = sessions,
            date = date,
            maxSessions = minOf(maxSessions, accountRemaining),
            preference = preference,
            excludedSessionIds = booked + failed,
            triedBlockKeys = tried,
            bookedAnchors = bookedAnchors,
        ) ?: return@withLock BookingAttempt.NoCandidate

        waitForGap()

        lastReserveAt = clock.nowMillis()
        val result = submitter.submit(account, date, block, maxSessions)
        remember(account.id, block, result.outcome)

        result.attempt
    }

    /** 每次尝试前合并库里最新订单与本进程刚订成（含落库失败兜底）的场次；跨天清状态。 */
    private suspend fun loadDay(date: String) {
        val existingIds = orders.bookedSessionIds(date)
        val existingOrders = orders.bookedOrders(date)
        if (loadedDate != date) {
            loadedDate = date
            localBookedByAccount.clear()
            accountDailyLimited.clear()
            failed.clear()
            tried.clear()
            lastReserveAt = null
        }
        val snapshot = BookedDaySnapshot.merge(existingIds, existingOrders, localBookedByAccount)
        booked = snapshot.sessionIds.toMutableSet()
        bookedAnchors.clear()
        bookedAnchors += snapshot.anchors
        accountBookedCount.clear()
        accountBookedCount += snapshot.countByAccount
    }

    private suspend fun waitForGap() {
        val last = lastReserveAt ?: return
        val wait = gapMillis - (clock.nowMillis() - last)
        if (wait > 0) pause(wait)
    }

    private fun remember(accountId: String, block: List<VenueSession>, outcome: ReserveOutcome) {
        when (outcome) {
            is ReserveOutcome.Booked -> {
                tried += BlockPicker.blockKey(block)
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
                tried += BlockPicker.blockKey(block)
                val namedMinutes = outcome.sessionStart?.let { TimeText.minutesOfDay(it) }
                if (namedMinutes == null) {
                    failed += block.map { it.id }
                } else {
                    block.filter { it.startMinutes == namedMinutes }.forEach { failed += it.id }
                }
            }

            ReserveOutcome.DailyLimitReached -> {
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
}
