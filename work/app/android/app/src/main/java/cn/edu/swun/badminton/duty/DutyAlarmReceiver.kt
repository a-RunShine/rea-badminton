package cn.edu.swun.badminton.duty

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import cn.edu.swun.badminton.BadmintonApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 三段闹钟到了：按阶段拉起值守前台服务（#35）。
 *
 * 闹钟 Intent 里带阶段标识（INITIAL / RECHECK / BOOKING），原样透传给
 * 前台服务，由服务投递给状态机 `wakeup(stage)`。无阶段的老闹钟残留按
 * 当前时间补跑（服务内 `wakeupAt(now)`）。
 *
 * 闹钟可能在用户关掉值守之后才送达（撤销和送达撞在一起），
 * 所以先按持久化状态确认一次，关着就不启动服务。
 */
class DutyAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DutyAlarmScheduler.ACTION_DUTY_ALARM) return
        val application = context.applicationContext as? BadmintonApplication ?: return
        val stage = DutyAlarmScheduler.stageOf(
            intent.getStringExtra(DutyAlarmScheduler.EXTRA_STAGE),
        )
        val pending = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val on = runCatching {
                    application.container.dutyStore.observe().first()
                }.getOrDefault(false)
                if (!on) return@launch
                ContextCompat.startForegroundService(
                    context,
                    DutyForegroundService.intentFor(context, stage),
                )
            } finally {
                pending.finish()
            }
        }
    }
}
