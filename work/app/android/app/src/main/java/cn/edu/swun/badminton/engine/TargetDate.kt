package cn.edu.swun.badminton.engine

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 查场日期 = 学校时区（UTC+8）的明天，格式固定 YYYY-MM-DD。
 * 不依赖手机本地时区，避免用户在别的时区打开 App 时查错日期。
 */
object TargetDate {
    val schoolZone: ZoneOffset = ZoneOffset.ofHours(8)

    fun tomorrow(nowMillis: Long): String = dateFrom(nowMillis).plusDays(1).toString()

    fun dateFrom(nowMillis: Long): LocalDate =
        Instant.ofEpochMilli(nowMillis).atZone(schoolZone).toLocalDate()

    fun format(date: LocalDate): String = date.toString()

    /** 下单用的 `orderUseDate`：目标日 UTC+8 零点的 13 位毫秒字符串。 */
    fun midnightMillisUtc8(date: String): String =
        LocalDate.parse(date)
            .atStartOfDay(schoolZone)
            .toInstant()
            .toEpochMilli()
            .toString()
}
