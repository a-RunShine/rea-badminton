package cn.edu.swun.badminton.login

/**
 * 把 Kotlin 字符串安全地放进一段 JavaScript 双引号字面量。
 *
 * 密码和学号会经过这里注入登录页，所以除了引号/换行，还要挡住
 * `</script>`、U+2028/U+2029 这类能把脚本提前截断的字符。
 */
object JsStrings {
    fun quote(value: String): String = buildString(value.length + 2) {
        append('"')
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '<' -> append("\\u003c")
                '>' -> append("\\u003e")
                '&' -> append("\\u0026")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> if (c.code < 0x20) {
                    append("\\u")
                    append(c.code.toString(16).padStart(4, '0'))
                } else {
                    append(c)
                }
            }
        }
        append('"')
    }
}
