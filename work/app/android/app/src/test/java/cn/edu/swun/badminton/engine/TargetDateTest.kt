package cn.edu.swun.badminton.engine

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class TargetDateTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .toInstant(TargetDate.schoolZone)
            .toEpochMilli()

    @Test
    fun `tomorrow is formatted as yyyy-MM-dd in school time`() {
        assertEquals("2026-12-09", TargetDate.tomorrow(at(2026, 12, 8, 17, 0)))
    }

    @Test
    fun `utc date does not leak into the query date`() {
        // 2026-12-08 20:00 UTC = 2026-12-09 04:00 学校时间，明天应是 12-10。
        val now = java.time.Instant.parse("2026-12-08T20:00:00Z").toEpochMilli()
        assertEquals("2026-12-10", TargetDate.tomorrow(now))
    }

    @Test
    fun `late night still uses the school date`() {
        assertEquals("2026-12-10", TargetDate.tomorrow(at(2026, 12, 9, 23, 30)))
    }

    @Test
    fun `order use date is midnight in school time as 13 digit millis`() {
        // 2026-12-09 00:00 +08:00 = 2026-12-08 16:00 UTC = 1796745600000。
        assertEquals("1796745600000", TargetDate.midnightMillisUtc8("2026-12-09"))
        assertEquals(13, TargetDate.midnightMillisUtc8("2026-12-09").length)
    }
}
