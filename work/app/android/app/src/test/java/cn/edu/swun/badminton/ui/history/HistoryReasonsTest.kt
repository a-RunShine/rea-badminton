package cn.edu.swun.badminton.ui.history

import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession
import cn.edu.swun.badminton.engine.OrderStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryReasonsTest {

    private val date: LocalDate = LocalDate.of(2026, 12, 8)

    private fun order(
        dateText: String = date.toString(),
        status: OrderStatus = OrderStatus.BOOKED,
        sessions: List<BookedSession> = emptyList(),
    ) = BookedOrder(
        orderId = "o-1",
        accountId = "a-1",
        accountName = "阿凯",
        date = dateText,
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        createdAt = 1_000L,
        status = status,
        sessions = sessions,
    )

    @Test
    fun `a day with sessions has no failure reason`() {
        assertNull(HistoryReasons.of(date, sessions = 2, runReason = "网络断了", orders = emptyList()))
    }

    @Test
    fun `the run record reason is shown for a zero session day`() {
        assertEquals(
            "网络断了，没连上学校",
            HistoryReasons.of(date, sessions = 0, runReason = "网络断了，没连上学校", orders = emptyList()),
        )
    }

    @Test
    fun `a cancelled order on that day explains the zero`() {
        assertEquals(
            HistoryReasons.CANCELLED,
            HistoryReasons.of(date, sessions = 0, runReason = null, orders = listOf(order(status = OrderStatus.CANCELLED))),
        )
    }

    @Test
    fun `a cancelled session date explains the zero even when the order date differs`() {
        val session = BookedSession("s-1", date.toString(), "18:00:00", "19:00:00", "01号羽毛球场地")
        assertEquals(
            HistoryReasons.CANCELLED,
            HistoryReasons.of(
                date,
                sessions = 0,
                runReason = null,
                orders = listOf(
                    order(dateText = "2026-12-07", status = OrderStatus.CANCELLED, sessions = listOf(session)),
                ),
            ),
        )
    }

    @Test
    fun `no record and no cancelled order leaves the default text`() {
        assertNull(HistoryReasons.of(date, sessions = 0, runReason = "  ", orders = listOf(order())))
    }
}
