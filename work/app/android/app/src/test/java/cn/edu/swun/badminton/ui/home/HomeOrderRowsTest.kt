package cn.edu.swun.badminton.ui.home

import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeOrderRowsTest {

    private fun session(start: String, end: String, place: String, id: String = "s$start") =
        BookedSession(
            sessionId = id,
            date = "2026-12-09",
            startTime = start,
            endTime = end,
            placeName = place,
        )

    private fun order(
        orderId: String = "o-1",
        createdAt: Long = 1_000L,
        sessions: List<BookedSession> = listOf(
            session("18:00:00", "19:00:00", "01号羽毛球场地", "s18"),
            session("19:00:00", "20:00:00", "01号羽毛球场地", "s19"),
        ),
    ) = BookedOrder(
        orderId = orderId,
        accountId = "acc-1",
        accountName = "本人",
        date = "2026-12-09",
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        createdAt = createdAt,
        sessions = sessions,
    )

    @Test
    fun `a booked order becomes one row with order id time court and account`() {
        val row = listOf(order()).toHomeRows().single()

        assertEquals("18:00-20:00", row.time)
        assertEquals("01号羽毛球场地", row.court)
        assertEquals("本人", row.accountName)
        assertEquals("o-1", row.orderId)
    }

    @Test
    fun `sessions are sorted by start time before building the label`() {
        val row = listOf(
            order(
                sessions = listOf(
                    session("20:00:00", "21:00:00", "01号羽毛球场地", "s20"),
                    session("18:00:00", "19:00:00", "01号羽毛球场地", "s18"),
                ),
            ),
        ).toHomeRows().single()

        assertEquals("18:00-21:00", row.time)
    }

    @Test
    fun `a block across three courts gets a compact court label`() {
        val row = listOf(
            order(
                sessions = listOf(
                    session("18:00:00", "19:00:00", "01号羽毛球场地", "a"),
                    session("19:00:00", "20:00:00", "02号羽毛球场地", "b"),
                    session("20:00:00", "21:00:00", "03号羽毛球场地", "c"),
                ),
            ),
        ).toHomeRows().single()

        assertEquals("01号羽毛球场地等3片", row.court)
    }

    @Test
    fun `orders booked by different accounts each keep their own account name`() {
        val rows = listOf(
            order(orderId = "o-1").copy(accountId = "acc-1", accountName = "本人"),
            order(orderId = "o-2").copy(accountId = "acc-2", accountName = "账号2"),
            order(orderId = "o-3").copy(accountId = "acc-3", accountName = "账号3"),
        ).toHomeRows()

        assertEquals(listOf("本人", "账号2", "账号3"), rows.map { it.accountName })
        assertEquals(listOf("o-1", "o-2", "o-3"), rows.map { it.orderId })
    }

    @Test
    fun `orders without sessions are skipped`() {
        val rows = listOf(order(orderId = "empty", sessions = emptyList())).toHomeRows()

        assertEquals(emptyList<HomeOrderRow>(), rows)
    }

    @Test
    fun `rows keep the order they were loaded in`() {
        val rows = listOf(
            order(orderId = "first", createdAt = 1_000L),
            order(orderId = "second", createdAt = 2_000L),
        ).toHomeRows()

        assertEquals(listOf("first", "second"), rows.map { it.orderId })
    }
}
