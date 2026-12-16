package cn.edu.swun.badminton.ui.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.edu.swun.badminton.data.OrderRepository
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.CancelOutcome
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.OrderService
import cn.edu.swun.badminton.engine.OrderStatus
import cn.edu.swun.badminton.engine.SyncReport
import cn.edu.swun.badminton.engine.SystemEngineClock
import cn.edu.swun.badminton.engine.TargetDate
import cn.edu.swun.badminton.ui.orders.courtLabel
import cn.edu.swun.badminton.ui.orders.noteOrEmpty
import cn.edu.swun.badminton.ui.orders.sessionTotal
import cn.edu.swun.badminton.ui.orders.timeLabel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ResultOrderRow(
    val orderId: String,
    val time: String,
    val court: String,
    val accountName: String,
    val paid: Boolean,
    val cancelError: String? = null,
)

data class ResultsUiState(
    val orders: List<ResultOrderRow> = emptyList(),
    val sessionCount: Int = 0,
    val syncing: Boolean = false,
    val syncNote: String = "",
    val cancellingOrderId: String? = null,
    val cancelErrors: Map<String, String> = emptyMap(),
    val message: String? = null,
)

/** 已落库的订单 -> 结果页每一行；顺序沿用库里的创建时间顺序。 */
fun List<BookedOrder>.toResultRows(
    cancelErrors: Map<String, String> = emptyMap(),
): List<ResultOrderRow> = mapNotNull { order ->
    ResultOrderRow(
        orderId = order.orderId,
        time = order.timeLabel() ?: return@mapNotNull null,
        court = order.sessions.courtLabel(),
        accountName = order.accountName.ifBlank { "账号" },
        paid = order.status == OrderStatus.PAID,
        cancelError = cancelErrors[order.orderId],
    )
}

/**
 * 今晚结果。打开时先按账号同步学校订单，再显示本地订单；
 * 取消成功才从列表消失，失败保留这一单并带出学校的原因。
 */
class ResultsViewModel(
    private val orderRepository: OrderRepository,
    private val orderService: OrderService,
    private val clock: EngineClock = SystemEngineClock,
) : ViewModel() {

    private val targetDate = TargetDate.tomorrow(clock.nowMillis())

    private val _state = MutableStateFlow(ResultsUiState())
    val state: StateFlow<ResultsUiState> = _state.asStateFlow()

    private var syncJob: Job? = null

    init {
        viewModelScope.launch {
            runCatching {
                orderRepository.observeOrders(targetDate).collect { orders ->
                    _state.update {
                        it.copy(
                            orders = orders.toResultRows(it.cancelErrors),
                            sessionCount = orders.sessionTotal(),
                        )
                    }
                }
            }
        }
    }

    /** 每次进入结果页都同步一次；同一时间只跑一个同步。 */
    fun onOpen() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            _state.update { it.copy(syncing = true) }
            val report = runCatching { orderService.sync() }
                .getOrElse { SyncReport(syncedAccounts = 0, failedAccounts = listOf("全部账号")) }
            _state.update {
                it.copy(
                    syncing = false,
                    syncNote = report.noteOrEmpty(),
                )
            }
        }
    }

    fun cancel(orderId: String) {
        if (_state.value.cancellingOrderId != null) return
        _state.update {
            it.copy(
                cancellingOrderId = orderId,
                cancelErrors = it.cancelErrors - orderId,
                message = null,
            )
        }
        viewModelScope.launch {
            val outcome = runCatching { orderService.cancel(orderId) }
                .getOrElse { CancelOutcome.Failed("取消失败，请重试") }

            _state.update { state ->
                when (outcome) {
                    CancelOutcome.Cancelled -> state.copy(
                        cancellingOrderId = null,
                        message = "取消了，这一场放回去了",
                    )
                    CancelOutcome.RefundRequested -> state.copy(
                        cancellingOrderId = null,
                        message = "已申请退订。预订后不退款、不换场",
                    )
                    is CancelOutcome.Failed -> state.copy(
                        cancellingOrderId = null,
                        cancelErrors = state.cancelErrors + (orderId to outcome.message),
                    )
                }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    companion object {
        fun factory(
            orderRepository: OrderRepository,
            orderService: OrderService,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ResultsViewModel(orderRepository, orderService) }
        }
    }
}
