package cn.edu.swun.badminton.duty

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import cn.edu.swun.badminton.BadmintonApplication
import cn.edu.swun.badminton.data.AppContainer
import cn.edu.swun.badminton.security.SafeLog
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 三段闹钟拉起的值守前台服务（#35）：17:50 ~ 18:05 期间保持常驻。
 *
 * - 闹钟带阶段进来时直接投递给状态机 `wakeup(stage)`；无阶段（老闹钟残留、
 *   开关补跑、进程被杀后 sticky 重启）按当前时间 `wakeupAt(now)` 接续。
 * - 不再有单实例运行锁：后到的高阶段闹钟直接推进状态机，不静默退出。
 * - 状态机回到 `Idle`（用户关开关 / 出错）或 `Finished`（收工）时，
 *   自动释放唤醒锁、收掉常驻通知并 `stopSelf()`；抢满收工的结果通知单独保留。
 * - 收尾时按开关状态重排明天的三段闹钟（开关还开着才排）。
 */
class DutyForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var container: AppContainer
    private val foreground = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        container = (application as BadmintonApplication).container
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val stage = parseStage(intent?.getStringExtra(EXTRA_STAGE))
        ensureForeground()
        scope.launch {
            runCatching {
                if (stage != null) {
                    container.dutyCoordinator.wakeup(stage)
                } else {
                    container.dutyCoordinator.wakeupAt(System.currentTimeMillis())
                }
            }.onFailure { SafeLog.e(TAG, "duty wakeup failed", it) }
        }
        return START_STICKY
    }

    private fun ensureForeground() {
        if (!foreground.compareAndSet(false, true)) return
        DutyNotifications.ensureChannel(this)
        startForegroundWith("正在检查账号…")
        // 前台服务本身不持有唤醒锁，屏幕一黑协程的等待会跟着 deep sleep 一起停，
        // 17:50~18:05 必须让 CPU 保持醒着，靠 17:58 / 17:59:50 闹钟接力也需要它。
        acquireWakeLock()
        scope.launch {
            var seenActive = false
            container.dutyCoordinator.state.collect { state ->
                if (state != DutyState.Idle) seenActive = true
                if (shouldStop(state, seenActive)) finishAndStop()
            }
        }
    }

    private fun finishAndStop() {
        if (!stopping.compareAndSet(false, true)) return
        scope.launch {
            // 先排明天，再收掉前台状态；即使协程被取消也能排上。
            runCatching { container.dutySwitch.sync() }
            val result = runCatching { container.lastDutyNotice }.getOrNull()
                ?.takeIf { it.stage == DutyNoticeStage.CAP_REACHED }
                ?.let(DutyNotificationTexts::of)
            runCatching {
                withContext(Dispatchers.Main) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    result?.let(::postResult)
                    stopSelf()
                }
            }
            releaseWakeLock()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        foreground.set(false)
        stopping.set(false)
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java) ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MILLIS)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun startForegroundWith(body: String) {
        val notification = DutyNotifications.build(
            this,
            DutyNotificationText(DutyNotificationTexts.TITLE, body, null),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                DutyNotifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(DutyNotifications.NOTIFICATION_ID, notification)
        }
    }

    /** 收工后的结果通知：不常驻，用户看完可以划掉。 */
    private fun postResult(text: DutyNotificationText) {
        runCatching {
            NotificationManagerCompat.from(this).notify(
                DutyNotifications.RESULT_NOTIFICATION_ID,
                DutyNotifications.build(this, text, ongoing = false),
            )
        }
    }

    companion object {
        const val TAG = "DutyService"
        const val EXTRA_STAGE = DutyAlarmScheduler.EXTRA_STAGE
        private const val WAKE_LOCK_TAG = "badminton:duty"
        private const val WAKE_LOCK_TIMEOUT_MILLIS = 25 * 60 * 1000L

        fun intentFor(context: Context, stage: DutyWakeStage?): Intent =
            Intent(context, DutyForegroundService::class.java).also { intent ->
                if (stage != null) {
                    intent.putExtra(EXTRA_STAGE, DutyAlarmScheduler.stageWireName(stage))
                }
            }

        /** 阶段名透传：对不上就按无阶段处理，由服务按当前时间补跑。 */
        fun parseStage(name: String?): DutyWakeStage? = DutyAlarmScheduler.stageOf(name)

        /**
         * 状态机回到空闲（关开关/出错）或收工时收掉服务。
         * [seenActive] 挡掉启动瞬间初始 Idle 的那一次，避免刚拉起就自杀。
         */
        fun shouldStop(state: DutyState, seenActive: Boolean): Boolean = when (state) {
            DutyState.Finished -> true
            DutyState.Idle -> seenActive
            else -> false
        }
    }
}
