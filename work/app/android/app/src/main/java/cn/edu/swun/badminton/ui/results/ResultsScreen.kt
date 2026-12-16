package cn.edu.swun.badminton.ui.results

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.swun.badminton.ui.components.DangerButton
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.GroupHead
import cn.edu.swun.badminton.ui.components.MessageBanner
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.components.SecondaryButton
import cn.edu.swun.badminton.ui.components.SettingsButton
import cn.edu.swun.badminton.ui.components.SyncNoteLine
import cn.edu.swun.badminton.ui.theme.AppColors
import kotlinx.coroutines.delay

object ResultsTags {
    const val LIST = "results-list"
    const val EMPTY = "results-empty"
    const val CANCEL_DIALOG = "results-cancel-dialog"
    const val KEEP_BUTTON = "results-keep-button"
}

/**
 * 结果页：今晚每一单的时间、场地、账号、编号；点“取消”先二次确认。
 * 从底部「结果」tab 进入，页头齿轮进设置。
 */
@Composable
fun ResultsScreen(
    state: ResultsUiState,
    onCancel: (String) -> Unit,
    onMessageShown: () -> Unit,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    var pendingOrderId by rememberSaveable { mutableStateOf<String?>(null) }
    val pending = state.orders.firstOrNull { it.orderId == pendingOrderId }

    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(3_000L)
            onMessageShown()
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            ScreenHeader(
                title = "结果",
                onBack = onBack,
                trailing = {
                    if (onOpenSettings != null) {
                        SettingsButton(onClick = onOpenSettings)
                    }
                },
            )

            SyncNoteLine(syncing = state.syncing, note = state.syncNote)

            if (state.orders.isEmpty()) {
                GroupCard(Modifier.testTag(ResultsTags.EMPTY)) {
                    Box(
                        Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无记录",
                            color = AppColors.Ink2,
                            fontSize = 16.sp,
                            lineHeight = 24.sp,
                        )
                    }
                }
            } else {
                GroupHead("今晚结果 · 抢到 ${state.sessionCount} 场")
                LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag(ResultsTags.LIST),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.orders, key = { it.orderId }) { row ->
                        OrderCard(
                            row = row,
                            cancelling = state.cancellingOrderId == row.orderId,
                            onCancel = { pendingOrderId = row.orderId },
                        )
                    }
                }
            }
        }

        state.message?.let { message ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                MessageBanner(message)
            }
        }

        if (pending != null) {
            CancelConfirmDialog(
                row = pending,
                onDismiss = { pendingOrderId = null },
                onConfirm = {
                    pendingOrderId = null
                    onCancel(pending.orderId)
                },
            )
        }
    }
}

@Composable
private fun OrderCard(
    row: ResultOrderRow,
    cancelling: Boolean,
    onCancel: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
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
            row.cancelError?.let { reason ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "取消没成功：$reason",
                    color = AppColors.Alert,
                    fontSize = 13.sp,
                    lineHeight = 19.5.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(
            modifier = Modifier
                .height(44.dp)
                .width(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = !cancelling, role = Role.Button, onClick = onCancel)
                .semantics { contentDescription = "取消 ${row.time} 这一场" },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (cancelling) "取消中" else "取消",
                color = if (cancelling) AppColors.Ink3 else AppColors.Alert,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CancelConfirmDialog(
    row: ResultOrderRow,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val keepFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            // 弹窗内容刚挂到独立窗口时还拿不到焦点，等一帧再请求，默认停在「再想想」。
            withFrameNanos { }
            runCatching { keepFocus.requestFocus() }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Surface)
                .testTag(ResultsTags.CANCEL_DIALOG)
                .padding(20.dp),
        ) {
            Text(
                text = if (row.paid) "申请退订？" else "取消这一场？",
                color = AppColors.Ink,
                fontSize = 18.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = buildString {
                    append("${row.time} ${row.court} · ${row.accountName}名下。\n")
                    append("编号 ${row.orderId}。\n")
                    if (row.paid) {
                        append("已支付订单要走退订。预订后不退款、不换场。")
                    } else {
                        append("取消后，这个场会放回去。")
                    }
                },
                color = AppColors.Ink2,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton(
                    text = "再想想",
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(keepFocus)
                        .focusable()
                        .testTag(ResultsTags.KEEP_BUTTON),
                )
                DangerButton(
                    text = if (row.paid) "申请退订" else "取消这场",
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
