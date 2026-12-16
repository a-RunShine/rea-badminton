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

    /** 丢弃往返过慢的样本，取中间偏上的那个；没有合格样本返回 null。 */
    fun medianOffset(
        samples: List<Sample>,
        maxRttMillis: Long = MAX_RTT_MILLIS,
    ): Long? {
        val good = samples
            .filter { it.roundTripMillis <= maxRttMillis }
            .map { it.offsetMillis }
            .sorted()
        if (good.isEmpty()) return null
        return good[good.size / 2]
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
