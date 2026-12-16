package cn.edu.swun.badminton.engine

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownTest {

    private fun at(hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime.of(2026, 12, 8, hour, minute, second)
            .toInstant(TargetDate.schoolZone)
            .toEpochMilli()

    @Test
    fun `counts down to today 18 00`() {
        assertEquals(1_000L, Countdown.remainingMillis(at(17, 59, 59)))
        assertEquals("00:00:01", Countdown.format(1_000L))
    }

    @Test
    fun `exactly 18 00 shows zero`() {
        assertEquals(0L, Countdown.remainingMillis(at(18, 0, 0)))
    }

    @Test
    fun `after 18 00 counts to tomorrow`() {
        assertEquals(86_399_000L, Countdown.remainingMillis(at(18, 0, 1)))
        assertEquals("23:59:59", Countdown.format(86_399_000L))
    }

    @Test
    fun `negative is clamped to zero`() {
        assertEquals("00:00:00", Countdown.format(-500L))
    }
}
