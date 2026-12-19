package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookingRule
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.ReserveClassifier
import cn.edu.swun.badminton.engine.ReserveOutcome
import cn.edu.swun.badminton.engine.ReserveRequest
import cn.edu.swun.badminton.engine.VenueApi
import cn.edu.swun.badminton.engine.VenueField
import cn.edu.swun.badminton.engine.VenueFields
import cn.edu.swun.badminton.engine.VenueSession
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 学校场馆查场接口。
 *
 * - `X-UserToken` 和 `token` 都填当前账号的 accessToken。
 * - 每个账号各自带 token，客户端不保存 Cookie（CookieJar.NO_COOKIES）。
 * - 仅对学校网关走明文 HTTP，域名放行在 network_security_config.xml。
 */
class VenueApiClient(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    /** 每个带可解析 `Date` 响应头的响应回调一次，参数是「服务端 − 本机」偏移和往返耗时。 */
    private val onClockSample: (offsetMillis: Long, roundTripMillis: Long) -> Unit = { _, _ -> },
    private val wallClockMillis: () -> Long = System::currentTimeMillis,
) : VenueApi {

    private suspend fun execute(request: okhttp3.Request): SchoolHttp.Raw {
        val raw = SchoolHttp.execute(client, request, wallClockMillis)
        if (raw is SchoolHttp.Raw.Response) {
            raw.clockSample()?.let { onClockSample(it.offsetMillis, it.roundTripMillis) }
        }
        return raw
    }

    override suspend fun rule(accessToken: String): ApiResult<BookingRule> {
        val url = "${baseUrl.trimEnd('/')}$RULE_PATH?soprtTypeId=$SPORT_TYPE_ID"
        val request = SchoolHttp.requestBuilder(accessToken, url).get().build()
        return when (val raw = execute(request)) {
            is SchoolHttp.Raw.Failed -> raw.result
            is SchoolHttp.Raw.Response -> {
                VenueResponseParser.failureKind(raw.status, raw.body)?.let { kind ->
                    // 业务拒绝的响应正文要留着：值守检查靠其中的「请勿连续操作」判断限流。
                    val message = if (kind == FailureKind.BUSINESS) raw.body else null
                    return ApiResult.Failure(kind, raw.status, message)
                }
                val rule = VenueResponseParser.parseRule(raw.body)
                if (rule == null) {
                    ApiResult.Failure(FailureKind.SERVER, raw.status, "rule payload")
                } else {
                    ApiResult.Success(rule)
                }
            }
        }
    }

    override suspend fun sessions(
        accessToken: String,
        fieldId: String,
        date: String,
    ): ApiResult<List<VenueSession>> {
        val url = "${baseUrl.trimEnd('/')}$SESSIONS_PATH"
        val body = buildJsonObject {
            put("fieldId", fieldId)
            put("isIndoor", IS_INDOOR)
            put("placeTypeId", PLACE_TYPE_ID)
            put("searchDate", date)
            put("sportTypeId", SPORT_TYPE_ID)
        }.toString()

        val request = SchoolHttp.requestBuilder(accessToken, url)
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

        return when (val raw = execute(request)) {
            is SchoolHttp.Raw.Failed -> raw.result
            is SchoolHttp.Raw.Response -> {
                VenueResponseParser.failureKind(raw.status, raw.body)?.let { kind ->
                    // 业务拒绝的正文要留着：主页靠其中的「请勿超期预定 / 请勿连续操作」
                    // 区分“还没放场、稍后再来”和真正的服务异常。
                    val message = if (kind == FailureKind.BUSINESS) raw.body else null
                    return ApiResult.Failure(kind, raw.status, message)
                }
                // 学校约定：200 + 空 body 表示这个片区当天没有场次。
                if (raw.body.isBlank()) {
                    return ApiResult.Success(emptyList())
                }
                val field = VenueFields.live.firstOrNull { it.id == fieldId }
                    ?: VenueField(fieldId, "")
                val sessions = VenueResponseParser.parseSessions(raw.body, field)
                if (sessions == null) {
                    ApiResult.Failure(FailureKind.SERVER, raw.status, "sessions payload")
                } else {
                    ApiResult.Success(sessions)
                }
            }
        }
    }

    override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
        val url = "${baseUrl.trimEnd('/')}$RESERVE_PATH"
        val body = buildJsonObject {
            // number 始终是规则上限，不是本单实际场次数。
            put("number", request.maxSessions)
            put("orderUseDate", request.orderUseDate)
            put(
                "requestsList",
                buildJsonArray {
                    request.sessionIds.forEach { sessionId ->
                        add(buildJsonObject { put("sessionsId", sessionId) })
                    }
                },
            )
            put("fieldName", request.fieldName)
            put("fieldId", request.fieldId)
            put("siteName", request.siteName)
            put("sportTypeName", request.sportTypeName)
            put("sportTypeId", request.sportTypeId)
        }.toString()

        val httpRequest = SchoolHttp.requestBuilder(accessToken, url)
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

        return when (val raw = execute(httpRequest)) {
            is SchoolHttp.Raw.Failed -> ReserveOutcome.Transient
            is SchoolHttp.Raw.Response -> ReserveClassifier.classify(raw.status, raw.body)
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://zhcgm.swun.edu.cn/onesports-gateway"

        private const val RULE_PATH = "/wechat-c/api/wechat/memberBookController/sessionsRuleList"
        private const val SESSIONS_PATH = "/wechat-c/api/wechat/memberBookController/weChatSessionsList"
        private const val RESERVE_PATH = "/business-service/orders/weChatSessionsReserve"
        private const val SPORT_TYPE_ID = "2"
        private const val PLACE_TYPE_ID = "11"
        private const val IS_INDOOR = "YES"

        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .dispatcher(
                okhttp3.Dispatcher().apply {
                    maxRequests = 64
                    maxRequestsPerHost = 30
                },
            )
            .cookieJar(CookieJar.NO_COOKIES)
            .build()
    }
}
