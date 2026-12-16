package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VenueSessionTest {

    private fun session(
        start: String,
        status: String = "AVAILABLE",
        bookOrder: Int = 0,
        maxOrders: Int = 1,
        field: VenueField = VenueFields.field1to6,
    ) = VenueSession(
        id = "s-$start",
        openDate = "2026-12-09",
        startTime = start,
        endTime = "23:00:00",
        placeName = "01号羽毛球场地",
        status = status,
        bookOrder = bookOrder,
        maxOrders = maxOrders,
        fieldId = field.id,
        fieldName = field.name,
    )

    @Test
    fun `window is 18 00 inclusive to 21 00 exclusive`() {
        assertFalse(session("17:59:00").isInWindow)
        assertTrue(session("18:00:00").isInWindow)
        assertTrue(session("20:59:00").isInWindow)
        assertFalse(session("21:00:00").isInWindow)
    }

    @Test
    fun `full or closed sessions are not bookable`() {
        assertFalse(session("18:00:00", status = "FULLY_BOOKED").isBookable)
        assertFalse(session("18:00:00", status = "CLOSED").isBookable)
        assertFalse(session("18:00:00", status = "EXPIRED").isBookable)
        assertFalse(session("18:00:00", status = "NOT_OPENED").isBookable)
        assertFalse(session("18:00:00", bookOrder = 1, maxOrders = 1).isBookable)
        assertTrue(session("18:00:00", bookOrder = 1, maxOrders = 3).isBookable)
    }

    @Test
    fun `available reflects server bookability without window filtering`() {
        assertTrue(session("18:00:00").isAvailable)
        // 白天场不再被可约判断过滤：服务端允许就可约，时段偏好由选场器按日期过滤（#40）。
        assertTrue(session("10:00:00").isAvailable)
        assertFalse(session("18:00:00", status = "FULLY_BOOKED").isAvailable)
    }

    @Test
    fun `daytime weekend sessions are recognized as bookable`() {
        val morning = session("10:00:00")

        assertTrue(morning.isBookable)
        assertTrue(morning.isAvailable)
        // 默认 18–22 窗口仍在，但只留在选场过渡里，不再决定可约。
        assertFalse(morning.isInWindow)
    }

    @Test
    fun `only the 1 to 6 field survives filtering`() {
        assertEquals(listOf(VenueFields.field1to6), VenueFields.liveOnly(VenueFields.all))
        assertEquals(listOf(VenueFields.field1to6), VenueFields.liveOnly(listOf(VenueFields.field7to10, VenueFields.field1to6)))
        assertTrue(VenueFields.liveOnly(listOf(VenueFields.field7to10)).isEmpty())
    }

    @Test
    fun `times are normalized for string comparison`() {
        assertEquals("18:00:00", TimeText.normalize("18:00"))
        assertEquals("09:05:00", TimeText.normalize("09:05:12"))
        assertEquals(-1, TimeText.minutesOfDay("not-a-time"))
    }
}
