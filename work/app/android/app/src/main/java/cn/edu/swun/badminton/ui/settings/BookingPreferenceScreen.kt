package cn.edu.swun.badminton.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.edu.swun.badminton.data.DutyStore
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.SlotPreference
import cn.edu.swun.badminton.ui.components.ChevronRight
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.components.ToggleSwitch
import cn.edu.swun.badminton.ui.theme.AppColors

object BookingPreferenceTags {
    const val SCREEN = "pref-screen"
    const val RESET = "pref-reset"
    const val PREVIEW = "pref-preview"
    const val SINGLE_SLOT_CARD = "pref-card-single-slot"
    const val SINGLE_SLOT_ROW = "pref-single-slot-row"
    const val CROSS_CARD = "pref-card-cross"
    const val TIME_CARD = "pref-card-time"
    const val COURT_CARD = "pref-card-court"
    const val CROSS_ROW = "pref-cross-row"
    const val TAB_WEEKDAY = "pref-tab-weekday"
    const val TAB_WEEKEND = "pref-tab-weekend"
    const val TIME_WARNING = "pref-time-warning"
    const val COURT_WARNING = "pref-court-warning"

    fun hour(hour: Int) = "pref-hour-$hour"
    fun court(court: Int) = "pref-court-$court"
}

/** 独立偏好编辑页的接线：建 ViewModel、收状态、把点击直接存 DutyStore。 */
@Composable
fun BookingPreferenceRoute(
    dutyStore: DutyStore,
    onBack: () -> Unit,
) {
    val vm: BookingPreferenceViewModel = viewModel(
        key = "booking-preference",
        factory = BookingPreferenceViewModel.factory(dutyStore),
    )
    val ui by vm.ui.collectAsState()
    BookingPreferenceScreen(
        ui = ui,
        onBack = onBack,
        onReset = vm::resetDefault,
        onSingleSlot = vm::setSingleSlotMode,
        onCross = vm::setAllowCrossCourt,
        onHour = vm::cycleHour,
        onCourt = vm::cycleCourt,
        onTab = vm::setDayTab,
        onToggleCard = vm::toggleCard,
    )
}

/**
 * 抢场偏好极简编辑页：顶栏 + 恢复默认、紧凑跨场开关卡、
 * 2 张可折叠摘要卡、底部一句人话预览。点一下就存，不堆解释。
 */
