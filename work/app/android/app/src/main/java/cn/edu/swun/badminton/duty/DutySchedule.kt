package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.BookingWindow
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.TargetDate
import java.time.LocalTime

/** 一次值守运行是按 17:50 时间线走，还是在时间线之外被手动/测试拉起。 */
enum class DutyRunMode {
    SCHEDULED,
    OFF_SCHEDULE,
}

/**
 * 值守的时间线。全部按学校时区（UTC+8）计算，手机改时区不影响 17:50 这个点。
 *
 * - 17:50 闹钟拉起前台服务，检查账号并发出提醒（提醒本身就是通知）。
 * - 17:58 复查一次账号。
 * - 17:59:50 进入抢场循环。
 * - 18:00:00 服务端放场；首次查场在放场后 [QUERY_START_DELAY_MILLIS] 才发。
 * - 18:05 停止发起新请求，等在途请求回包。
 */
object DutySchedule {
    const val ALARM_SECOND_OF_DAY = 17 * 3600 + 50 * 60
    const val RECHECK_SECOND_OF_DAY = 17 * 3600 + 58 * 60

    /** 初检和 17:50 是同一个点；三段闹钟的第一段沿用它。 */
    const val INITIAL_SECOND_OF_DAY = ALARM_SECOND_OF_DAY

    /** 下单窗口只有 [BookingWindow] 一个来源，闹钟和引擎不会各改各的。 */
    const val BOOKING_START_SECOND_OF_DAY = BookingWindow.START_SECOND_OF_DAY
    const val BOOKING_END_SECOND_OF_DAY = BookingWindow.END_SECOND_OF_DAY

    /** 学校放场的服务端时刻：18:00:00。 */
    const val RELEASE_SECOND_OF_DAY = 18 * 3600

    /**
     * 放场后首次查场的安全余量（服务端毫秒）。
     *
     * 12-18 值班日志：17:59:50~56 发的查场全被学校回 `fail=BUSINESS status=400`，
     * 但本地冷却从发出时刻开始计时，结果每个账号在 18:00 放场那一拍都被跳过；
     * 而 17:59:59.445 回来的查询仍是 400，18:00:01.077 才第一次看到可订场次。
     * 服务端时间由 Date 响应头校准，误差约 ±1 秒（Date 只到秒）加半个往返：
     * 笔记本实测往返 84 ms，17:50/17:58 的规则检查通常亚秒级。留 1.5 秒能挡住
     * 一次提前查询（代价是烧掉该账号 5.6 秒冷却），又只比放场晚 1.5 秒开查。
     * [BookingWindow.START_SECOND_OF_DAY] 保持 17:59:50：它只负责唤醒循环。
     */
    const val QUERY_START_DELAY_MILLIS = 1_500L

    /** 开机时钟可能有一两分钟误差，17:40 之后拉起都按正常时间线走。 */
    private const val SCHEDULED_WINDOW_START_SECOND = 17 * 3600 + 40 * 60

    /**
     * 服务端时间下某个秒数对应的本机毫秒时间戳。
     *
     * 先把本机时刻按 [offsetMillis]（= 服务端 − 本机）换算到服务端，算出服务端的
     * 目标时刻，再减回偏移变成本机时刻，好和 [EngineClock] 直接比较。
     * 本机慢 3 秒时，服务端的 18:00 对应本机的 17:59:57。
     */
    fun atSecondOfDay(nowMillis: Long, secondOfDay: Int, offsetMillis: Long = 0L): Long {
        val serverTarget = TargetDate.dateFrom(nowMillis + offsetMillis)
            .atTime(LocalTime.ofSecondOfDay(secondOfDay.toLong()))
            .toInstant(TargetDate.schoolZone)
            .toEpochMilli()
        return serverTarget - offsetMillis
    }

    /** 服务端时间下的目标日（学校明天）。 */
    fun targetDate(nowMillis: Long, offsetMillis: Long = 0L): String =
        TargetDate.tomorrow(nowMillis + offsetMillis)

