package cn.edu.swun.badminton.engine

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * 抢场偏好：纯值对象，不依赖 Android，方便单测与选场引擎直接用。
 *
 * - 单场逐个抢 [singleSlotMode]：默认开启，开启后每单只抢 1 场，优先不同时段并尽量时间连续；
 *   关掉后回到连场打包模式，按一单多场提交。
 * - 跨场开关 [allowCrossCourt]：连场模式下同一单是否允许跨不同场地，默认开启，
 *   关掉后同单只允许同一场地（按 placeName 严格同场）；
 * - 时段三态：工作日（18–21 点）与周末（08–21 点）各自独立保存，
 *   工作日映射里没有的白天小时按「不抢」处理（沿用老规则），
 *   周末映射默认 08–21 点全选（放行白天场）；
 * - 场地三态：1–6 号场地各自独立保存；
 * - 每个时段/场地的状态都是三态之一：[SlotPreference.EXCLUDED]（不抢）、
 *   [SlotPreference.NORMAL]（已选兜底）、[SlotPreference.PREFERRED]（最优先）。
 *
 * 默认值：单场逐个抢、允许跨场、工作日 18–21 点与 1–6 号场地全为已选。
 */
enum class SlotPreference {
    EXCLUDED,
    NORMAL,
    PREFERRED,
}

/** 三态小方块的点击循环：已选 → 最优先 → 不抢 → 已选。 */
fun SlotPreference.next(): SlotPreference = when (this) {
    SlotPreference.NORMAL -> SlotPreference.PREFERRED
    SlotPreference.PREFERRED -> SlotPreference.EXCLUDED
    SlotPreference.EXCLUDED -> SlotPreference.NORMAL
}

data class BookingPreference(
    val singleSlotMode: Boolean = true,
    val allowCrossCourt: Boolean = true,
    val weekdayHours: Map<Int, SlotPreference> = defaultWeekdayHours(),
    val weekendHours: Map<Int, SlotPreference> = defaultWeekendHours(),
    val courts: Map<Int, SlotPreference> = defaultCourts(),
) {
    /**
     * 取某个整点小时的偏好。映射里没有的小时：工作日按不抢（沿用老规则，
     * 白天场本来就抢不到），周末按已选兜底，避免缺 key 时整晚无法下单。
     */
    fun hourPreference(hour: Int, isWeekend: Boolean): SlotPreference =
        if (isWeekend) {
            weekendHours[hour] ?: SlotPreference.NORMAL
        } else {
            weekdayHours[hour] ?: SlotPreference.EXCLUDED
        }

    /** 取某号场地的偏好（1–6），缺 key 时按已选兜底。 */
    fun courtPreference(court: Int): SlotPreference =
        courts[court] ?: SlotPreference.NORMAL

    /**
     * 一句人话摘要，主设置页入口副标题与偏好页底部预览共用，
     * 避免 UI 层重复拼接规则文案。
     */
    fun summary(): String {
        val head = if (singleSlotMode) {
            listOf(modeText())
        } else {
            listOf(modeText(), crossText())
        }
        return (head + listOf(
            describeHours(weekdayHours, "工作日"),
            describeHours(weekendHours, "周末"),
            describeCourts(),
        )).joinToString(" · ")
    }

    /** 下单模式卡的一行摘要：与 [summary] 里的模式段同一份文案。 */
    fun modeSummary(): String = modeText()

    /**
     * 跨场卡的一行摘要：与 [summary] 里的跨场段同一份文案。
     */
    fun crossSummary(): String = crossText()

    /**
     * 时段卡折叠时的一行摘要：与 [summary] 里的时段段同一份文案，
     * 卡片直接复用，不再自己拼接。
     */
    fun timeSummary(): String =
        "${describeHours(weekdayHours, "工作日")}｜${describeHours(weekendHours, "周末")}"

    /**
     * 场地卡折叠时的一行摘要：与 [summary] 里的场地段同一份文案，
     * 卡片直接复用，不再自己拼接。
     */
    fun courtSummary(): String = describeCourts()

    private fun modeText(): String =
        if (singleSlotMode) "单场逐个抢" else "连场打包"

    private fun crossText(): String =
        if (allowCrossCourt) "允许跨场地连场" else "仅同场地连场"

    private fun describeHours(hours: Map<Int, SlotPreference>, label: String): String {
        val keys = hours.keys.sorted()
        val preferred = keys.filter { hours[it] == SlotPreference.PREFERRED }
        val excluded = keys.filter { hours[it] == SlotPreference.EXCLUDED }
        if (preferred.isEmpty() && excluded.isEmpty()) {
            val range = if (keys.isEmpty()) "" else "${keys.first()}-${keys.last() + 1}点"
            return "${label}${range}全选"
        }
        val parts = mutableListOf<String>()
        if (preferred.isNotEmpty()) parts += preferred.joinToString("、") { "${it}点" } + "优先"
        if (excluded.isNotEmpty()) parts += excluded.joinToString("、") { "${it}点" } + "不抢"
        return label + parts.joinToString("，")
    }

    private fun describeCourts(): String {
        val keys = courts.keys.sorted()
        val preferred = keys.filter { courts[it] == SlotPreference.PREFERRED }
        val excluded = keys.filter { courts[it] == SlotPreference.EXCLUDED }
        if (preferred.isEmpty() && excluded.isEmpty()) {
            val range = if (keys.isEmpty()) "" else "${keys.first()}-${keys.last()}"
            return "场地${range}全选"
        }
        val parts = mutableListOf<String>()
        if (preferred.isNotEmpty()) parts += preferred.joinToString("、") { "${it}号" } + "优先"
        if (excluded.isNotEmpty()) parts += excluded.joinToString("、") { "${it}号" } + "不抢"
        return "场地" + parts.joinToString("，")
    }

    companion object {
        /** 工作日只认晚场三个整点（18-19、19-20、20-21）。 */
        val WEEKDAY_HOURS: IntRange = 18..20

        /** 周末放行白天场，08–21 点十三个整点（08-09 到 20-21）。 */
        val WEEKEND_HOURS: IntRange = 8..20

        /** 只抢 1–6 号场地。 */
        val COURTS: IntRange = 1..6

        /** 默认值：单场逐个抢、允许跨场，时段与场地全选。 */
        val Default: BookingPreference = BookingPreference(
            singleSlotMode = true,
            allowCrossCourt = true,
            weekdayHours = defaultWeekdayHours(),
            weekendHours = defaultWeekendHours(),
            courts = defaultCourts(),
        )

        /** 目标日期是否为周六或周日；认不出按工作日处理。 */
        fun isWeekend(date: String): Boolean = runCatching {
            val day = LocalDate.parse(date).dayOfWeek
            day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY
        }.getOrDefault(false)

        private fun defaultWeekdayHours(): Map<Int, SlotPreference> =
            WEEKDAY_HOURS.associateWith { SlotPreference.NORMAL }

        private fun defaultWeekendHours(): Map<Int, SlotPreference> =
            WEEKEND_HOURS.associateWith { SlotPreference.NORMAL }

        private fun defaultCourts(): Map<Int, SlotPreference> =
            COURTS.associateWith { SlotPreference.NORMAL }
    }
}
