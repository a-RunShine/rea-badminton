package cn.edu.swun.badminton.duty

import android.content.Context
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat

/**
 * 值守能不能按闹钟跑起来，界面需要提示的两项系统设置。
 * 只读状态；跳转设置页由界面层做。
 */
data class DutyPermissionState(
    val notificationsEnabled: Boolean,
    val ignoringBatteryOptimizations: Boolean,
) {
    val needsAttention: Boolean
        get() = !notificationsEnabled || !ignoringBatteryOptimizations
}

object DutyPermissions {
    fun read(context: Context): DutyPermissionState {
        val notifications = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)

        val power = context.getSystemService(PowerManager::class.java)
        val ignoring = runCatching {
            power?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        }.getOrDefault(false)

        return DutyPermissionState(
            notificationsEnabled = notifications,
            ignoringBatteryOptimizations = ignoring,
        )
    }
}
