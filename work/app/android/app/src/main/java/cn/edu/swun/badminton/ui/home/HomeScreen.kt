package cn.edu.swun.badminton.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.duty.DutyPermissionState
import cn.edu.swun.badminton.engine.TargetDate
import cn.edu.swun.badminton.engine.VenueSession
import cn.edu.swun.badminton.ui.components.ChevronRight
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.GroupHead
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.components.SettingsButton
import cn.edu.swun.badminton.ui.theme.AppColors

/**
 * 主页四块卡：
 * 倒计时 210、值守+三格数字 123、账号摘要 92.5、今晚结果 198（固定三行）。
 * 所有高度写死，状态切换只改文字和颜色，没有位移、缩放、高度动画。
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    onToggleDuty: (Boolean) -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenResults: () -> Unit,
    permissions: DutyPermissionState = DutyPermissionState(
        notificationsEnabled = true,
        ignoringBatteryOptimizations = true,
    ),
    device: HomeDevice = HomeDevice(),
    onFixNotifications: () -> Unit = {},
    onFixBattery: () -> Unit = {},
    onFixPowerSave: () -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
) {
    val hero = HomeHeroCopy.of(state)
    val fontScale = LocalDensity.current.fontScale

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HomeCardSpec.pagePadding),
    ) {
        ScreenHeader(
            title = "今晚值守",
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = dateLabel(state.nowMillis),
                        color = AppColors.Ink2,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                    )
                    if (onOpenSettings != null) {
                        SettingsButton(onClick = onOpenSettings)
                    }
                }
            },
        )

        HeroCard(
            hero = hero,
            phase = state.phase,
            dutyOn = state.dutyOn,
            fontScale = fontScale,
            onClick = onOpenSessions,
        )

        Spacer(Modifier.height(HomeCardSpec.scaled(HomeCardSpec.stackGap, fontScale)))

        DutyCard(state = state, fontScale = fontScale, onToggleDuty = onToggleDuty)

        GroupHead("账号")
        AccountCard(state = state, fontScale = fontScale, onClick = onOpenAccounts)

        GroupHead("今晚结果")
        ResultCard(state.resultRows, fontScale = fontScale, onClick = onOpenResults)

        val hasNotice = permissions.needsAttention || device.hasWarning || state.dayChanged
        if (hasNotice) {
            Spacer(Modifier.height(HomeCardSpec.stackGap))
            DutyPermissionCard(
                permissions = permissions,
                device = device,
                dayChanged = state.dayChanged,
                onFixNotifications = onFixNotifications,
                onFixBattery = onFixBattery,
                onFixPowerSave = onFixPowerSave,
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HeroCard(
    hero: HomeHeroText,
    phase: HomePhase,
    dutyOn: Boolean,
    fontScale: Float,
    onClick: () -> Unit,
) {
    // 状态切换只有 160ms 的颜色和透明度过渡；倒计时数字每秒变化不触发这套过渡。
    val mainColor by animateColorAsState(
        targetValue = hero.mainTone.color(),
        animationSpec = tween(HomeMotion.TRANSITION_MILLIS),
        label = "hero-main-color",
    )
    val statusColor by animateColorAsState(
        targetValue = hero.statusTone.color(),
        animationSpec = tween(HomeMotion.TRANSITION_MILLIS),
        label = "hero-status-color",
    )
    val contentAlpha = androidx.compose.runtime.remember { Animatable(1f) }
    LaunchedEffect(phase, dutyOn) {
        contentAlpha.snapTo(0f)
        contentAlpha.animateTo(1f, tween(HomeMotion.TRANSITION_MILLIS))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(HomeCardSpec.scaled(HomeCardSpec.heroHeight, fontScale))
            .testTag(HomeCardTags.HERO)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "查看明天场次" }
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = HomeCardSpec.scaled(20.dp, fontScale),
                bottom = HomeCardSpec.scaled(18.dp, fontScale),
            ),
    ) {
        HeroSlot(HomeCardSpec.heroSlotHeights[0], fontScale) {
            Text(
                text = hero.label,
                modifier = Modifier.testTag(HomeCardTags.HERO_LABEL).alpha(contentAlpha.value),
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
        HeroSlot(HomeCardSpec.heroSlotHeights[1], fontScale) {
            Text(
                text = hero.main,
                modifier = Modifier.testTag(HomeCardTags.HERO_MAIN).alpha(contentAlpha.value),
                color = mainColor,
                fontSize = if (hero.mainSize == HomeMainSize.COUNTDOWN) 64.sp else 44.sp,
                lineHeight = 66.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        HeroSlot(HomeCardSpec.heroSlotHeights[2], fontScale) {
            Text(
                text = hero.status,
                modifier = Modifier.testTag(HomeCardTags.HERO_STATUS).alpha(contentAlpha.value),
                color = statusColor,
                fontSize = 20.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HeroSlot(HomeCardSpec.heroSlotHeights[3], fontScale) {
            Text(
                text = hero.note,
                modifier = Modifier.testTag(HomeCardTags.HERO_NOTE).alpha(contentAlpha.value),
                color = AppColors.Ink2,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

@Composable
private fun HeroSlot(height: Dp, fontScale: Float, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(HomeCardSpec.scaled(height, fontScale)),
        contentAlignment = Alignment.CenterStart,
    ) {
        content()
    }
}

@Composable
private fun DutyCard(state: HomeUiState, fontScale: Float, onToggleDuty: (Boolean) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(HomeCardSpec.scaled(HomeCardSpec.dutyHeight, fontScale))
            .testTag(HomeCardTags.DUTY)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(HomeCardSpec.scaled(52.dp, fontScale))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "自动值守 · ${state.dutyStageLabel}",
                modifier = Modifier.weight(1f),
                color = AppColors.Ink,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DutySwitch(on = state.dutyOn, onToggle = onToggleDuty)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(
                    horizontal = 16.dp,
                    vertical = HomeCardSpec.scaled(12.dp, fontScale),
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Stat("账号", state.accounts.size.toString(), "个", Modifier.weight(1f))
            Stat("今晚抢到", state.resultSessionCount.toString(), "场", Modifier.weight(1f))
            Stat("上周", state.lastWeekSessions.toString(), "场", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = label,
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = AppColors.Ink,
                fontSize = 22.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = unit,
                modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
                color = AppColors.Ink2,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DutySwitch(on: Boolean, onToggle: (Boolean) -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Switch) { onToggle(!on) }
            .semantics {
                contentDescription = "自动值守"
                stateDescription = if (on) "已开启" else "已关闭"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(26.dp)
                .clip(CircleShape)
                .background(if (on) AppColors.Green else AppColors.Ink3),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(3.dp)
                    .offset(x = if (on) 18.dp else 0.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

@Composable
private fun AccountCard(state: HomeUiState, fontScale: Float, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(HomeCardSpec.scaled(HomeCardSpec.accountsHeight, fontScale))
            .testTag(HomeCardTags.ACCOUNTS)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface)
            .clickable(onClick = onClick)
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = HomeCardSpec.scaled(13.dp, fontScale),
                bottom = HomeCardSpec.scaled(13.dp, fontScale),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(HomeCardSpec.scaled(40.dp, fontScale)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val shown = state.accounts.take(5)
            if (shown.isEmpty()) {
                Text(
                    text = "添加账号",
                    color = AppColors.Ink2,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                )
            } else {
                shown.forEach { Avatar(it.name, fontScale) }
                val more = state.accounts.size - shown.size
                if (more > 0) MoreAvatar(more, fontScale)
            }
            Spacer(Modifier.weight(1f))
            ChevronRight()
        }

        Spacer(Modifier.height(HomeCardSpec.scaled(7.dp, fontScale)))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HomeCardSpec.scaled(19.5.dp, fontScale)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = state.accountNote,
                color = if (state.accountNote.isEmpty()) AppColors.Ink2 else AppColors.Alert,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Avatar(name: String, fontScale: Float) {
    Box(
        modifier = Modifier
            .size(HomeCardSpec.scaled(40.dp, fontScale))
            .clip(CircleShape)
            .background(AppColors.Bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = avatarLabel(name),
            color = AppColors.Ink,
            fontSize = 13.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun MoreAvatar(count: Int, fontScale: Float) {
    Box(
        modifier = Modifier
            .size(HomeCardSpec.scaled(40.dp, fontScale))
            .clip(CircleShape)
            .background(AppColors.Line),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "+$count",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun ResultCard(rows: List<HomeOrderRow>, fontScale: Float, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(HomeCardSpec.scaled(HomeCardSpec.resultsHeight, fontScale))
            .testTag(HomeCardTags.RESULTS)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "查看今晚结果" },
    ) {
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "暂无记录",
                    color = AppColors.Ink2,
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        } else {
            // 卡内滚动：行数超过 3 条时只在这里滚，卡高不变。
            Column(
                Modifier
                    .fillMaxSize()
                    .testTag(HomeCardTags.RESULT_BODY)
                    .verticalScroll(rememberScrollState()),
            ) {
                rows.forEachIndexed { index, row ->
                    ResultRow(row, fontScale, showDivider = index > 0)
                }
            }
        }
    }
}

@Composable
private fun ResultRow(row: HomeOrderRow, fontScale: Float, showDivider: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(HomeCardSpec.scaled(HomeCardSpec.resultRowHeight, fontScale)),
    ) {
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp)
                    .height(1.dp)
                    .background(AppColors.Line),
            )
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = row.time,
                color = AppColors.Ink,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = "${row.court} · ${row.accountName}名下",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "编号 ${row.orderId}",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 明天 1~6 号区的场次列表，从主页点开。只读展示 + 手动刷新 + 手动订场。 */
