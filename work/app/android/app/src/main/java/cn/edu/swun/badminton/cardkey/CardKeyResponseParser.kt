package cn.edu.swun.badminton.cardkey

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * 解析 `POST /api/v1/rea/activate` 与 `POST /api/v1/rea/verify` 的响应。
 *
 * 只有 HTTP 200 且 JSON 里明确写了 `valid` 才算一次确定的校验结论；
 * 其余（非 200、非 JSON、字段缺失/类型不对）一律当作「暂时无法验证」，
 * 既不放行，也不误报成卡密错误。
 */
object CardKeyResponseParser {
    fun parse(httpStatus: Int, body: String): CardKeyOutcome {
        if (httpStatus != 200) return CardKeyOutcome.Unreachable
        val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return CardKeyOutcome.Unreachable
        val valid = (root["valid"] as? JsonPrimitive)?.booleanOrNull
            ?: return CardKeyOutcome.Unreachable
        if (valid) {
            val serial = (root["serial"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            return CardKeyOutcome.Valid(serial)
        }
        return when ((root["reason"] as? JsonPrimitive)?.contentOrNull) {
            "invalid" -> CardKeyOutcome.Invalid
            "disabled" -> CardKeyOutcome.Disabled
            "bound" -> CardKeyOutcome.Bound
            "revoked" -> CardKeyOutcome.Revoked
            // 未知 reason 或缺少 reason：按无法验证处理，避免新原因被误判成无效。
            else -> CardKeyOutcome.Unreachable
        }
    }
}
