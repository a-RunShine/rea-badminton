package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.RunLog
import cn.edu.swun.badminton.engine.TargetDate
import cn.edu.swun.badminton.security.Redactor
import cn.edu.swun.badminton.security.SafeLog
import java.io.File
import java.time.Instant

/**
 * 值守运行日志的落盘实现：每行追加到 `filesDir/duty-logs/duty-YYYY-MM-DD.log`，
 * 同时写一条 logcat（tag=DutyRun），连着 USB 时能实时看。
 *
 * 行内容来自 [RunLogFormat][cn.edu.swun.badminton.engine.RunLogFormat]，本来就不带
 * token、学号、密码；落盘前再过一遍 [Redactor] 兜底。只保留最近 [DutyLogStorage.KEEP_DAYS] 天。
 * 任何写入失败都吞掉：查场和下单不能因为日志写不进去而中断。
 */
class DutyRunFileLog(
    private val dir: File,
    private val clock: EngineClock,
) : RunLog {

    init {
        runCatching {
            synchronized(LOCK) {
                dir.mkdirs()
                prune(clock.nowMillis())
            }
        }
    }

    override fun write(line: String) {
        val safe = Redactor.redact(line)
        runCatching { SafeLog.i(TAG, safe) }
        runCatching {
            synchronized(LOCK) {
                File(dir, fileName(clock.nowMillis())).appendText(safe + "\n")
            }
        }
    }

    /** 按文件名里的日期删掉过期日志；一天一个文件，最多 7 个。调用方负责持锁。 */
    private fun prune(nowMillis: Long) {
        // 含今天共 7 天：today-6 … today。
        val cutoff = dateString(nowMillis - (DutyLogStorage.KEEP_DAYS - 1) * DAY_MILLIS)
        dir.listFiles()?.forEach { file ->
            val date = DutyLogStorage.dateOf(file)?.toString() ?: return@forEach
            if (date < cutoff) file.delete()
        }
    }

    private fun fileName(nowMillis: Long): String =
        DutyLogStorage.fileName(localDate(nowMillis))

    private fun dateString(nowMillis: Long): String = localDate(nowMillis).toString()

    private fun localDate(nowMillis: Long) =
        Instant.ofEpochMilli(nowMillis).atZone(TargetDate.schoolZone).toLocalDate()

    private companion object {
        const val TAG = "DutyRun"
        const val DAY_MILLIS = 86_400_000L

        /** 跨实例互斥：落盘要跨服务实例互斥（同一进程）。 */
        val LOCK = Any()
    }
}
