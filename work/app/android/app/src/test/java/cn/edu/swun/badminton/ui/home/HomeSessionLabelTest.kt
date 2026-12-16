package cn.edu.swun.badminton.ui.home

import cn.edu.swun.badminton.engine.VenueFields
import cn.edu.swun.badminton.engine.VenueSession
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 主页可订口径：只数 18–22 点窗口里服务端允许的场次。
 * 工作日白天场即使服务端允许，也不进计数与绿字。
 */
class HomeSessionLabelTest {

    private fun session(start: String, status: String = "AVAILABLE") = VenueSession(
        id = "s-$start",
        openDate = "2026-12-09",
        startTime = start,
        endTime = "19:00:00",
        placeName = "01号羽毛球场地",
        status = status,
        bookOrder = 0,
        maxOrders = 1,
        fieldId = VenueFields.field1to6.id,
        fieldName = VenueFields.field1to6.name,
    )

    @Test
    fun `bookable count only counts in-window bookable sessions`() {
        val state = HomeState(
            sessions = listOf(
                session("10:00:00"),
                session("18:00:00"),
                session("19:00:00", status = "FULLY_BOOKED"),
            ),
        )

        assertEquals(1, state.toUiState().bookableCount)
    }

    @Test
    fun `daytime bookable session is not labeled bookable`() {
        assertEquals("不可订", sessionStatusLabel(session("10:00:00")))
        assertEquals("可订", sessionStatusLabel(session("18:00:00")))
        assertEquals("已满", sessionStatusLabel(session("18:00:00", status = "FULLY_BOOKED")))
    }
}
