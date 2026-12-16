package cn.edu.swun.badminton.ui.settings

import cn.edu.swun.badminton.data.DutyStore
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.SlotPreference
import cn.edu.swun.badminton.engine.next
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #46 抢场偏好极简编辑页：跨场开关、三态小方块、防呆提示与即时写入。
 * 无预设、无策略选择。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BookingPreferenceEditorTest {

    private class FakeDutyStore(initial: BookingPreference = BookingPreference.Default) : DutyStore {
        val flow = MutableStateFlow(initial)
        val saved = mutableListOf<BookingPreference>()
        var resetCalls = 0
        var failWrites = false

        override fun observe() = throw UnsupportedOperationException()
        override suspend fun set(on: Boolean) = throw UnsupportedOperationException()
        override fun observeBookingPreference(): Flow<BookingPreference> = flow
        override suspend fun setBookingPreference(preference: BookingPreference) {
            if (failWrites) throw java.io.IOException("disk full")
            saved += preference
            flow.value = preference
        }
        override suspend fun resetBookingPreference() {
            resetCalls++
            setBookingPreference(BookingPreference.Default)
        }
    }

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `reset writes default back with cross court on`() = runTest(dispatcher) {
        val store = FakeDutyStore(BookingPreference.Default.copy(allowCrossCourt = false))
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        vm.resetDefault()
        advanceUntilIdle()

        assertEquals(BookingPreference.Default, store.saved.last())
        assertTrue(store.saved.last().allowCrossCourt)
        assertEquals(BookingPreference.Default, vm.ui.first().preference)
    }

    @Test
    fun `tri-state cycles NORMAL to PREFERRED to EXCLUDED and back`() {
        assertEquals(SlotPreference.PREFERRED, SlotPreference.NORMAL.next())
        assertEquals(SlotPreference.EXCLUDED, SlotPreference.PREFERRED.next())
        assertEquals(SlotPreference.NORMAL, SlotPreference.EXCLUDED.next())
    }

    @Test
    fun `cycling a weekday hour walks the tri-state loop and persists`() = runTest(dispatcher) {
        val store = FakeDutyStore()
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        // 默认 18 点是已选。
        assertEquals(SlotPreference.NORMAL, vm.ui.first().preference.weekdayHours[18])
        vm.cycleHour(18)
        advanceUntilIdle()
        assertEquals(SlotPreference.PREFERRED, store.saved.last().weekdayHours[18])
        vm.cycleHour(18)
        advanceUntilIdle()
        assertEquals(SlotPreference.EXCLUDED, store.saved.last().weekdayHours[18])
        vm.cycleHour(18)
        advanceUntilIdle()
        assertEquals(SlotPreference.NORMAL, store.saved.last().weekdayHours[18])
    }

    @Test
    fun `weekday and weekend tabs keep separate hour maps`() = runTest(dispatcher) {
        val store = FakeDutyStore()
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        assertEquals(PreferenceDayTab.WEEKDAY, vm.ui.first().dayTab)
        vm.setDayTab(PreferenceDayTab.WEEKEND)
        assertEquals(PreferenceDayTab.WEEKEND, vm.ui.first().dayTab)
        vm.cycleHour(9)
        advanceUntilIdle()
        // 周末 9 点走了一步，工作日 18 点不受影响。
        assertEquals(SlotPreference.PREFERRED, store.saved.last().weekendHours[9])
        assertEquals(SlotPreference.NORMAL, store.saved.last().weekdayHours[18])
    }

    @Test
    fun `cycling a court walks the tri-state loop and persists`() = runTest(dispatcher) {
        val store = FakeDutyStore()
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        assertEquals(SlotPreference.NORMAL, vm.ui.first().preference.courts[1])
        vm.cycleCourt(1)
        advanceUntilIdle()
        assertEquals(SlotPreference.PREFERRED, store.saved.last().courts[1])
        vm.cycleCourt(1)
        advanceUntilIdle()
        assertEquals(SlotPreference.EXCLUDED, store.saved.last().courts[1])
    }

    @Test
    fun `single slot switch toggles cross-court visibility and persists`() = runTest(dispatcher) {
        val store = FakeDutyStore()
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        // 默认开启单场逐个抢，不显示跨场连场开关。
        assertTrue(vm.ui.first().preference.singleSlotMode)
        assertFalse(vm.ui.first().crossSwitchVisible)

        vm.setSingleSlotMode(false)
        advanceUntilIdle()
        assertFalse(store.saved.last().singleSlotMode)
        assertTrue(vm.ui.first().crossSwitchVisible)

        vm.setAllowCrossCourt(false)
        advanceUntilIdle()
        assertFalse(store.saved.last().allowCrossCourt)
        vm.setAllowCrossCourt(true)
        advanceUntilIdle()
        assertTrue(store.saved.last().allowCrossCourt)
    }

    @Test
    fun `all-excluded flags drive the guardrail hint`() = runTest(dispatcher) {
        val allOffWeekday = BookingPreference.Default.copy(
            weekdayHours = BookingPreference.WEEKDAY_HOURS.associateWith { SlotPreference.EXCLUDED },
        )
        val store = FakeDutyStore(allOffWeekday)
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        assertTrue(vm.ui.first().weekdayAllExcluded)
        assertFalse(vm.ui.first().weekendAllExcluded)
        assertFalse(vm.ui.first().courtsAllExcluded)

        val allOffCourts = BookingPreference.Default.copy(
            courts = BookingPreference.COURTS.associateWith { SlotPreference.EXCLUDED },
        )
        val store2 = FakeDutyStore(allOffCourts)
        val vm2 = BookingPreferenceViewModel(store2)
        advanceUntilIdle()
        assertTrue(vm2.ui.first().courtsAllExcluded)
    }

    @Test
    fun `two cards can expand and collapse independently`() = runTest(dispatcher) {
        val store = FakeDutyStore()
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        vm.toggleCard(BookingPreferenceCards.TIME)
        assertTrue(BookingPreferenceCards.TIME in vm.ui.first().expanded)
        vm.toggleCard(BookingPreferenceCards.TIME)
        assertFalse(BookingPreferenceCards.TIME in vm.ui.first().expanded)
        // 两张卡都在定义里，不多不少。
        assertEquals(
            setOf("time", "court"),
            setOf(
                BookingPreferenceCards.TIME,
                BookingPreferenceCards.COURT,
            ),
        )
    }

    @Test
    fun `cross-court edit persists immediately`() = runTest(dispatcher) {
        val store = FakeDutyStore()
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()
        val before = store.saved.size

        vm.setAllowCrossCourt(false)
        advanceUntilIdle()
        assertFalse(store.saved.last().allowCrossCourt)
        assertTrue(store.saved.size > before)
    }

    @Test
    fun `card summaries reuse the model wording`() {
        val ui = BookingPreferenceUiState(preference = BookingPreference.Default)

        assertEquals(BookingPreference.Default.crossSummary(), ui.crossSummary())
        assertEquals(BookingPreference.Default.timeSummary(), ui.timeSummary())
        assertEquals(BookingPreference.Default.courtSummary(), ui.courtSummary())
    }

    @Test
    fun `failed persist keeps the last saved value`() = runTest(dispatcher) {
        val store = FakeDutyStore()
        store.failWrites = true
        val vm = BookingPreferenceViewModel(store)
        advanceUntilIdle()

        vm.setAllowCrossCourt(false)
        advanceUntilIdle()

        assertTrue("写盘失败不应留下脏记录", store.saved.isEmpty())
        assertEquals(BookingPreference.Default, vm.ui.first().preference)
    }
}
