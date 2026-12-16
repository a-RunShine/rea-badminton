package cn.edu.swun.badminton.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 提交一单所需的信息。`maxSessions` 是规则接口给的“单次最多可选场次数”，
 * 始终原样传给 `number`，不是本单实际选了几场。
 */
data class ReserveRequest(
    val maxSessions: Int,
    val orderUseDate: String,
    val sessionIds: List<String>,
    val fieldId: String,
    val fieldName: String,
    val siteName: String,
    val sportTypeName: String = "羽毛球",
    val sportTypeId: String = "2",
)

/** 下单结果分类；优先级与 `work/booking/grab.py` 一致。 */
sealed interface ReserveOutcome {
    data class Booked(val orderId: String) : ReserveOutcome

    /** 「请勿连续操作」：这个账号本轮不再提交，不标场次。 */
    data object Throttled : ReserveOutcome

    /** 服务端明确拒绝这个账号：整晚停用。 */
    data object Retired : ReserveOutcome

    /** 该账号当天已达单日可预约场次上限：继续参与查场，不再下单，且不标场次为已约满。 */
    data object DailyLimitReached : ReserveOutcome

    /** 登录失效：移出轮换。 */
    data object AuthExpired : ReserveOutcome

    /** 网络/超时/5xx：稍后重试同一组，不当作账号不能订。 */
    data object Transient : ReserveOutcome

    /**
     * 其他业务失败（含“已约满”）：`sessionStart` 是文案里点名的场次开始时间
     * （HH:MM），没有点名就标掉整组。
     */
    data class Rejected(val sessionStart: String?, val message: String?) : ReserveOutcome
}

object ReserveClassifier {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val sessionTimePattern = Regex("""场次[:：]\s*(\d{1,2})[:：](\d{1,2})""")
    private val retireMarkers = listOf("限制操作", "无卡不可预约", "账号被限制")
    private val dailyLimitMarkers = listOf("单日可预约场次")

    fun classify(httpStatus: Int, body: String): ReserveOutcome {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val orderId = root?.get("orderId").asTextOrNull()
        if (root?.get("code").asIntOrNull() == 200 && !orderId.isNullOrBlank()) {
            return ReserveOutcome.Booked(orderId)
        }

        // 顺序不能变：限流、停用和单日上限优先于登录失效/临时错误/普通拒绝。
        if (body.contains("请勿连续操作")) return ReserveOutcome.Throttled
        if (retireMarkers.any { body.contains(it) }) return ReserveOutcome.Retired
        if (dailyLimitMarkers.any { body.contains(it) }) return ReserveOutcome.DailyLimitReached
        if (httpStatus == 401 || httpStatus == 403 ||
            body.contains("{403}") || body.contains("需要用户登录")
        ) {
            return ReserveOutcome.AuthExpired
        }
        if (httpStatus == 0 || httpStatus >= 500) return ReserveOutcome.Transient

        return ReserveOutcome.Rejected(
            sessionStart = sessionTime(body),
            message = if (root != null) {
                (root["msg"] ?: root["message"]).asTextOrNull()
            } else {
                body.take(120).ifBlank { null }
            },
        )
    }

    /** 从「场次:19:0-20:0已约满」里取出 `19:00`；取不到返回 null。 */
    fun sessionTime(raw: String?): String? {
        val match = sessionTimePattern.find(raw.orEmpty()) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return "%02d:%02d".format(hour, minute)
    }

    private fun JsonElement?.asTextOrNull(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        return primitive.content
    }

    private fun JsonElement?.asIntOrNull(): Int? = asTextOrNull()?.toIntOrNull()
}
