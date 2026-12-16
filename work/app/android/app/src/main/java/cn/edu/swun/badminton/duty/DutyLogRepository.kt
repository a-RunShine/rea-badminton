package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.SystemEngineClock
import cn.edu.swun.badminton.engine.TargetDate
import java.io.File
import java.time.LocalDate

/**
 * 值守日志的五类行。前缀判定，未知前缀归到 [OTHER]，只在「全部」里出现。
 * 现有的 `rule`（登录预检）行不属于这五类，也落在 [OTHER]；它仍会显示在全部明细里。
 */
enum class LogLineType {
    QUERY,
    BEAT_SKIP,
    ROUND,
    BOOK,
    EVENT,
    OTHER,
}

/**
 * 日志里的一行。界面只认时间、类型和原始文本，不关心文件怎么分行。
 */
data class LogLine(
    val time: String,
    val type: LogLineType,
    val text: String,
) {
    /** 去掉时间戳后的正文；没有时间戳时原样返回。 */
    val message: String
        get() = if (time.isBlank()) text else text.removePrefix(time).trimStart()

    /** 筛选里的「异常」：请求失败、提交抛异常、或任何非成交的提交结果。 */
    val isAbnormal: Boolean
        get() = text.contains("fail=") ||
            text.contains("result=ERROR") ||
            NON_BOOKED_RESULT.containsMatchIn(text)

    /** 筛选里的「空轮」：这一轮有候选，但一个账号都没分到单。 */
    val isEmptyRound: Boolean
        get() = type == LogLineType.ROUND && ZERO_ASSIGNED.containsMatchIn(text)

    /** 这次查场看见的可订场次数；不是查场行或没有该字段时为 null。 */
    val bookable: Int?
        get() = BOOKABLE.find(text)?.groupValues?.get(1)?.toIntOrNull()

    val isBooked: Boolean
        get() = BOOKED_RESULT.containsMatchIn(text)

    private companion object {
        val NON_BOOKED_RESULT = Regex("result=(?!BOOKED(?:\\s|$))\\S+")
        val ZERO_ASSIGNED = Regex("\\bassigned=0(?:\\s|$)")
        val BOOKABLE = Regex("\\bbookable=(\\d+)")
        val BOOKED_RESULT = Regex("result=BOOKED(?:\\s|$)")
    }
}

/** 整晚摘要，永远按当天全部行计算，不随界面筛选变化。 */
data class LogSummary(
    val queryCount: Int,
    val bookablePeak: Int,
    val submitCount: Int,
    val bookedCount: Int,
    val emptyRoundCount: Int,
) {
    companion object {
        val EMPTY = LogSummary(0, 0, 0, 0, 0)

        fun of(lines: List<LogLine>): LogSummary = LogSummary(
            queryCount = lines.count { it.type == LogLineType.QUERY },
            bookablePeak = lines.mapNotNull { it.bookable }.maxOrNull() ?: 0,
            submitCount = lines.count { it.type == LogLineType.BOOK },
            bookedCount = lines.count { it.isBooked },
            emptyRoundCount = lines.count { it.isEmptyRound },
        )
    }
}

/** 明细筛选。标签和顺序就是界面上的一排选项。 */
enum class LogFilter(val label: String) {
    ALL("全部"),
    QUERY("查场"),
    BOOK("下单"),
    EMPTY_ROUND("空轮"),
    ABNORMAL("异常"),
    ;

    fun matches(line: LogLine): Boolean = when (this) {
        ALL -> true
        QUERY -> line.type == LogLineType.QUERY
        BOOK -> line.type == LogLineType.BOOK
        EMPTY_ROUND -> line.isEmptyRound
        ABNORMAL -> line.isAbnormal
    }

    fun matching(lines: List<LogLine>): List<LogLine> = lines.filter(::matches)
}

/** 读出并算好的一整天；界面只拿这个对象，不碰文件。 */
data class DutyLogDay(
    val date: LocalDate,
    val lines: List<LogLine>,
    val summary: LogSummary,
) {
    fun filtered(filter: LogFilter): List<LogLine> = filter.matching(lines)
}

/** 读写两侧共用的目录和文件名规则；改一处两边一起变。 */
object DutyLogStorage {
    const val DIR_NAME = "duty-logs"
    const val FILE_PREFIX = "duty-"
    const val FILE_SUFFIX = ".log"
    const val KEEP_DAYS = 7L

    fun fileName(date: LocalDate): String = "$FILE_PREFIX$date$FILE_SUFFIX"

    fun dateOf(file: File): LocalDate? {
        val name = file.name
        if (!name.startsWith(FILE_PREFIX) || !name.endsWith(FILE_SUFFIX)) return null
        val raw = name.removePrefix(FILE_PREFIX).removeSuffix(FILE_SUFFIX)
        return runCatching { LocalDate.parse(raw) }.getOrNull()
    }
}

/**
 * 值守日志的读取入口。界面只学四个动作：最近几天、读一天、导出文本、导出文件；
 * 文件格式、解析和摘要都留在模块里。
 *
 * 读不到文件、文件被删或内容损坏都不抛异常：读日志不能影响用户看页面。
 */
class DutyLogRepository(
    private val dir: File,
    private val clock: EngineClock = SystemEngineClock,
) {
    /** 最近 7 个自然日里实际存在的日志，新到旧。 */
    fun days(): List<LocalDate> {
        val today = TargetDate.dateFrom(clock.nowMillis())
        val earliest = today.minusDays(DutyLogStorage.KEEP_DAYS - 1)
        return dir.listFiles().orEmpty()
            .mapNotNull(DutyLogStorage::dateOf)
            .filter { !it.isBefore(earliest) && !it.isAfter(today) }
            .distinct()
            .sortedDescending()
    }

    /** 读一次、解析完、算好摘要；没有这一天时返回空的一天。 */
    fun day(date: LocalDate): DutyLogDay {
        val lines = DutyLogParser.lines(exportText(date))
        return DutyLogDay(date = date, lines = lines, summary = LogSummary.of(lines))
    }

    fun exportText(date: LocalDate): String =
        runCatching { fileFor(date).takeIf { it.isFile }?.readText().orEmpty() }
            .getOrDefault("")

    fun exportFile(date: LocalDate): File? = fileFor(date).takeIf { it.isFile }

    private fun fileFor(date: LocalDate): File =
        File(dir, DutyLogStorage.fileName(date))
}

/** 把文件内容切成行，坏行也保留（只是类型为 OTHER）。 */
object DutyLogParser {
    private val WITH_TIME = Regex("^(\\d{2}:\\d{2}:\\d{2}\\.\\d{3})\\s+(.*)$")

    fun lines(text: String): List<LogLine> =
        text.lineSequence().mapNotNull(::line).toList()

    fun line(raw: String): LogLine? {
        val trimmed = raw.trimEnd('\r', '\n')
        if (trimmed.isBlank()) return null
        val timed = WITH_TIME.matchEntire(trimmed)
        val time = timed?.groupValues?.get(1).orEmpty()
        val body = timed?.groupValues?.get(2) ?: trimmed
        val type = when {
            body.startsWith("query ") -> LogLineType.QUERY
            body.startsWith("beat skip ") -> LogLineType.BEAT_SKIP
            body.startsWith("round ") -> LogLineType.ROUND
            body.startsWith("book ") -> LogLineType.BOOK
            body.startsWith("evt ") -> LogLineType.EVENT
            else -> LogLineType.OTHER
        }
        return LogLine(time = time, type = type, text = trimmed)
    }
}
