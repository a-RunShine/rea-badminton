package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ReserveClassifierTest {

    @Test
    fun `business code 200 with order id is success`() {
        assertEquals(
            ReserveOutcome.Booked("o-123"),
            ReserveClassifier.classify(200, """{"code":200,"msg":null,"orderId":"o-123"}"""),
        )
    }

    @Test
    fun `success accepts a numeric or string code and order id`() {
        assertEquals(
            ReserveOutcome.Booked("987654"),
            ReserveClassifier.classify(200, """{"code":"200","orderId":987654}"""),
        )
    }

    @Test
    fun `order id is required for success`() {
        val outcome = ReserveClassifier.classify(200, """{"code":200,"orderId":null}""")
        assertEquals(ReserveOutcome.Rejected(null, null), outcome)
    }

    @Test
    fun `throttle wording only skips the round`() {
        assertEquals(
            ReserveOutcome.Throttled,
            ReserveClassifier.classify(200, """{"code":201,"msg":"请勿连续操作,5秒后重试"}"""),
        )
    }

    @Test
    fun `retire wording stops the account for the night`() {
        listOf("限制操作", "无卡不可预约", "账号被限制").forEach { marker ->
            assertEquals(
                ReserveOutcome.Retired,
                ReserveClassifier.classify(200, """{"code":201,"msg":"您的$marker，请联系场馆"}"""),
            )
        }
    }

    @Test
    fun `login expiry is recognised from status and wording`() {
        assertEquals(ReserveOutcome.AuthExpired, ReserveClassifier.classify(403, """{"message":"forbidden"}"""))
        assertEquals(ReserveOutcome.AuthExpired, ReserveClassifier.classify(401, "unauthorized"))
        assertEquals(
            ReserveOutcome.AuthExpired,
            ReserveClassifier.classify(200, """{"code":403,"msg":"需要用户登录"}"""),
        )
        assertEquals(
            ReserveOutcome.AuthExpired,
            ReserveClassifier.classify(400, """{"message":"{403}当前请求需要用户登录"}"""),
        )
    }

    @Test
    fun `network zero and 5xx are transient`() {
        assertEquals(ReserveOutcome.Transient, ReserveClassifier.classify(0, "timeout"))
        assertEquals(ReserveOutcome.Transient, ReserveClassifier.classify(500, """{"msg":"boom"}"""))
        assertEquals(ReserveOutcome.Transient, ReserveClassifier.classify(503, ""))
    }

    @Test
    fun `other rejection names the session that is gone`() {
        val outcome = ReserveClassifier.classify(
            200,
            """{"code":201,"msg":"场次:19:0-20:0已约满，请刷新!"}""",
        )

        assertEquals(ReserveOutcome.Rejected("19:00", "场次:19:0-20:0已约满，请刷新!"), outcome)
    }

    @Test
    fun `other rejection without a session time has no named session`() {
        val outcome = ReserveClassifier.classify(400, """{"code":400,"msg":"参数错误"}""")

        assertEquals(ReserveOutcome.Rejected(null, "参数错误"), outcome)
    }

    @Test
    fun `throttle wins over a 5xx as in the python baseline`() {
        assertEquals(
            ReserveOutcome.Throttled,
            ReserveClassifier.classify(500, """{"msg":"请勿连续操作"}"""),
        )
    }

    @Test
    fun `session time parser accepts half width and full width colons`() {
        assertEquals("09:05", ReserveClassifier.sessionTime("场次:09:5-10:0已约满"))
        assertEquals("19:00", ReserveClassifier.sessionTime("场次：19：0-20：0已约满"))
        assertEquals(null, ReserveClassifier.sessionTime("已约满"))
    }

    @Test
    fun `daily limit wording is recognised as DailyLimitReached`() {
        assertEquals(
            ReserveOutcome.DailyLimitReached,
            ReserveClassifier.classify(200, """{"code":201,"msg":"当前预定场次数大于单日可预约场次数！"}"""),
        )
    }
}
