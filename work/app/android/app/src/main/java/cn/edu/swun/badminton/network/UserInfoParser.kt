package cn.edu.swun.badminton.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class SchoolProfile(
    val displayName: String?,
    val memberId: String?,
    val studentId: String?,
    val openId: String?,
)

/**
 * 学校 `weChatPersonCenter` 的返回结构没有正式文档，这里只做宽容读取：
 * 有 `data` 对象就取 data，否则取根对象；字段名按前端脚本里出现过的几种。
 */
object UserInfoParser {
    private val NAME_KEYS = listOf("name", "nickName", "realName", "memberName", "userName")
    private val ID_KEYS = listOf("id", "memberId", "userId")
    private val STUDENT_KEYS = listOf("studentNo", "studentId", "jobNumber")
    private val OPEN_ID_KEYS = listOf("openId", "openid", "open_id")

    fun parse(json: String?): SchoolProfile? {
        if (json.isNullOrBlank()) return null
        val root = runCatching {
            Json.parseToJsonElement(json) as? JsonObject
        }.getOrNull() ?: return null

        val data: JsonObject = if (root.containsKey("data")) {
            root["data"] as? JsonObject ?: return null
        } else {
            root
        }

        val displayName = firstString(data, NAME_KEYS)
        val memberId = firstString(data, ID_KEYS)
        val studentId = firstString(data, STUDENT_KEYS)
        val openId = firstString(data, OPEN_ID_KEYS)
        if (displayName == null && memberId == null && studentId == null && openId == null) {
            return null
        }
        return SchoolProfile(displayName, memberId, studentId, openId)
    }

    private fun firstString(obj: JsonObject, keys: List<String>): String? {
        for (key in keys) {
            val primitive = obj[key] as? JsonPrimitive ?: continue
            val text = primitive.content.trim()
            if (text.isNotEmpty() && text != "null") return text
        }
        return null
    }
}
