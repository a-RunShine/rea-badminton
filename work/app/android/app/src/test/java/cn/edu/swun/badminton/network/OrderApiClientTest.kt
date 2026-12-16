package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.OrderActionResult
import cn.edu.swun.badminton.engine.OrderStatus
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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

class OrderApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var api: OrderApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = OrderApiClient(
            client = OkHttpClient(),
            baseUrl = server.url("/onesports-gateway").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `find all orders is a paged get with both token headers`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"content":[{"orderId":"o-1","orderStatus":"TO_PAY"}]}""",
            ),
        )

        val result = api.findAll("token-1")

        assertTrue(result is ApiResult.Success)
        val orders = (result as ApiResult.Success).value
        assertEquals("o-1", orders.single().orderId)
        assertEquals(OrderStatus.TO_PAY, orders.single().status)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals(
            "/onesports-gateway/business-service/orders/weChatFindAllOrder?page=0&size=20",
            request.path,
        )
        assertEquals("token-1", request.getHeader("X-UserToken"))
        assertEquals("token-1", request.getHeader("token"))
    }

    @Test
    fun `a non readable order list is a server failure not an empty page`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0}"""))

        val result = api.findAll("token-1")

        assertTrue(result is ApiResult.Failure)
        assertEquals(FailureKind.SERVER, (result as ApiResult.Failure).kind)
    }

    @Test
    fun `cancel sends a put with only the order id`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0}"""))

        val result = api.cancelUnpaid("token-1", "o-1")

        assertEquals(OrderActionResult.Success, result)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/onesports-gateway/business-service/orders/weChatCancelOrder", request.path)
        assertEquals("token-1", request.getHeader("token"))
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("o-1", body["orderId"]!!.jsonPrimitive.content)
        assertEquals(1, body.size)
    }

    @Test
    fun `a failed cancel carries the school reason`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"code":500,"msg":"订单已超过可取消时间"}"""),
        )

        val result = api.cancelUnpaid("token-1", "o-1")

        assertEquals(OrderActionResult.Failure("订单已超过可取消时间"), result)
    }

    @Test
    fun `paid orders are checked for place back before refund`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0}"""))

        assertEquals(OrderActionResult.Success, api.checkPlaceBack("token-1", "o-1"))
        assertEquals(OrderActionResult.Success, api.applyRefund("token-1", "o-1"))

        val check = server.takeRequest()
        assertEquals("POST", check.method)
        assertEquals(
            "/onesports-gateway/business-service/api/weChatController/checkPlaceBack",
            check.path,
        )
        assertEquals("o-1", bodyOrderId(check.body.readUtf8()))

        val refund = server.takeRequest()
        assertEquals("POST", refund.method)
        assertEquals("/onesports-gateway/business-service/orders/ApplyRefund/", refund.path)
        assertEquals("o-1", bodyOrderId(refund.body.readUtf8()))
        assertEquals("token-1", refund.getHeader("X-UserToken"))
    }

    @Test
    fun `a refund business code other than zero is a failure`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"code":1,"msg":"退款申请失败"}"""),
        )

        assertEquals(
            OrderActionResult.Failure("退款申请失败"),
            api.applyRefund("token-1", "o-1"),
        )
    }

    @Test
    fun `a network error becomes a failure with a readable message`() = runTest {
        server.shutdown()

        val result = api.cancelUnpaid("token-1", "o-1")

        assertTrue(result is OrderActionResult.Failure)
        assertTrue((result as OrderActionResult.Failure).message!!.isNotBlank())
    }

    private fun bodyOrderId(body: String): String =
        Json.parseToJsonElement(body).jsonObject["orderId"]!!.jsonPrimitive.content
}
