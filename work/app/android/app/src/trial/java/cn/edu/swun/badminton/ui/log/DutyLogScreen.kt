package cn.edu.swun.badminton.ui.log

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.duty.LogFilter
import cn.edu.swun.badminton.duty.LogLine
import cn.edu.swun.badminton.duty.LogLineType
import cn.edu.swun.badminton.duty.LogSummary
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.GroupHead
import cn.edu.swun.badminton.ui.components.RowDivider
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.theme.AppColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale

object DutyLogTags {
    const val SUMMARY = "duty-log-summary"
    const val QUERY_COUNT = "duty-log-query-count"
    const val BOOKABLE_PEAK = "duty-log-bookable-peak"
    const val SUBMIT_COUNT = "duty-log-submit-count"
    const val BOOKED_COUNT = "duty-log-booked-count"
    const val EMPTY_ROUND_COUNT = "duty-log-empty-round-count"
    const val COUNT = "duty-log-count"
    const val LIST = "duty-log-list"
}

/**
 * 测试版运行日志页：顶部整晚摘要，下面按类型筛选的明细。
 * 摘要永远是整晚全量；「显示 N / M 行」如实说明当前只看局部。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DutyLogScreen(
    state: DutyLogUiState,
    onBack: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onSelectFilter: (LogFilter) -> Unit,
    onRefresh: () -> Unit,
    onShare: (LocalDate) -> Unit,
    onCopy: (LocalDate) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = "运行日志",
            subtitle = state.selectedDate?.let(::fullDateLabel),
            onBack = onBack,
        )

        if (!state.hasLogs) {
            Spacer(Modifier.height(14.dp))
            PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item { EmptyLogs() }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
            return@Column
        }

        GroupHead("整晚摘要")
        SummaryCard(state.summary)

        Spacer(Modifier.height(14.dp))
        DateRow(
            days = state.days,
            selected = state.selectedDate,
            onSelect = onSelectDate,
        )

        Spacer(Modifier.height(14.dp))
        FilterRow(
            selected = state.filter,
            visible = state.lines.size,
            total = state.totalLines,
            onSelect = onSelectFilter,
        )

        Spacer(Modifier.height(8.dp))
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag(DutyLogTags.LIST),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (state.lines.isEmpty()) {
                    item {
                        Text(
                            text = if (state.totalLines == 0) {
                                "这一天还没有日志。"
                            } else {
                                "这个筛选下没有记录。"
                            },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            color = AppColors.Ink2,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                        )
                    }
                } else {
                    items(state.lines) { line -> LogRow(line) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ChipButton(
                text = "分享文件",
                onClick = { state.selectedDate?.let(onShare) },
                modifier = Modifier.weight(1f),
            )
            ChipButton(
                text = "复制全文",
                onClick = { state.selectedDate?.let(onCopy) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SummaryCard(summary: LogSummary) {
    GroupCard(Modifier.testTag(DutyLogTags.SUMMARY)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
        ) {
            Metric("查场次数", summary.queryCount, DutyLogTags.QUERY_COUNT, Modifier.weight(1f))
            Metric("可订峰值", summary.bookablePeak, DutyLogTags.BOOKABLE_PEAK, Modifier.weight(1f))
            Metric("提交次数", summary.submitCount, DutyLogTags.SUBMIT_COUNT, Modifier.weight(1f))
        }
        RowDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
        ) {
            Metric("成交单数", summary.bookedCount, DutyLogTags.BOOKED_COUNT, Modifier.weight(1f))
            Metric("空轮次数", summary.emptyRoundCount, DutyLogTags.EMPTY_ROUND_COUNT, Modifier.weight(1f))
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Metric(label: String, value: Int, tag: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value.toString(),
            modifier = Modifier.testTag(tag),
            color = AppColors.Ink,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            color = AppColors.Ink2,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun DateRow(
    days: List<LocalDate>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        days.forEach { date ->
            ChoiceChip(
                text = shortDateLabel(date),
                selected = date == selected,
                onClick = { onSelect(date) },
            )
        }
    }
}

@Composable
private fun FilterRow(
    selected: LogFilter,
    visible: Int,
    total: Int,
    onSelect: (LogFilter) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LogFilter.entries.forEach { filter ->
                ChoiceChip(
                    text = filter.label,
                    selected = filter == selected,
                    onClick = { onSelect(filter) },
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = "显示 $visible / $total 行",
            modifier = Modifier.testTag(DutyLogTags.COUNT),
            color = AppColors.Ink2,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) AppColors.GreenSoft else AppColors.Surface)
            .border(1.dp, if (selected) AppColors.Green else AppColors.Line, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { stateDescription = if (selected) "已选" else "未选" }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            color = if (selected) AppColors.Green else AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChipButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.Surface)
            .border(1.dp, AppColors.Line, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = AppColors.Ink,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun LogRow(line: LogLine) {
    val color = when {
        line.isAbnormal -> AppColors.Alert
        line.type == LogLineType.BOOK -> AppColors.Green
        else -> AppColors.Ink2
    }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(
            text = line.time,
            modifier = Modifier.width(84.dp),
            color = AppColors.Ink3,
            fontSize = 11.sp,
            lineHeight = 17.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
        Text(
            text = line.message,
            modifier = Modifier.weight(1f),
            color = color,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun EmptyLogs() {
    GroupCard {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                text = "还没有运行日志",
                color = AppColors.Ink,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "17:50 值守开始后，这里会出现当晚的查场和下单记录。",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

private val shortFormat = DateTimeFormatter.ofPattern("M/d")
private val fullFormat = DateTimeFormatter.ofPattern("M月d日")

private fun shortDateLabel(date: LocalDate): String = shortFormat.format(date)

private fun fullDateLabel(date: LocalDate): String =
    "${fullFormat.format(date)} ${date.dayOfWeek.getDisplayName(JavaTextStyle.SHORT, Locale.CHINA)}"
