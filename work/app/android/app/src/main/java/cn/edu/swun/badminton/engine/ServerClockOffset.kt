package cn.edu.swun.badminton.engine

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 采样服务端时间，返回「服务端 − 本机」的毫秒数；取不到返回 null。 */
fun interface ClockOffsetSampler {
    suspend fun sampleOffsetMillis(): Long?
}

/**
 * 由响应头 `Date` 算本机与学校的时差。语义与 `work/booking/grab.py` 的
 * `offset_from_date` / `median_offset` 一致：
 *
 * - 偏移 = 服务端时间 − 本机时间；正数表示本机慢。
 * - 每个样本都带往返耗时；往返超过 500 毫秒的丢弃，取剩下样本的中位数。
 *   首个请求常被 DNS 拖慢，不丢会算出错好几秒的偏移。
 * - 没有样本落在 500 毫秒以内时（整条网络都慢），退回往返最短的那个样本，
 *   而不是放弃校准：`Date` 精度只有 1 秒，最慢那次往返再长也远小于
 *   本机钟偏掉的几秒；一个快慢已知的样本比「按本机钟跑」更接近服务端时间。
 */
object ServerClockOffset {
    const val SAMPLES = 3
    const val MAX_RTT_MILLIS = 500L

    data class Sample(val offsetMillis: Long, val roundTripMillis: Long)

    fun offsetFromDateHeader(dateHeader: String?, localMillis: Long): Long? {
        val text = dateHeader?.trim().orEmpty()
        if (text.isEmpty()) return null
        val serverMillis = parseDateMillis(text) ?: return null
        return serverMillis - localMillis
    }

    /**
     * 优先取往返不超过 [maxRttMillis] 的样本的中间偏上值；
     * 一个都没有时退回往返最短的样本（同样取其中间偏上值）；样本为空返回 null。
     */
    fun medianOffset(
        samples: List<Sample>,
        maxRttMillis: Long = MAX_RTT_MILLIS,
    ): Long? {
        val fast = samples.filter { it.roundTripMillis <= maxRttMillis }
        val chosen = if (fast.isNotEmpty()) {
            fast
        } else {
            val minRtt = samples.minOfOrNull { it.roundTripMillis } ?: return null
            samples.filter { it.roundTripMillis == minRtt }
        }
        val offsets = chosen.map { it.offsetMillis }.sorted()
        return offsets[offsets.size / 2]
    }

    private fun parseDateMillis(text: String): Long? {
        runCatching {
            return ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
        }
        // 没带时区的按 GMT 算，别落到本机时区上。
        return runCatching {
            LocalDateTime.parse(text, NAIVE_FORMAT)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        }.getOrNull()
    }

    private val NAIVE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss", Locale.US)
}
