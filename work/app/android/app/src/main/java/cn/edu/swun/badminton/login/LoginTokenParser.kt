package cn.edu.swun.badminton.login

import java.net.URI
import java.net.URLDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 从回调 URL、localStorage、页面 JSON、Cookie 里找 accessToken / openId。
 *
 * 所有函数只返回凭证本身，不写日志；页面结构变化时宁可为空，不猜。
 */
object LoginTokenParser {
    private val TOKEN_KEYS = setOf("token", "accesstoken", "access_token", "x-usertoken")
    private val OPEN_ID_KEYS = setOf("openid", "open_id")
    private val REFRESH_KEYS = setOf("refreshtoken", "refresh_token")

    fun fromUrl(url: String?): LoginSnapshot {
        if (url.isNullOrBlank()) return LoginSnapshot()
        val uri = runCatching { URI(url) }.getOrNull() ?: return LoginSnapshot()
        val fromQuery = parsePairs(uri.rawQuery)
        val fragment = uri.rawFragment.orEmpty()
        val fromFragment = parsePairs(fragment.substringAfter('?', fragment))
        return fromQuery.fillMissing(fromFragment)
    }

    fun fromStorageJson(json: String?): LoginSnapshot {
        if (json.isNullOrBlank()) return LoginSnapshot()
        val root = runCatching {
            Json.parseToJsonElement(json) as? JsonObject
        }.getOrNull() ?: return LoginSnapshot()

        fun value(vararg keys: String): String? {
            for (key in keys) {
                val element = root[key] as? JsonPrimitive ?: continue
                val text = element.content.trim()
                if (text.isNotEmpty()) return text
            }
            return null
        }

        return LoginSnapshot(
            accessToken = value("t", "token", "accessToken", "access_token"),
            openId = value("o", "openId", "openid"),
            refreshToken = value("r", "refreshToken", "refresh_token"),
        )
    }

    fun fromPageText(text: String?): LoginSnapshot {
        if (text.isNullOrBlank()) return LoginSnapshot()
        return LoginSnapshot(
            accessToken = extractJsonString(text, TOKEN_KEYS),
            openId = extractJsonString(text, OPEN_ID_KEYS),
            refreshToken = extractJsonString(text, REFRESH_KEYS),
        )
    }

    fun fromCookieHeader(header: String?): LoginSnapshot {
        if (header.isNullOrBlank()) return LoginSnapshot()
        return parsePairs(header, separator = ';')
    }

    private fun parsePairs(raw: String?, separator: Char = '&'): LoginSnapshot {
        if (raw.isNullOrBlank()) return LoginSnapshot()
        var token: String? = null
        var openId: String? = null
        var refresh: String? = null
        raw.split(separator).forEach { part ->
            val key = part.substringBefore('=', "").trim()
            if (key.isEmpty() || !part.contains('=')) return@forEach
            val value = decode(part.substringAfter('=').trim())
            if (value.isBlank()) return@forEach
            when (key.lowercase()) {
                in TOKEN_KEYS -> if (token == null) token = value
                in OPEN_ID_KEYS -> if (openId == null) openId = value
                in REFRESH_KEYS -> if (refresh == null) refresh = value
            }
        }
        return LoginSnapshot(token, openId, refresh)
    }

    private fun extractJsonString(text: String, keys: Set<String>): String? {
        for (key in keys) {
            val regex = Regex(
                """"${Regex.escape(key)}"\s*:\s*"((?:[^"\\]|\\.)*)"""",
                RegexOption.IGNORE_CASE,
            )
            val match = regex.find(text) ?: continue
            val value = match.groupValues[1]
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}

object LoginDetector {
    /**
     * 合并多个来源。优先级：URL > localStorage > 页面 JSON > Cookie。
     * 登录完成的判断只看 accessToken。
     */
    fun detect(
        url: String?,
        storageJson: String?,
        pageText: String?,
        cookieHeader: String?,
    ): LoginSnapshot =
        LoginTokenParser.fromUrl(url)
            .fillMissing(LoginTokenParser.fromStorageJson(storageJson))
            .fillMissing(LoginTokenParser.fromPageText(pageText))
            .fillMissing(LoginTokenParser.fromCookieHeader(cookieHeader))
}
