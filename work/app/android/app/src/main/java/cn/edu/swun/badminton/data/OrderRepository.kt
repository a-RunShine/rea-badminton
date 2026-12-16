package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.data.db.OrderDao
import cn.edu.swun.badminton.data.db.OrderEntity
import cn.edu.swun.badminton.data.db.OrderSessionEntity
import cn.edu.swun.badminton.data.db.OrderWithSessions
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession
import cn.edu.swun.badminton.engine.OrderHistoryStore
import cn.edu.swun.badminton.engine.OrderStatus
import cn.edu.swun.badminton.engine.OrderStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 订单落库与读取；引擎只看到 [OrderStore]，结果页/历史页只看到 [OrderHistoryStore]。 */
class OrderRepository(
    private val dao: OrderDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : OrderStore, OrderHistoryStore {

    override suspend fun bookedSessionIds(date: String): Set<String> =
        dao.bookedSessionIds(date).toSet()

    override suspend fun bookedOrders(date: String): List<BookedOrder> =
        dao.ordersBetween(date, date).map(OrderWithSessions::toDomain)

    override suspend fun save(order: BookedOrder) {
        val now = clock()
        dao.save(
            order = order.toEntity(now),
            sessions = order.sessions.map { it.toEntity(order.orderId) },
        )
    }

    fun observeOrders(date: String): Flow<List<BookedOrder>> =
        dao.observeOrders(date).map { rows -> rows.map(OrderWithSessions::toDomain) }

    fun observeOrdersBetween(startDate: String, endDate: String): Flow<List<BookedOrder>> =
        dao.observeOrdersBetween(startDate, endDate)
            .map { rows -> rows.map(OrderWithSessions::toDomain) }

    override suspend fun get(orderId: String): BookedOrder? =
        dao.getWithSessions(orderId)?.toDomain()

    override suspend fun ordersBetween(
        startDate: String,
        endDate: String,
    ): List<BookedOrder> =
        dao.ordersBetween(startDate, endDate).map(OrderWithSessions::toDomain)

    override suspend fun saveSynced(order: BookedOrder) {
        // 只补本地没有的订单；已有订单的状态由 markStatus 合并。
        val now = clock()
        dao.save(
            order = order.toEntity(now),
            sessions = order.sessions.map { it.toEntity(order.orderId) },
        )
    }

    override suspend fun markStatus(orderId: String, status: OrderStatus, syncedAt: Long) {
        dao.updateStatus(orderId, status.name, syncedAt)
    }
}

private fun BookedOrder.toEntity(now: Long): OrderEntity = OrderEntity(
    orderId = orderId,
    accountId = accountId,
    accountName = accountName,
    date = date,
    fieldId = fieldId,
    fieldName = fieldName,
    status = status.name,
    createdAt = createdAt,
    lastSyncedAt = now,
)

private fun BookedSession.toEntity(orderId: String): OrderSessionEntity = OrderSessionEntity(
    orderId = orderId,
    sessionId = sessionId,
    date = date,
    startTime = startTime,
    endTime = endTime,
    placeName = placeName,
)

private fun OrderWithSessions.toDomain(): BookedOrder = BookedOrder(
    orderId = order.orderId,
    accountId = order.accountId,
    accountName = order.accountName,
    date = order.date,
    fieldId = order.fieldId,
    fieldName = order.fieldName,
    createdAt = order.createdAt,
    status = runCatching { OrderStatus.valueOf(order.status) }
        .getOrDefault(OrderStatus.BOOKED),
    sessions = sessions
        .sortedBy { it.startTime }
        .map {
            BookedSession(
                sessionId = it.sessionId,
                date = it.date,
                startTime = it.startTime,
                endTime = it.endTime,
                placeName = it.placeName,
            )
        },
)
