package cn.edu.swun.badminton.ui.log

import cn.edu.swun.badminton.duty.DutyLogDay
import cn.edu.swun.badminton.duty.LogFilter
import cn.edu.swun.badminton.duty.LogLine
import cn.edu.swun.badminton.duty.LogSummary
import java.time.LocalDate

/** 日志页看到的一切；摘要来自整天，明细才跟着筛选走。 */
data class DutyLogUiState(
    val days: List<LocalDate> = emptyList(),
    val selectedDate: LocalDate? = null,
    val day: DutyLogDay? = null,
    val filter: LogFilter = LogFilter.ALL,
    val loading: Boolean = false,
) {
    val lines: List<LogLine>
        get() = day?.filtered(filter).orEmpty()

    val totalLines: Int
        get() = day?.lines?.size ?: 0

    val summary: LogSummary
        get() = day?.summary ?: LogSummary.EMPTY

    val hasLogs: Boolean
        get() = days.isNotEmpty()
}
