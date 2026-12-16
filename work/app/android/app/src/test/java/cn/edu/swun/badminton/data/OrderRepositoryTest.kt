package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.data.db.OrderDao
import cn.edu.swun.badminton.data.db.OrderEntity
import cn.edu.swun.badminton.data.db.OrderSessionEntity
import cn.edu.swun.badminton.data.db.OrderWithSessions
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession
import cn.edu.swun.badminton.engine.OrderStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class OrderRepositoryTest {

    private class FakeOrderDao : OrderDao() {
        val insertedOrders = mutableListOf<OrderEntity>()
        val insertedSessions = mutableListOf<OrderSessionEntity>()
        var booked = listOf<String>()
        var rows = listOf<OrderWithSessions>()

        override suspend fun insertOrder(order: OrderEntity) {
            insertedOrders += order
        }

        override suspend fun insertSessions(sessions: List<OrderSessionEntity>) {
            insertedSessions += sessions
        }

        override suspend fun bookedSessionIds(date: String): List<String> = booked

        override fun observeOrders(date: String): Flow<List<OrderWithSessions>> = flowOf(rows)

        override suspend fun getOrder(orderId: String): OrderEntity? =
            rows.firstOrNull { it.order.orderId == orderId }?.order

        override suspend fun getWithSessions(orderId: String): OrderWithSessions? =
            rows.firstOrNull { it.order.orderId == orderId }

        override suspend fun updateStatus(orderId: String, status: String, syncedAt: Long) = Unit

        override suspend fun ordersBetween(
            startDate: String,
            endDate: String,
        ): List<OrderWithSessions> = rows

        override fun observeOrdersBetween(
            startDate: String,
            endDate: String,
        ): Flow<List<OrderWithSessions>> = flowOf(rows)
    }

    private fun bookedOrder() = BookedOrder(
        orderId = "o-1",
        accountId = "acc-1",
        accountName = "本人",
        date = "2026-12-09",
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        createdAt = 1_000L,
        sessions = listOf(
            BookedSession("s20", "2026-12-09", "20:00:00", "21:00:00", "02号羽毛球场地"),
            BookedSession("s18", "2026-12-09", "18:00:00", "19:00:00", "01号羽毛球场地"),
        ),
    )

    @Test
    fun `save maps the order and every session into room rows`() = runTest {
        val dao = FakeOrderDao()

        OrderRepository(dao).save(bookedOrder())

        val order = dao.insertedOrders.single()
        assertEquals("o-1", order.orderId)
        assertEquals("acc-1", order.accountId)
        assertEquals("本人", order.accountName)
        assertEquals("2026-12-09", order.date)
        assertEquals("field-1", order.fieldId)
        assertEquals("1~6号羽毛球区", order.fieldName)
        assertEquals("BOOKED", order.status)
        assertEquals(1_000L, order.createdAt)

        assertEquals(listOf("s20", "s18"), dao.insertedSessions.map { it.sessionId })
        assertEquals(listOf("20:00:00", "18:00:00"), dao.insertedSessions.map { it.startTime })
        assertEquals(listOf("02号羽毛球场地", "01号羽毛球场地"), dao.insertedSessions.map { it.placeName })
        assertEquals(listOf("o-1", "o-1"), dao.insertedSessions.map { it.orderId })
    }

    @Test
    fun `booked session ids become a set for idempotent reruns`() = runTest {
        val dao = FakeOrderDao()
        dao.booked = listOf("s18", "s19")

        assertEquals(setOf("s18", "s19"), OrderRepository(dao).bookedSessionIds("2026-12-09"))
    }

    @Test
    fun `observed orders map back to booked orders with sorted sessions`() = runTest {
        val dao = FakeOrderDao()
        dao.rows = listOf(
            OrderWithSessions(
                order = OrderEntity(
                    orderId = "o-1",
                    accountId = "acc-1",
                    accountName = "本人",
                    date = "2026-12-09",
                    fieldId = "field-1",
                    fieldName = "1~6号羽毛球区",
                    status = "BOOKED",
                    createdAt = 1_000L,
                    lastSyncedAt = 1_000L,
                ),
                sessions = listOf(
                    OrderSessionEntity("o-1", "s20", "2026-12-09", "20:00:00", "21:00:00", "02号羽毛球场地"),
                    OrderSessionEntity("o-1", "s18", "2026-12-09", "18:00:00", "19:00:00", "01号羽毛球场地"),
                ),
            ),
        )

        val orders = OrderRepository(dao).observeOrders("2026-12-09").first()

        assertEquals(1, orders.size)
        assertEquals("o-1", orders.single().orderId)
        assertEquals(OrderStatus.BOOKED, orders.single().status)
        assertEquals(listOf("s18", "s20"), orders.single().sessions.map { it.sessionId })
    }
}
