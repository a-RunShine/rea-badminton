package cn.edu.swun.badminton.network

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 登录后取一次用户资料，用来核对学号、拿显示名。
 * token 只放在请求头里，不拼 URL、不写日志；失败按“没有资料”处理，不影响已拿到的 token。
 */
class UserInfoClient(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    suspend fun fetch(accessToken: String): SchoolProfile? = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) return@withContext null
        val request = Request.Builder()
            .url("$baseUrl/business-service/api/weChatController/weChatPersonCenter")
            .header("X-UserToken", accessToken)
            .header("token", accessToken)
            .header("Accept", "application/json")
            .get()
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                UserInfoParser.parse(body)
            }
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://zhcgm.swun.edu.cn/onesports-gateway"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
