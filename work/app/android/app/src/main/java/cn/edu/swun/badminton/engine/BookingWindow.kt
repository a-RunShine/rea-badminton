package cn.edu.swun.badminton.engine

import java.time.Instant

/**
 * 下单时间窗：学校 17:59:50 开始放场，18:05 停止开新单。
 *
 * #9 只用它挡住“白天打开 App 就乱下单”这类误操作；17:50 提醒、闹钟和前台服务
 * 仍属于 #10。窗口按学校时区算，不受手机本地时区影响。
 */
object BookingWindow {
    const val START_SECOND_OF_DAY = 17 * 3600 + 59 * 60 + 50
    const val END_SECOND_OF_DAY = 18 * 3600 + 5 * 60

    fun isOpen(nowMillis: Long): Boolean {
        val secondOfDay = Instant.ofEpochMilli(nowMillis)
            .atZone(TargetDate.schoolZone)
            .toLocalTime()
            .toSecondOfDay()
        return secondOfDay >= START_SECOND_OF_DAY && secondOfDay < END_SECOND_OF_DAY
    }
}
