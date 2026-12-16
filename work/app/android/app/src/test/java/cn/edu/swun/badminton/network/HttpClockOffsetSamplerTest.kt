package cn.edu.swun.badminton.network

import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HttpClockOffsetSamplerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `three head samples produce server minus local offset`() = runTest {
        repeat(3) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Date", "Wed, 09 Dec 2026 10:00:00 GMT"),
            )
        }
        val serverMillis = Instant.parse("2026-12-09T10:00:00Z").toEpochMilli()
        val localMillis = serverMillis - 3_000L
        val sampler = HttpClockOffsetSampler(
            client = OkHttpClient(),
            url = server.url("/").toString(),
            wallClockMillis = { localMillis },
        )

        val offset = sampler.sampleOffsetMillis()

        assertEquals(3_000L, offset)
        repeat(3) { assertEquals("HEAD", server.takeRequest().method) }
    }

    @Test
    fun `a response without a date header cannot calibrate`() = runTest {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(200)) }
        val sampler = HttpClockOffsetSampler(
            client = OkHttpClient(),
            url = server.url("/").toString(),
        )

        assertNull(sampler.sampleOffsetMillis())
    }

    @Test
    fun `a slow gateway is cut off by the per-attempt timeout`() = runTest {
        repeat(3) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Date", "Wed, 09 Dec 2026 10:00:00 GMT")
                    .setHeadersDelay(5, TimeUnit.SECONDS),
            )
        }
        val sampler = HttpClockOffsetSampler(
            client = OkHttpClient(),
            url = server.url("/").toString(),
            attemptTimeoutMillis = 100L,
            totalBudgetMillis = 250L,
        )

        val started = System.nanoTime()
        assertNull(sampler.sampleOffsetMillis())
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000L
        assertTrue("采样应在预算附近结束，实际 ${elapsedMillis}ms", elapsedMillis < 2_000L)
    }

    @Test
    fun `the sampling budget stops further requests and leaves the clock uncalibrated`() = runTest {
        repeat(3) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Date", "Wed, 09 Dec 2026 10:00:00 GMT"),
            )
        }
        var now = 0L
        val sampler = HttpClockOffsetSampler(
            client = OkHttpClient(),
            url = server.url("/").toString(),
            monotonicMillis = { now.also { now += 1_000L } },
        )

        assertNull(sampler.sampleOffsetMillis())

        // 3 秒预算在第三次尝试前用完，只发出两次 HEAD。
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `an unreachable gateway leaves the clock uncalibrated`() = runTest {
        val url = server.url("/").toString()
        server.shutdown()
        val sampler = HttpClockOffsetSampler(
            client = OkHttpClient.Builder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .callTimeout(1, TimeUnit.SECONDS)
                .build(),
            url = url,
        )

        assertNull(sampler.sampleOffsetMillis())
    }
}
