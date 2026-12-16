package cn.edu.swun.badminton.duty

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import cn.edu.swun.badminton.MainActivity
import cn.edu.swun.badminton.R

/**
 * 17:50 的前台服务通知就是提醒本身：高重要性渠道、常驻，
 * 正文带「N 个账号可用 · 网络 · 电量」，有失效账号时补一行点名。
 */
object DutyNotifications {
    const val CHANNEL_ID = "duty_watch"
    const val NOTIFICATION_ID = 1750

    /** 抢满收工的结果通知：前台状态收掉以后还留在通知栏，可以划掉。 */
    const val RESULT_NOTIFICATION_ID = 1751

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "值守提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "每天 17:50 提醒今晚值守是否就绪"
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    /** [ongoing] 为 true 时是前台值守的常驻通知；结果通知传 false，用户可以划掉。 */
    fun build(
        context: Context,
        text: DutyNotificationText,
        ongoing: Boolean = true,
    ): Notification {
        val open = PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val big = text.detail?.let { "${text.body}\n$it" } ?: text.body
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_duty_notification)
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
    }

    private const val REQUEST_OPEN = 1001
}
