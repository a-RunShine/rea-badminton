package cn.edu.swun.badminton.network

import cn.edu.swun.badminton.engine.OrderActionResult
import cn.edu.swun.badminton.engine.OrderStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderResponseParserTest {

    @Test
    fun `spring page content at the root becomes remote orders`() {
        val body = """
            {
              "content": [
                {
                  "orderId": "o-1",
                  "orderStatus": "TO_PAY",
                  "orderUseDate": "2026-12-09",
                  "createTime": "2026-12-07 18:00:05",
                  "fieldId": "field-1",
                  "orderItems": [
                    {
                      "sessionsId": "s18",
                      "openDate": "2026-12-09",
                      "openStartTime": "18:00",
                      "openEndTime": "19:00",
                      "placeName": "01号羽毛球场地"
                    }
                  ]
                }
              ],
              "totalElements": 1
            }
        """.trimIndent()

        val orders = OrderResponseParser.parseOrders(body)!!

        assertEquals(1, orders.size)
        val order = orders.single()
        assertEquals("o-1", order.orderId)
        assertEquals(OrderStatus.TO_PAY, order.status)
        assertEquals("TO_PAY", order.rawStatus)
        assertEquals("2026-12-09", order.date)
        assertEquals(1, order.sessions.size)
        assertEquals("s18", order.sessions.single().sessionId)
        assertEquals("18:00", order.sessions.single().startTime)
        assertEquals("01号羽毛球场地", order.sessions.single().placeName)
    }

    @Test
    fun `content nested under data is accepted too`() {
        val body = """{"code":0,"data":{"content":[{"orderId":"o-2","status":"PAID"}]}}"""

        val orders = OrderResponseParser.parseOrders(body)!!

        assertEquals("o-2", orders.single().orderId)
        assertEquals(OrderStatus.PAID, orders.single().status)
    }

    @Test
    fun `an empty page is an empty list not a parse failure`() {
        assertEquals(emptyList<Any>(), OrderResponseParser.parseOrders("""{"content":[]}"""))
    }

    @Test
    fun `a body without a content array returns null so nothing is deleted`() {
        assertNull(OrderResponseParser.parseOrders("""{"code":0,"msg":"ok"}"""))
        assertNull(OrderResponseParser.parseOrders("<html>login</html>"))
    }

    @Test
    fun `a content array whose items are unreadable returns null`() {
        assertNull(OrderResponseParser.parseOrders("""{"content":[{"foo":"bar"}]}"""))
    }

    @Test
    fun `known school statuses map and unknown ones stay null`() {
        val body = """
            {"content":[
              {"orderId":"a","orderStatus":"TO_PAY"},
              {"orderId":"b","orderStatus":"UNPAID"},
              {"orderId":"c","orderStatus":"PAID"},
              {"orderId":"d","orderStatus":"TO_USE"},
              {"orderId":"e","orderStatus":"CANCELLED"},
              {"orderId":"f","orderStatus":"已取消"},
              {"orderId":"g","orderStatus":"SOMETHING_NEW"}
            ]}
        """.trimIndent()

        val statuses = OrderResponseParser.parseOrders(body)!!.associate { it.orderId to it.status }

        assertEquals(OrderStatus.TO_PAY, statuses["a"])
        assertEquals(OrderStatus.TO_PAY, statuses["b"])
        assertEquals(OrderStatus.PAID, statuses["c"])
        assertEquals(OrderStatus.PAID, statuses["d"])
        assertEquals(OrderStatus.CANCELLED, statuses["e"])
        assertEquals(OrderStatus.CANCELLED, statuses["f"])
        assertNull(statuses["g"])
    }

    @Test
    fun `millisecond order dates and create times are read in school time`() {
        // 2026-12-09 00:00 UTC+8 = 1796745600000。
        val body = """
            {"content":[{"orderId":"o-1","orderUseDate":"1796745600000","createTime":1796745600000}]}
        """.trimIndent()

        val order = OrderResponseParser.parseOrders(body)!!.single()

        assertEquals("2026-12-09", order.date)
        assertEquals(1796745600000L, order.createdAt)
    }

    @Test
    fun `a message is taken from the school response`() {
        assertEquals(
            "订单已超过可取消时间",
            OrderResponseParser.message("""{"code":500,"msg":"订单已超过可取消时间"}"""),
        )
        assertEquals("失败", OrderResponseParser.message("""{"message":"失败"}"""))
        assertNull(OrderResponseParser.message("""{"code":0}"""))
    }

    @Test
    fun `action success follows http status and business code`() {
        assertTrue(OrderResponseParser.action(200, """{"code":0}""") is OrderActionResult.Success)
        assertTrue(OrderResponseParser.action(200, """{"code":200}""") is OrderActionResult.Success)
        assertTrue(OrderResponseParser.action(200, "") is OrderActionResult.Success)
        assertTrue(OrderResponseParser.action(200, """{"success":true}""") is OrderActionResult.Success)

        val rejected = OrderResponseParser.action(200, """{"code":500,"msg":"已过退订时间"}""")
        assertEquals(OrderActionResult.Failure("已过退订时间"), rejected)

        val httpError = OrderResponseParser.action(500, """{"msg":"学校服务异常"}""")
        assertEquals(OrderActionResult.Failure("学校服务异常"), httpError)

        val falseData = OrderResponseParser.action(200, """{"code":0,"data":false}""")
        assertEquals(OrderActionResult.Failure(null), falseData)
    }
}
