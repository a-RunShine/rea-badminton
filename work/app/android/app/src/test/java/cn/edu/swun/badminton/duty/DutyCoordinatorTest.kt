package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.EngineClock
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #34 状态机的验收测试：假时钟 + 假依赖，只验证外部可见的状态、
 * 闹钟撤销调用与日志输出，不耦合内部协程实现。
 */
class DutyCoordinatorTest {

    private val zone: ZoneOffset = ZoneOffset.ofHours(8)
    private val date: LocalDate = LocalDate.of(2026, 12, 8)

    private fun at(hour: Int, minute: Int, second: Int = 0, day: LocalDate = date): Long =
        day.atTime(hour, minute, second).toInstant(zone).toEpochMilli()

    private class FakeClock(var now: Long) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private class Harness(
        startAt: Long,
        scope: CoroutineScope,
        private val stepAdvanceMillis: Long = 60_000L,
    ) {
        val clock = FakeClock(startAt)
        val sampleTimes = mutableListOf<Long>()
        var sampledOffsetMillis: Long? = null
        val clockSync = ClockSync(
            sampler = {
                sampleTimes += clock.now
                sampledOffsetMillis
            },
            clock = clock,
        )
        val checkTimes = mutableListOf<Long>()
        var onCheck: (() -> Unit)? = null
        var checkThrow: Throwable? = null
        var checkResults: List<AccountCheck> = listOf(
            AccountCheck("a1", "账号0001", DutyAccountState.AVAILABLE),
        )
        val refreshCalls = mutableListOf<String>()
        var refreshDefault: RefreshResult = RefreshResult.NeedsManualLogin()
        var refreshResults: Map<String, RefreshResult> = emptyMap()
        var refreshThrows: Map<String, Throwable> = emptyMap()
        val notices = mutableListOf<DutyNotice>()
        val stepTimes = mutableListOf<Long>()
        var stepGate: CompletableDeferred<Unit>? = null
        var drainCount = 0
        var capAfterSteps: Int? = null
        var capBooked: Int = 6
        val logLines = mutableListOf<String>()
        var syncCount = 0
        var syncThrow: Throwable? = null
        var cancelAlarmsCount = 0
        var waitCount = 0
        val hangWaitIndexes = mutableSetOf<Int>()
        var environment = DutyEnvironment(networkUp = true, batteryPercent = 62)
        val runStarts = mutableListOf<Pair<String, Long>>()
        val runCompletions = mutableListOf<Triple<String, Long, String>>()
        val nightOutcomes = mutableListOf<Pair<String, String?>>()

        val coordinator = DutyCoordinator(
            clock = clock,
            clockSync = clockSync,
            checker = DutyAccountChecker {
                checkTimes += clock.now
                onCheck?.invoke()
                checkThrow?.let { throw it }
                checkResults
            },
            refresher = { accountId ->
                refreshCalls += accountId
                refreshThrows[accountId]?.let { throw it }
                refreshResults[accountId] ?: refreshDefault
            },
            booking = object : DutyBookingStep {
                override suspend fun step() {
                    stepTimes += clock.now
                    stepGate?.await()
                    clock.now += stepAdvanceMillis
                }

                override suspend fun drain() {
                    drainCount++
                }

                override suspend fun capBookedSessions(): Int? =
                    capBooked.takeIf { capAfterSteps != null && stepTimes.size >= capAfterSteps!! }
            },
            notifier = DutyNotifier { notices += it },
            probe = DutyStatusProbe { environment },
            alarms = DutyCoordinatorAlarms { cancelAlarmsCount++ },
            log = DutyLog { name, detail ->
                logLines += listOf(name, detail).filter { it.isNotBlank() }.joinToString(" ")
            },
            syncOrders = {
                syncThrow?.let { throw it }
                syncCount++
            },
            runRecorder = object : DutyRunRecorder {
                override fun onMainStarted(dutyDate: String, atMillis: Long) {
                    runStarts += dutyDate to atMillis
                }

                override fun onMainCompleted(dutyDate: String, atMillis: Long, summary: String) {
                    runCompletions += Triple(dutyDate, atMillis, summary)
                }

                override fun onNightOutcome(sessionDate: String, reason: String?) {
                    nightOutcomes += sessionDate to reason
                }
            },
            scope = scope,
            sleeper = { millis ->
                val index = waitCount++
                if (index in hangWaitIndexes) {
                    awaitCancellation()
                } else {
                    clock.now += millis
                }
            },
        )
    }

