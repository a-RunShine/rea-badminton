package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.DutyStore
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #35 开关同步：落盘、撤/排闹钟、停状态机、停/拉服务。
 */
class DutySwitchStagedTest {

    private class FakeDutyStore(initial: Boolean = false) : DutyStore {
        private val state = MutableStateFlow(initial)
        override fun observe(): Flow<Boolean> = state.asStateFlow()
        override suspend fun set(on: Boolean) {
            state.value = on
        }
        fun persisted(): Boolean = state.value
    }

    private class FakeAlarms : DutyAlarmPort {
        var scheduled = 0
        var cancelled = 0
        var ranNow = 0
        override fun schedule() {
            scheduled++
        }
        override fun cancel() {
            cancelled++
        }
        override fun runNow() {
            ranNow++
        }
    }

    private class FakeCoordinator : DutyCoordinatorControl {
        var stopCount = 0
        val wakeupAtTimes = mutableListOf<Long>()
        override suspend fun stopByUser() {
            stopCount++
        }
        override suspend fun wakeupAt(nowMillis: Long) {
            wakeupAtTimes += nowMillis
        }
    }

    private class FakeService : DutyServiceControl {
        val startedStages = mutableListOf<DutyWakeStage?>()
        var stopCount = 0
        override fun start(stage: DutyWakeStage?) {
            startedStages += stage
        }
        override fun stop() {
            stopCount++
        }
    }

    private fun millisAt(hour: Int, minute: Int, second: Int = 0): Long =
        LocalDate.of(2026, 12, 8)
            .atTime(hour, minute, second)
            .toInstant(ZoneOffset.ofHours(8))
            .toEpochMilli()

    @Test
    fun `closing duty persists cancels alarms stops coordinator and service`() = runTest {
        val store = FakeDutyStore(initial = true)
        val alarms = FakeAlarms()
        val coordinator = FakeCoordinator()
        val service = FakeService()
        val switch = DutySwitch(store, alarms, coordinator, service) { millisAt(17, 55) }

        switch.set(false)

        assertFalse(store.persisted())
        assertEquals(1, alarms.cancelled)
        assertEquals(0, alarms.scheduled)
        assertEquals(1, coordinator.stopCount)
        assertEquals(1, service.stopCount)
        assertTrue(service.startedStages.isEmpty())
    }

    @Test
    fun `opening duty outside the window only schedules`() = runTest {
        val store = FakeDutyStore()
        val alarms = FakeAlarms()
        val coordinator = FakeCoordinator()
        val service = FakeService()
        val switch = DutySwitch(store, alarms, coordinator, service) { millisAt(12, 0) }

        switch.set(true)

        assertTrue(store.persisted())
        assertEquals(1, alarms.scheduled)
        assertEquals(0, alarms.cancelled)
        assertEquals(0, coordinator.stopCount)
        assertTrue(service.startedStages.isEmpty())
    }

    @Test
    fun `opening duty inside the window starts the service to catch up`() = runTest {
        val store = FakeDutyStore()
        val alarms = FakeAlarms()
        val coordinator = FakeCoordinator()
        val service = FakeService()
        val switch = DutySwitch(store, alarms, coordinator, service) { millisAt(17, 55) }

        switch.set(true)

        assertTrue(store.persisted())
        assertEquals(1, alarms.scheduled)
        assertEquals(1, service.startedStages.size)
        assertEquals(0, coordinator.stopCount)
    }

    @Test
    fun `sync only reschedules and never touches the service`() = runTest {
        val alarmsOn = FakeAlarms()
        val coordinatorOn = FakeCoordinator()
        val serviceOn = FakeService()
        DutySwitch(
            FakeDutyStore(initial = true),
            alarmsOn,
            coordinatorOn,
            serviceOn,
        ) { millisAt(17, 55) }.sync()
        assertEquals(1, alarmsOn.scheduled)
        assertEquals(0, alarmsOn.cancelled)
        assertTrue(serviceOn.startedStages.isEmpty())
        assertEquals(0, coordinatorOn.stopCount)

        val alarmsOff = FakeAlarms()
        DutySwitch(
            FakeDutyStore(initial = false),
            alarmsOff,
            FakeCoordinator(),
            FakeService(),
        ) { millisAt(17, 55) }.sync()
        assertEquals(1, alarmsOff.cancelled)
        assertEquals(0, alarmsOff.scheduled)
    }

    @Test
    fun `opening the app inside the window reschedules and starts the service`() = runTest {
        val alarms = FakeAlarms()
        val service = FakeService()
        val switch = DutySwitch(
            FakeDutyStore(initial = true),
            alarms,
            FakeCoordinator(),
            service,
        ) { millisAt(17, 55) }

        switch.onUserOpened()

        assertEquals(1, alarms.scheduled)
        assertEquals(1, service.startedStages.size)
    }

    @Test
    fun `opening the app with duty off only cancels`() = runTest {
        val alarms = FakeAlarms()
        val coordinator = FakeCoordinator()
        val service = FakeService()
        DutySwitch(
            FakeDutyStore(initial = false),
            alarms,
            coordinator,
            service,
        ) { millisAt(17, 55) }.onUserOpened()

        assertEquals(1, alarms.cancelled)
        assertTrue(service.startedStages.isEmpty())
        assertEquals(0, coordinator.stopCount)
    }
}
