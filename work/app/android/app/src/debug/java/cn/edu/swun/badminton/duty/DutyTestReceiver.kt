package cn.edu.swun.badminton.duty

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import cn.edu.swun.badminton.BadmintonApplication

/**
 * 仅 debug 包可用的验收入口：
 *
 * ```sh
 * adb shell am broadcast -a cn.edu.swun.badminton.action.TEST_DUTY_ALARM_IN \
 *   --ei seconds 60 -p cn.edu.swun.badminton
 * adb shell am broadcast -a cn.edu.swun.badminton.action.TEST_DUTY_RUN_NOW -p cn.edu.swun.badminton
 * ```
 *
 * 第一个走真实的 `setAlarmClock` → DutyAlarmReceiver → 前台服务链路；
 * 第二个直接拉起前台服务。release 包不包含这个 receiver。
 */
class DutyTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val application = context.applicationContext as? BadmintonApplication ?: return
        when (intent.action) {
            ACTION_ALARM_IN -> {
                val seconds = intent.getIntExtra("seconds", 60).coerceAtLeast(1)
                application.container.dutyAlarmScheduler.scheduleOneShot(
                    System.currentTimeMillis() + seconds * 1_000L,
                )
            }
            ACTION_RUN_NOW -> {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DutyForegroundService::class.java),
                )
            }
        }
    }

    private companion object {
        const val ACTION_ALARM_IN = "cn.edu.swun.badminton.action.TEST_DUTY_ALARM_IN"
        const val ACTION_RUN_NOW = "cn.edu.swun.badminton.action.TEST_DUTY_RUN_NOW"
    }
}
