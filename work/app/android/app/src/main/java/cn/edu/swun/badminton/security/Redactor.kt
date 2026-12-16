package cn.edu.swun.badminton.security

/** 日志与崩溃信息里统一遮掉学号、密码、token、openId。 */
object Redactor {
    private val secretQuery = Regex(
        "(?i)(?<![A-Za-z0-9_])((?:access_token|accessToken|refreshToken|X-UserToken|openId|openid|password|token)=)([^&\\s#]*)",
    )
    /** 学号规则是 6~20 位数字，遮罩范围跟着放宽，避免长学号漏出去。 */
    private val studentId = Regex("(?<!\\d)\\d{6,20}(?!\\d)")

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        return text
            .replace(secretQuery) { match -> match.groupValues[1] + "***" }
            .replace(studentId) { match ->
                // 13 位、以 1 开头的数字是毫秒时间戳（orderUseDate 等），不是学号；
                // 遮掉会让排错日志失去时间线索。
                if (isEpochMillis(match.value)) match.value else "*".repeat(match.value.length)
            }
    }

    private fun isEpochMillis(value: String): Boolean =
        value.length == 13 && value.startsWith('1')
}
