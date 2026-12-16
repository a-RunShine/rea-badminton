package cn.edu.swun.badminton.ui.settings

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.swun.badminton.BuildConfig
import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.duty.DutyPermissionState
import cn.edu.swun.badminton.duty.OemBackgroundGuide
import cn.edu.swun.badminton.duty.PhoneBrand
import cn.edu.swun.badminton.ui.components.ChevronRight
import cn.edu.swun.badminton.ui.components.DangerButton
import cn.edu.swun.badminton.ui.components.GroupCard
import cn.edu.swun.badminton.ui.components.GroupHead
import cn.edu.swun.badminton.ui.components.PermissionRow
import cn.edu.swun.badminton.ui.components.PrimaryButton
import cn.edu.swun.badminton.ui.components.RowDivider
import cn.edu.swun.badminton.ui.components.ScreenHeader
import cn.edu.swun.badminton.ui.components.SecondaryButton
import cn.edu.swun.badminton.ui.theme.AppColors

object SettingsTags {
    const val CAP_ROW = "settings-cap-row"
    const val CAP_DIALOG = "settings-cap-dialog"
    const val CAP_INPUT = "settings-cap-input"
    const val CAP_UNLIMITED = "settings-cap-unlimited"
    const val CAP_SAVE = "settings-cap-save"
    const val CAP_ERROR = "settings-cap-error"
    const val NOTIFY_ROW = "settings-notify-row"
    const val PREF_ROW = "settings-pref-row"
    const val BACKGROUND_ROW = "settings-background-row"
    const val CLEAR_CREDENTIALS_ROW = "settings-clear-credentials-row"
    const val RUN_LOG_ROW = "settings-run-log-row"
    const val VERSION_ROW = "settings-version-row"
    const val NOTIFY_CARD = "settings-notify-card"
    const val BRAND_GROUP = "settings-brand-group"
}

/**
 * 设置：通知预览和手机后台设置都从这里进。
 * 通知权限、电池优化没开时，直接把入口放在这一页，不用回主页找。
 */
@Composable
fun SettingsScreen(
    permissions: DutyPermissionState,
    onBack: () -> Unit,
    onOpenNotificationPreview: () -> Unit,
    onOpenBackgroundSetup: () -> Unit,
    onFixNotifications: () -> Unit,
    onFixBattery: () -> Unit,
    onClearAllCredentials: () -> Unit = {},
    onOpenRunLog: (() -> Unit)? = null,
    isTrial: Boolean = false,
    versionName: String = BuildConfig.VERSION_NAME,
    onSecretExport: () -> Unit = {},
    bookingCap: BookingCap = BookingCap.Default,
    onBookingCapChange: (BookingCap) -> Unit = {},
    bookingPreference: BookingPreference = BookingPreference.Default,
    onOpenBookingPreference: () -> Unit = {},
) {
    var confirmClear by remember { mutableStateOf(false) }
    var editingCap by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = "设置",
            subtitle = if (isTrial) "测试版" else null,
            onBack = onBack,
        )

        GroupCard {
            BookingPreferenceEntryRow(
                preference = bookingPreference,
                onClick = onOpenBookingPreference,
            )
            RowDivider()
            SettingsValueRow(
                text = "抢场上限",
                value = bookingCap.displayText(),
                tag = SettingsTags.CAP_ROW,
                onClick = { editingCap = true },
            )
            RowDivider()
            if (onOpenRunLog != null) {
                SettingsRow(
                    text = "运行日志",
                    tag = SettingsTags.RUN_LOG_ROW,
                    onClick = onOpenRunLog,
                )
                RowDivider()
            }
            SettingsRow(
                text = "17:50 提醒预览",
                tag = SettingsTags.NOTIFY_ROW,
                onClick = onOpenNotificationPreview,
            )
            RowDivider()
            SettingsRow(
                text = "手机后台设置",
                tag = SettingsTags.BACKGROUND_ROW,
                onClick = onOpenBackgroundSetup,
            )
        }

        if (permissions.needsAttention) {
            GroupHead("需要处理")
            GroupCard {
                if (!permissions.notificationsEnabled) {
                    PermissionRow("通知权限没开", "去开启", onFixNotifications)
                    if (!permissions.ignoringBatteryOptimizations) RowDivider()
                }
                if (!permissions.ignoringBatteryOptimizations) {
                    PermissionRow("电池优化还开着", "去关闭", onFixBattery)
                }
            }
        }

        GroupHead("安全")
        GroupCard {
            SettingsRow(
                text = "清掉所有凭证",
                tag = SettingsTags.CLEAR_CREDENTIALS_ROW,
                onClick = { confirmClear = true },
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "手机丢了，这台上的账号会被看到。清掉后所有账号、密码和登录凭证都会删除，需要重新登录。",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(18.dp))
        Text(
            text = "通知里不会出现密码和学号。在系统里强行停止 App 后，闹钟会被取消，直到再次打开。",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "学校网关只支持明文 HTTP，只在校园网或可信网络里使用。",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(18.dp))
        GroupHead("关于")
        GroupCard {
            VersionRow(versionName = versionName, onSecretExport = onSecretExport)
        }
        Spacer(Modifier.height(32.dp))
    }

    if (confirmClear) {
        ClearCredentialsDialog(
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                onClearAllCredentials()
            },
        )
    }

    if (editingCap) {
        BookingCapDialog(
            current = bookingCap,
            onDismiss = { editingCap = false },
            onConfirm = {
                editingCap = false
                onBookingCapChange(it)
            },
        )
    }
}

