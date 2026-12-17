package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.TargetDate
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 值守状态机的只读状态。顺序单调推进：
 * Idle → CheckingInitial → WaitingForRecheck → Rechecking →
 * WaitingForWindow → Booking → Finishing → Finished。
 *
 * 时间线之外的测试拉起（17:40 之前）只做一次检查，不进这条时间线，
 * 跑完回到 Idle，不占用当晚名额。
 */
enum class DutyState {
    Idle,
    CheckingInitial,
    WaitingForRecheck,
    Rechecking,
    WaitingForWindow,
    Booking,
    Finishing,
    Finished,
}

/** 外部唤醒的阶段身份，对应 17:50 / 17:58 / 17:59:50 三段闹钟。 */
enum class DutyWakeStage {
    Initial,
    Recheck,
    Booking,
}

/**
 * 状态机用的闹钟口：当晚收工或用户关开关时，撤掉尚未触发的剩余闹钟。
 * 排闹钟是 #35 闹钟调度器的事，这里只管撤销。
 */
fun interface DutyCoordinatorAlarms {
    fun cancelRemaining()
}

/**
 * 唯一的事件驱动值守状态机（#34 深模块）。
 *
 * - 同一时刻至多一个活跃运行协程：后到的高阶段唤醒或停止指令
 *   确定性地取消旧等待并推进或回到 Idle，不再靠外部单实例布尔锁挡请求。
 * - 不依赖 Android Service / AlarmManager / Context / PowerManager：
 *   时间、等待、闹钟撤销、账号检查与重登、抢场循环、通知与日志全部注入。
 * - [Booking] 的每一拍只推进查场并把一轮下单发出去，提交可以在后台在途；
 *   取消当前协程时未结算的在途单一起取消，收工由 [DutyBookingStep.drain] 等在途回包。
 *
 * 调用方提供 [scope]（线上用前台服务的 scope，单测用 TestScope）。
 * 子任务失败只记日志并回到 Idle，不连累调用方的 scope。
 */
