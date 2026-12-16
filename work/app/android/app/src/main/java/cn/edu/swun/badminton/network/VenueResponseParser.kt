package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.BookingRule
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.TimeText
import cn.edu.swun.badminton.engine.VenueField
import cn.edu.swun.badminton.engine.VenueSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * 学校返回的 JSON 结构不完全统一：规则是裸对象，场次是数组的数组，
 * 出错时还可能包一层 {code,msg,data}。这里统一做宽松解析，解析不了就返回 null，
 * 让调用方归到“服务端异常”，绝不当成“当天没场”。
 */
object VenueResponseParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseElement(body: String): JsonElement? =
        runCatching { json.parseToJsonElement(body) }.getOrNull()

    fun failureKind(status: Int, body: String): FailureKind? {
        val trimmed = body.trim()
        val root = if (trimmed.isEmpty()) null else parseElement(trimmed)
        val code = businessCode(root)

        // 登录失效优先：非 200 的响应里学校常把 403 文案塞在 body。
        if (status == 401 || status == 403) return FailureKind.AUTH
        if (trimmed.contains("{403}") || trimmed.contains("需要用户登录")) return FailureKind.AUTH
        if (code == 401 || code == 403) return FailureKind.AUTH

        if (status >= 500) return FailureKind.SERVER
        if (code != null && code >= 500) return FailureKind.SERVER
        if (status == 0) return FailureKind.NETWORK
        if (status !in 200..299) return FailureKind.BUSINESS
        return null
    }

    fun parseRule(body: String): BookingRule? {
        val root = parseElement(body) ?: return null
        val number = findNumber(root) ?: return null
        return BookingRule(number.coerceAtLeast(1))
    }

    fun parseSessions(body: String, field: VenueField): List<VenueSession>? {
        val root = parseElement(body) ?: return null
        val groups = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                val data = root["data"]
                if (data is JsonArray) data else return null
            }
            else -> return null
        }

        val sessions = mutableListOf<VenueSession>()
        var candidateObjects = 0
        for (group in groups) {
            when (group) {
                is JsonArray -> group.forEach { item ->
                    (item as? JsonObject)?.let { obj ->
                        candidateObjects++
                        toSession(obj, field)?.let(sessions::add)
                    }
                }
                is JsonObject -> {
                    if (group.looksLikeSession()) {
                        candidateObjects++
                        toSession(group, field)?.let(sessions::add)
                    } else {
                        val nested = group["data"]
                        if (nested is JsonArray) {
                            nested.forEach { item ->
                                (item as? JsonObject)?.let { obj ->
                                    candidateObjects++
                                    toSession(obj, field)?.let(sessions::add)
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        // 有对象但一个都没解析出来，说明接口结构变了；不能伪装成“当天没场”。
        if (candidateObjects > 0 && sessions.isEmpty()) return null
        return sessions
    }

    private fun JsonObject.looksLikeSession(): Boolean =
        containsKey("openStartTime") || containsKey("sessionsStatus") || containsKey("openEndTime")

    private fun toSession(item: JsonObject, field: VenueField): VenueSession? {
        val start = item.string("openStartTime") ?: return null
        val id = item.string("id") ?: item.string("sessionId") ?: return null
        return VenueSession(
            id = id,
            openDate = item.string("openDate").orEmpty(),
            startTime = TimeText.normalize(start),
            endTime = TimeText.normalize(item.string("openEndTime").orEmpty()),
            placeName = item.string("placeName") ?: item.string("siteName").orEmpty(),
            status = item.string("sessionsStatus").orEmpty(),
            bookOrder = item.int("bookOrder") ?: 0,
            maxOrders = item.int("maxOrders") ?: 1,
            fieldId = field.id,
            fieldName = field.name,
        )
    }

    private fun businessCode(root: JsonElement?): Int? {
        val obj = root as? JsonObject ?: return null
        return obj.int("code") ?: obj["status"]?.asIntOrNull()
    }

    /** 规则可能是裸对象 {"number":3}，也可能包在 data 里。 */
    private fun findNumber(root: JsonElement): Int? {
        when (root) {
            is JsonObject -> {
                root["number"]?.asIntOrNull()?.let { return it }
                return root["data"]?.let { findNumber(it) }
            }
            is JsonArray -> {
                for (item in root) findNumber(item)?.let { return it }
            }
            else -> Unit
        }
        return null
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNullSafe()

    private fun JsonObject.int(key: String): Int? = this[key]?.asIntOrNull()

    private fun JsonElement.asIntOrNull(): Int? = when (this) {
        is JsonPrimitive -> intOrNull ?: contentOrNullSafe()?.toIntOrNull()
        else -> null
    }

    /** 数字原样返回，字符串返回内容；null 字面量不返回。 */
    private fun JsonPrimitive.contentOrNullSafe(): String? =
        if (this is JsonNull) null else content
}
