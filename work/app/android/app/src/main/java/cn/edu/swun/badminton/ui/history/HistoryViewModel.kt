package cn.edu.swun.badminton.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.edu.swun.badminton.data.OrderRepository
import cn.edu.swun.badminton.engine.AccountWeekCount
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.OrderService
import cn.edu.swun.badminton.engine.SyncReport
import cn.edu.swun.badminton.engine.SystemEngineClock
import cn.edu.swun.badminton.engine.WeekStats
import cn.edu.swun.badminton.ui.orders.noteOrEmpty
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryDayRow(
    val label: String,
    val date: LocalDate,
    val sessions: Int,
    /** 没抢到时的一句原因；有场次时为 null。 */
    val reason: String? = null,
)

data class HistoryUiState(
    val total: Int = 0,
    val accounts: List<AccountWeekCount> = emptyList(),
    val days: List<HistoryDayRow> = emptyList(),
    val syncing: Boolean = false,
    val syncNote: String = "",
    val loaded: Boolean = false,
)

/**
 * 历史页：最近一个完整自然周（周一至周日），标题写“上周”。
 * 总数、按账号、按天都从同一份场次清单汇总，三处相加必然相等；单位统一“场”。
 */
class HistoryViewModel(
    private val orderRepository: OrderRepository,
    private val orderService: OrderService,
    private val clock: EngineClock = SystemEngineClock,
    /** 每晚值守记下的失败原因；没有运行记录时由订单状态兜底。 */
    private val dailyReason: (LocalDate) -> String? = { null },
) : ViewModel() {

    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    private var syncJob: Job? = null

    init {
        val (start, end) = WeekStats.lastCompleteWeek(clock.nowMillis())

        viewModelScope.launch {
            runCatching {
                // 前后各放宽一天：场次自己的日期才决定归哪一周。
                orderRepository.observeOrdersBetween(
                    startDate = start.minusDays(1).toString(),
                    endDate = end.plusDays(1).toString(),
                ).collect { orders ->
                    val stats = WeekStats.of(orders, clock.nowMillis())
                    _state.update {
                        it.copy(
                            total = stats.total,
                            accounts = stats.byAccount,
                            days = stats.byDay.mapIndexed { index, day ->
                                HistoryDayRow(
                                    label = WEEKDAYS[index],
                                    date = day.date,
                                    sessions = day.sessions,
                                    reason = HistoryReasons.of(
                                        date = day.date,
                                        sessions = day.sessions,
                                        runReason = dailyReason(day.date),
                                        orders = orders,
                                    ),
                                )
                            },
                            loaded = true,
                        )
                    }
                }
            }
        }
    }

    /** 每次进入历史页都同步一次，学校那边取消的订单会从统计里消失。 */
    fun onOpen() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            _state.update { it.copy(syncing = true) }
            val report = runCatching { orderService.sync() }
                .getOrElse { SyncReport(syncedAccounts = 0, failedAccounts = listOf("全部账号")) }
            _state.update { it.copy(syncing = false, syncNote = report.noteOrEmpty()) }
        }
    }

    companion object {
        private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

        fun factory(
            orderRepository: OrderRepository,
            orderService: OrderService,
            dailyReason: (LocalDate) -> String? = { null },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { HistoryViewModel(orderRepository, orderService, dailyReason = dailyReason) }
        }
    }
}