class DutyCoordinator(
    private val clock: EngineClock,
    private val clockSync: ClockSync,
    private val checker: DutyAccountChecker,
    private val refresher: AccountRefresher,
    private val booking: DutyBookingStep,
    private val notifier: DutyNotifier,
    private val probe: DutyStatusProbe,
    private val alarms: DutyCoordinatorAlarms,
    private val log: DutyLog = DutyLog { _, _ -> },
    private val syncOrders: suspend () -> Unit = {},
    private val runRecorder: DutyRunRecorder = DutyRunRecorder.Noop,
    private val scope: CoroutineScope,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val stepBeatMillis: Long = DEFAULT_STEP_BEAT_MILLIS,
) : DutyCoordinatorControl {
    private val mutex = Mutex()

    /**
     * 已到达的最高阶段水位。事件路径在锁里读写，后台任务只做 lock-free
     * 的抬高（后台任务绝不拿事件锁，避免取消等待时死锁）。
     */
    private val reached = AtomicInteger(RANK_IDLE)
    private var activeJob: Job? = null

    /**
     * 当前值守所属日期（学校时区 UTC+8）。开关常开时，新的一天唤醒先把
     * [reached] 重置为 [RANK_IDLE]，否则昨晚的 Finished 会把今晚的闹钟幂等挡掉；
     * 同一晚内的重复唤醒不受影响，幂等语义不变。
     */
    private var activeDutyDate: LocalDate? = null

    @Volatile
    private var lastChecks: List<AccountCheck> = emptyList()

    private val _state = MutableStateFlow(DutyState.Idle)

    /** 给前台服务和首页订阅的只读状态流。 */
    val state: StateFlow<DutyState> = _state.asStateFlow()

    /**
     * 阶段唤醒（闹钟或窗口内重开开关）。
     *
     * - 已处于目标阶段或更靠后时幂等忽略，不重复检查、不重启。
     * - 目标更高时取消旧等待，从目标阶段直接接续，不丢失已对好的时钟。
     */
    suspend fun wakeup(stage: DutyWakeStage) {
        val target = when (stage) {
            DutyWakeStage.Initial -> RANK_CHECKING
            DutyWakeStage.Recheck -> RANK_RECHECKING
            DutyWakeStage.Booking -> RANK_BOOKING
        }
        val label = when (stage) {
            DutyWakeStage.Initial -> "CheckingInitial"
            DutyWakeStage.Recheck -> "Rechecking"
            DutyWakeStage.Booking -> "Booking"
        }
        mutex.withLock {
            val now = clock.nowMillis()
            resetIfNewDayLocked(now)
            if (target <= reached.get()) return
            val endAt = DutySchedule.atSecondOfDay(
                now,
                DutySchedule.BOOKING_END_SECOND_OF_DAY,
                clockSync.offsetMillis,
            )
            if (now >= endAt) {
                log.event("past_window_ignored", "stage=$label")
                return
            }
            activeJob?.cancelAndJoin()
            activeJob = null
            log.event("wakeup", "stage=$label")
            reached.set(target)
            activeJob = scope.launch {
                try {
                    recordMainStarted()
                    when (stage) {
                        DutyWakeStage.Initial -> runFromInitial()
                        DutyWakeStage.Recheck -> runFromRecheck()
                        DutyWakeStage.Booking -> runFromBooking()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    abortWithError(t)
                }
            }
        }
    }

    /**
     * 按当前时间推导阶段后唤醒（窗口内重开开关、App 回前台补跑）。
     *
     * - 17:40 之前：只做一次账号检查和一次查场（不下单），跑完回 Idle。
     * - 18:05 之后：不再进抢场，直接忽略。
     */
    override suspend fun wakeupAt(nowMillis: Long) {
        val offset = clockSync.offsetMillis
        if (DutySchedule.modeAt(nowMillis, offset) == DutyRunMode.OFF_SCHEDULE) {
            val endAt = DutySchedule.atSecondOfDay(
                nowMillis,
                DutySchedule.BOOKING_END_SECOND_OF_DAY,
                offset,
            )
            if (nowMillis >= endAt) return
            runOffScheduleOnce()
            return
        }
        val recheckAt = DutySchedule.atSecondOfDay(
            nowMillis,
            DutySchedule.RECHECK_SECOND_OF_DAY,
            offset,
        )
        val bookingStartAt = DutySchedule.atSecondOfDay(
            nowMillis,
            DutySchedule.BOOKING_START_SECOND_OF_DAY,
            offset,
        )
        when {
            nowMillis < recheckAt -> wakeup(DutyWakeStage.Initial)
            nowMillis < bookingStartAt -> wakeup(DutyWakeStage.Recheck)
            else -> wakeup(DutyWakeStage.Booking)
        }
    }

    /**
     * 用户关闭值守开关：立即取消活跃协程、撤掉当晚剩余闹钟、
     * 记停止日志并回到 Idle。之后再打开按当前时间从对应阶段接续。
     */
    override suspend fun stopByUser() {
        mutex.withLock {
            activeJob?.cancelAndJoin()
            activeJob = null
            alarms.cancelRemaining()
            log.event("run_stopped", "reason=user_off")
            reached.set(RANK_IDLE)
            _state.value = DutyState.Idle
        }
    }

    /**
     * 跨天重置：值守日期变化时把阶段水位清零。调用方必须已持有 [mutex]。
     * 同一晚内日期不变，直接返回，不影响同晚幂等。
     */
    private fun resetIfNewDayLocked(nowMillis: Long) {
        val today = TargetDate.dateFrom(nowMillis + clockSync.offsetMillis)
        if (activeDutyDate != null && activeDutyDate != today) {
            reached.set(RANK_IDLE)
        }
        activeDutyDate = today
    }

    private fun recordMainStarted() {
        val now = clock.nowMillis()
        val dutyDate = TargetDate.dateFrom(now + clockSync.offsetMillis).toString()
        runRecorder.onMainStarted(dutyDate, now)
    }

    private fun recordMainCompleted(steps: Int, capBookedSessions: Int?) {
        val now = clock.nowMillis()
        val offset = clockSync.offsetMillis
        val dutyDate = TargetDate.dateFrom(now + offset).toString()
        val sessionDate = DutySchedule.targetDate(now, offset)
        val summary = if (capBookedSessions != null) {
            "reason=cap booked=$capBookedSessions steps=$steps"
        } else {
            "steps=$steps available=${lastChecks.count { it.available }}/${lastChecks.size}"
        }
        runRecorder.onMainCompleted(dutyDate, now, summary)
        // 正常跑完传 null，清掉旧原因。
        runRecorder.onNightOutcome(sessionDate, null)
    }

    /** 当晚失败的一句话原因；没有可说的就透出异常类名，不写账号与 token。 */
    private fun nightFailureReason(t: Throwable): String {
        val checks = lastChecks
        if (checks.isEmpty()) return "没有账号"
        if (checks.all { it.state == DutyAccountState.AUTH_EXPIRED }) return "账号都失效了"
        if (!probe.probe().networkUp) return "网络断了，没连上学校"
        return t.javaClass.simpleName
    }

    private suspend fun runOffScheduleOnce() {
        mutex.withLock {
            // 跨天后同样先重置：昨晚的 Finished 不能挡住今天白天的测试探针。
            resetIfNewDayLocked(clock.nowMillis())
            // 当晚已经跑起来了：测试探针不许打扰正在值守的运行。
            if (reached.get() != RANK_IDLE) return
            activeJob?.cancelAndJoin()
            activeJob = null
            log.event("wakeup", "stage=OffSchedule")
            activeJob = scope.launch {
                try {
                    _state.value = DutyState.CheckingInitial
                    clockSync.refresh()
                    logClockSync()
                    val checks = checkAccounts(refreshInvalid = true)
                    lastChecks = checks
                    notifier.update(noticeOf(checks, DutyNoticeStage.WAITING))
                    booking.step()
                    booking.drain()
                    log.event("run_end", "mode=off_schedule")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    // 时间线外的测试探针只记日志，不写当晚结果，避免污染历史页。
                    abortWithError(t, recordOutcome = false)
                    return@launch
                }
                _state.value = DutyState.Idle
            }
        }
    }

    private suspend fun runFromInitial() {
        _state.value = DutyState.CheckingInitial
        clockSync.refresh()
        logClockSync()
        val checks = checkAccounts(refreshInvalid = true)
        lastChecks = checks
        notifier.update(noticeOf(checks, DutyNoticeStage.WAITING))
        log.event(
            "accounts_checked",
            "available=${checks.count { it.available }}/${checks.size} waiting=17:58",
        )
        reached.getAndUpdate { max(it, RANK_WAITING_RECHECK) }
        _state.value = DutyState.WaitingForRecheck
        pauseUntil(
            DutySchedule.atSecondOfDay(
                clock.nowMillis(),
                DutySchedule.RECHECK_SECOND_OF_DAY,
                clockSync.offsetMillis,
            ),
        )
        runFromRecheck()
    }

    private suspend fun runFromRecheck() {
        _state.value = DutyState.Rechecking
        clockSync.refresh()
        logClockSync()
        // 复查不再重复重登：同一账号一晚上只踢一次。
        val checks = checkAccounts(refreshInvalid = false)
        lastChecks = checks
        notifier.update(noticeOf(checks, DutyNoticeStage.RECHECKED))
        log.event("rechecked", "")
        reached.getAndUpdate { max(it, RANK_WAITING_WINDOW) }
        _state.value = DutyState.WaitingForWindow
        pauseUntil(
            DutySchedule.atSecondOfDay(
                clock.nowMillis(),
                DutySchedule.BOOKING_START_SECOND_OF_DAY,
                clockSync.offsetMillis,
            ),
        )
        runFromBooking()
    }

    private suspend fun runFromBooking() {
        _state.value = DutyState.Booking
        reached.getAndUpdate { max(it, RANK_BOOKING) }
        val bookingEnd = DutySchedule.atSecondOfDay(
            clock.nowMillis(),
            DutySchedule.BOOKING_END_SECOND_OF_DAY,
            clockSync.offsetMillis,
        )
        // 窗口内才打开开关时从当前时间开抢，不补跑错过的拍。
        var nextStepAt = max(
            DutySchedule.atSecondOfDay(
                clock.nowMillis(),
                DutySchedule.BOOKING_START_SECOND_OF_DAY,
                clockSync.offsetMillis,
            ),
            clock.nowMillis(),
        )
        var steps = 0
        var capBookedSessions: Int? = null
        while (true) {
            val now = clock.nowMillis()
            if (now >= bookingEnd) break
            if (now < nextStepAt) {
                pauseUntil(nextStepAt)
                continue
            }
            booking.step()
            steps++
            // 抢满上限就收工，不等 18:05；后面照常等回包、同步订单。
            capBookedSessions = booking.capBookedSessions()
            if (capBookedSessions != null) break
            nextStepAt = clock.nowMillis() + stepBeatMillis
        }
        // 最后一轮刚好在 18:05 前订满时，循环是因为到点才退出的，
        // 这里再查一次，别把「抢满」报成普通收工。
        if (capBookedSessions == null) capBookedSessions = booking.capBookedSessions()

        _state.value = DutyState.Finishing
        // 18:05 之后不再发新请求，但已经发出去的要等回包并落库。
        booking.drain()
        // 收工时按账号同步学校订单。取消异常必须重抛：用户关开关正好落在这个
        // 窗口时，吞掉它会错走到 Finished，而不是停在 Idle。
        try {
            syncOrders()
            log.event("orders_synced", "")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            log.event("orders_sync_failed", t.javaClass.simpleName)
        }
        val stage = if (capBookedSessions != null) {
            DutyNoticeStage.CAP_REACHED
        } else {
            DutyNoticeStage.FINISHED
        }
        notifier.update(noticeOf(lastChecks, stage, bookedSessions = capBookedSessions))
        alarms.cancelRemaining()
        log.event(
            "run_end",
            if (capBookedSessions != null) {
                "reason=cap booked=$capBookedSessions steps=$steps"
            } else {
                "steps=$steps stopped=false"
            },
        )
        recordMainCompleted(steps, capBookedSessions)
        reached.set(RANK_FINISHED)
        _state.value = DutyState.Finished
    }

    private fun abortWithError(t: Throwable, recordOutcome: Boolean = true) {
        alarms.cancelRemaining()
        log.event("run_end", "reason=error ${t.javaClass.simpleName}")
        if (recordOutcome) {
            runRecorder.onNightOutcome(
                DutySchedule.targetDate(clock.nowMillis(), clockSync.offsetMillis),
                nightFailureReason(t),
            )
        }
        reached.set(RANK_IDLE)
        _state.value = DutyState.Idle
    }

    private suspend fun pauseUntil(targetMillis: Long) {
        val remaining = targetMillis - clock.nowMillis()
        if (remaining > 0) sleeper(remaining)
    }

    /**
     * 并行检查全部账号；只有 17:50 的初检对失效账号调用自动重登，
     * 17:58 的复查不再重复，避免同一账号一晚上被反复踢下线。
     */
    private suspend fun checkAccounts(refreshInvalid: Boolean): List<AccountCheck> {
        val checks = checker.checkAll()
        val expired = checks.filter { it.state == DutyAccountState.AUTH_EXPIRED }
        if (!refreshInvalid || expired.isEmpty()) return checks

        val refreshed = coroutineScope {
            expired.map { check ->
                async {
                    try {
                        check.id to refresher.refresh(check.id)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (t: Throwable) {
                        // 单个账号重登失败只隔离这一个账号，不连累整晚流程。
                        check.id to RefreshResult.NeedsManualLogin()
                    }
                }
            }.awaitAll().toMap()
        }
        return checks.map { check ->
            when (refreshed[check.id]) {
                is RefreshResult.Refreshed ->
                    check.copy(state = DutyAccountState.AVAILABLE, reason = null)
                else -> check
            }
        }
    }

    private fun noticeOf(
        checks: List<AccountCheck>,
        stage: DutyNoticeStage,
        bookedSessions: Int? = null,
    ): DutyNotice {
        val env = probe.probe()
        return DutyNotice(
            availableCount = checks.count { it.available },
            totalCount = checks.size,
            networkUp = env.networkUp,
            batteryPercent = env.batteryPercent,
            invalidAccounts = checks
                .filter { it.state == DutyAccountState.AUTH_EXPIRED }
                .map { it.name },
            stage = stage,
            clockCalibrated = clockSync.isCalibrated,
            unconfirmedAccounts = checks
                .filter { it.state == DutyAccountState.UNCONFIRMED }
                .map { it.name },
            bookedSessions = bookedSessions,
        )
    }

    private fun logClockSync() {
        log.event(
            "clock_sync",
            if (clockSync.isCalibrated) {
                "offset=${clockSync.offsetMillis}ms"
            } else {
                "uncalibrated"
            },
        )
    }

    private companion object {
        // 阶段水位只增不减（同晚内），跨天按值守日期重置；数值连续，比较用 <= 判幂等。
        const val RANK_IDLE = 0
        const val RANK_CHECKING = 1
        const val RANK_WAITING_RECHECK = 2
        const val RANK_RECHECKING = 3
        const val RANK_WAITING_WINDOW = 4
        const val RANK_BOOKING = 5
        const val RANK_FINISHED = 6
        const val DEFAULT_STEP_BEAT_MILLIS = 500L
    }
}
