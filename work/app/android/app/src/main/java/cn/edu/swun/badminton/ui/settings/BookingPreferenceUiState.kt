package cn.edu.swun.badminton.ui.settings

import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.SlotPreference

/** 时段卡顶部的双 Tab：工作日只认晚场，周末放行白天。 */
enum class PreferenceDayTab {
    WEEKDAY,
    WEEKEND,
}

/** 两张可折叠卡的 id：时段 / 场地。跨场开关是顶栏下的紧凑卡，不折叠。 */
object BookingPreferenceCards {
    const val TIME = "time"
    const val COURT = "court"
}

/**
 * 偏好编辑页的界面状态：偏好本身 + 本地 UI（Tab 与折叠）。
 * Tab 与折叠只存在界面上，不进 DutyStore。
 */
data class BookingPreferenceUiState(
    val preference: BookingPreference = BookingPreference.Default,
    val dayTab: PreferenceDayTab = PreferenceDayTab.WEEKDAY,
    val expanded: Set<String> = emptySet(),
) {
    /** 仅连场打包模式显示跨场开关；单场逐个抢每单只下 1 场，不需要跨场连场开关。 */
    val crossSwitchVisible: Boolean
        get() = !preference.singleSlotMode

    val weekdayAllExcluded: Boolean
        get() = preference.weekdayHours.isNotEmpty() &&
            preference.weekdayHours.values.all { it == SlotPreference.EXCLUDED }

    val weekendAllExcluded: Boolean
        get() = preference.weekendHours.isNotEmpty() &&
            preference.weekendHours.values.all { it == SlotPreference.EXCLUDED }

    val courtsAllExcluded: Boolean
        get() = preference.courts.isNotEmpty() &&
            preference.courts.values.all { it == SlotPreference.EXCLUDED }

    /** 下单模式卡的一行摘要：直接复用模型文案。 */
    fun modeSummary(): String = preference.modeSummary()

    /** 跨场卡的一行摘要：直接复用模型文案。 */
    fun crossSummary(): String = preference.crossSummary()

    /** 时段卡折叠时的一行摘要：直接复用模型文案。 */
    fun timeSummary(): String = preference.timeSummary()

    /** 场地卡折叠时的一行摘要：直接复用模型文案。 */
    fun courtSummary(): String = preference.courtSummary()
}
