package cn.edu.swun.badminton.duty

import android.content.Context

/**
 * 最近一次主流程的运行记录，以及每晚的一句话结果。
 * 只存日期、时间戳和一句原因，不写账号、token、密码。
 */
class DutyRunLog(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("duty_runs", Context.MODE_PRIVATE)

    fun markMainStarted(date: String, at: Long) {
        prefs.edit()
            .putString(KEY_MAIN_STARTED_DATE, date)
            .putLong(KEY_MAIN_STARTED_AT, at)
            .apply()
    }

    fun markMainCompleted(date: String, at: Long, summary: String) {
        prefs.edit()
            .putString(KEY_MAIN_COMPLETED_DATE, date)
            .putLong(KEY_MAIN_COMPLETED_AT, at)
            .putString(KEY_MAIN_SUMMARY, summary)
            .apply()
    }

    fun mainCompletedDate(): String? = prefs.getString(KEY_MAIN_COMPLETED_DATE, null)

    /**
     * 记下某一天（场次所在的日期）的结果原因；正常跑完传 null，清掉旧原因。
     * 只保留最近 [MAX_OUTCOMES] 天，历史页够用，也不会让 prefs 越积越大。
     */
    fun recordNightOutcome(date: String, reason: String?) {
        val edit = prefs.edit()
        val existing = prefs.all.keys.filter { it.startsWith(KEY_OUTCOME_PREFIX) }
        (existing + KEY_OUTCOME_PREFIX + date)
            .sorted()
            .dropLast(MAX_OUTCOMES)
            .forEach { edit.remove(it) }
        if (reason.isNullOrBlank()) {
            edit.remove(KEY_OUTCOME_PREFIX + date)
        } else {
            edit.putString(KEY_OUTCOME_PREFIX + date, reason)
        }
        edit.apply()
    }

    fun outcomeReason(date: String): String? =
        prefs.getString(KEY_OUTCOME_PREFIX + date, null)

    fun lastSummary(): String? = prefs.getString(KEY_MAIN_SUMMARY, null)

    private companion object {
        const val KEY_OUTCOME_PREFIX = "outcome."
        const val MAX_OUTCOMES = 30
        const val KEY_MAIN_STARTED_DATE = "main_started_date"
        const val KEY_MAIN_STARTED_AT = "main_started_at"
        const val KEY_MAIN_COMPLETED_DATE = "main_completed_date"
        const val KEY_MAIN_COMPLETED_AT = "main_completed_at"
        const val KEY_MAIN_SUMMARY = "main_summary"
    }
}

/**
 * 状态机用的线上写入器：把开始/收工/异常三个写入点落到 [DutyRunLog]。
 * 和状态机同包，单测用 [DutyRunRecorder.Noop] 或假实现代替。
 */
class DutyRunLogRecorder(private val log: DutyRunLog) : DutyRunRecorder {
    override fun onMainStarted(dutyDate: String, atMillis: Long) {
        log.markMainStarted(dutyDate, atMillis)
    }

    override fun onMainCompleted(dutyDate: String, atMillis: Long, summary: String) {
        log.markMainCompleted(dutyDate, atMillis, summary)
    }

    override fun onNightOutcome(sessionDate: String, reason: String?) {
        log.recordNightOutcome(sessionDate, reason)
    }
}
