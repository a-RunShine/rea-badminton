package cn.edu.swun.badminton.login

import cn.edu.swun.badminton.domain.AccountRules

/** 批量粘贴里一行有效账号；密码只留在内存里，不写日志。 */
data class BatchEntry(
    val lineNumber: Int,
    val studentId: String,
    val password: String,
)

/** 某一行没被采用的原因；不包含密码原文。 */
data class BatchProblem(
    val lineNumber: Int,
    val reason: String,
)

data class BatchParseResult(
    val entries: List<BatchEntry> = emptyList(),
    val problems: List<BatchProblem> = emptyList(),
)

/**
 * 解析批量粘贴的「学号 密码」。
 *
 * - 每行一对，学号和密码之间用空格、制表符、半角或全角逗号分隔；
 * - 密码里可以再有空格（只按第一个分隔符切开）；
 * - 空行和 `#` 开头的行忽略；
 * - 学号不合法、缺密码、同一批里学号重复的行记为问题，不影响其他行。
 */
object BatchLineParser {
    private val SEPARATORS = charArrayOf(' ', '\t', ',', '，')

    fun parse(text: String): BatchParseResult {
        val entries = mutableListOf<BatchEntry>()
        val problems = mutableListOf<BatchProblem>()
        val seenStudentIds = mutableSetOf<String>()

        text.lineSequence().forEachIndexed { index, rawLine ->
            val lineNumber = index + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed

            val splitAt = line.indexOfFirst { it in SEPARATORS }
            val studentId = if (splitAt < 0) line else line.substring(0, splitAt).trim()
            val password = if (splitAt < 0) "" else line.substring(splitAt + 1).trim()

            when {
                !AccountRules.isValidStudentId(studentId) ->
                    problems += BatchProblem(lineNumber, "学号要是 6 到 20 位数字")
                password.isEmpty() ->
                    problems += BatchProblem(lineNumber, "缺少密码")
                !seenStudentIds.add(studentId) ->
                    problems += BatchProblem(lineNumber, "学号和上面的行重复")
                else -> entries += BatchEntry(lineNumber, studentId, password)
            }
        }

        return BatchParseResult(entries, problems)
    }
}
