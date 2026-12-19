package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.BookingWindow
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.LoginProbe
import cn.edu.swun.badminton.engine.NightMetronome
import cn.edu.swun.badminton.engine.ParallelRoundBooker
import cn.edu.swun.badminton.engine.RoundReport
import cn.edu.swun.badminton.engine.SessionsQueryScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/**
 * 前台服务里的抢场循环：复用 #12 的共享节拍、查场调度器和并行下单器。
 *
 * 每 [step] 走一拍查场；在 17:59:50~18:05 的下单窗口内，把最新快照交给
 * 并行下单器分配一轮，然后把提交放到后台协程里跑：步骤本身不等回包，
 * 所以某一轮下单在途（哪怕某个账号慢 10 秒）也不会停掉查场节拍。
 * 查场本身同样放到后台协程里跑（挂在当前协程下、[drain] 会等），一拍发出去
 * 就立刻排下一拍，多个账号的查询同时在途。
 * 放场前的查场（服务端 18:00:00 前）只会拿到 400 并烧掉账号 5.6 秒冷却，所以
 * 服务端 18:00:00 + [DutySchedule.QUERY_START_DELAY_MILLIS] 之前不发查场、不开轮次；
 * 等待期间不推进节拍器，到点的那一拍在下一次 [step]（≤500 ms）立即发出。
 * 收工时 [drain] 等在途轮次全部回包落库；取消运行协程会连带取消这些后台单。
 *
 * 抢场上限在每一拍开头现读（上限 + 目标日期已订场次数），到顶就不再查场、
 * 不再下单；用户运行中调低上限，下一拍就收工。
 */
class NightBookingStep(
    private val clock: EngineClock,
    private val scheduler: SessionsQueryScheduler,
    private val roundBooker: ParallelRoundBooker,
    /** 服务端 − 本机；下单窗口和目标日期都按服务端时间算。 */
    private val offsetMillis: () -> Long = { 0L },
    /** 每拍现读的抢场上限；默认不限，界面/测试里的旧调用行为不变。 */
    private val cap: suspend () -> BookingCap = { BookingCap.Unlimited },
    /** 目标日期已订场次数（未取消订单，含白天手动抢的）。 */
    private val bookedSessions: suspend (date: String) -> Int = { 0 },
    /** 关掉下单资格的账号；每拍现读，关掉的账号仍参与查场轮换。 */
    private val orderingDisabled: suspend () -> Set<String> = { emptySet() },
    /** 已知的全部账号 id；判断「一个都没选」用，每拍现读。 */
    private val knownAccountIds: suspend () -> Set<String> = { emptySet() },
    /** 抢场偏好；每拍现读，下一拍立即按新偏好选场。 */
    private val preference: suspend () -> BookingPreference = { BookingPreference.Default },
) : DutyBookingStep {
    private val metronome = NightMetronome(clock.nowMillis())
    private val targetDate: String by lazy {
        DutySchedule.targetDate(clock.nowMillis(), offsetMillis())
    }
    /** 后台轮次结算时会写入，步骤循环同时会读；用同步集合包住。 */
    private val retiredAccountIds = mutableSetOf<String>()
    private val launchedRounds = mutableListOf<Job>()
    private val launchedBeats = mutableListOf<Job>()

    private var probed = false
    private var maxSessions = DEFAULT_MAX_SESSIONS

    override suspend fun step() {
        val now = clock.nowMillis()
        // 这一拍先只看上限和已订数；可下单名单要等查场之后按最新账号列表算。
        val capPolicy = currentPolicy(disabled = emptySet(), known = emptySet())
        if (capPolicy.isFinished) return

        if (!probed) {
            probed = true
            when (val probe = scheduler.probeLogin()) {
                is LoginProbe.Probed -> {
                    val result = probe.result
                    if (result is ApiResult.Success) maxSessions = result.value.maxSessions
                }
                else -> Unit
            }
        }

        // 放场前不发查场：早发只会拿到 400，还会把账号的 5.6 秒冷却从发出时刻烧掉。
        if (now < DutySchedule.queryStartAt(now, offsetMillis())) return

        if (metronome.isDue(now)) {
            // 查场放后台跑、不等回包：慢查询不会把整条节拍线卡成串行。
            val beat = CoroutineScope(currentCoroutineContext()).launch(start = CoroutineStart.UNDISPATCHED) {
                scheduler.runBeat()
            }
            launchedBeats += beat
            launchedBeats.removeAll { it.isCompleted }
            metronome.advance(clock.nowMillis(), scheduler.availableAccounts().size)
        }

        val nowMillis = clock.nowMillis()
        if (!BookingWindow.isOpen(nowMillis + offsetMillis())) return

        val available = scheduler.availableAccounts()
            .filterNot { id ->
                synchronized(retiredAccountIds) { id.id in retiredAccountIds }
            }
        if (available.isEmpty()) return

        // 关掉的账号只是不提交订单，仍然留在查场轮换里；全关等于全部可下单。
        val plan = planNightRound(
            policy = currentPolicy(
                disabled = orderingDisabled(),
                known = knownAccountIds(),
            ),
            available = available,
            ruleMaxSessions = maxSessions,
        ) ?: return

        // 分配同步完成（在途账号/场次/额度当场登记），提交异步执行：
        // 本步骤立刻返回，下一拍照常查场。
        val round = roundBooker.startRound(
            accounts = plan.accounts,
            date = targetDate,
            maxSessions = plan.perOrderLimit,
            sessions = scheduler.store.allSessions(),
            totalBudget = plan.budget,
            preference = preference(),
            accountDailyLimit = maxSessions,
        ) ?: return

        // 挂在运行协程下面：运行被取消（用户关开关）时在途单一起取消。
        val job = CoroutineScope(currentCoroutineContext()).launch(start = CoroutineStart.UNDISPATCHED) {
            val report = round.await()
            applyReport(report)
        }
        launchedRounds += job
        launchedRounds.removeAll { it.isCompleted }
    }

    override suspend fun drain() {
        launchedRounds.toList().joinAll()
        launchedBeats.toList().joinAll()
        roundBooker.awaitIdle()
    }

    private suspend fun applyReport(report: RoundReport) {
        report.retiredAccountIds.forEach { accountId ->
            synchronized(retiredAccountIds) { retiredAccountIds += accountId }
            scheduler.markInvalid(accountId)
        }
        report.authExpiredAccountIds.forEach { scheduler.markInvalid(it) }
    }

    /** 现算，不缓存：最后一轮刚好订满时，收工检查也要能看到。 */
    override suspend fun capBookedSessions(): Int? {
        val policy = currentPolicy(disabled = emptySet(), known = emptySet())
        return if (policy.isFinished) policy.bookedSessions else null
    }

    private suspend fun currentPolicy(disabled: Set<String>, known: Set<String>): NightPolicy =
        NightPolicy(
            cap = cap(),
            bookedSessions = bookedSessions(targetDate),
            disabledAccountIds = disabled,
            knownAccountIds = known,
        )

    private companion object {
        const val DEFAULT_MAX_SESSIONS = 3
    }
}