@Composable
private fun ClearCredentialsDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Surface)
                .padding(20.dp),
        ) {
            Text(
                text = "清掉所有凭证？",
                color = AppColors.Ink,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "所有账号、本机保存的密码和登录凭证都会删除，删除后不能恢复，需要重新登录。",
                color = AppColors.Ink2,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    text = "再想想",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                DangerButton(
                    text = "清掉",
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * 版本行：正式版和测试版都藏了「连续点 7 次导出日志」。
 * 两次点击间隔超过 3 秒就重新计数，避免平时随手点攒出误触。
 */
@Composable
private fun VersionRow(versionName: String, onSecretExport: () -> Unit) {
    var taps by remember { mutableStateOf(0) }
    var lastTapAt by remember { mutableStateOf(0L) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(SettingsTags.VERSION_ROW)
            .clickable(role = Role.Button) {
                val now = SystemClock.uptimeMillis()
                taps = if (now - lastTapAt <= TAP_WINDOW_MILLIS) taps + 1 else 1
                lastTapAt = now
                if (taps >= SECRET_TAPS) {
                    taps = 0
                    onSecretExport()
                }
            }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "版本 $versionName",
            modifier = Modifier.weight(1f),
            color = AppColors.Ink,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            maxLines = 1,
        )
    }
}

private const val SECRET_TAPS = 7
private const val TAP_WINDOW_MILLIS = 3_000L

@Composable
private fun SettingsRow(text: String, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            color = AppColors.Ink,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            maxLines = 1,
        )
        ChevronRight()
    }
}

/** 带当前值的一行：左边是设置名，右边显示现在是什么，点开去改。 */
@Composable
private fun SettingsValueRow(text: String, value: String, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
            .semantics { contentDescription = "$text，$value" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            color = AppColors.Ink,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            maxLines = 1,
        )
        Text(
            text = value,
            color = AppColors.Ink2,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(2.dp))
        ChevronRight()
    }
}

/** 17:50 提醒长什么样：正常一条，出问题时点名一条。 */
@Composable
fun NotificationPreviewScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(title = "17:50 提醒", onBack = onBack)

        NotificationCard(
            title = "正在值守中，等待开场",
            body = "5 个账号可用 · 网络正常 · 电量 62%",
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "有账号要重登时，会点名：",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
        )
        NotificationCard(
            title = "正在值守中，等待开场",
            body = "4 个账号可用 · 网络正常 · 电量 62%",
            detail = "需要重登：小周",
        )

        Spacer(Modifier.height(18.dp))
        Text(
            text = "通知里不会出现密码和学号。",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun NotificationCard(title: String, body: String, detail: String? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.Surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColors.Green),
                contentAlignment = Alignment.Center,
            ) {
                BellIcon()
            }
            Spacer(Modifier.width(9.dp))
            Text(
                text = "抢场值守",
                modifier = Modifier.weight(1f),
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Text(
                text = "现在",
                color = AppColors.Ink2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            color = AppColors.Ink,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = body,
            color = AppColors.Ink2,
            fontSize = 14.sp,
            lineHeight = 22.sp,
        )
        detail?.let {
            Text(
                text = it,
                color = AppColors.Alert,
                fontSize = 14.sp,
                lineHeight = 22.sp,
            )
        }
    }
}

@Composable
private fun BellIcon() {
    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
        val stroke = 1.6.dp.toPx()
        val w = size.width
        val h = size.height
        val bell = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.2f, h * 0.66f)
            lineTo(w * 0.28f, h * 0.58f)
            lineTo(w * 0.28f, h * 0.42f)
            cubicTo(w * 0.28f, h * 0.2f, w * 0.72f, h * 0.2f, w * 0.72f, h * 0.42f)
            lineTo(w * 0.72f, h * 0.58f)
            lineTo(w * 0.8f, h * 0.66f)
            close()
        }
        drawPath(bell, color = Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.42f, h * 0.76f),
            end = androidx.compose.ui.geometry.Offset(w * 0.58f, h * 0.76f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
    }
}

/**
 * 手机后台设置：按品牌给出可照着点的步骤。厂商开关没有公开 API，
 * 只能写清路径，再提供「打开应用设置」直接跳过去。
 */
@Composable
fun BackgroundSetupScreen(
    onBack: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    val detected = remember {
        OemBackgroundGuide.detect(Build.MANUFACTURER, Build.BRAND)
    }
    var brandName by rememberSaveable { mutableStateOf(detected.name) }
    val brand = runCatching { PhoneBrand.valueOf(brandName) }.getOrDefault(detected)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(title = "手机后台设置", onBack = onBack)

        GroupHead("手机牌子")
        GroupCard {
            PhoneBrand.entries.forEachIndexed { index, entry ->
                if (index > 0) RowDivider()
                BrandRow(
                    brand = entry,
                    selected = entry == brand,
                    onClick = { brandName = entry.name },
                )
            }
        }

        GroupHead("${brand.label} 上这么设")
        GroupCard {
            OemBackgroundGuide.steps(brand).forEachIndexed { index, step ->
                if (index > 0) RowDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(AppColors.GreenSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${index + 1}",
                            color = AppColors.Green,
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = step,
                        modifier = Modifier.weight(1f),
                        color = AppColors.Ink,
                        fontSize = 16.sp,
                        lineHeight = 25.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        PrimaryButton(text = "打开应用设置", onClick = onOpenAppSettings)
        Spacer(Modifier.height(12.dp))
        Text(
            text = "不设的话，锁屏久了可能被系统清掉。",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun BrandRow(brand: PhoneBrand, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics {
                stateDescription = if (selected) "已选" else "未选"
            }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = brand.label,
            modifier = Modifier.weight(1f),
            color = AppColors.Ink,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (selected) AppColors.Green else AppColors.Ink3, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(AppColors.Green))
            }
        }
    }
}
