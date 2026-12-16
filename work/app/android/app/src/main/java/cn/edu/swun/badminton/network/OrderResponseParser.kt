package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.OrderActionResult
import cn.edu.swun.badminton.engine.OrderStatus
import cn.edu.swun.badminton.engine.RemoteOrder
import cn.edu.swun.badminton.engine.RemoteOrderSession
import cn.edu.swun.badminton.engine.TargetDate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * 学校订单列表与取消/退订响应的宽松解析。
 *
 * 订单列表是 Spring 分页，列表在 `content`（也可能包在 `data` 里）。
 * 解析不了时返回 null，让调用方按“同步失败”处理，绝不把看不懂的响应当成空列表。
 */
object OrderResponseParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val ORDER_ID_KEYS = listOf("orderId", "id", "orderNo", "orderNumber", "orderCode")
    private val STATUS_KEYS = listOf("orderStatus", "status", "orderState", "state")
    private val DATE_KEYS = listOf("orderUseDate", "useDate", "orderDate", "date", "openDate")
    private val CREATED_KEYS =
        listOf("createTime", "createdAt", "createDate", "orderCreateTime", "createTimeMillis")
    private val ITEM_KEYS =
        listOf("orderItems", "items", "orderDetails", "details", "sessions", "requestsList")

    fun parseOrders(body: String): List<RemoteOrder>? {
        val root = parseElement(body) ?: return null
        val rows = findContent(root) ?: return null
        val orders = rows.mapNotNull { (it as? JsonObject)?.toRemoteOrder() }
        // 有内容但一条都解析不出来，说明结构变了，不能伪装成“没有订单”。
        if (rows.isNotEmpty() && orders.isEmpty()) return null
        return orders
    }

    fun message(body: String): String? {
        val root = parseElement(body) as? JsonObject ?: return null
        root.string("msg", "message", "errorMsg", "errMsg", "error")
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        val data = root["data"] as? JsonObject ?: return null
        return data.string("msg", "message")?.takeIf { it.isNotBlank() }
    }

    /** 写操作按 HTTP 状态 + 业务码判断；成功码是 0（也兼容 200）。 */
    fun action(httpStatus: Int, body: String): OrderActionResult {
        if (httpStatus !in 200..299) {
            return OrderActionResult.Failure(message(body) ?: "学校服务暂时不可用")
        }
        val root = parseElement(body)
        if (root is JsonObject) {
            if (root["success"] == JsonPrimitive(false) || root["data"] == JsonPrimitive(false)) {
                return OrderActionResult.Failure(message(body))
            }
            val code = root.int("code") ?: root.int("status")
            if (code != null && code != 0 && code != 200) {
                return OrderActionResult.Failure(message(body))
            }
        }
        return OrderActionResult.Success
    }

    fun mapStatus(raw: String?): OrderStatus? {
        val text = raw?.trim()?.uppercase().orEmpty()
        if (text.isEmpty()) return null
        return when {
            text.contains("CANCEL") || text.contains("取消") -> OrderStatus.CANCELLED
            text.contains("TO_PAY") ||
                text.contains("UNPAID") ||
                text.contains("WAIT_PAY") ||
                text.contains("PENDING_PAY") ||
                text.contains("NO_PAY") ||
                text.contains("待支付") ||
                text.contains("未支付") -> OrderStatus.TO_PAY
            text.contains("PAID") ||
                text.contains("TO_USE") ||
                text.contains("TO_BE") ||
                text.contains("USED") ||
                text.contains("COMPLET") ||
                text.contains("FINISH") ||
                text.contains("已支付") ||
                text.contains("已付款") ||
                text.contains("待使用") ||
                text.contains("已完成") -> OrderStatus.PAID
            text.contains("BOOK") ||
                text.contains("RESERV") ||
                text.contains("已预订") ||
                text.contains("已预约") -> OrderStatus.BOOKED
            else -> null
        }
    }

    private fun findContent(root: JsonElement): JsonArray? = when (root) {
        is JsonArray -> root
        is JsonObject -> {
            (root["content"] as? JsonArray)
                ?: ((root["data"] as? JsonObject)?.get("content") as? JsonArray)
                ?: (root["data"] as? JsonArray)
        }
        else -> null
    }

    private fun JsonObject.toRemoteOrder(): RemoteOrder? {
        val orderId = string(*ORDER_ID_KEYS.toTypedArray()) ?: return null
        val rawStatus = string(*STATUS_KEYS.toTypedArray()).orEmpty()
        val date = normalizeDate(string(*DATE_KEYS.toTypedArray()))
        val sessions = (firstArray(*ITEM_KEYS.toTypedArray()) ?: JsonArray(emptyList()))
            .mapNotNull { (it as? JsonObject)?.toSession(date) }

        return RemoteOrder(
            orderId = orderId,
            status = mapStatus(rawStatus),
            rawStatus = rawStatus,
            date = date,
            createdAt = parseMillis(string(*CREATED_KEYS.toTypedArray())),
            fieldId = string("fieldId").orEmpty(),
            fieldName = string("fieldName", "siteName").orEmpty(),
            sessions = sessions,
        )
    }

    private fun JsonObject.toSession(orderDate: String): RemoteOrderSession? {
        val id = string("sessionsId", "sessionId", "id") ?: return null
        val date = normalizeDate(string("openDate", "useDate", "date", "orderUseDate"))
            .ifBlank { orderDate }
        return RemoteOrderSession(
            sessionId = id,
            date = date,
            startTime = string("openStartTime", "startTime", "beginTime").orEmpty(),
            endTime = string("openEndTime", "endTime").orEmpty(),
            placeName = string("placeName", "siteName").orEmpty(),
        )
    }

    private fun JsonObject.firstArray(vararg keys: String): JsonArray? {
        for (key in keys) {
            val value = this[key]
            if (value is JsonArray) return value
        }
        return null
    }

    private fun JsonObject.string(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            if (value is JsonNull) continue
            val text = value.contentOrNullSafe() ?: continue
            if (text.isNotBlank()) return text
        }
        return null
    }

    private fun JsonObject.int(key: String): Int? = this[key]?.let {
        (it as? JsonPrimitive)?.intOrNull ?: (it as? JsonPrimitive)?.content?.toIntOrNull()
    }

    private fun parseElement(body: String): JsonElement? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
    }

    /** 支持 `YYYY-MM-DD`、带时间的字符串和 13 位毫秒时间戳。 */
    fun normalizeDate(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ""
        if (text.length >= 10 && text[4] == '-') return text.take(10)
        text.toLongOrNull()?.let { millis ->
            return Instant.ofEpochMilli(millis).atZone(TargetDate.schoolZone).toLocalDate().toString()
        }
        return text
    }

    private fun parseMillis(raw: String?): Long {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return 0L
        text.toLongOrNull()?.let { return it }

        val dateTime = runCatching {
            LocalDateTime.parse(text, DATE_TIME_FORMAT)
        }.getOrNull() ?: runCatching {
            LocalDateTime.parse(text, ISO_DATE_TIME_FORMAT)
        }.getOrNull()
        if (dateTime != null) {
            return dateTime.atZone(TargetDate.schoolZone).toInstant().toEpochMilli()
        }

        val date = runCatching { LocalDate.parse(text.take(10)) }.getOrNull() ?: return 0L
        return date.atStartOfDay(TargetDate.schoolZone).toInstant().toEpochMilli()
    }

    private val DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val ISO_DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    private fun JsonPrimitive.contentOrNullSafe(): String? =
        if (this is JsonNull) null else content
}
