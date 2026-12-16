package cn.edu.swun.badminton.engine

import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

/** 主页大数字倒计时：距离下一个 18:00（学校时区）。 */
object Countdown {
    private const val OPEN_HOUR = 18

    fun remainingMillis(nowMillis: Long): Long {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), TargetDate.schoolZone)
        val todayOpen = now.toLocalDate().atTime(LocalTime.of(OPEN_HOUR, 0))
        val nextOpen = if (now.toLocalDateTime() <= todayOpen) {
            todayOpen
        } else {
            todayOpen.plusDays(1)
        }
        return java.time.Duration.between(now.toLocalDateTime(), nextOpen).toMillis()
    }

    /** HH:MM:SS，小时不足两位补零。 */
    fun format(remainingMillis: Long): String {
        val totalSeconds = (remainingMillis.coerceAtLeast(0) / 1000L)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }
}
