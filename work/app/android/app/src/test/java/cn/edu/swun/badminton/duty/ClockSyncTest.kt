package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.ClockOffsetSampler
import cn.edu.swun.badminton.engine.EngineClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockSyncTest {

    private class FakeClock(var now: Long = 1_000_000L) : EngineClock {
        override fun nowMillis(): Long = now
    }

    @Test
    fun `server now is local now plus the sampled offset`() = runTest {
        val clock = FakeClock()
        val sync = ClockSync({ 2_500L }, clock)

        assertTrue(sync.refresh())

        assertTrue(sync.isCalibrated)
        assertEquals(2_500L, sync.offsetMillis)
        assertEquals(clock.now + 2_500L, sync.serverNowMillis())
    }

    @Test
    fun `a failed sample falls back to the local clock and says uncalibrated`() = runTest {
        val clock = FakeClock()
        var sampled: Long? = 4_000L
        val sampler = ClockOffsetSampler { sampled }
        val sync = ClockSync(sampler, clock)
        assertTrue(sync.refresh())

        sampled = null
        assertFalse(sync.refresh())

        assertFalse(sync.isCalibrated)
        assertEquals(0L, sync.offsetMillis)
        assertEquals(clock.now, sync.serverNowMillis())
    }
}
