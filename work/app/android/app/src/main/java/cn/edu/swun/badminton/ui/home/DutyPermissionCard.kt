package cn.edu.swun.badminton.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.swun.badminton.duty.DutyPermissionState
import cn.edu.swun.badminton.ui.components.PermissionRow
import cn.edu.swun.badminton.ui.theme.AppColors

/**
 * 通知权限 / 电池优化没开时的提示。放在四块卡下方，不改四块卡的高度。
 */
@Composable
fun DutyPermissionCard(
    permissions: DutyPermissionState,
    device: HomeDevice = HomeDevice(),
    dayChanged: Boolean = false,
    onFixNotifications: () -> Unit = {},
    onFixBattery: () -> Unit = {},
    onFixPowerSave: () -> Unit = {},
) {
    if (!permissions.needsAttention && !device.hasWarning && !dayChanged) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = "值守可能被系统拦下",
            color = AppColors.Alert,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.heightIn(min = 4.dp))

        if (!permissions.notificationsEnabled) {
            PermissionRow(
                text = "通知权限没开，17:50 的提醒不会出现",
                action = "去开启",
                onClick = onFixNotifications,
                minHeight = 44.dp,
                horizontalPadding = 0.dp,
                titleSize = 14.sp,
                titleLineHeight = 21.sp,
            )
        }
        if (!permissions.ignoringBatteryOptimizations) {
            PermissionRow(
                text = "电池优化还开着，锁屏后可能不跑",
                action = "去关闭",
                onClick = onFixBattery,
                minHeight = 44.dp,
                horizontalPadding = 0.dp,
                titleSize = 14.sp,
                titleLineHeight = 21.sp,
            )
        }
        if (device.powerSave) {
            PermissionRow(
                text = "省电模式开着，锁屏后可能不跑",
                action = "去关闭",
                onClick = onFixPowerSave,
                minHeight = 44.dp,
                horizontalPadding = 0.dp,
                titleSize = 14.sp,
                titleLineHeight = 21.sp,
            )
        }
        if (device.batteryLow) {
            Text(
                text = "电量 ${device.batteryPercent}%，可能撑不到 18:00",
                color = AppColors.Alert,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
        }
        if (!device.zoneIsSchool) {
            Text(
                text = "手机时区不是北京时间，提醒和倒计时按学校时间算",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
            )
        }
        if (dayChanged) {
            Text(
                text = "已跨天，按新的一天重新算",
                color = AppColors.Ink2,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
            )
        }

        Text(
            text = "在系统里强行停止 App 后，闹钟会被取消，直到再次打开。",
            color = AppColors.Ink2,
            fontSize = 13.sp,
            lineHeight = 19.5.sp,
        )
    }
}
