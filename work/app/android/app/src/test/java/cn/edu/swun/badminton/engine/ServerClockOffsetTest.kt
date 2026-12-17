package cn.edu.swun.badminton.engine

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerClockOffsetTest {

    private val serverMillis = Instant.parse("2026-12-09T10:00:00Z").toEpochMilli()

    @Test
    fun `offset is server time minus local time`() {
        val localMillis = serverMillis - 3_000L

        val offset = ServerClockOffset.offsetFromDateHeader(
            "Wed, 09 Dec 2026 10:00:00 GMT",
            localMillis,
        )

        assertEquals(3_000L, offset)
    }

    @Test
    fun `a date without a zone is treated as GMT`() {
        val localMillis = serverMillis + 2_000L

        val offset = ServerClockOffset.offsetFromDateHeader(
            "Wed, 09 Dec 2026 10:00:00",
            localMillis,
        )

        assertEquals(-2_000L, offset)
    }

    @Test
    fun `a missing or malformed date header cannot be used`() {
        assertNull(ServerClockOffset.offsetFromDateHeader(null, 0L))
        assertNull(ServerClockOffset.offsetFromDateHeader("", 0L))
        assertNull(ServerClockOffset.offsetFromDateHeader("not a date", 0L))
    }

    @Test
    fun `slow samples are dropped before taking the median`() {
        val samples = listOf(
            ServerClockOffset.Sample(offsetMillis = 1_000L, roundTripMillis = 120L),
            ServerClockOffset.Sample(offsetMillis = 5_000L, roundTripMillis = 300L),
            ServerClockOffset.Sample(offsetMillis = 9_000L, roundTripMillis = 501L),
        )

        assertEquals(5_000L, ServerClockOffset.medianOffset(samples))
    }

    @Test
    fun `even fast samples take the middle upper value`() {
        val samples = listOf(
            ServerClockOffset.Sample(offsetMillis = 3_000L, roundTripMillis = 100L),
            ServerClockOffset.Sample(offsetMillis = 1_000L, roundTripMillis = 100L),
        )

        assertEquals(3_000L, ServerClockOffset.medianOffset(samples))
    }

    @Test
    fun `all slow samples fall back to the lowest round trip sample`() {
        val samples = listOf(
            ServerClockOffset.Sample(offsetMillis = 1_000L, roundTripMillis = 600L),
            ServerClockOffset.Sample(offsetMillis = 2_000L, roundTripMillis = 900L),
        )

        assertEquals(1_000L, ServerClockOffset.medianOffset(samples))
    }

    @Test
    fun `no samples at all means uncalibrated`() {
        assertNull(ServerClockOffset.medianOffset(emptyList()))
    }
}
