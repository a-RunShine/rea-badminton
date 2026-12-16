package cn.edu.swun.badminton.ui.history

import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.OrderStatus
import java.time.LocalDate

/**
 * 历史页每天“没抢到”时补一句原因。
 *
 * 优先用当晚值守记下的运行原因（断网、账号都失效等）；没有运行记录时，
 * 再看订单状态：那天有订单后来被取消，就说明不是没抢到，而是取消了。
 * 两处都没有才显示原来的“没抢到”。
 */
object HistoryReasons {
    const val CANCELLED = "订单被取消了"

    fun of(
        date: LocalDate,
        sessions: Int,
        runReason: String?,
        orders: List<BookedOrder>,
    ): String? {
        if (sessions > 0) return null
        if (!runReason.isNullOrBlank()) return runReason

        val dayText = date.toString()
        val cancelled = orders.any { order ->
            order.status == OrderStatus.CANCELLED &&
                (order.date == dayText || order.sessions.any { it.date == dayText })
        }
        return if (cancelled) CANCELLED else null
    }
}
