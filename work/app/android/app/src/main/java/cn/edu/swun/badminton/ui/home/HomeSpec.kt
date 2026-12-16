package cn.edu.swun.badminton.ui.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 四块卡的实测尺寸，和已认可的原型一致。
 * 状态切换只改字和颜色，不改这里的任何高度。
 */
object HomeCardSpec {
    val heroHeight = 210.dp
    val dutyHeight = 123.dp
    val accountsHeight = 92.5.dp
    val resultsHeight = 198.dp

    /** 倒计时卡四个固定槽位：标签 / 主字 / 状态 / 备注。 */
    val heroSlotHeights = listOf(20.dp, 72.dp, 56.dp, 24.dp)

    /** 结果卡固定三行，每行 66dp。 */
    val resultRowHeight = 66.dp

    val stackGap = 12.dp
    val pagePadding = 16.dp

    /**
     * 槽位和卡片高度随系统字体缩放等比放大。
     * 字号本身用 sp，系统会自动放大；dp 高度不跟着放就会把字切掉。
     */
    fun scaled(value: Dp, fontScale: Float): Dp = (value.value * fontScale).dp
}

/**
 * 状态切换的动效边界：只有 160ms 的透明度和颜色过渡，
 * 不做位移、缩放、高度动画，四块卡的位置和高度保持不变。
 */
object HomeMotion {
    const val TRANSITION_MILLIS = 160
}

object HomeCardTags {
    const val HERO = "home-card-hero"
    const val DUTY = "home-card-duty"
    const val ACCOUNTS = "home-card-accounts"
    const val RESULTS = "home-card-results"

    const val HERO_LABEL = "home-hero-label"
    const val HERO_MAIN = "home-hero-main"
    const val HERO_STATUS = "home-hero-status"
    const val HERO_NOTE = "home-hero-note"
    const val RESULT_BODY = "home-result-body"

    val all = listOf(HERO, DUTY, ACCOUNTS, RESULTS)
}
