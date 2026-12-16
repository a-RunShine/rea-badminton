package cn.edu.swun.badminton.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.ui.theme.AppColors

/** 四个主 tab；设置和通知预览不占 tab，从页头齿轮进。 */
enum class MainTab(val label: String) {
    DUTY("值守"),
    ACCOUNTS("账号"),
    RESULTS("结果"),
    HISTORY("历史"),
}

/**
 * 底部四个 tab。选中状态用 Compose 的 selected 语义（无障碍里等同 aria-current），
 * 整个 tab 合并成一个可读节点，图标有内容描述，不会把图标和文字读两遍。
 */
@Composable
fun AppBottomBar(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(AppColors.Surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.Line))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(min = 52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MainTab.entries.forEach { tab ->
                TabItem(
                    tab = tab,
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TabItem(
    tab: MainTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) AppColors.Green else AppColors.Ink2
    Column(
        modifier = modifier
            .heightIn(min = 52.dp)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .clearAndSetSemantics {
                this.selected = selected
                role = Role.Tab
                contentDescription = tab.label
            }
            .padding(top = 5.dp, bottom = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        TabIcon(tab = tab, tint = tint)
        Text(
            text = tab.label,
            color = tint,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun TabIcon(tab: MainTab, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val stroke = 1.8.dp.toPx()
        val w = size.width
        val h = size.height
        when (tab) {
            MainTab.DUTY -> {
                val shield = Path().apply {
                    moveTo(w * 0.5f, h * 0.12f)
                    lineTo(w * 0.82f, h * 0.26f)
                    lineTo(w * 0.82f, h * 0.5f)
                    cubicTo(w * 0.82f, h * 0.72f, w * 0.68f, h * 0.84f, w * 0.5f, h * 0.9f)
                    cubicTo(w * 0.32f, h * 0.84f, w * 0.18f, h * 0.72f, w * 0.18f, h * 0.5f)
                    lineTo(w * 0.18f, h * 0.26f)
                    close()
                }
                drawPath(shield, color = tint, style = Stroke(width = stroke))
                drawLine(
                    color = tint,
                    start = Offset(w * 0.36f, h * 0.5f),
                    end = Offset(w * 0.47f, h * 0.61f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.47f, h * 0.61f),
                    end = Offset(w * 0.66f, h * 0.4f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }

            MainTab.ACCOUNTS -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.13f,
                    center = Offset(w * 0.38f, h * 0.34f),
                    style = Stroke(width = stroke),
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.1f,
                    center = Offset(w * 0.68f, h * 0.37f),
                    style = Stroke(width = stroke),
                )
                drawArc(
                    color = tint,
                    startAngle = 200f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.12f, h * 0.5f),
                    size = androidx.compose.ui.geometry.Size(w * 0.52f, h * 0.44f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                drawArc(
                    color = tint,
                    startAngle = 200f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(w * 0.52f, h * 0.54f),
                    size = androidx.compose.ui.geometry.Size(w * 0.36f, h * 0.34f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }

            MainTab.RESULTS -> {
                val doc = Path().apply {
                    moveTo(w * 0.27f, h * 0.14f)
                    lineTo(w * 0.73f, h * 0.14f)
                    lineTo(w * 0.73f, h * 0.86f)
                    lineTo(w * 0.62f, h * 0.78f)
                    lineTo(w * 0.5f, h * 0.86f)
                    lineTo(w * 0.38f, h * 0.78f)
                    lineTo(w * 0.27f, h * 0.86f)
                    close()
                }
                drawPath(doc, color = tint, style = Stroke(width = stroke))
                drawLine(
                    color = tint,
                    start = Offset(w * 0.39f, h * 0.36f),
                    end = Offset(w * 0.61f, h * 0.36f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.39f, h * 0.5f),
                    end = Offset(w * 0.61f, h * 0.5f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }

            MainTab.HISTORY -> {
                val baseline = h * 0.84f
                listOf(
                    w * 0.02f to h * 0.5f,
                    w * 0.26f to h * 0.2f,
                    w * 0.5f to h * 0.36f,
                ).forEach { (x, top) ->
                    drawLine(
                        color = tint,
                        start = Offset(x + w * 0.11f, baseline),
                        end = Offset(x + w * 0.11f, top),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                drawLine(
                    color = tint,
                    start = Offset(w * 0.02f, baseline),
                    end = Offset(w * 0.92f, baseline),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
