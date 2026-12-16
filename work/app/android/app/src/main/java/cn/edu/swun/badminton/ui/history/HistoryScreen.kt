package cn.edu.swun.badminton.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.engine.AccountWeekCount
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.GroupHead
import cn.edu.swun.badminton.ui.components.RowDivider
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.components.SettingsButton
import cn.edu.swun.badminton.ui.components.SyncNoteLine
import cn.edu.swun.badminton.ui.theme.AppColors

object HistoryTags {
    const val TOTAL = "history-total"
    const val ACCOUNTS = "history-accounts"
    const val DAYS = "history-days"
}

/**
 * 历史页：标题写“上周”，显示总数、按账号、按天，单位统一“场”。
 * 三处数字来自同一份场次清单，页面上能直接相加对上。
 */
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = "历史",
            subtitle = "上周抢到 ${state.total} 场",
            onBack = onBack,
            trailing = {
                if (onOpenSettings != null) {
                    SettingsButton(onClick = onOpenSettings)
                }
            },
        )

        SyncNoteLine(syncing = state.syncing, note = state.syncNote)

        // 上周一场没抢到时，总数已经说明白了，不再重复一句“上周没有抢到”。
        if (state.accounts.isNotEmpty()) {
            GroupHead("按账号")
            GroupCard(Modifier.testTag(HistoryTags.ACCOUNTS)) {
                val max = state.accounts.maxOf { it.sessions }.coerceAtLeast(1)
                state.accounts.forEachIndexed { index, account ->
                    if (index > 0) RowDivider()
                    AccountBarRow(account, max)
                }
            }
        }

        GroupHead("每天")
        GroupCard(Modifier.testTag(HistoryTags.DAYS)) {
            state.days.forEachIndexed { index, day ->
                if (index > 0) RowDivider()
                DayRow(day)
            }
        }

        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun AccountBarRow(account: AccountWeekCount, max: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = account.accountName,
            modifier = Modifier.width(84.dp),
            color = AppColors.Ink,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(AppColors.Line),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(account.sessions.toFloat() / max.toFloat())
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(AppColors.Green),
            )
        }
        CountText(account.sessions)
    }
}

@Composable
private fun DayRow(day: HistoryDayRow) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = day.label,
            color = AppColors.Ink,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            maxLines = 1,
        )
        if (day.sessions > 0) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "抢到 ",
                    color = AppColors.Ink2,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                )
                CountText(day.sessions)
            }
        } else {
            Text(
                text = day.reason ?: "没抢到",
                color = if (day.reason != null) AppColors.Ink2 else AppColors.Ink3,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CountText(sessions: Int) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = sessions.toString(),
            color = AppColors.Ink,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        )
        Text(
            text = " 场",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            maxLines = 1,
        )
    }
}
