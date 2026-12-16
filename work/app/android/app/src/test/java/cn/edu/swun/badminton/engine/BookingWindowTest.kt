package cn.edu.swun.badminton.engine

import java.time.LocalDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingWindowTest {

    private fun at(hour: Int, minute: Int, second: Int): Long =
        LocalDateTime.of(2026, 12, 8, hour, minute, second)
            .toInstant(TargetDate.schoolZone)
            .toEpochMilli()

    @Test
    fun `booking opens at 17 59 50 school time`() {
        assertFalse(BookingWindow.isOpen(at(17, 59, 49)))
        assertTrue(BookingWindow.isOpen(at(17, 59, 50)))
        assertTrue(BookingWindow.isOpen(at(18, 0, 0)))
    }

    @Test
    fun `booking stops at 18 05 school time`() {
        assertTrue(BookingWindow.isOpen(at(18, 4, 59)))
        assertFalse(BookingWindow.isOpen(at(18, 5, 0)))
        assertFalse(BookingWindow.isOpen(at(18, 30, 0)))
    }

    @Test
    fun `school timezone decides the window, not the phone timezone`() {
        // 2026-12-08 10:00 UTC = 18:00 学校时间。
        val utc = java.time.Instant.parse("2026-12-08T10:00:00Z").toEpochMilli()
        assertTrue(BookingWindow.isOpen(utc))
    }
}
