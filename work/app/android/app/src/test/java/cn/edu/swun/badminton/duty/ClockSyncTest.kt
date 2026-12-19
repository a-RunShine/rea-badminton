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

    @Test
    fun `date header sample calibrates the offset without a sampler`() = runTest {
        val sync = ClockSync(clock = FakeClock())

        sync.recordSample(offsetMillis = 3_200L, roundTripMillis = 40L)

        assertTrue(sync.isCalibrated)
        assertEquals(3_200L, sync.offsetMillis)
    }

    @Test
    fun `multiple samples use the median of fast round trips`() = runTest {
        val sync = ClockSync(clock = FakeClock())

        sync.recordSample(offsetMillis = 1_000L, roundTripMillis = 120L)
        sync.recordSample(offsetMillis = 5_000L, roundTripMillis = 300L)
        sync.recordSample(offsetMillis = 9_000L, roundTripMillis = 501L)

        assertTrue(sync.isCalibrated)
        assertEquals(5_000L, sync.offsetMillis)
    }

    @Test
    fun `all slow samples fall back to the shortest round trip`() = runTest {
        val sync = ClockSync(clock = FakeClock())

        sync.recordSample(offsetMillis = 1_000L, roundTripMillis = 600L)
        sync.recordSample(offsetMillis = 2_000L, roundTripMillis = 900L)
        sync.recordSample(offsetMillis = 9_000L, roundTripMillis = 900L)

        assertEquals(1_000L, sync.offsetMillis)
        assertTrue(sync.isCalibrated)
    }

    @Test
    fun `no samples stays uncalibrated at zero`() = runTest {
        val sync = ClockSync(clock = FakeClock())

        assertFalse(sync.refresh())
        assertFalse(sync.isCalibrated)
        assertEquals(0L, sync.offsetMillis)
    }

    @Test
    fun `a failing refresh keeps a previously recorded date sample`() = runTest {
        val sync = ClockSync(ClockOffsetSampler { null }, FakeClock())
        sync.recordSample(offsetMillis = 2_400L, roundTripMillis = 30L)

        assertTrue(sync.refresh())
        assertTrue(sync.isCalibrated)
        assertEquals(2_400L, sync.offsetMillis)
    }
}
