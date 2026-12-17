package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.ClockOffsetSampler
import cn.edu.swun.badminton.engine.ServerClockOffset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 用学校网关响应头的 `Date` 采样服务端时间。
 *
 * - 连发 [attempts] 次 HEAD，不读 body，只取响应头。
 * - 单次采样最多 [attemptTimeoutMillis]，整批最多 [totalBudgetMillis]；
 *   预算在 17:58 之后很紧，采样拖久了会挤掉 17:59:50 的开抢。
 * - 预算用完就停止后续请求；已经拿到的样本仍按 [ServerClockOffset.medianOffset]
 *   取偏移，一个样本都没有才返回 null，由调用方退回本机时钟。
 * - 往返超过 [maxRttMillis] 的样本优先丢弃；全部样本都慢时退回往返最短的样本。
 *
 * OkHttp 客户端、本机时间和单调时钟都可注入，单测用 MockWebServer 和假时钟。
 */
class HttpClockOffsetSampler(
    private val client: OkHttpClient = VenueApiClient.defaultClient(),
    private val url: String = DEFAULT_URL,
    private val attempts: Int = ServerClockOffset.SAMPLES,
    private val maxRttMillis: Long = ServerClockOffset.MAX_RTT_MILLIS,
    private val wallClockMillis: () -> Long = System::currentTimeMillis,
    private val attemptTimeoutMillis: Long = ATTEMPT_TIMEOUT_MILLIS,
    private val totalBudgetMillis: Long = TOTAL_BUDGET_MILLIS,
    private val monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) : ClockOffsetSampler {

    override suspend fun sampleOffsetMillis(): Long? = withContext(Dispatchers.IO) {
        val deadline = monotonicMillis() + totalBudgetMillis
        val samples = mutableListOf<ServerClockOffset.Sample>()
        repeat(attempts) {
            val remaining = deadline - monotonicMillis()
            if (remaining <= 0L) {
                return@withContext ServerClockOffset.medianOffset(samples, maxRttMillis)
            }
            val before = wallClockMillis()
            val dateHeader = fetchDateHeader(minOf(attemptTimeoutMillis, remaining))
            val after = wallClockMillis()
            val offset = ServerClockOffset.offsetFromDateHeader(
                dateHeader,
                (before + after) / 2,
            )
            if (offset != null) {
                samples += ServerClockOffset.Sample(offset, after - before)
            }
        }
        ServerClockOffset.medianOffset(samples, maxRttMillis)
    }

    private fun fetchDateHeader(timeoutMillis: Long): String? = runCatching {
        val request = Request.Builder().url(url).head().build()
        val call = client.newCall(request)
        call.timeout().timeout(timeoutMillis.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
        call.execute().use { response -> response.header("Date") }
    }.getOrNull()

    companion object {
        /** 与 `work/booking/grab.py` 的 `CLOCK_SYNC_URL` 一致。 */
        const val DEFAULT_URL = "http://zhcgm.swun.edu.cn/"

        /** 单次 HEAD 最多 2 秒；12-17 慢网络下一次采样常常超过 1.5 秒。 */
        const val ATTEMPT_TIMEOUT_MILLIS = 2_000L

        /**
         * 整批采样最多 6 秒（3 次 × 2 秒）：17:58 复查后到 17:59:50 开抢还有约
         * 100 秒，6 秒最坏耗时不会挤掉开抢。12-17 的 3 秒预算在慢网络下两次就耗尽。
         */
        const val TOTAL_BUDGET_MILLIS = 6_000L
    }
}
