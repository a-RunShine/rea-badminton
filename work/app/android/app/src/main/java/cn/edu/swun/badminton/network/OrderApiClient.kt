package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.OrderActionResult
import cn.edu.swun.badminton.engine.OrderApi
import cn.edu.swun.badminton.engine.RemoteOrder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 学校订单列表、取消与退订接口。
 *
 * - 每个账号带自己的 token，两个请求头都填。
 * - 取消只用于未支付订单；已支付订单先 checkPlaceBack 再 ApplyRefund。
 * - 失败时把学校返回的原因带回去，界面原样显示。
 */
class OrderApiClient(
    private val client: OkHttpClient = VenueApiClient.defaultClient(),
    private val baseUrl: String = VenueApiClient.DEFAULT_BASE_URL,
) : OrderApi {

    override suspend fun findAll(accessToken: String): ApiResult<List<RemoteOrder>> {
        val url = "${baseUrl.trimEnd('/')}$FIND_ALL_PATH?page=0&size=$PAGE_SIZE"
        val request = SchoolHttp.requestBuilder(accessToken, url).get().build()

        return when (val raw = SchoolHttp.execute(client, request)) {
            is SchoolHttp.Raw.Failed -> raw.result
            is SchoolHttp.Raw.Response -> {
                VenueResponseParser.failureKind(raw.status, raw.body)?.let {
                    return ApiResult.Failure(it, raw.status, OrderResponseParser.message(raw.body))
                }
                val orders = OrderResponseParser.parseOrders(raw.body)
                if (orders == null) {
                    ApiResult.Failure(FailureKind.SERVER, raw.status, "orders payload")
                } else {
                    ApiResult.Success(orders)
                }
            }
        }
    }

    override suspend fun cancelUnpaid(
        accessToken: String,
        orderId: String,
    ): OrderActionResult = write(accessToken, CANCEL_PATH, "PUT", orderId)

    override suspend fun checkPlaceBack(
        accessToken: String,
        orderId: String,
    ): OrderActionResult = write(accessToken, CHECK_PLACE_BACK_PATH, "POST", orderId)

    override suspend fun applyRefund(
        accessToken: String,
        orderId: String,
    ): OrderActionResult = write(accessToken, APPLY_REFUND_PATH, "POST", orderId)

    private suspend fun write(
        accessToken: String,
        path: String,
        method: String,
        orderId: String,
    ): OrderActionResult {
        val url = "${baseUrl.trimEnd('/')}$path"
        val body = buildJsonObject { put("orderId", orderId) }
            .toString()
            .toRequestBody(JSON_MEDIA)
        val builder = SchoolHttp.requestBuilder(accessToken, url)
        val request = if (method == "PUT") builder.put(body).build() else builder.post(body).build()

        return when (val raw = SchoolHttp.execute(client, request)) {
            is SchoolHttp.Raw.Failed -> OrderActionResult.Failure(networkMessage(raw.result.kind))
            is SchoolHttp.Raw.Response -> {
                if (VenueResponseParser.failureKind(raw.status, raw.body) == FailureKind.AUTH) {
                    return OrderActionResult.Failure(AUTH_MESSAGE)
                }
                OrderResponseParser.action(raw.status, raw.body)
            }
        }
    }

    private fun networkMessage(kind: FailureKind): String = when (kind) {
        FailureKind.NETWORK -> "网络连接失败，请稍后重试"
        FailureKind.SERVER -> "学校服务暂时不可用，请稍后重试"
        FailureKind.AUTH -> AUTH_MESSAGE
        FailureKind.BUSINESS -> "学校拒绝了这次操作"
    }

    private companion object {
        const val FIND_ALL_PATH = "/business-service/orders/weChatFindAllOrder"
        const val CANCEL_PATH = "/business-service/orders/weChatCancelOrder"
        const val CHECK_PLACE_BACK_PATH =
            "/business-service/api/weChatController/checkPlaceBack"
        const val APPLY_REFUND_PATH = "/business-service/orders/ApplyRefund/"
        const val PAGE_SIZE = 20
        const val AUTH_MESSAGE = "账号登录失效，请重新登录"

        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
