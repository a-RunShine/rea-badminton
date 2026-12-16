package cn.edu.swun.badminton.engine

/**
 * 订单状态。本地刚下单、还没同步时是 [BOOKED]；同步后以学校返回为准：
 * [TO_PAY] 走取消接口，[PAID] 走退订流程，[CANCELLED] 不再计入结果和历史。
 */
enum class OrderStatus {
    BOOKED,
    TO_PAY,
    PAID,
    CANCELLED,
}

data class BookedSession(
    val sessionId: String,
    val date: String,
    val startTime: String,
    val endTime: String,
    val placeName: String,
)

/** 一单成功预约的完整记录，落库和结果页都用它。 */
data class BookedOrder(
    val orderId: String,
    val accountId: String,
    val accountName: String,
    val date: String,
    val fieldId: String,
    val fieldName: String,
    val createdAt: Long,
    val status: OrderStatus = OrderStatus.BOOKED,
    val sessions: List<BookedSession>,
)

/** 引擎只需要这几件事：当天已经订到哪些场次/订单、把新订单存下来。 */
interface OrderStore {
    suspend fun bookedSessionIds(date: String): Set<String>

    /** 当天未取消的订单；用于统计单账号已订场次及单场连续性参考。 */
    suspend fun bookedOrders(date: String): List<BookedOrder> = emptyList()

    suspend fun save(order: BookedOrder)
}

/** 合并库里当天未取消订单与本进程内存里已订场次，供单账号/并行下单器共用。 */
internal data class BookedDaySnapshot(
    val sessionIds: Set<String>,
    val anchors: List<SessionAnchor>,
    val countByAccount: Map<String, Int>,
) {
    companion object {
        fun merge(
            persistedIds: Set<String>,
            persistedOrders: List<BookedOrder>,
            localByAccount: Map<String, Map<String, SessionAnchor>>,
        ): BookedDaySnapshot {
            val sessionIds = persistedIds.toMutableSet()
            val persistedOrderSessionIds = mutableSetOf<String>()
            val countByAccount = mutableMapOf<String, Int>()
            persistedOrders.forEach { order ->
                countByAccount[order.accountId] =
                    (countByAccount[order.accountId] ?: 0) + order.sessions.size
                order.sessions.forEach { persistedOrderSessionIds += it.sessionId }
            }
            val anchors = SessionAnchor.fromOrders(persistedOrders).toMutableList()
            localByAccount.forEach { (accountId, sessionsMap) ->
                sessionsMap.forEach { (sessionId, anchor) ->
                    sessionIds += sessionId
                    if (sessionId !in persistedOrderSessionIds) {
                        countByAccount[accountId] = (countByAccount[accountId] ?: 0) + 1
                        anchors += anchor
                    }
                }
            }
            return BookedDaySnapshot(sessionIds, anchors, countByAccount)
        }
    }
}
