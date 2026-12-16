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

class DutySwitchTest {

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

    private fun millisAt(hour: Int, minute: Int): Long =
        LocalDate.of(2026, 12, 8)
            .atTime(hour, minute)
            .toInstant(ZoneOffset.ofHours(8))
            .toEpochMilli()

    @Test
    fun `turning duty on persists and schedules the next alarm`() = runTest {
        val store = FakeDutyStore()
        val alarms = FakeAlarms()
        val switch = DutySwitch(store, alarms)

        switch.set(true)

        assertTrue(store.persisted())
        assertEquals(1, alarms.scheduled)
        assertEquals(0, alarms.cancelled)
    }

    @Test
    fun `turning duty off cancels the alarm immediately`() = runTest {
        val store = FakeDutyStore(initial = true)
        val alarms = FakeAlarms()
        val switch = DutySwitch(store, alarms)

        switch.set(false)

        assertFalse(store.persisted())
        assertEquals(1, alarms.cancelled)
        assertEquals(0, alarms.scheduled)
    }

    @Test
    fun `sync restores schedule from persisted state after restart`() = runTest {
        val alarms = FakeAlarms()

        DutySwitch(FakeDutyStore(initial = true), alarms) { millisAt(12, 0) }.sync()
        DutySwitch(FakeDutyStore(initial = false), alarms) { millisAt(12, 0) }.sync()

        assertEquals(1, alarms.scheduled)
        assertEquals(1, alarms.cancelled)
        assertEquals(0, alarms.ranNow)
    }

    @Test
    fun `opening duty after 17_50 but before 18_05 runs today immediately`() = runTest {
        val alarms = FakeAlarms()
        val switch = DutySwitch(FakeDutyStore(), alarms) { millisAt(17, 55) }

        switch.set(true)

        assertEquals(1, alarms.scheduled)
        assertEquals(1, alarms.ranNow)
    }

    @Test
    fun `opening duty outside the window does not run immediately`() = runTest {
        val alarms = FakeAlarms()

        DutySwitch(FakeDutyStore(), alarms) { millisAt(17, 30) }.set(true)
        DutySwitch(FakeDutyStore(), alarms) { millisAt(18, 30) }.set(true)

        assertEquals(0, alarms.ranNow)
    }

    @Test
    fun `opening the app after 17_50 catches up tonight`() = runTest {
        val alarms = FakeAlarms()
        val switch = DutySwitch(FakeDutyStore(initial = true), alarms) { millisAt(17, 55) }

        switch.onUserOpened()

        assertEquals(1, alarms.scheduled)
        assertEquals(1, alarms.ranNow)
    }

    @Test
    fun `opening the app outside the window only reschedules`() = runTest {
        val alarms = FakeAlarms()
        val switch = DutySwitch(FakeDutyStore(initial = true), alarms) { millisAt(12, 0) }

        switch.onUserOpened()

        assertEquals(1, alarms.scheduled)
        assertEquals(0, alarms.ranNow)
    }

    @Test
    fun `opening the app with duty off cancels instead`() = runTest {
        val alarms = FakeAlarms()
        val switch = DutySwitch(FakeDutyStore(initial = false), alarms) { millisAt(17, 55) }

        switch.onUserOpened()

        assertEquals(1, alarms.cancelled)
        assertEquals(0, alarms.ranNow)
    }

    @Test
    fun `closing duty never runs immediately`() = runTest {
        val alarms = FakeAlarms()
        val switch = DutySwitch(FakeDutyStore(initial = true), alarms) { millisAt(17, 55) }

        switch.set(false)

        assertEquals(0, alarms.ranNow)
        assertEquals(1, alarms.cancelled)
    }
}
