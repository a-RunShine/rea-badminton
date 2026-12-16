package cn.edu.swun.badminton.duty

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.edu.swun.badminton.BadmintonApplication
import cn.edu.swun.badminton.security.SafeLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 开机、App 更新、时区/时间变化后重新排闹钟。
 *
 * Android 15+ 不允许开机时直接拉起 dataSync 前台服务，所以这里只重排，不启动服务。
 */
class DutyRescheduleReceiver : BroadcastReceiver() {

    private companion object {
        const val TAG = "DutyReschedule"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!DutyReschedule.shouldReschedule(intent.action)) return
        val application = context.applicationContext as? BadmintonApplication ?: return
        val pending = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                runCatching { application.container.dutySwitch.sync() }
                    .onFailure { SafeLog.e(TAG, "duty reschedule failed", it) }
            } finally {
                pending.finish()
            }
        }
    }
}
