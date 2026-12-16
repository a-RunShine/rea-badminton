package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.BookingWindow
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.LoginProbe
import cn.edu.swun.badminton.engine.NightMetronome
import cn.edu.swun.badminton.engine.ParallelRoundBooker
import cn.edu.swun.badminton.engine.QueryBeat
import cn.edu.swun.badminton.engine.SessionsQueryScheduler

/**
 * 前台服务里的抢场循环：复用 #12 的共享节拍、查场调度器和并行下单器。
 *
 * 每 [step] 走一拍查场；在 17:59:50~18:05 的下单窗口内，把最新快照交给
 * 并行下单器跑一轮。所有请求都在 [step] 内完成，返回时已经落库。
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
    private val retiredAccountIds = mutableSetOf<String>()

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

        if (metronome.isDue(now)) {
            when (scheduler.runBeat()) {
                is QueryBeat.Queried -> Unit
                else -> Unit
            }
            metronome.advance(clock.nowMillis(), scheduler.availableAccounts().size)
        }

        val nowMillis = clock.nowMillis()
        if (!BookingWindow.isOpen(nowMillis + offsetMillis())) return
        // 错开发射会把最后一单推迟几秒；临近 18:05 就不再开新一轮，
        // 保证“18:05 之后不再发新请求”，而不是让最后一单越过收工点。
        val endAt = DutySchedule.atSecondOfDay(
            nowMillis,
            DutySchedule.BOOKING_END_SECOND_OF_DAY,
            offsetMillis(),
        )
        if (nowMillis + STAGGER_MARGIN_MILLIS >= endAt) return

        val available = scheduler.availableAccounts()
            .filterNot { it.id in retiredAccountIds }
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

        val report = roundBooker.runRound(
            accounts = plan.accounts,
            date = targetDate,
            maxSessions = plan.perOrderLimit,
            sessions = scheduler.store.allSessions(),
            totalBudget = plan.budget,
            preference = preference(),
            accountDailyLimit = maxSessions,
        )
        if (report.submissions.isEmpty()) return

        report.retiredAccountIds.forEach { accountId ->
            retiredAccountIds += accountId
            scheduler.markInvalid(accountId)
        }
        report.authExpiredAccountIds.forEach { scheduler.markInvalid(it) }
    }

    override suspend fun drain() {
        roundBooker.awaitIdle()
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

        /** 一整轮错开发射最长约一个 gap（5.6 秒），收工前留出这么多余量。 */
        const val STAGGER_MARGIN_MILLIS = SessionsQueryScheduler.DEFAULT_GAP_MILLIS
    }
}
