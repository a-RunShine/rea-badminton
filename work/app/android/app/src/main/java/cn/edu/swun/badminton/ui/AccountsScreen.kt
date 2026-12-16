package cn.edu.swun.badminton.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountLimits
import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.ui.components.DangerButton
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.LabeledField
import cn.edu.swun.badminton.ui.components.PrimaryButton
import cn.edu.swun.badminton.ui.components.RowDivider
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.components.SecondaryButton
import cn.edu.swun.badminton.ui.components.SettingsButton
import cn.edu.swun.badminton.ui.components.ToggleSwitch
import cn.edu.swun.badminton.ui.theme.AppColors

@Composable
fun AccountsScreen(
    accounts: List<Account>,
    loading: Boolean,
    onAdd: () -> Unit,
    onBatchAdd: () -> Unit,
    onOpenAccount: (Account) -> Unit,
    onDelete: (Account) -> Unit,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onRename: (Account, String) -> Unit = { _, _ -> },
    /** 关掉下单资格的账号 id；空集等于全部可下单。 */
    orderingDisabled: Set<String> = emptySet(),
    onToggleOrdering: (Account, Boolean) -> Unit = { _, _ -> },
) {
    var pendingActions by remember { mutableStateOf<Account?>(null) }
    var pendingDelete by remember { mutableStateOf<Account?>(null) }
    var pendingRename by remember { mutableStateOf<Account?>(null) }
    val limitWarning = AccountLimits.warning(accounts.size, 0)
    val orderingCount = accounts.count { it.id !in orderingDisabled }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = "账号",
            onBack = onBack,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (accounts.isEmpty()) {
                            "0 个"
                        } else {
                            "可下单 $orderingCount / ${accounts.size}"
                        },
                        color = AppColors.Ink2,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                    if (onOpenSettings != null) {
                        SettingsButton(onClick = onOpenSettings)
                    }
                }
            },
        )

        when {
            loading && accounts.isEmpty() -> {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "正在读取…",
                        color = AppColors.Ink2,
                        fontSize = 14.sp,
                    )
                }
            }

            accounts.isEmpty() -> {
                Column(Modifier.weight(1f)) {
                    GroupCard {
                        Box(
                            Modifier.fillMaxWidth().padding(20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "还没有账号",
                                color = AppColors.Ink,
                                fontSize = 16.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    PrimaryButton("添加账号", onClick = onAdd)
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("批量登录", onClick = onBatchAdd, modifier = Modifier.fillMaxWidth())
                    if (limitWarning != null) {
                        Spacer(Modifier.height(10.dp))
                        LimitWarning(limitWarning)
                    }
                    Spacer(Modifier.height(12.dp))
                    AccountSecurityNote()
                }
            }

            else -> {
                if (orderingCount == 0) {
                    Text(
                        text = "一个都没选可下单，会按全部账号下单。",
                        color = AppColors.Ink2,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    item {
                        GroupCard {
                            accounts.forEachIndexed { index, account ->
                                if (index > 0) RowDivider()
                                AccountRow(
                                    account = account,
                                    orderingEnabled = account.id !in orderingDisabled,
                                    onClick = { onOpenAccount(account) },
                                    onLongClick = { pendingActions = account },
                                    onToggleOrdering = { enabled ->
                                        onToggleOrdering(account, enabled)
                                    },
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                    item { PrimaryButton("添加账号", onClick = onAdd) }
                    item {
                        Spacer(Modifier.height(10.dp))
                        SecondaryButton(
                            "批量登录",
                            onClick = onBatchAdd,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (limitWarning != null) {
                        item {
                            Spacer(Modifier.height(10.dp))
                            LimitWarning(limitWarning)
                        }
                    }
                    item {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "长按账号可改名或删除。",
                            color = AppColors.Ink2,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        AccountSecurityNote()
                    }
                }
            }
        }
    }

    pendingActions?.let { account ->
        AccountActionsDialog(
            account = account,
            onDismiss = { pendingActions = null },
            onRename = {
                pendingActions = null
                pendingRename = account
            },
            onDelete = {
                pendingActions = null
                pendingDelete = account
            },
        )
    }

    pendingRename?.let { account ->
        RenameAccountDialog(
            account = account,
            onDismiss = { pendingRename = null },
            onConfirm = { newName ->
                pendingRename = null
                onRename(account, newName)
            },
        )
    }

    pendingDelete?.let { account ->
        DeleteAccountDialog(
            account = account,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                onDelete(account)
            },
        )
    }
}

@Composable
private fun AccountSecurityNote() {
    Spacer(Modifier.height(8.dp))
    Text(
        text = "同一个账号在别的手机上登录，可能会把这台挤下线。手机丢了，这台上的账号会被看到。",
        color = AppColors.Ink2,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun LimitWarning(text: String) {
    Text(
        text = text,
        color = AppColors.Alert,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AccountRow(
    account: Account,
    orderingEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleOrdering: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = account.displayName,
                color = AppColors.Ink,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "学号 ${account.studentSuffix}",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }
        Text(
            text = if (orderingEnabled) account.status.label else "不下单",
            color = if (orderingEnabled) {
                when (account.status) {
                    AccountStatus.AVAILABLE -> AppColors.Green
                    AccountStatus.INVALID -> AppColors.Alert
                    AccountStatus.RELOGGING -> AppColors.Ink2
                }
            } else {
                AppColors.Ink3
            },
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        ToggleSwitch(
            checked = orderingEnabled,
            onToggle = onToggleOrdering,
            modifier = Modifier.padding(start = 10.dp),
            contentDescription = "${account.displayName} 可下单",
        )
    }
}

@Composable
private fun AccountActionsDialog(
    account: Account,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Surface)
                .padding(20.dp),
        ) {
            Text(
                text = account.displayName,
                color = AppColors.Ink,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton(text = "改名", onClick = onRename)
            Spacer(Modifier.height(10.dp))
            DangerButton(text = "删除账号", onClick = onDelete, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            SecondaryButton(text = "取消", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun RenameAccountDialog(
    account: Account,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(account) { mutableStateOf(account.displayName) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Surface)
                .padding(vertical = 20.dp),
        ) {
            Text(
                text = "改账号名",
                color = AppColors.Ink,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(12.dp))
            LabeledField(
                label = "账号名",
                value = name,
                onValueChange = { name = it },
                placeholder = "账号${account.studentSuffix}",
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SecondaryButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                PrimaryButton(
                    text = "保存",
                    onClick = { onConfirm(name) },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DeleteAccountDialog(
    account: Account,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Surface)
                .padding(20.dp),
        ) {
            Text(
                text = "删除「${account.displayName}」？",
                color = AppColors.Ink,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "本机保存的密码和登录凭证会一起清除，删除后不能恢复。",
                color = AppColors.Ink2,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    text = "再想想",
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(cancelFocus)
                        .focusable(),
                )
                DangerButton(
                    text = "删除",
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        // 弹窗内容刚挂到独立窗口时还拿不到焦点，等两帧再请求。
        withFrameNanos { }
        withFrameNanos { }
        runCatching { cancelFocus.requestFocus() }
    }
}
