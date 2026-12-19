package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.ReserveOutcome
import cn.edu.swun.badminton.engine.ReserveRequest
import cn.edu.swun.badminton.engine.VenueFields
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VenueApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var api: VenueApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = VenueApiClient(
            client = OkHttpClient(),
            baseUrl = server.url("/onesports-gateway").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `sessions sends both token headers and the exact body`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[[{"id":"s1","openDate":"2026-12-09","openStartTime":"18:00","openEndTime":"19:00","placeName":"01号羽毛球场地","sessionsStatus":"AVAILABLE","bookOrder":0,"maxOrders":2}]]""",
            ),
        )

        val result = api.sessions("token-1", VenueFields.field1to6.id, "2026-12-09")

        assertTrue(result is ApiResult.Success)
        assertEquals(1, (result as ApiResult.Success).value.size)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals(
            "/onesports-gateway/wechat-c/api/wechat/memberBookController/weChatSessionsList",
            request.path,
        )
        assertEquals("token-1", request.getHeader("X-UserToken"))
        assertEquals("token-1", request.getHeader("token"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))

        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals(VenueFields.field1to6.id, body["fieldId"]!!.jsonPrimitive.content)
        assertEquals("YES", body["isIndoor"]!!.jsonPrimitive.content)
        assertEquals("11", body["placeTypeId"]!!.jsonPrimitive.content)
        assertEquals("2026-12-09", body["searchDate"]!!.jsonPrimitive.content)
        assertEquals("2", body["sportTypeId"]!!.jsonPrimitive.content)
        assertEquals(5, body.size)
    }

    @Test
    fun `empty body means no sessions that day`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))

        val result = api.sessions("token-1", VenueFields.field1to6.id, "2026-12-09")

        assertTrue(result is ApiResult.Success)
        assertTrue((result as ApiResult.Success).value.isEmpty())
    }

    @Test
    fun `sessions are flattened from groups and normalized`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[
                  [{"id":"s1","openDate":"2026-12-09","openStartTime":"18:00","openEndTime":"19:00","placeName":"01号","sessionsStatus":"AVAILABLE","bookOrder":0,"maxOrders":1}],
                  [{"id":9002,"openDate":"2026-12-09","openStartTime":"19:00:00","openEndTime":"20:00:00","placeName":"02号","sessionsStatus":"FULLY_BOOKED","bookOrder":1,"maxOrders":1}]
                ]""",
            ),
        )

        val sessions = (api.sessions("t", VenueFields.field1to6.id, "2026-12-09") as ApiResult.Success).value

        assertEquals(listOf("s1", "9002"), sessions.map { it.id })
        assertEquals("18:00:00", sessions[0].startTime)
        assertEquals(VenueFields.field1to6.id, sessions[0].fieldId)
        assertEquals("1~6号羽毛球区", sessions[0].fieldName)
        assertTrue(sessions[0].isAvailable)
        assertEquals(false, sessions[1].isBookable)
    }

    @Test
    fun `rule uses the misspelled sport query and reads number`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"number":3,"other":"x"}"""))

        val result = api.rule("token-r")

        assertEquals(3, (result as ApiResult.Success).value.maxSessions)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals(
            "/onesports-gateway/wechat-c/api/wechat/memberBookController/sessionsRuleList?soprtTypeId=2",
            request.path,
        )
        assertEquals("token-r", request.getHeader("X-UserToken"))
        assertEquals("token-r", request.getHeader("token"))
    }

    @Test
    fun `rule number can be wrapped in data`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":200,"data":{"number":2}}"""))
        assertEquals(2, (api.rule("t") as ApiResult.Success).value.maxSessions)
    }

    @Test
    fun `401 and 403 are auth failures`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"msg":"unauthorized"}"""))
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"msg":"forbidden"}"""))

        val first = api.sessions("t", VenueFields.field1to6.id, "2026-12-09")
        val second = api.rule("t")

        assertEquals(FailureKind.AUTH, (first as ApiResult.Failure).kind)
        assertEquals(FailureKind.AUTH, (second as ApiResult.Failure).kind)
    }

    @Test
    fun `business code 403 and login wording are auth failures`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":403,"msg":"需要用户登录"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":401,"msg":"token expired"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":403}"""))

        assertEquals(FailureKind.AUTH, (api.sessions("t", VenueFields.field1to6.id, "2026-12-09") as ApiResult.Failure).kind)
        assertEquals(FailureKind.AUTH, (api.rule("t") as ApiResult.Failure).kind)
        assertEquals(FailureKind.AUTH, (api.sessions("t", VenueFields.field1to6.id, "2026-12-09") as ApiResult.Failure).kind)
    }

    @Test
    fun `5xx is a server failure, not an empty day`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"msg":"boom"}"""))
        server.enqueue(MockResponse().setResponseCode(503).setBody(""))

        val sessions = api.sessions("t", VenueFields.field1to6.id, "2026-12-09")
        val rule = api.rule("t")

        assertEquals(FailureKind.SERVER, (sessions as ApiResult.Failure).kind)
        assertEquals(500, sessions.httpStatus)
        assertEquals(FailureKind.SERVER, (rule as ApiResult.Failure).kind)
    }

    @Test
    fun `a throttled rule rejection keeps the response body for the duty checker`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400).setBody("""{"msg":"请勿连续操作"}"""),
        )

        val result = api.rule("t") as ApiResult.Failure

        assertEquals(FailureKind.BUSINESS, result.kind)
        assertTrue(result.message.orEmpty().contains("请勿连续操作"))
    }

    @Test
    fun `connection failure is a network failure`() = runTest {
        server.shutdown()

        val result = api.sessions("t", VenueFields.field1to6.id, "2026-12-09")

        assertEquals(FailureKind.NETWORK, (result as ApiResult.Failure).kind)
    }

    @Test
    fun `malformed 200 payload is a server failure, not an empty day`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("not json"))

        val result = api.sessions("t", VenueFields.field1to6.id, "2026-12-09")

        assertEquals(FailureKind.SERVER, (result as ApiResult.Failure).kind)
    }

    @Test
    fun `unknown session objects are a server failure, not an empty day`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[[{"foo":"bar"}]]"""))

        val result = api.sessions("t", VenueFields.field1to6.id, "2026-12-09")

        assertEquals(FailureKind.SERVER, (result as ApiResult.Failure).kind)
    }

    @Test
    fun `an empty array is a real empty day`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[[]]"""))

        val result = api.sessions("t", VenueFields.field1to6.id, "2026-12-09")

        assertTrue(result is ApiResult.Success)
        assertTrue((result as ApiResult.Success).value.isEmpty())
    }

    @Test
    fun `reserve sends the exact body and always the rule limit`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":200,"orderId":"o-1"}"""))

        val outcome = api.reserve(
            "token-2",
            ReserveRequest(
                maxSessions = 3,
                orderUseDate = "1796745600000",
                sessionIds = listOf("s1", "s2"),
                fieldId = VenueFields.field1to6.id,
                fieldName = VenueFields.field1to6.name,
                siteName = "02号羽毛球场地",
            ),
        )

        assertEquals(ReserveOutcome.Booked("o-1"), outcome)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals(
            "/onesports-gateway/business-service/orders/weChatSessionsReserve",
            request.path,
        )
        assertEquals("token-2", request.getHeader("X-UserToken"))
        assertEquals("token-2", request.getHeader("token"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))

        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals(8, body.size)
        assertEquals(3, body["number"]!!.jsonPrimitive.int)
        assertEquals("1796745600000", body["orderUseDate"]!!.jsonPrimitive.content)
        assertEquals(VenueFields.field1to6.id, body["fieldId"]!!.jsonPrimitive.content)
        assertEquals(VenueFields.field1to6.name, body["fieldName"]!!.jsonPrimitive.content)
        assertEquals("02号羽毛球场地", body["siteName"]!!.jsonPrimitive.content)
        assertEquals("羽毛球", body["sportTypeName"]!!.jsonPrimitive.content)
        assertEquals("2", body["sportTypeId"]!!.jsonPrimitive.content)
        val requests = body["requestsList"]!!.jsonArray
        assertEquals(
            listOf("s1", "s2"),
            requests.map { it.jsonObject["sessionsId"]!!.jsonPrimitive.content },
        )
    }

    @Test
    fun `reserve 5xx is transient`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody(""))

        assertEquals(
            ReserveOutcome.Transient,
            api.reserve("t", reserveRequest()),
        )
    }

    @Test
    fun `reserve connection failure is transient`() = runTest {
        server.shutdown()

        assertEquals(
            ReserveOutcome.Transient,
            api.reserve("t", reserveRequest()),
        )
    }

    @Test
    fun `reserve auth failure is recognised`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"forbidden"}"""))

        assertEquals(
            ReserveOutcome.AuthExpired,
            api.reserve("t", reserveRequest()),
        )
    }

    @Test
    fun `rule response with a Date header reports a clock sample`() = runTest {
        val serverMillis = java.time.Instant.parse("2026-12-19T10:30:33Z").toEpochMilli()
        val localMillis = serverMillis - 7_200L
        val samples = mutableListOf<Pair<Long, Long>>()
        val clockedApi = VenueApiClient(
            client = OkHttpClient(),
            baseUrl = server.url("/onesports-gateway").toString().trimEnd('/'),
            onClockSample = { offset, rtt -> samples += offset to rtt },
            wallClockMillis = { localMillis },
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Date", "Sat, 19 Dec 2026 10:30:33 GMT")
                .setBody("""{"number":3}"""),
        )

        val result = clockedApi.rule("token-r")

        assertTrue(result is ApiResult.Success)
        assertEquals(1, samples.size)
        assertEquals(7_200L, samples.single().first)
        assertEquals(0L, samples.single().second)
    }

    @Test
    fun `response without a parseable Date header reports no clock sample`() = runTest {
        val samples = mutableListOf<Pair<Long, Long>>()
        val clockedApi = VenueApiClient(
            client = OkHttpClient(),
            baseUrl = server.url("/onesports-gateway").toString().trimEnd('/'),
            onClockSample = { offset, rtt -> samples += offset to rtt },
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Date", "not a date")
                .setBody("""{"number":3}"""),
        )

        assertTrue(clockedApi.rule("token-r") is ApiResult.Success)
        assertTrue(samples.isEmpty())
    }

    @Test
    fun `clock sample needs a parseable Date and falls back to zero without one`() {
        val response = SchoolHttp.Raw.Response(
            status = 200,
            body = "{}",
            dateHeader = null,
            sentAtMillis = 1_000L,
            receivedAtMillis = 1_050L,
        )

        assertEquals(null, response.clockSample())
        // 默认参数保持旧调用方编译：无 Date 时样本为空。
        assertEquals(null, SchoolHttp.Raw.Response(200, "{}").clockSample())
    }

    @Test
    fun `sessions error response with a Date header still reports a clock sample`() = runTest {
        val serverMillis = java.time.Instant.parse("2026-12-19T10:30:33Z").toEpochMilli()
        val samples = mutableListOf<Pair<Long, Long>>()
        val clockedApi = VenueApiClient(
            client = OkHttpClient(),
            baseUrl = server.url("/onesports-gateway").toString().trimEnd('/'),
            onClockSample = { offset, rtt -> samples += offset to rtt },
            wallClockMillis = { serverMillis - 1_500L },
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .addHeader("Date", "Sat, 19 Dec 2026 10:30:33 GMT")
                .setBody("""{"message":"bad"}"""),
        )

        val result = clockedApi.sessions("token-1", VenueFields.field1to6.id, "2026-12-09")

        assertTrue(result is ApiResult.Failure)
        assertEquals(listOf(1_500L to 0L), samples)
    }

    private fun reserveRequest() = ReserveRequest(
        maxSessions = 3,
        orderUseDate = "1796745600000",
        sessionIds = listOf("s1"),
        fieldId = VenueFields.field1to6.id,
        fieldName = VenueFields.field1to6.name,
        siteName = "01号羽毛球场地",
    )
}
