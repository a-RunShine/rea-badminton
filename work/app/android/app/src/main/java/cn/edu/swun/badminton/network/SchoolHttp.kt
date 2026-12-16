package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.FailureKind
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

    suspend fun execute(client: OkHttpClient, request: Request): Raw =
        withContext(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    Raw.Response(
                        status = response.code,
                        body = response.body?.string().orEmpty(),
                    )
                }
            } catch (e: IOException) {
                Raw.Failed(ApiResult.Failure(FailureKind.NETWORK, 0, e.javaClass.simpleName))
            }
        }

    sealed interface Raw {
        data class Response(val status: Int, val body: String) : Raw
        data class Failed(val result: ApiResult.Failure) : Raw
    }
}
