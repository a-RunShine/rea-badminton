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
import org.junit.Assert.assertNull
import org.junit.Test

class OrderRepositoryHistoryTest {

    /** 带内存状态的最小 DAO，行为与 Room 查询保持一致。 */
    private class FakeOrderDao : OrderDao() {
        val orders = linkedMapOf<String, OrderEntity>()
        val sessions = mutableListOf<OrderSessionEntity>()

        override suspend fun insertOrder(order: OrderEntity) {
            orders.putIfAbsent(order.orderId, order)
        }

        override suspend fun insertSessions(sessions: List<OrderSessionEntity>) {
            sessions.forEach { row ->
                if (this.sessions.none { it.orderId == row.orderId && it.sessionId == row.sessionId }) {
                    this.sessions += row
                }
            }
        }

        override suspend fun bookedSessionIds(date: String): List<String> =
            sessions.filter { row ->
                row.date == date &&
                    orders[row.orderId]?.status != OrderStatus.CANCELLED.name
            }.map { it.sessionId }

        override fun observeOrders(date: String): Flow<List<OrderWithSessions>> =
            flowOf(rows { it.date == date })

        override suspend fun getOrder(orderId: String): OrderEntity? = orders[orderId]

        override suspend fun getWithSessions(orderId: String): OrderWithSessions? =
            orders[orderId]?.let { order ->
                OrderWithSessions(order, sessions.filter { it.orderId == orderId })
            }

        override suspend fun updateStatus(orderId: String, status: String, syncedAt: Long) {
            orders[orderId]?.let { orders[orderId] = it.copy(status = status, lastSyncedAt = syncedAt) }
        }

        override suspend fun ordersBetween(
            startDate: String,
            endDate: String,
        ): List<OrderWithSessions> = rows { it.date in startDate..endDate }

        override fun observeOrdersBetween(
            startDate: String,
            endDate: String,
        ): Flow<List<OrderWithSessions>> = flowOf(rows { it.date in startDate..endDate })

        private fun rows(predicate: (OrderEntity) -> Boolean): List<OrderWithSessions> =
            orders.values
                .filter { it.status != OrderStatus.CANCELLED.name && predicate(it) }
                .sortedWith(compareBy({ it.date }, { it.createdAt }, { it.orderId }))
                .map { order ->
                    OrderWithSessions(order, sessions.filter { it.orderId == order.orderId })
                }
    }

    private fun entity(
        orderId: String = "o-1",
        date: String = "2026-12-09",
        status: OrderStatus = OrderStatus.TO_PAY,
        createdAt: Long = 1_000L,
    ) = OrderEntity(
        orderId = orderId,
        accountId = "acc-1",
        accountName = "本人",
        date = date,
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        status = status.name,
        createdAt = createdAt,
        lastSyncedAt = 1_000L,
    )

    private fun booked(
        orderId: String = "o-1",
        date: String = "2026-12-09",
        status: OrderStatus = OrderStatus.BOOKED,
    ) = BookedOrder(
        orderId = orderId,
        accountId = "acc-1",
        accountName = "本人",
        date = date,
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        createdAt = 1_000L,
        status = status,
        sessions = listOf(
            BookedSession("s18", date, "18:00:00", "19:00:00", "01号羽毛球场地"),
        ),
    )

    @Test
    fun `get returns one stored order with its sessions`() = runTest {
        val dao = FakeOrderDao()
        dao.orders["o-1"] = entity(status = OrderStatus.PAID)
        dao.sessions += OrderSessionEntity("o-1", "s18", "2026-12-09", "18:00:00", "19:00:00", "01号羽毛球场地")

        val order = OrderRepository(dao).get("o-1")!!

        assertEquals("o-1", order.orderId)
        assertEquals(OrderStatus.PAID, order.status)
        assertEquals(listOf("s18"), order.sessions.map { it.sessionId })
        assertNull(OrderRepository(dao).get("missing"))
    }

    @Test
    fun `orders between dates excludes cancelled orders`() = runTest {
        val dao = FakeOrderDao()
        dao.orders["a"] = entity(orderId = "a", date = "2026-12-01", status = OrderStatus.PAID)
        dao.orders["b"] = entity(orderId = "b", date = "2026-12-02", status = OrderStatus.CANCELLED)
        dao.orders["c"] = entity(orderId = "c", date = "2026-12-08", status = OrderStatus.TO_PAY)
        listOf("a", "b", "c").forEach { id ->
            dao.sessions += OrderSessionEntity(id, "s-$id", dao.orders.getValue(id).date, "18:00:00", "19:00:00", "01号羽毛球场地")
        }

        val orders = OrderRepository(dao).ordersBetween("2026-11-30", "2026-12-06")

        assertEquals(listOf("a"), orders.map { it.orderId })
    }

    @Test
    fun `markStatus writes the school status and sync time`() = runTest {
        val dao = FakeOrderDao()
        dao.orders["o-1"] = entity(status = OrderStatus.TO_PAY)

        OrderRepository(dao).markStatus("o-1", OrderStatus.CANCELLED, syncedAt = 9_000L)

        assertEquals(OrderStatus.CANCELLED.name, dao.orders.getValue("o-1").status)
        assertEquals(9_000L, dao.orders.getValue("o-1").lastSyncedAt)
    }

    @Test
    fun `saveSynced adds a missing order and never duplicates it`() = runTest {
        val dao = FakeOrderDao()
        val repository = OrderRepository(dao) { 5_000L }

        repository.saveSynced(booked())
        repository.saveSynced(booked(status = OrderStatus.PAID))

        assertEquals(1, dao.orders.size)
        assertEquals(OrderStatus.BOOKED.name, dao.orders.getValue("o-1").status)
        assertEquals(1, dao.sessions.size)
    }

    @Test
    fun `observeOrdersBetween maps rows for the history screen`() = runTest {
        val dao = FakeOrderDao()
        dao.orders["a"] = entity(orderId = "a", date = "2026-12-01", status = OrderStatus.PAID)
        dao.sessions += OrderSessionEntity("a", "s18", "2026-12-01", "18:00:00", "19:00:00", "01号羽毛球场地")

        val rows = OrderRepository(dao)
            .observeOrdersBetween("2026-11-30", "2026-12-06")
            .first()

        assertEquals(listOf("a"), rows.map { it.orderId })
        assertEquals(OrderStatus.PAID, rows.single().status)
    }

    @Test
    fun `booked session ids ignore sessions whose order was cancelled`() = runTest {
        val dao = FakeOrderDao()
        dao.orders["a"] = entity(orderId = "a", status = OrderStatus.CANCELLED)
        dao.orders["b"] = entity(orderId = "b", status = OrderStatus.PAID)
        dao.sessions += OrderSessionEntity("a", "gone", "2026-12-09", "18:00:00", "19:00:00", "01号羽毛球场地")
        dao.sessions += OrderSessionEntity("b", "live", "2026-12-09", "19:00:00", "20:00:00", "01号羽毛球场地")

        assertEquals(setOf("live"), OrderRepository(dao).bookedSessionIds("2026-12-09"))
    }
}