    @Test
    fun `full night runs initial recheck booking and finishes`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.wakeupAt(at(17, 50))
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(listOf(at(17, 50), at(17, 58)), harness.checkTimes)
        assertEquals(at(17, 59, 50), harness.stepTimes.first())
        assertTrue(harness.stepTimes.all { it < at(18, 5) })
        assertEquals(6, harness.stepTimes.size)
        assertEquals(1, harness.drainCount)
        assertEquals(1, harness.syncCount)
        assertEquals(1, harness.cancelAlarmsCount)
        assertEquals(
            listOf(DutyNoticeStage.WAITING, DutyNoticeStage.RECHECKED, DutyNoticeStage.FINISHED),
            harness.notices.map { it.stage },
        )
        assertTrue(harness.logLines.any { it == "accounts_checked available=1/1 waiting=17:58" })
        assertTrue(harness.logLines.any { it == "wakeup stage=CheckingInitial" })
    }

    @Test
    fun `clock calibration comes from response samples after account checks`() = runTest {
        val harness = Harness(at(17, 50), this)
        // 模拟每次账号检查的接口响应带回 Date 头：偏移 7.2 秒，往返 80 毫秒。
        harness.onCheck = {
            harness.logLines += "check_request_done"
            harness.clockSync.recordSample(7_200L, 80L)
        }

        harness.coordinator.wakeupAt(at(17, 50))
        advanceUntilIdle()

        // 不再走独立的 HEAD 采样，所以没有额外采样调用。
        assertTrue(harness.sampleTimes.isEmpty())
        // 每个阶段记一次：17:50 初检、17:58 复查、18:00 抢场开始。
        val clockLines = harness.logLines.filter { it.startsWith("clock_sync") }
        assertEquals(3, clockLines.size)
        assertTrue(clockLines.all { it == "clock_sync offset=7200ms" })
        assertTrue(harness.logLines.none { it == "clock_sync uncalibrated" })
        val clockAt = harness.logLines.indexOfFirst { it == "clock_sync offset=7200ms" }
        val checkAt = harness.logLines.indexOfFirst { it == "check_request_done" }
        assertTrue(clockAt > checkAt)
        // 17:59:50 的开抢按校准后的服务端时间换算：本机 17:59:42.8 就对应服务端 17:59:50。
        assertEquals(at(17, 59, 50), harness.stepTimes.first() + 7_200L)
    }

    @Test
    fun `clock log at recheck shows the refined offset`() = runTest {
        val harness = Harness(at(17, 50), this)
        var checks = 0
        harness.onCheck = {
            checks++
            harness.clockSync.recordSample(if (checks == 1) 3_000L else 5_000L, 60L)
        }
        harness.hangWaitIndexes += 0

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        runCurrent()
        assertEquals(listOf("clock_sync offset=3000ms"), harness.logLines.filter { it.startsWith("clock_sync") })

        harness.coordinator.stopByUser()
        harness.coordinator.wakeup(DutyWakeStage.Recheck)
        advanceUntilIdle()
        val clockLines = harness.logLines.filter { it.startsWith("clock_sync") }
        // 初检一次 + 复查一次（复查后的 5 秒偏移一路带到抢场）。
        assertTrue(clockLines.take(2).containsAll(listOf("clock_sync offset=3000ms", "clock_sync offset=5000ms")))
        assertEquals("clock_sync offset=5000ms", clockLines.last())
    }

    @Test
    fun `without response samples clock log stays uncalibrated and still books`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.wakeupAt(at(17, 50))
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertTrue(harness.logLines.any { it == "clock_sync uncalibrated" })
        assertEquals(6, harness.stepTimes.size)
    }

    @Test
    fun `cap ends booking early and posts cap notice`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.capAfterSteps = 3

        harness.coordinator.wakeupAt(at(17, 50))
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(3, harness.stepTimes.size)
        assertEquals(DutyNoticeStage.CAP_REACHED, harness.notices.last().stage)
        assertEquals(6, harness.notices.last().bookedSessions)
        assertTrue(harness.logLines.any { it == "run_end reason=cap booked=6 steps=3" })
    }

    @Test
    fun `recheck wakeup interrupts a stuck initial wait`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.hangWaitIndexes += 0

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        runCurrent()
        assertEquals(DutyState.WaitingForRecheck, harness.coordinator.state.value)

        harness.coordinator.wakeup(DutyWakeStage.Recheck)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        // 初检一次 + 复查一次：旧等待被打断，没有重复初检。
        assertEquals(2, harness.checkTimes.size)
        assertTrue(harness.refreshCalls.isEmpty())
        assertTrue(harness.stepTimes.isNotEmpty())
        assertTrue(harness.stepTimes.first() >= at(17, 59, 50))
        assertTrue(harness.logLines.any { it == "wakeup stage=Rechecking" })
    }

    @Test
    fun `booking wakeup interrupts a stuck window wait`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.hangWaitIndexes += 1

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        runCurrent()
        assertEquals(DutyState.WaitingForWindow, harness.coordinator.state.value)

        harness.coordinator.wakeup(DutyWakeStage.Booking)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(2, harness.checkTimes.size)
        assertTrue(harness.stepTimes.isNotEmpty())
        assertTrue(harness.logLines.any { it == "wakeup stage=Booking" })
    }

    @Test
    fun `duplicate initial wakeup does not restart the night`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(listOf(at(17, 50), at(17, 58)), harness.checkTimes)
        assertEquals(1, harness.logLines.count { it == "wakeup stage=CheckingInitial" })
    }

    @Test
    fun `lower stage after booking is ignored`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.wakeup(DutyWakeStage.Booking)
        harness.coordinator.wakeup(DutyWakeStage.Recheck)
        harness.coordinator.wakeup(DutyWakeStage.Booking)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        // Booking 路径不查账号：如果 Recheck 生效，这里会有检查记录。
        assertTrue(harness.checkTimes.isEmpty())
        assertTrue(harness.stepTimes.isNotEmpty())
        assertEquals(1, harness.logLines.count { it.startsWith("wakeup") })
    }

    @Test
    fun `wakeups after finish are ignored`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()
        val steps = harness.stepTimes.size
        val wakeups = harness.logLines.count { it.startsWith("wakeup") }

        harness.coordinator.wakeup(DutyWakeStage.Recheck)
        harness.coordinator.wakeup(DutyWakeStage.Booking)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(steps, harness.stepTimes.size)
        assertEquals(wakeups, harness.logLines.count { it.startsWith("wakeup") })
    }

    @Test
    fun `stop during wait returns to idle and re-open resumes from recheck`() = runTest {
        val harness = Harness(at(17, 52), this)
        harness.checkResults = listOf(
            AccountCheck("a1", "账号0001", DutyAccountState.AUTH_EXPIRED),
            AccountCheck("a2", "账号0002", DutyAccountState.AVAILABLE),
        )
        harness.refreshDefault = RefreshResult.Refreshed
        harness.hangWaitIndexes += 0

        harness.coordinator.wakeupAt(at(17, 52))
        runCurrent()
        assertEquals(DutyState.WaitingForRecheck, harness.coordinator.state.value)

        harness.coordinator.stopByUser()
        assertEquals(DutyState.Idle, harness.coordinator.state.value)
        assertTrue(harness.logLines.any { it == "run_stopped reason=user_off" })
        assertEquals(1, harness.cancelAlarmsCount)
        assertEquals(1, harness.refreshCalls.size)

        // 17:59 再打开：直接从复查接续，不再重复重登。
        harness.clock.now = at(17, 59)
        harness.coordinator.wakeupAt(at(17, 59))
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(1, harness.refreshCalls.size)
        assertEquals(2, harness.checkTimes.size)
        assertTrue(harness.stepTimes.isNotEmpty())
    }

    @Test
    fun `stop during booking cancels immediately and re-open resumes`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.stepGate = CompletableDeferred()

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()
        assertEquals(DutyState.Booking, harness.coordinator.state.value)

        harness.coordinator.stopByUser()
        assertEquals(DutyState.Idle, harness.coordinator.state.value)
        assertTrue(harness.logLines.any { it == "run_stopped reason=user_off" })

        harness.stepGate = null
        harness.clock.now = at(18, 0)
        harness.coordinator.wakeupAt(at(18, 0))
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertTrue(harness.stepTimes.size >= 2)
        // 关开关撤一次，收工再撤一次。
        assertEquals(2, harness.cancelAlarmsCount)
    }

    @Test
    fun `required logs use the agreed formats`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.checkResults = listOf(
            AccountCheck("a1", "账号0001", DutyAccountState.AVAILABLE),
            AccountCheck("a2", "账号0002", DutyAccountState.AUTH_EXPIRED),
        )
        harness.hangWaitIndexes += 0

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        runCurrent()
        assertTrue(harness.logLines.any { it == "accounts_checked available=1/2 waiting=17:58" })
        assertTrue(harness.logLines.any { it == "wakeup stage=CheckingInitial" })

        harness.coordinator.stopByUser()
        assertTrue(harness.logLines.any { it == "run_stopped reason=user_off" })

        harness.coordinator.wakeup(DutyWakeStage.Recheck)
        advanceUntilIdle()
        assertTrue(harness.logLines.any { it == "wakeup stage=Rechecking" })
    }

    @Test
    fun `off-schedule wakeup only checks once and never books on schedule`() = runTest {
        val harness = Harness(at(12, 0), this)

        harness.coordinator.wakeupAt(at(12, 0))
        advanceUntilIdle()

        assertEquals(DutyState.Idle, harness.coordinator.state.value)
        assertEquals(1, harness.checkTimes.size)
        assertEquals(1, harness.stepTimes.size)
        assertEquals(1, harness.drainCount)
        assertEquals(0, harness.syncCount)
        assertEquals(0, harness.cancelAlarmsCount)
        assertTrue(harness.logLines.any { it == "run_end mode=off_schedule" })
    }

    @Test
    fun `wakeup after 18_05 does nothing`() = runTest {
        val harness = Harness(at(18, 6), this)

        harness.coordinator.wakeupAt(at(18, 6))
        advanceUntilIdle()

        assertEquals(DutyState.Idle, harness.coordinator.state.value)
        assertTrue(harness.checkTimes.isEmpty())
        assertTrue(harness.stepTimes.isEmpty())
    }

    @Test
    fun `stop while idle is safe and still cancels alarms`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.stopByUser()

        assertEquals(DutyState.Idle, harness.coordinator.state.value)
        assertEquals(1, harness.cancelAlarmsCount)
        assertTrue(harness.logLines.any { it == "run_stopped reason=user_off" })
    }

    @Test
    fun `next day wakeup after finish starts a new night`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()
        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        val firstSteps = harness.stepTimes.size
        assertTrue(firstSteps > 0)
        assertEquals(2, harness.checkTimes.size)
        assertEquals(1, harness.syncCount)

        // 次日同一时刻：跨天重置后应重新跑完初检/复查/开抢，而不是被幂等忽略。
        harness.clock.now = at(17, 50, day = date.plusDays(1))
        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(4, harness.checkTimes.size)
        assertEquals(firstSteps * 2, harness.stepTimes.size)
        assertEquals(2, harness.syncCount)
        assertEquals(2, harness.logLines.count { it == "wakeup stage=CheckingInitial" })
    }

    @Test
    fun `cancellation during orders sync is not swallowed`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.syncThrow = CancellationException("stopped")

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()

        // 取消异常必须向上传：不能落到 Finished，也不能记成普通同步失败。
        assertTrue(harness.coordinator.state.value != DutyState.Finished)
        assertTrue(harness.logLines.none { it.startsWith("orders_synced") })
        assertTrue(harness.logLines.none { it.startsWith("orders_sync_failed") })
        assertTrue(harness.logLines.none { it.startsWith("run_end") })
    }

    @Test
    fun `one failing refresh does not abort the night`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.checkResults = listOf(
            AccountCheck("a1", "账号0001", DutyAccountState.AUTH_EXPIRED),
            AccountCheck("a2", "账号0002", DutyAccountState.AUTH_EXPIRED),
        )
        harness.refreshResults = mapOf("a2" to RefreshResult.Refreshed)
        harness.refreshThrows = mapOf("a1" to IllegalStateException("boom"))

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertTrue(harness.stepTimes.isNotEmpty())
        assertEquals(listOf("a1", "a2"), harness.refreshCalls.sorted())
    }

    @Test
    fun `successful night writes main record and clears outcome`() = runTest {
        val harness = Harness(at(17, 50), this)

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()

        assertEquals(DutyState.Finished, harness.coordinator.state.value)
        assertEquals(1, harness.runStarts.size)
        assertEquals(1, harness.runCompletions.size)
        assertEquals(1, harness.nightOutcomes.size)
        // 正常跑完传 null，清掉旧原因；场次日期是学校明天，历史页按它显示。
        assertNull(harness.nightOutcomes.single().second)
        assertEquals(date.plusDays(1).toString(), harness.nightOutcomes.single().first)
    }

    @Test
    fun `failed night records outcome reason`() = runTest {
        val harness = Harness(at(17, 50), this)
        harness.checkThrow = IllegalStateException("probe down")

        harness.coordinator.wakeup(DutyWakeStage.Initial)
        advanceUntilIdle()

        assertEquals(DutyState.Idle, harness.coordinator.state.value)
        assertEquals(1, harness.runStarts.size)
        assertTrue(harness.runCompletions.isEmpty())
        assertEquals(1, harness.nightOutcomes.size)
        assertEquals(date.plusDays(1).toString(), harness.nightOutcomes.single().first)
        assertEquals("没有账号", harness.nightOutcomes.single().second)
    }

    @Test
    fun `delayed alarm past 1805 is ignored without entering booking`() = runTest {
        val harness = Harness(at(18, 6), this)

        harness.coordinator.wakeup(DutyWakeStage.Booking)
        advanceUntilIdle()

        assertEquals(DutyState.Idle, harness.coordinator.state.value)
        assertTrue(harness.stepTimes.isEmpty())
        assertTrue(harness.runStarts.isEmpty())
        assertTrue(harness.runCompletions.isEmpty())
        assertTrue(harness.logLines.any { it.contains("past_window_ignored") && it.contains("stage=Booking") })
    }
}
