package cn.edu.swun.badminton.engine

/**
 * 学校订单接口。实现放在 network 包，结果页/历史页的服务只依赖这个接口，
 * 测试用假实现，不连学校。
 */
interface OrderApi {
    /** GET weChatFindAllOrder?page=0&size=20，列表在 content。 */
    suspend fun findAll(accessToken: String): ApiResult<List<RemoteOrder>>

    /** PUT weChatCancelOrder，body `{orderId}`，只用于未支付订单。 */
    suspend fun cancelUnpaid(accessToken: String, orderId: String): OrderActionResult

    /** POST weChatController/checkPlaceBack，退订前先检查能否退。 */
    suspend fun checkPlaceBack(accessToken: String, orderId: String): OrderActionResult

    /** POST orders/ApplyRefund/，成功码是 0。 */
    suspend fun applyRefund(accessToken: String, orderId: String): OrderActionResult
}

/** 取消/退订这类写操作的结果。失败时带上学校返回的原因。 */
sealed interface OrderActionResult {
    data object Success : OrderActionResult

    data class Failure(val message: String? = null) : OrderActionResult
}

/**
 * 服务端订单。[status] 为 null 表示学校返回了没见过的状态，合并时保留本地状态，
 * 不拿一个看不懂的值覆盖；[rawStatus] 只用于提示和排错。
 */
data class RemoteOrder(
    val orderId: String,
    val status: OrderStatus?,
    val rawStatus: String = "",
    val date: String = "",
    val createdAt: Long = 0L,
    val fieldId: String = "",
    val fieldName: String = "",
    val sessions: List<RemoteOrderSession> = emptyList(),
)

data class RemoteOrderSession(
    val sessionId: String,
    val date: String,
    val startTime: String,
    val endTime: String,
    val placeName: String,
)

/** 订单同步与取消只需要账号 id、显示名和 token；token 不经过界面。 */
interface OrderAccountSource {
    suspend fun accounts(): List<OrderAccount>

    suspend fun accessToken(accountId: String): String?
}

data class OrderAccount(
    val id: String,
    val displayName: String,
)

/**
 * 结果页/历史页需要的订单读写。
 * [saveSynced] 只补本地没有的订单，不覆盖已有订单的场次。
 */
interface OrderHistoryStore {
    suspend fun get(orderId: String): BookedOrder?

    suspend fun ordersBetween(startDate: String, endDate: String): List<BookedOrder>

    suspend fun saveSynced(order: BookedOrder)

    suspend fun markStatus(orderId: String, status: OrderStatus, syncedAt: Long)
}
