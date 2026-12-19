package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.ServerClockOffset
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 学校网关请求的公共部分：带上两个 token 请求头，统一把 IO 失败折成
 * [ApiResult.Failure.NETWORK]。场馆接口和订单接口共用，避免两边各写一份。
 */
internal object SchoolHttp {

    fun requestBuilder(accessToken: String, url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("X-UserToken", accessToken)
            .header("token", accessToken)
            .header("Accept", "application/json")

    /**
     * 发一次请求并读回响应。同时记下发送前、收完响应后的本机墙钟和 `Date` 响应头，
     * 供 [Raw.Response.clockSample] 估算服务端与本机的时差。
     */
    suspend fun execute(
        client: OkHttpClient,
        request: Request,
        wallClockMillis: () -> Long = System::currentTimeMillis,
    ): Raw =
        withContext(Dispatchers.IO) {
            try {
                val before = wallClockMillis()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    val after = wallClockMillis()
                    Raw.Response(
                        status = response.code,
                        body = body,
                        dateHeader = response.header("Date"),
                        sentAtMillis = before,
                        receivedAtMillis = after,
                    )
                }
            } catch (e: IOException) {
                Raw.Failed(ApiResult.Failure(FailureKind.NETWORK, 0, e.javaClass.simpleName))
            }
        }

    sealed interface Raw {
        data class Response(
            val status: Int,
            val body: String,
            val dateHeader: String? = null,
            val sentAtMillis: Long = 0L,
            val receivedAtMillis: Long = 0L,
        ) : Raw {
            /** 响应带可解析的 `Date` 时给出「服务端 − 本机」偏移和往返耗时。 */
            fun clockSample(): ServerClockOffset.Sample? {
                val header = dateHeader ?: return null
                val midpoint = (sentAtMillis + receivedAtMillis) / 2
                val offset = ServerClockOffset.offsetFromDateHeader(header, midpoint) ?: return null
                return ServerClockOffset.Sample(
                    offsetMillis = offset,
                    roundTripMillis = (receivedAtMillis - sentAtMillis).coerceAtLeast(0L),
                )
            }
        }
        data class Failed(val result: ApiResult.Failure) : Raw
    }
}
