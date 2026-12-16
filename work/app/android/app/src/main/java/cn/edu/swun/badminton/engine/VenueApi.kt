package cn.edu.swun.badminton.engine

/**
 * 学校场馆接口。实现放在 network 包，引擎只依赖这个接口，测试用假实现。
 */
interface VenueApi {
    /** GET sessionsRuleList，取单次最多可选场次数。 */
    suspend fun rule(accessToken: String): ApiResult<BookingRule>

    /** POST weChatSessionsList；空 body 在实现里转成空列表。 */
    suspend fun sessions(
        accessToken: String,
        fieldId: String,
        date: String,
    ): ApiResult<List<VenueSession>>

    /** POST weChatSessionsReserve；结果已按成功/限流/停用/失效/临时/其他分类。 */
    suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome
}

data class BookingRule(val maxSessions: Int)

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    data class Failure(
        val kind: FailureKind,
        val httpStatus: Int = 0,
        val message: String? = null,
    ) : ApiResult<Nothing>
}

/** 四种失败在主页要显示成不同的状态，不能都落到“没场”。 */
enum class FailureKind {
    /** 连不上、超时、DNS 失败。 */
    NETWORK,

    /** 学校 5xx 或返回了看不懂的东西。 */
    SERVER,

    /** 401/403、业务码 403、“需要用户登录”。 */
    AUTH,

    /** 其他业务拒绝，例如被限流。 */
    BUSINESS,
}