    /** 允许发第一次查场的本机时刻：服务端 18:00:00 + [QUERY_START_DELAY_MILLIS]。 */
    fun queryStartAt(nowMillis: Long, offsetMillis: Long = 0L): Long =
        atSecondOfDay(nowMillis, RELEASE_SECOND_OF_DAY, offsetMillis) + QUERY_START_DELAY_MILLIS

    /** 下一次 17:50；已经过了今天的点就排到明天。开关刚打开时用这个。 */
    fun nextAlarmMillis(nowMillis: Long): Long {
        val today = atSecondOfDay(nowMillis, ALARM_SECOND_OF_DAY)
        if (today > nowMillis) return today
        return TargetDate.dateFrom(nowMillis)
            .plusDays(1)
            .atTime(LocalTime.ofSecondOfDay(ALARM_SECOND_OF_DAY.toLong()))
            .toInstant(TargetDate.schoolZone)
            .toEpochMilli()
    }

    /**
     * 开关在今晚 17:50 之后、18:05 之前才被打开（或被强行停止后重新打开 App）时，
     * 今天已经没有闹钟了，应该立刻补跑一次，而不是等到明天。
     */
    fun shouldStartImmediately(nowMillis: Long): Boolean {
        val alarmAt = atSecondOfDay(nowMillis, ALARM_SECOND_OF_DAY)
        val endAt = atSecondOfDay(nowMillis, BOOKING_END_SECOND_OF_DAY)
        return nowMillis >= alarmAt && nowMillis < endAt
    }

    /** 三段闹钟的阶段到当天秒数的对照（17:50 / 17:58 / 17:59:50）。 */
    fun secondOfStage(stage: DutyWakeStage): Int = when (stage) {
        DutyWakeStage.Initial -> INITIAL_SECOND_OF_DAY
        DutyWakeStage.Recheck -> RECHECK_SECOND_OF_DAY
        DutyWakeStage.Booking -> BOOKING_START_SECOND_OF_DAY
    }

    /** 今晚三段闹钟的触发时刻（本机毫秒，均按 [offsetMillis] 换算）。 */
    fun tonightStages(
        nowMillis: Long,
        offsetMillis: Long = 0L,
    ): List<Pair<DutyWakeStage, Long>> =
        DutyWakeStage.entries.map { stage ->
            stage to atSecondOfDay(nowMillis, secondOfStage(stage), offsetMillis)
        }

    /** 明晚三段闹钟的触发时刻：今晚已过阶段时顺手把明天一起排好。 */
    fun tomorrowStages(
        nowMillis: Long,
        offsetMillis: Long = 0L,
    ): List<Pair<DutyWakeStage, Long>> {
        val tomorrow = nowMillis + DAY_MILLIS
        return DutyWakeStage.entries.map { stage ->
            stage to atSecondOfDay(tomorrow, secondOfStage(stage), offsetMillis)
        }
    }

    /** 今晚尚未到达的三段闹钟；已经触发过的阶段不再重排。 */
    fun upcomingTonight(
        nowMillis: Long,
        offsetMillis: Long = 0L,
    ): List<Pair<DutyWakeStage, Long>> =
        tonightStages(nowMillis, offsetMillis).filter { (_, triggerAt) -> triggerAt > nowMillis }

    private const val DAY_MILLIS = 86_400_000L

    fun modeAt(nowMillis: Long, offsetMillis: Long = 0L): DutyRunMode {
        val second = java.time.Instant.ofEpochMilli(nowMillis + offsetMillis)
            .atZone(TargetDate.schoolZone)
            .toLocalTime()
            .toSecondOfDay()
        return if (second >= SCHEDULED_WINDOW_START_SECOND &&
            second < BOOKING_END_SECOND_OF_DAY
        ) {
            DutyRunMode.SCHEDULED
        } else {
            DutyRunMode.OFF_SCHEDULE
        }
    }
}