@Composable
fun BookingPreferenceScreen(
    ui: BookingPreferenceUiState,
    onBack: () -> Unit,
    onReset: () -> Unit,
    onSingleSlot: (Boolean) -> Unit,
    onCross: (Boolean) -> Unit,
    onHour: (Int) -> Unit,
    onCourt: (Int) -> Unit,
    onTab: (PreferenceDayTab) -> Unit,
    onToggleCard: (String) -> Unit,
) {
    val preference = ui.preference
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .testTag(BookingPreferenceTags.SCREEN),
    ) {
        ScreenHeader(
            title = "抢场偏好",
            onBack = onBack,
            trailing = {
                Text(
                    text = "恢复默认",
                    modifier = Modifier
                        .testTag(BookingPreferenceTags.RESET)
                        .clickable(role = Role.Button, onClick = onReset)
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    color = AppColors.Green,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
        )

        SingleSlotCard(
            preference = preference,
            onSingleSlot = onSingleSlot,
        )
        if (ui.crossSwitchVisible) {
            Spacer(Modifier.height(12.dp))
            CrossCourtCard(
                preference = preference,
                onCross = onCross,
            )
        }
        Spacer(Modifier.height(12.dp))
        TimeCard(
            ui = ui,
            preference = preference,
            expanded = BookingPreferenceCards.TIME in ui.expanded,
            onToggle = { onToggleCard(BookingPreferenceCards.TIME) },
            onTab = onTab,
            onHour = onHour,
        )
        Spacer(Modifier.height(12.dp))
        CourtCard(
            ui = ui,
            preference = preference,
            expanded = BookingPreferenceCards.COURT in ui.expanded,
            onToggle = { onToggleCard(BookingPreferenceCards.COURT) },
            onCourt = onCourt,
        )

        Spacer(Modifier.height(16.dp))
        Text(
            text = preference.summary(),
            modifier = Modifier
                .testTag(BookingPreferenceTags.PREVIEW)
                .padding(horizontal = 4.dp),
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun SingleSlotCard(
    preference: BookingPreference,
    onSingleSlot: (Boolean) -> Unit,
) {
    GroupCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag(BookingPreferenceTags.SINGLE_SLOT_CARD)
                .clickable(role = Role.Switch) { onSingleSlot(!preference.singleSlotMode) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "单场逐个抢",
                    modifier = Modifier.testTag(BookingPreferenceTags.SINGLE_SLOT_ROW),
                    color = AppColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = if (preference.singleSlotMode) {
                        "每单只抢 1 场，优先不同时段并尽量连着打"
                    } else {
                        "每单打包抢多场，整单全有才成功"
                    },
                    color = AppColors.Ink3,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            ToggleSwitch(
                checked = preference.singleSlotMode,
                onToggle = onSingleSlot,
                contentDescription = "单场逐个抢",
            )
        }
    }
}

@Composable
private fun CrossCourtCard(
    preference: BookingPreference,
    onCross: (Boolean) -> Unit,
) {
    GroupCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag(BookingPreferenceTags.CROSS_CARD)
                .clickable(role = Role.Switch) { onCross(!preference.allowCrossCourt) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "允许跨场地连场",
                    modifier = Modifier.testTag(BookingPreferenceTags.CROSS_ROW),
                    color = AppColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = if (preference.allowCrossCourt) "凑不够连场时可拼不同场地" else "只在同一场地内凑连场",
                    color = AppColors.Ink3,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            ToggleSwitch(
                checked = preference.allowCrossCourt,
                onToggle = onCross,
                contentDescription = "允许跨场地连场",
            )
        }
    }
}

@Composable
private fun CardHeader(
    title: String,
    summary: String,
    tag: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = AppColors.Ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = summary,
            modifier = Modifier.weight(1f),
            color = AppColors.Ink3,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (expanded) "▾" else "▸",
            color = AppColors.Ink3,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun TimeCard(
    ui: BookingPreferenceUiState,
    preference: BookingPreference,
    expanded: Boolean,
    onToggle: () -> Unit,
    onTab: (PreferenceDayTab) -> Unit,
    onHour: (Int) -> Unit,
) {
    GroupCard {
        CardHeader(
            title = "时段偏好",
            summary = if (expanded) "" else ui.timeSummary(),
            tag = BookingPreferenceTags.TIME_CARD,
            expanded = expanded,
            onToggle = onToggle,
        )
        if (expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                SegmentedRow {
                    DayTabButton(
                        "工作日 (18–21)",
                        PreferenceDayTab.WEEKDAY,
                        ui.dayTab,
                        BookingPreferenceTags.TAB_WEEKDAY,
                        onTab,
                    )
                    DayTabButton(
                        "周末 (08–21)",
                        PreferenceDayTab.WEEKEND,
                        ui.dayTab,
                        BookingPreferenceTags.TAB_WEEKEND,
                        onTab,
                    )
                }
                Spacer(Modifier.height(10.dp))
                val isWeekday = ui.dayTab == PreferenceDayTab.WEEKDAY
                val hours = if (isWeekday) {
                    BookingPreference.WEEKDAY_HOURS.toList()
                } else {
                    BookingPreference.WEEKEND_HOURS.toList()
                }
                val columns = if (isWeekday) 3 else 4
                val map = if (isWeekday) {
                    preference.weekdayHours
                } else {
                    preference.weekendHours
                }
                hours.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { hour ->
                            SlotCell(
                                top = "%02d-%02d".format(hour, hour + 1),
                                state = map[hour] ?: SlotPreference.NORMAL,
                                tag = BookingPreferenceTags.hour(hour),
                                onClick = { onHour(hour) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                val allExcluded = if (ui.dayTab == PreferenceDayTab.WEEKDAY) {
                    ui.weekdayAllExcluded
                } else {
                    ui.weekendAllExcluded
                }
                if (allExcluded) {
                    Text(
                        text = "都标了不抢，今晚不会下单，至少留 1 个时段",
                        modifier = Modifier.testTag(BookingPreferenceTags.TIME_WARNING),
                        color = AppColors.Alert,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                } else {
                    Text(
                        text = "点一下换状态：已选 → ⭐最优先 → 不抢",
                        color = AppColors.Ink3,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun CourtCard(
    ui: BookingPreferenceUiState,
    preference: BookingPreference,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCourt: (Int) -> Unit,
) {
    GroupCard {
        CardHeader(
            title = "场地偏好",
            summary = if (expanded) "" else ui.courtSummary(),
            tag = BookingPreferenceTags.COURT_CARD,
            expanded = expanded,
            onToggle = onToggle,
        )
        if (expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                BookingPreference.COURTS.toList().chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { court ->
                            SlotCell(
                                top = "${court}号",
                                state = preference.courts[court] ?: SlotPreference.NORMAL,
                                tag = BookingPreferenceTags.court(court),
                                onClick = { onCourt(court) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(2.dp))
                if (ui.courtsAllExcluded) {
                    Text(
                        text = "都标了不抢，今晚不会下单，至少留 1 块场地",
                        modifier = Modifier.testTag(BookingPreferenceTags.COURT_WARNING),
                        color = AppColors.Alert,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                } else {
                    Text(
                        text = "点一下换状态：已选 → ⭐最优先 → 不抢",
                        color = AppColors.Ink3,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Bg)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        content = content,
    )
}

@Composable
private fun RowScope.DayTabButton(
    text: String,
    tab: PreferenceDayTab,
    selected: PreferenceDayTab,
    tag: String,
    onTab: (PreferenceDayTab) -> Unit,
) {
    SegmentButton(
        text = text,
        isSelected = tab == selected,
        tag = tag,
        onClick = { onTab(tab) },
        modifier = Modifier.weight(1f),
    )
}

@Composable
private fun SegmentButton(
    text: String,
    isSelected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (isSelected) AppColors.Surface else AppColors.Bg)
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (isSelected) AppColors.Ink else AppColors.Ink2,
            fontSize = 14.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 三态小方块：已选 → ⭐最优先 → 不抢，点一下换一个。 */
@Composable
private fun SlotCell(
    top: String,
    state: SlotPreference,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = when (state) {
        SlotPreference.NORMAL -> "已选"
        SlotPreference.PREFERRED -> "⭐最优先"
        SlotPreference.EXCLUDED -> "不抢"
    }
    Box(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when (state) {
                    SlotPreference.NORMAL -> AppColors.Surface
                    SlotPreference.PREFERRED -> AppColors.Green
                    SlotPreference.EXCLUDED -> AppColors.Line
                },
            )
            .border(
                1.5.dp,
                when (state) {
                    SlotPreference.NORMAL -> AppColors.Line
                    SlotPreference.PREFERRED -> AppColors.Green
                    SlotPreference.EXCLUDED -> AppColors.Line
                },
                RoundedCornerShape(12.dp),
            )
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = top,
                color = when (state) {
                    SlotPreference.PREFERRED -> androidx.compose.ui.graphics.Color.White
                    SlotPreference.EXCLUDED -> AppColors.Ink3
                    SlotPreference.NORMAL -> AppColors.Ink
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textDecoration = if (state == SlotPreference.EXCLUDED) {
                    TextDecoration.LineThrough
                } else {
                    TextDecoration.None
                },
                maxLines = 1,
            )
            Text(
                text = label,
                color = when (state) {
                    SlotPreference.PREFERRED -> androidx.compose.ui.graphics.Color.White
                    SlotPreference.EXCLUDED -> AppColors.Ink3
                    SlotPreference.NORMAL -> AppColors.Ink2
                },
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 1,
            )
        }
    }
}

/** 设置页里的「抢场偏好」入口行：副标题直接用人话摘要。 */
@Composable
fun BookingPreferenceEntryRow(
    preference: BookingPreference,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(SettingsTags.PREF_ROW)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "抢场偏好",
            color = AppColors.Ink,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = preference.summary(),
            modifier = Modifier.weight(1f),
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ChevronRight()
    }
}
