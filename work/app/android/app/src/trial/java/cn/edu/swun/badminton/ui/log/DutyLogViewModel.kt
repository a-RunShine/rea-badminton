package cn.edu.swun.badminton.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.edu.swun.badminton.duty.DutyLogRepository
import cn.edu.swun.badminton.duty.LogFilter
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 打开时读一次，下拉再读一次；不做实时 tail，也不自动滚动。
 * 默认停在最近一次日志上，切换日期或筛选都只改状态。
 */
class DutyLogViewModel(
    private val repository: DutyLogRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(DutyLogUiState())
    val state: StateFlow<DutyLogUiState> = _state.asStateFlow()

    /** 每次进页面读一次，并回到最近一次；停在页面上时只有下拉刷新会再读。 */
    fun onOpen() = load(resetSelection = true)

    fun refresh() = load(resetSelection = false)

    private fun load(resetSelection: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val loaded = runCatching {
                val days = withContext(Dispatchers.IO) { repository.days() }
                val selected = if (resetSelection) {
                    days.firstOrNull()
                } else {
                    _state.value.selectedDate?.takeIf { it in days } ?: days.firstOrNull()
                }
                val day = selected?.let { withContext(Dispatchers.IO) { repository.day(it) } }
                Triple(days, selected, day)
            }.getOrNull()
            _state.update {
                if (loaded == null) {
                    it.copy(loading = false)
                } else {
                    it.copy(
                        days = loaded.first,
                        selectedDate = loaded.second,
                        day = loaded.third,
                        loading = false,
                    )
                }
            }
        }
    }

    fun selectDate(date: LocalDate) {
        viewModelScope.launch {
            val day = runCatching {
                withContext(Dispatchers.IO) { repository.day(date) }
            }.getOrDefault(_state.value.day?.takeIf { it.date == date })
            _state.update { it.copy(selectedDate = date, day = day) }
        }
    }

    fun selectFilter(filter: LogFilter) {
        _state.update { it.copy(filter = filter) }
    }

    companion object {
        fun factory(repository: DutyLogRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { DutyLogViewModel(repository) }
        }
    }
}
