package cn.edu.swun.badminton.engine

import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * 值守运行日志的接缝。引擎只负责把“这一拍查了什么、这一单结果如何”
 * 写成一行，落到哪里由外层决定（前台服务里写手机文件，测试里收集起来）。
 *
 * 行里只放账号显示名、片区名、场次时间、结果和耗时；不放 token、学号、密码。
 */
fun interface RunLog {
    fun write(line: String)

    companion object {
        /** 不需要日志的调用方（界面里的查场循环）用这个，避免处处判空。 */
        val NONE: RunLog = RunLog { }
    }
}

/** 日志行的固定格式，单测直接断言字符串。 */
object RunLogFormat {
    private val clockFormat = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val whitespace = Regex("\\s+")
    private const val MAX_MESSAGE = 60

    fun time(nowMillis: Long): String =
        Instant.ofEpochMilli(nowMillis).atZone(TargetDate.schoolZone).format(clockFormat)

    fun rule(nowMillis: Long, accountName: String, result: ApiResult<BookingRule>): String =
        "${time(nowMillis)} rule acc=${label(accountName)} " + when (result) {
            is ApiResult.Success -> "max=${result.value.maxSessions}"
            is ApiResult.Failure -> "fail=${result.kind} status=${result.httpStatus}"
        }

    fun query(
        nowMillis: Long,
        accountName: String,
        fieldName: String,
        result: ApiResult<List<VenueSession>>,
    ): String = "${time(nowMillis)} query acc=${label(accountName)} field=$fieldName " + when (result) {
        // 总数之外单独记“18–22 点窗口里现在真的能订几场”，复盘时才知道是没看见还是都满了。
        is ApiResult.Success ->
            "seen=${result.value.size} bookable=${result.value.count { it.isBookable && it.isInWindow }}"
        is ApiResult.Failure -> "fail=${result.kind} status=${result.httpStatus}"
    }

    fun beatSkipped(nowMillis: Long, accountName: String, reason: String): String =
        "${time(nowMillis)} beat skip acc=${label(accountName)} because=$reason"

    fun round(nowMillis: Long, idle: Int, assigned: Int, candidates: Int): String =
        "${time(nowMillis)} round idle=$idle assigned=$assigned candidates=$candidates"

    /** 时间线事件（拉起、17:58 复查、收工……），和查场/下单行共用时间戳格式。 */
    fun event(nowMillis: Long, name: String, detail: String): String {
        val suffix = detail.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        return "${time(nowMillis)} evt $name$suffix"
    }

    fun submit(
        nowMillis: Long,
        accountName: String,
        block: List<VenueSession>,
        outcome: ReserveOutcome,
        costMillis: Long,
    ): String {
        val times = block.sortedBy { it.startMinutes }.joinToString(",") { it.startTime.take(5) }
        val court = block.firstOrNull()?.placeName.orEmpty()
        return "${time(nowMillis)} book acc=${label(accountName)} block=$times court=$court " +
            "result=${outcomeLabel(outcome)} cost=${costMillis}ms"
    }

    /** 提交本身抛异常（不是学校拒绝）：也要留一行，否则这一单像没发生过。 */
    fun submitError(
        nowMillis: Long,
        accountName: String,
        block: List<VenueSession>,
        errorType: String,
        costMillis: Long,
    ): String {
        val times = block.sortedBy { it.startMinutes }.joinToString(",") { it.startTime.take(5) }
        return "${time(nowMillis)} book acc=${label(accountName)} block=$times " +
            "result=ERROR(${errorType}) cost=${costMillis}ms"
    }

    private fun outcomeLabel(outcome: ReserveOutcome): String = when (outcome) {
        is ReserveOutcome.Booked -> "BOOKED"
        is ReserveOutcome.Rejected -> "REJECTED" + (outcome.message?.let { " msg=${short(it)}" } ?: "")
        ReserveOutcome.Throttled -> "THROTTLED"
        ReserveOutcome.Transient -> "TRANSIENT"
        ReserveOutcome.Retired -> "RETIRED"
        ReserveOutcome.DailyLimitReached -> "DAILY_LIMIT"
        ReserveOutcome.AuthExpired -> "AUTH_EXPIRED"
    }

    /** 学校文案原样进日志，先压掉换行、截断，避免一行日志被撑爆。 */
    private fun short(message: String): String =
        message.replace(whitespace, " ").trim().take(MAX_MESSAGE)

    private fun label(name: String): String = name.ifBlank { "账号" }
}
