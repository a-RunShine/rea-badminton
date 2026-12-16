package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightMetronomeTest {

    @Test
    fun `beat interval is 5 point 6 seconds divided by the available account count`() {
        val metronome = NightMetronome(startAtMillis = 0L)

        assertEquals(5_600L, metronome.intervalMillis(1))
        assertEquals(1_120L, metronome.intervalMillis(5))
        assertEquals(280L, metronome.intervalMillis(20))
        assertEquals(5_600L, metronome.intervalMillis(0))
    }

    @Test
    fun `ticks are due on the shared timeline`() {
        val metronome = NightMetronome(startAtMillis = 1_000L)

        assertTrue(metronome.isDue(1_000L))
        assertFalse(metronome.isDue(999L))
        assertEquals(0L, metronome.millisUntilNext(1_000L))
    }

    @Test
    fun `the next beat is recomputed from the current available account count`() {
        val metronome = NightMetronome(startAtMillis = 1_000L)

        metronome.advance(nowMillis = 1_000L, availableAccountCount = 2)
        assertEquals(2_800L, metronome.millisUntilNext(1_000L))

        // 一个账号失效：下一拍改成 5.6 秒，而不是继续按两个账号的 2.8 秒。
        metronome.advance(nowMillis = 3_800L, availableAccountCount = 1)
        assertEquals(5_600L, metronome.millisUntilNext(3_800L))
    }

    @Test
    fun `a beat that ran far behind does not replay every missed tick`() {
        val metronome = NightMetronome(startAtMillis = 0L)

        // 一拍实际花了 20 秒才回来：从当前时刻重新排，不在原地补发。
        metronome.advance(nowMillis = 20_000L, availableAccountCount = 1)

        assertEquals(5_600L, metronome.millisUntilNext(20_000L))
    }

    @Test
    fun `twenty accounts keep the exact per account gap without drifting`() {
        val metronome = NightMetronome(startAtMillis = 0L)
        var ticks = 0
        var now = 0L

        while (ticks < 20) {
            assertTrue(metronome.isDue(now))
            metronome.advance(nowMillis = now, availableAccountCount = 20)
            ticks++
            now = metronome.millisUntilNext(now).let { now + it }
        }

        assertEquals(5_600L, now)
    }
}
