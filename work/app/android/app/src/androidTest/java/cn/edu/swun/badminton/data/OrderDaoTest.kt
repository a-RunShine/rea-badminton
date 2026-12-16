package cn.edu.swun.badminton.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.edu.swun.badminton.data.db.AppDatabase
import cn.edu.swun.badminton.data.db.OrderEntity
import cn.edu.swun.badminton.data.db.OrderSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 真机/模拟器上的订单表：重复落库保持一单，已取消的订单不再算已订场次。 */
@RunWith(AndroidJUnit4::class)
class OrderDaoTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun order(status: String = "BOOKED") = OrderEntity(
        orderId = "o-1",
        accountId = "acc-1",
        accountName = "本人",
        date = "2026-12-09",
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        status = status,
        createdAt = 1_000L,
        lastSyncedAt = 1_000L,
    )

    private fun sessions() = listOf(
        OrderSessionEntity("o-1", "s18", "2026-12-09", "18:00:00", "19:00:00", "01号羽毛球场地"),
        OrderSessionEntity("o-1", "s19", "2026-12-09", "19:00:00", "20:00:00", "01号羽毛球场地"),
    )

    @Test
    fun savingTheSameOrderTwiceKeepsOneOrderAndTwoSessions() = runBlocking {
        db.orderDao().save(order(), sessions())
        db.orderDao().save(order(), sessions())

        val rows = db.orderDao().observeOrders("2026-12-09").first()
        assertEquals(1, rows.size)
        assertEquals(setOf("s18", "s19"), rows.single().sessions.map { it.sessionId }.toSet())
        assertEquals(setOf("s18", "s19"), db.orderDao().bookedSessionIds("2026-12-09").toSet())
    }

    @Test
    fun cancelledOrdersDoNotCountAsBookedSessions() = runBlocking {
        db.orderDao().save(order(status = "CANCELLED"), sessions())

        assertEquals(emptyList<String>(), db.orderDao().bookedSessionIds("2026-12-09"))
        assertEquals(0, db.orderDao().observeOrders("2026-12-09").first().size)
    }

    @Test
    fun bookedSessionIdsAreScopedToTheDate() = runBlocking {
        db.orderDao().save(order(), sessions())

        assertEquals(emptyList<String>(), db.orderDao().bookedSessionIds("2026-12-10"))
    }
}
