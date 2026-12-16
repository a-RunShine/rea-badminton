package cn.edu.swun.badminton.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.edu.swun.badminton.data.DutyStore
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.SlotPreference
import cn.edu.swun.badminton.engine.next
import cn.edu.swun.badminton.security.SafeLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 抢场偏好编辑页的状态机：每次改动立刻写 DutyStore，写完靠观察流回显。
 * 本地只留 Tab 与折叠，不进持久层。
 */
class BookingPreferenceViewModel(
    private val dutyStore: DutyStore,
) : ViewModel() {

    private val _ui = MutableStateFlow(BookingPreferenceUiState())
    val ui: StateFlow<BookingPreferenceUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching {
                dutyStore.observeBookingPreference().collect { preference ->
                    _ui.update { it.copy(preference = preference) }
                }
            }
        }
    }

    fun resetDefault() {
        viewModelScope.launch {
            runCatching { dutyStore.resetBookingPreference() }
                .onFailure { error -> SafeLog.e(TAG, "reset booking preference failed", error) }
        }
    }

    fun setSingleSlotMode(single: Boolean) {
        persist(_ui.value.preference.copy(singleSlotMode = single))
    }

    fun setAllowCrossCourt(allow: Boolean) {
        persist(_ui.value.preference.copy(allowCrossCourt = allow))
    }

    /** 按当前 Tab 在对应时段表里循环三态。 */
    fun cycleHour(hour: Int) {
        val current = _ui.value
        val preference = current.preference
        val next = if (current.dayTab == PreferenceDayTab.WEEKDAY) {
            val map = preference.weekdayHours.toMutableMap()
            map[hour] = (map[hour] ?: SlotPreference.NORMAL).next()
            preference.copy(weekdayHours = map)
        } else {
            val map = preference.weekendHours.toMutableMap()
            map[hour] = (map[hour] ?: SlotPreference.NORMAL).next()
            preference.copy(weekendHours = map)
        }
        persist(next)
    }

    fun cycleCourt(court: Int) {
        val preference = _ui.value.preference
        val map = preference.courts.toMutableMap()
        map[court] = (map[court] ?: SlotPreference.NORMAL).next()
        persist(preference.copy(courts = map))
    }

    fun setDayTab(tab: PreferenceDayTab) {
        _ui.update { it.copy(dayTab = tab) }
    }

    fun toggleCard(card: String) {
        _ui.update {
            val expanded = if (card in it.expanded) it.expanded - card else it.expanded + card
            it.copy(expanded = expanded)
        }
    }

    private fun persist(next: BookingPreference) {
        val previous = _ui.value.preference
        _ui.update { it.copy(preference = next) }
        viewModelScope.launch {
            runCatching { dutyStore.setBookingPreference(next) }
                .onFailure { error ->
                    SafeLog.e(TAG, "save booking preference failed", error)
                    _ui.update { state ->
                        // 写盘失败：本地先退回上一次存住的值，避免界面显示没存住的偏好。
                        // 已经又被更新过就不再覆盖，别把更新的值盖掉。
                        if (state.preference == next) state.copy(preference = previous) else state
                    }
                }
        }
    }

    companion object {
        private const val TAG = "BookingPreference"

        fun factory(dutyStore: DutyStore): ViewModelProvider.Factory = viewModelFactory {
            initializer { BookingPreferenceViewModel(dutyStore) }
        }
    }
}
