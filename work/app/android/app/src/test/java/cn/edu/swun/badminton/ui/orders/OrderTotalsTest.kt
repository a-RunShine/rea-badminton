package cn.edu.swun.badminton.ui.orders

import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession
import cn.edu.swun.badminton.engine.OrderStatus
import cn.edu.swun.badminton.engine.WeekStats
import cn.edu.swun.badminton.ui.results.toResultRows
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 主页三格、结果页、历史页三处数字对账：
 * 同一个场次算一场，结果页的行数覆盖每一单，历史页三处相加相等。
 */
class OrderTotalsTest {

    private fun order(
        id: String,
        date: String,
        status: OrderStatus = OrderStatus.BOOKED,
        sessions: Int,
    ) = BookedOrder(
        orderId = id,
        accountId = "acc-1",
        accountName = "本人",
        date = date,
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        createdAt = 1_000L,
        status = status,
        sessions = (0 until sessions).map { index ->
            BookedSession(
                sessionId = "$id-$index",
                date = date,
                startTime = "${18 + index}:00:00",
                endTime = "${19 + index}:00:00",
                placeName = "01号羽毛球场地",
            )
        },
    )

    @Test
    fun `tonight count on the home card equals the results page count`() {
        val tonight = listOf(
            order("a", "2026-12-09", sessions = 2),
            order("b", "2026-12-09", sessions = 1),
        )

        val homeCount = tonight.sumOf { it.sessions.size }
        val resultsCount = tonight.sessionTotal()
        val rows = tonight.toResultRows()

        assertEquals(3, homeCount)
        assertEquals(homeCount, resultsCount)
        assertEquals(tonight.size, rows.size)
        assertEquals(tonight.map { it.orderId }, rows.map { it.orderId })
    }

    @Test
    fun `last week total equals the sum by account and by day`() {
        val week = listOf(
            order("a", "2026-12-01", OrderStatus.PAID, sessions = 2),
            order("b", "2026-12-03", sessions = 3),
            order("cancelled", "2026-12-04", OrderStatus.CANCELLED, sessions = 4),
        )
        val now = LocalDate.parse("2026-12-07")
            .atTime(10, 0)
            .atZone(ZoneOffset.ofHours(8))
            .toInstant()
            .toEpochMilli()

        val stats = WeekStats.of(week, now)

        assertEquals(5, stats.total)
        assertEquals(stats.total, stats.byAccount.sumOf { it.sessions })
        assertEquals(stats.total, stats.byDay.sumOf { it.sessions })
    }
}