@Composable
fun SessionsListScreen(
    sessions: List<VenueSession>,
    nowMillis: Long,
    onBack: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    bookingSessionId: String? = null,
    onBook: (VenueSession) -> Unit = {},
    notice: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = "明天场次",
            subtitle = "${TargetDate.tomorrow(nowMillis)} · 1~6 号羽毛球区",
            onBack = onBack,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${sessions.size} 场",
                        color = AppColors.Ink2,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = if (refreshing) "刷新中…" else "刷新",
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !refreshing) { onRefresh() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        color = if (refreshing) AppColors.Ink3 else AppColors.Green,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                    )
                }
            },
        )

        if (notice != null) {
            GroupCard {
                Text(
                    text = notice,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    color = AppColors.Ink,
                    fontSize = 13.sp,
                    lineHeight = 19.5.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        if (sessions.isEmpty()) {
            GroupCard {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (refreshing) "正在查明天场次…" else "还没有查到场次",
                        color = AppColors.Ink2,
                        fontSize = 16.sp,
                        lineHeight = 24.sp,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sessions.sortedWith(compareBy({ it.startMinutes }, { it.placeName }))) { session ->
                    SessionRow(
                        session = session,
                        booking = bookingSessionId == session.id,
                        bookEnabled = bookingSessionId == null,
                        onBook = { onBook(session) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionRow(
    session: VenueSession,
    booking: Boolean = false,
    bookEnabled: Boolean = false,
    onBook: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "${session.startTime.take(5)}-${session.endTime.take(5)}",
                color = AppColors.Ink,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = session.placeName,
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (session.isBookable && session.isInWindow) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (booking) "订…" else "订",
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = bookEnabled) { onBook() }
                    .background(if (bookEnabled) AppColors.Green else AppColors.Ink3)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 1,
            )
        } else {
            Text(
                text = sessionStatusLabel(session),
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
            )
        }
    }
}

/** 状态行文案抽出来，方便单测锁住“白天场不显示可订”。 */
internal fun sessionStatusLabel(session: VenueSession): String = when (session.status) {
    "FULLY_BOOKED" -> "已满"
    "CLOSED" -> "关闭"
    "EXPIRED" -> "已过期"
    "NOT_OPENED" -> "未开放"
    else -> if (session.isBookable && session.isInWindow) "可订" else "不可订"
}

private fun HomeTone.color(): Color = when (this) {
    HomeTone.INK -> AppColors.Ink
    HomeTone.LIVE -> AppColors.Green
    HomeTone.ALERT -> AppColors.Alert
    HomeTone.MUTED -> AppColors.Ink3
}

private fun avatarLabel(name: String): String =
    if (name.length <= 2) name else name.takeLast(2)

private fun dateLabel(nowMillis: Long): String {
    val date = TargetDate.dateFrom(nowMillis)
    val week = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[date.dayOfWeek.value - 1]
    return "${date.monthValue} 月 ${date.dayOfMonth} 日 $week"
}
