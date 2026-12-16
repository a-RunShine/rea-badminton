package cn.edu.swun.badminton.login

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * WebView 里 READ_STATE 返回的对象，body 是页面可见文本。
 *
 * 必须把 body 先还原成真正的文本再扫 token：外层对象会把 body 里的引号
 * 再转义一次，直接拿整段 JSON 扫 `"token"` 会漏掉 JSON 响应页。
 */
data class LoginPagePayload(
    val storageJson: String,
    val pageText: String?,
)

object LoginPagePayloadParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String?): LoginPagePayload {
        if (raw.isNullOrBlank()) return LoginPagePayload("", null)
        val root = runCatching {
            json.parseToJsonElement(raw) as? JsonObject
        }.getOrNull() ?: return LoginPagePayload(raw, null)
        val body = (root["body"] as? JsonPrimitive)
            ?.content
            ?.takeIf { it.isNotEmpty() }
        return LoginPagePayload(raw, body)
    }
}
