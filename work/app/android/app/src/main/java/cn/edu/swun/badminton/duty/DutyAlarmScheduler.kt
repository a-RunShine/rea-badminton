package cn.edu.swun.badminton.duty

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import cn.edu.swun.badminton.MainActivity

/**
 * 每天 17:50 / 17:58 / 17:59:50 的三段精确闹钟（#35）。
 *
 * - 每段独立 PendingIntent（独立 requestCode + 阶段标识），用 `setAlarmClock`，
 *   失败退到 `setAndAllowWhileIdle`。
 * - 打开开关、服务收工后重排、开机/更新/改时间同步时：排好今晚尚未到达的
 *   后续闹钟 + 明天完整的三段闹钟；今晚已过 18:05 则只排明天。
 * - 关开关时 [cancel] 同时撤掉今晚剩余与明天闹钟；收工时经由
 *   [cancelRemaining] 只撤今晚剩余，再由开关同步排好明天。
 *
 * 纯时间规划在 [DutySchedule]（单测覆盖），这里只做 AlarmManager 装配。
 */
class DutyAlarmScheduler(
    private val context: Context,
    private val offsetMillis: () -> Long = { 0L },
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : DutyAlarmPort {

    override fun schedule() {
        scheduleAt(nowMillis())
    }

    /** 按当前时间排好今晚剩余 + 明天三段；调试与单测可传入指定时刻。 */
    fun scheduleAt(now: Long = nowMillis()) {
        val offset = runCatching { offsetMillis() }.getOrDefault(0L)
        val upcoming = DutySchedule.upcomingTonight(now, offset)
        val tomorrow = DutySchedule.tomorrowStages(now, offset)
        upcoming.forEach { (stage, triggerAt) -> setExact(stage, triggerAt, tonightCode(stage)) }
        tomorrow.forEach { (stage, triggerAt) -> setExact(stage, triggerAt, tomorrowCode(stage)) }
    }

    /**
     * 调试入口（debug 包的“几秒后响铃”）：在指定时刻拉起一次初检，
     * 不排整套三段闹钟。
     */
    fun scheduleOneShot(triggerAtMillis: Long) {
        setExact(DutyWakeStage.Initial, triggerAtMillis, tonightCode(DutyWakeStage.Initial))
    }

    override fun runNow() {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DutyForegroundService::class.java),
            )
        }
    }

    /** 关开关：同时撤掉今晚剩余、明天闹钟与历史单闹钟残留。 */
    override fun cancel() {
        cancelCodes(ALL_CODES + LEGACY_REQUEST_ALARM)
    }

    /**
     * 状态机收工 / 关开关停状态机时撤掉今晚尚未触发的剩余闹钟。
     * 已经响过的取消是空操作；明天的闹钟不动，由开关同步决定。
     */
    fun cancelRemaining(now: Long = nowMillis()) {
        val offset = runCatching { offsetMillis() }.getOrDefault(0L)
        val remaining = DutySchedule.upcomingTonight(now, offset).map { (stage, _) ->
            tonightCode(stage)
        }
        // 今晚三段都取消一遍最稳：响过的本来就是空操作，还兜住时钟回拨。
        cancelCodes((remaining + TONIGHT_CODES).toSet().toList())
    }

    private fun setExact(stage: DutyWakeStage, triggerAtMillis: Long, requestCode: Int) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = stageOperation(requestCode, stage)
        val show = PendingIntent.getActivity(
            context,
            REQUEST_SHOW,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAtMillis, show),
                operation,
            )
        }.onFailure {
            runCatching {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    operation,
                )
            }
        }
    }

    private fun stageOperation(requestCode: Int, stage: DutyWakeStage): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, DutyAlarmReceiver::class.java)
                .setAction(ACTION_DUTY_ALARM)
                .putExtra(EXTRA_STAGE, stageWireName(stage)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * 按 requestCode 逐个撤销闹钟：已经响过的是空操作，不会误伤明天的三段；
     * 收工时把今晚三段全取消一遍，还能兜住时钟回拨导致“已响”判断失准的情况。
     */
    private fun cancelCodes(codes: List<Int>) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        codes.forEach { code ->
            val operation = PendingIntent.getBroadcast(
                context,
                code,
                Intent(context, DutyAlarmReceiver::class.java)
                    .setAction(ACTION_DUTY_ALARM),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            alarmManager?.cancel(operation)
            operation.cancel()
        }
    }

    companion object {
        const val ACTION_DUTY_ALARM = "cn.edu.swun.badminton.action.DUTY_ALARM"
        const val EXTRA_STAGE = "extra_duty_stage"

        // 通知权限检查里也要用同一个 requestCode 打开设置。
        private const val REQUEST_SHOW = 1751

        /** 历史单闹钟残留（#35 之前只排 17:50）：排新闹钟时顺手清掉。 */
        private const val LEGACY_REQUEST_ALARM = 1750

        private const val TONIGHT_INITIAL = 17501
        private const val TONIGHT_RECHECK = 17502
        private const val TONIGHT_BOOKING = 17503
        private const val TOMORROW_INITIAL = 17601
        private const val TOMORROW_RECHECK = 17602
        private const val TOMORROW_BOOKING = 17603

        private val TONIGHT_CODES = listOf(TONIGHT_INITIAL, TONIGHT_RECHECK, TONIGHT_BOOKING)
        private val ALL_CODES = TONIGHT_CODES +
            listOf(TOMORROW_INITIAL, TOMORROW_RECHECK, TOMORROW_BOOKING)

        fun stageOf(name: String?): DutyWakeStage? = when (name?.uppercase()) {
            "INITIAL" -> DutyWakeStage.Initial
            "RECHECK" -> DutyWakeStage.Recheck
            "BOOKING" -> DutyWakeStage.Booking
            else -> null
        }

        fun stageWireName(stage: DutyWakeStage): String = stage.name.uppercase()

        private fun tonightCode(stage: DutyWakeStage): Int = when (stage) {
            DutyWakeStage.Initial -> TONIGHT_INITIAL
            DutyWakeStage.Recheck -> TONIGHT_RECHECK
            DutyWakeStage.Booking -> TONIGHT_BOOKING
        }

        private fun tomorrowCode(stage: DutyWakeStage): Int = when (stage) {
            DutyWakeStage.Initial -> TOMORROW_INITIAL
            DutyWakeStage.Recheck -> TOMORROW_RECHECK
            DutyWakeStage.Booking -> TOMORROW_BOOKING
        }
    }
}
