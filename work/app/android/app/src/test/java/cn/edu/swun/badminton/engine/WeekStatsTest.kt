package cn.edu.swun.badminton.engine

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 历史页口径：最近一个完整自然周（周一至周日）。
 * 总数、按账号、按天都由同一份“场次”清单汇总，所以三处天然相等。
 */
class WeekStatsTest {

    private fun millis(date: String, hour: Int = 12): Long =
        LocalDate.parse(date)
            .atTime(hour, 0)
            .atZone(ZoneOffset.ofHours(8))
            .toInstant()
            .toEpochMilli()

    private fun session(
        id: String,
        date: String,
        start: String = "18:00:00",
        end: String = "19:00:00",
        place: String = "01号羽毛球场地",
    ) = BookedSession(
        sessionId = id,
        date = date,
        startTime = start,
        endTime = end,
        placeName = place,
    )

    private fun order(
        orderId: String,
        date: String,
        accountId: String = "acc-1",
        accountName: String = "本人",
        status: OrderStatus = OrderStatus.BOOKED,
        sessions: List<BookedSession>,
    ) = BookedOrder(
        orderId = orderId,
        accountId = accountId,
        accountName = accountName,
        date = date,
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        createdAt = 1_000L,
        status = status,
        sessions = sessions,
    )

    @Test
    fun `on monday the last complete week is the previous monday through sunday`() {
        // 2026-12-07 是周一；上一个完整自然周是 11-30（周一）到 12-06（周日）。
        val stats = WeekStats.of(
            orders = emptyList(),
            nowMillis = millis("2026-12-07", hour = 10),
        )

        assertEquals(LocalDate.parse("2026-11-30"), stats.weekStart)
        assertEquals(LocalDate.parse("2026-12-06"), stats.weekEnd)
        assertEquals(0, stats.total)
    }

    @Test
    fun `sunday still counts as the current unfinished week so last week ends a week earlier`() {
        // 2026-12-06 23:59 还是周日，当前周没结束；上一个完整周是 11-23 到 11-29。
        val stats = WeekStats.of(
            orders = emptyList(),
            nowMillis = millis("2026-12-06", hour = 23),
        )

        assertEquals(LocalDate.parse("2026-11-23"), stats.weekStart)
        assertEquals(LocalDate.parse("2026-11-29"), stats.weekEnd)
    }

    @Test
    fun `the week window crosses the new year`() {
        // 2027-01-01 是周五；上一个完整周是 2026-12-21 到 12-27。
        val stats = WeekStats.of(
            orders = emptyList(),
            nowMillis = millis("2027-01-01", hour = 9),
        )

        assertEquals(LocalDate.parse("2026-12-21"), stats.weekStart)
        assertEquals(LocalDate.parse("2026-12-27"), stats.weekEnd)
    }

    @Test
    fun `total account sum and day sum all count the same sessions`() {
        val orders = listOf(
            order(
                orderId = "o-1",
                date = "2026-12-01",
                accountId = "acc-1",
                accountName = "本人",
                sessions = listOf(
                    session("s1", "2026-12-01"),
                    session("s2", "2026-12-01", "19:00:00", "20:00:00"),
                ),
            ),
            order(
                orderId = "o-2",
                date = "2026-12-03",
                accountId = "acc-2",
                accountName = "阿凯",
                sessions = listOf(
                    session("s3", "2026-12-03"),
                    session("s4", "2026-12-03", "19:00:00", "20:00:00"),
                    session("s5", "2026-12-03", "20:00:00", "21:00:00"),
                ),
            ),
            order(
                orderId = "o-3",
                date = "2026-12-06",
                accountId = "acc-2",
                accountName = "阿凯",
                sessions = listOf(session("s6", "2026-12-06")),
            ),
        )

        val stats = WeekStats.of(orders, millis("2026-12-07"))

        assertEquals(6, stats.total)
        assertEquals(stats.total, stats.byAccount.sumOf { it.sessions })
        assertEquals(stats.total, stats.byDay.sumOf { it.sessions })
        assertEquals(
            listOf("本人" to 2, "阿凯" to 4),
            stats.byAccount.map { it.accountName to it.sessions },
        )
        assertEquals(7, stats.byDay.size)
        assertEquals(
            listOf(0, 2, 0, 3, 0, 0, 1),
            stats.byDay.map { it.sessions },
        )
    }

    @Test
    fun `sessions outside the week and cancelled orders are not counted`() {
        val orders = listOf(
            order(
                orderId = "before",
                date = "2026-11-29",
                sessions = listOf(session("old", "2026-11-29")),
            ),
            order(
                orderId = "cancelled",
                date = "2026-12-01",
                status = OrderStatus.CANCELLED,
                sessions = listOf(session("gone", "2026-12-01")),
            ),
            order(
                orderId = "inside",
                date = "2026-12-02",
                sessions = listOf(session("live", "2026-12-02")),
            ),
        )

        val stats = WeekStats.of(orders, millis("2026-12-07"))

        assertEquals(1, stats.total)
        assertEquals(1, stats.byAccount.sumOf { it.sessions })
        assertEquals(1, stats.byDay.sumOf { it.sessions })
        assertTrue(stats.byDay.first { it.date == LocalDate.parse("2026-11-30") }.sessions == 0)
    }

    @Test
    fun `a session is counted on its own date even when the order date differs`() {
        val orders = listOf(
            order(
                orderId = "o-1",
                date = "2026-12-05",
                sessions = listOf(
                    session("sat", "2026-12-05"),
                    session("sun", "2026-12-06", "18:00:00", "19:00:00"),
                ),
            ),
        )

        val stats = WeekStats.of(orders, millis("2026-12-07"))

        assertEquals(1, stats.byDay.first { it.date == LocalDate.parse("2026-12-05") }.sessions)
        assertEquals(1, stats.byDay.first { it.date == LocalDate.parse("2026-12-06") }.sessions)
    }
}
