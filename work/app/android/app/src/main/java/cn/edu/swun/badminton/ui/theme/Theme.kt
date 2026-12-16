package cn.edu.swun.badminton.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AppColors {
    val Bg = Color(0xFFF2F3F5)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF111315)
    val Ink2 = Color(0xFF5F6672)
    val Ink3 = Color(0xFF8A9099)
    val Line = Color(0xFFEDEFF2)
    val Green = Color(0xFF0B7A4B)
    val GreenSoft = Color(0xFFE8F3ED)
    val Alert = Color(0xFFD14343)
}

private val colors = lightColorScheme(
    primary = AppColors.Green,
    onPrimary = Color.White,
    background = AppColors.Bg,
    onBackground = AppColors.Ink,
    surface = AppColors.Surface,
    onSurface = AppColors.Ink,
    error = AppColors.Alert,
    onError = Color.White,
    outline = AppColors.Line,
)

/** 固定槽位里放字，不要系统字体自带的上下留白，否则大字号会多出几像素被切掉。 */
private val tightTextStyle = PlatformTextStyle(includeFontPadding = false)

private val typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        color = AppColors.Ink,
        platformStyle = tightTextStyle,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = AppColors.Ink2,
        platformStyle = tightTextStyle,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = Color.White,
        platformStyle = tightTextStyle,
    ),
)

@Composable
fun BadmintonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors,
        typography = typography,
        content = content,
    )
}
