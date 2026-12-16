package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession
import cn.edu.swun.badminton.engine.CancelOutcome
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.OrderAccount
import cn.edu.swun.badminton.engine.OrderAccountSource
import cn.edu.swun.badminton.engine.OrderActionResult
import cn.edu.swun.badminton.engine.OrderApi
import cn.edu.swun.badminton.engine.OrderHistoryStore
import cn.edu.swun.badminton.engine.OrderService
import cn.edu.swun.badminton.engine.OrderStatus
import cn.edu.swun.badminton.engine.RemoteOrder
import cn.edu.swun.badminton.engine.RemoteOrderSession
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderServiceTest {

    private val clock = EngineClock { 5_000L }

    private fun session(
        id: String,
        date: String = "2026-12-09",
        start: String = "18:00:00",
        end: String = "19:00:00",
        place: String = "01号羽毛球场地",
    ) = BookedSession(id, date, start, end, place)

    private fun order(
        orderId: String = "o-1",
        accountId: String = "acc-1",
        accountName: String = "本人",
        status: OrderStatus = OrderStatus.BOOKED,
        date: String = "2026-12-09",
        createdAt: Long = 1_000L,
        sessions: List<BookedSession> = listOf(session("s18")),
    ) = BookedOrder(
        orderId = orderId,
        accountId = accountId,
        accountName = accountName,
        date = date,
        fieldId = "field-1",
        fieldName = "1~6号羽毛球区",
        createdAt = createdAt,
        status = status,
        sessions = sessions,
    )

    private class FakeAccounts(
        private val tokens: Map<String, String?>,
        private val names: Map<String, String> = emptyMap(),
    ) : OrderAccountSource {
        override suspend fun accounts(): List<OrderAccount> =
            tokens.keys.map { OrderAccount(it, names[it] ?: "账号$it") }

        override suspend fun accessToken(accountId: String): String? = tokens[accountId]
    }

    private class FakeStore(initial: List<BookedOrder> = emptyList()) : OrderHistoryStore {
        val orders = initial.associateBy { it.orderId }.toMutableMap()
        val syncedAt = mutableMapOf<String, Long>()

        override suspend fun get(orderId: String): BookedOrder? = orders[orderId]

        override suspend fun ordersBetween(startDate: String, endDate: String): List<BookedOrder> =
            orders.values.filter { it.date in startDate..endDate }

        override suspend fun saveSynced(order: BookedOrder) {
            orders.putIfAbsent(order.orderId, order)
        }

        override suspend fun markStatus(orderId: String, status: OrderStatus, syncedAt: Long) {
            orders[orderId] = orders.getValue(orderId).copy(status = status)
            this.syncedAt[orderId] = syncedAt
        }
    }

    private class FakeApi : OrderApi {
        var listResult: suspend (String) -> ApiResult<List<RemoteOrder>> = {
            ApiResult.Success(emptyList())
        }
        var cancelResult: suspend (String, String) -> OrderActionResult = { _, _ ->
            OrderActionResult.Success
        }
        var checkResult: suspend (String, String) -> OrderActionResult = { _, _ ->
            OrderActionResult.Success
        }
        var refundResult: suspend (String, String) -> OrderActionResult = { _, _ ->
            OrderActionResult.Success
        }

        val listTokens = mutableListOf<String>()
        val calls = mutableListOf<String>()

        override suspend fun findAll(accessToken: String): ApiResult<List<RemoteOrder>> {
            listTokens += accessToken
            return listResult(accessToken)
        }

        override suspend fun cancelUnpaid(
            accessToken: String,
            orderId: String,
        ): OrderActionResult {
            calls += "cancel:$accessToken:$orderId"
            return cancelResult(accessToken, orderId)
        }

        override suspend fun checkPlaceBack(
            accessToken: String,
            orderId: String,
        ): OrderActionResult {
            calls += "check:$accessToken:$orderId"
            return checkResult(accessToken, orderId)
        }

        override suspend fun applyRefund(
            accessToken: String,
            orderId: String,
        ): OrderActionResult {
            calls += "refund:$accessToken:$orderId"
            return refundResult(accessToken, orderId)
        }
    }

    private fun service(
        store: FakeStore,
        api: FakeApi = FakeApi(),
        accounts: FakeAccounts = FakeAccounts(mapOf("acc-1" to "token-1")),
    ) = OrderService(accounts = accounts, store = store, api = api, clock = clock)

    @Test
    fun `cancel failure keeps the order and surfaces the school reason`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.TO_PAY)))
        val api = FakeApi().apply {
            cancelResult = { _, _ -> OrderActionResult.Failure("订单已超过可取消时间") }
        }

        val outcome = service(store, api).cancel("o-1")

        assertEquals(CancelOutcome.Failed("订单已超过可取消时间"), outcome)
        assertEquals(OrderStatus.TO_PAY, store.orders.getValue("o-1").status)
        assertNull(store.syncedAt["o-1"])
        assertEquals(listOf("cancel:token-1:o-1"), api.calls)
    }

    @Test
    fun `cancel failure without a school message still says why it failed`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.TO_PAY)))
        val api = FakeApi().apply {
            cancelResult = { _, _ -> OrderActionResult.Failure(null) }
        }

        val outcome = service(store, api).cancel("o-1")

        assertEquals(CancelOutcome.Failed("学校没有说明原因"), outcome)
        assertEquals(OrderStatus.TO_PAY, store.orders.getValue("o-1").status)
    }

    @Test
    fun `a successful unpaid cancel marks the order cancelled`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.TO_PAY)))

        val outcome = service(store, FakeApi()).cancel("o-1")

        assertEquals(CancelOutcome.Cancelled, outcome)
        assertEquals(OrderStatus.CANCELLED, store.orders.getValue("o-1").status)
        assertEquals(5_000L, store.syncedAt["o-1"])
    }

    @Test
    fun `a paid order is checked for place back then refunded`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.PAID)))
        val api = FakeApi()

        val outcome = service(store, api).cancel("o-1")

        assertEquals(CancelOutcome.RefundRequested, outcome)
        assertEquals(listOf("check:token-1:o-1", "refund:token-1:o-1"), api.calls)
        assertEquals(OrderStatus.CANCELLED, store.orders.getValue("o-1").status)
    }

    @Test
    fun `if place back is refused the refund is not attempted and the order stays`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.PAID)))
        val api = FakeApi().apply {
            checkResult = { _, _ -> OrderActionResult.Failure("已过退订时间") }
        }

        val outcome = service(store, api).cancel("o-1")

        assertEquals(CancelOutcome.Failed("已过退订时间"), outcome)
        assertEquals(listOf("check:token-1:o-1"), api.calls)
        assertEquals(OrderStatus.PAID, store.orders.getValue("o-1").status)
    }

    @Test
    fun `a refund refusal keeps the paid order`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.PAID)))
        val api = FakeApi().apply {
            refundResult = { _, _ -> OrderActionResult.Failure("退款申请失败") }
        }

        val outcome = service(store, api).cancel("o-1")

        assertEquals(CancelOutcome.Failed("退款申请失败"), outcome)
        assertEquals(OrderStatus.PAID, store.orders.getValue("o-1").status)
    }

    @Test
    fun `cancel uses the token of the account that owns the order`() = runTest {
        val store = FakeStore(
            listOf(order(orderId = "o-2", accountId = "acc-2", status = OrderStatus.TO_PAY)),
        )
        val api = FakeApi()
        val accounts = FakeAccounts(mapOf("acc-1" to "token-1", "acc-2" to "token-2"))

        service(store, api, accounts).cancel("o-2")

        assertEquals(listOf("cancel:token-2:o-2"), api.calls)
    }

    @Test
    fun `cancel fails cleanly when the order is unknown or the token is gone`() = runTest {
        val store = FakeStore(listOf(order(orderId = "o-2", accountId = "acc-2")))
        val accounts = FakeAccounts(mapOf("acc-1" to "token-1", "acc-2" to null))

        assertEquals(
            CancelOutcome.Failed("订单不存在"),
            service(store, FakeApi(), accounts).cancel("missing"),
        )
        assertEquals(
            CancelOutcome.Failed("账号凭证不可用，请重新登录"),
            service(store, FakeApi(), accounts).cancel("o-2"),
        )
    }

    @Test
    fun `sync merges a school cancellation into the local order`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.TO_PAY)))
        val api = FakeApi().apply {
            listResult = {
                ApiResult.Success(
                    listOf(
                        RemoteOrder(
                            orderId = "o-1",
                            status = OrderStatus.CANCELLED,
                            rawStatus = "CANCELLED",
                        ),
                    ),
                )
            }
        }

        val report = service(store, api).sync()

        assertEquals(1, report.syncedAccounts)
        assertTrue(report.failedAccounts.isEmpty())
        assertEquals(1, report.cancelledOrders)
        assertEquals(OrderStatus.CANCELLED, store.orders.getValue("o-1").status)
        assertEquals(5_000L, store.syncedAt["o-1"])
        assertEquals(listOf("token-1"), api.listTokens)
    }

    @Test
    fun `sync keeps the local status when the school sends an unknown status`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.PAID)))
        val api = FakeApi().apply {
            listResult = {
                ApiResult.Success(
                    listOf(RemoteOrder(orderId = "o-1", status = null, rawStatus = "SOMETHING_NEW")),
                )
            }
        }

        service(store, api).sync()

        assertEquals(OrderStatus.PAID, store.orders.getValue("o-1").status)
    }

    @Test
    fun `sync adds an order that only exists on the school side`() = runTest {
        val store = FakeStore()
        val api = FakeApi().apply {
            listResult = {
                ApiResult.Success(
                    listOf(
                        RemoteOrder(
                            orderId = "server-1",
                            status = OrderStatus.PAID,
                            rawStatus = "PAID",
                            date = "2026-12-08",
                            createdAt = 900L,
                            fieldId = "field-1",
                            fieldName = "1~6号羽毛球区",
                            sessions = listOf(
                                RemoteOrderSession(
                                    sessionId = "s9",
                                    date = "2026-12-08",
                                    startTime = "18:00:00",
                                    endTime = "19:00:00",
                                    placeName = "02号羽毛球场地",
                                ),
                            ),
                        ),
                    ),
                )
            }
        }

        service(
            store = store,
            api = api,
            accounts = FakeAccounts(
                tokens = mapOf("acc-1" to "token-1"),
                names = mapOf("acc-1" to "本人"),
            ),
        ).sync()

        val added = store.orders.getValue("server-1")
        assertEquals("acc-1", added.accountId)
        assertEquals("本人", added.accountName)
        assertEquals(OrderStatus.PAID, added.status)
        assertEquals("2026-12-08", added.date)
        assertEquals(900L, added.createdAt)
        assertEquals(listOf("s9"), added.sessions.map { it.sessionId })
    }

    @Test
    fun `one account failing does not stop the others and is reported by name`() = runTest {
        val store = FakeStore()
        val api = FakeApi().apply {
            listResult = { token ->
                if (token == "token-a") {
                    ApiResult.Failure(FailureKind.AUTH, 403, "需要用户登录")
                } else {
                    ApiResult.Success(
                        listOf(
                            RemoteOrder(
                                orderId = "b-1",
                                status = OrderStatus.TO_PAY,
                                rawStatus = "TO_PAY",
                                date = "2026-12-09",
                                sessions = listOf(
                                    RemoteOrderSession(
                                        "s1",
                                        "2026-12-09",
                                        "18:00:00",
                                        "19:00:00",
                                        "01号羽毛球场地",
                                    ),
                                ),
                            ),
                        ),
                    )
                }
            }
        }
        val accounts = FakeAccounts(
            tokens = mapOf("acc-a" to "token-a", "acc-b" to "token-b"),
            names = mapOf("acc-a" to "阿凯", "acc-b" to "本人"),
        )

        val report = service(store, api, accounts).sync()

        assertEquals(1, report.syncedAccounts)
        assertEquals(listOf("阿凯"), report.failedAccounts)
        assertTrue(store.orders.containsKey("b-1"))
        assertEquals("acc-b", store.orders.getValue("b-1").accountId)
    }

    @Test
    fun `a thrown network error for one account is isolated too`() = runTest {
        val store = FakeStore()
        val api = FakeApi().apply {
            listResult = { token ->
                if (token == "token-a") throw RuntimeException("boom") else ApiResult.Success(emptyList())
            }
        }
        val accounts = FakeAccounts(mapOf("acc-a" to "token-a", "acc-b" to "token-b"))

        val report = service(store, api, accounts).sync()

        assertEquals(1, report.syncedAccounts)
        assertEquals(1, report.failedAccounts.size)
    }

    @Test
    fun `sync does not delete local orders when a school response is a failure`() = runTest {
        val store = FakeStore(listOf(order(status = OrderStatus.TO_PAY)))
        val api = FakeApi().apply {
            listResult = { ApiResult.Failure(FailureKind.SERVER, 500, "server") }
        }

        service(store, api).sync()

        assertEquals(OrderStatus.TO_PAY, store.orders.getValue("o-1").status)
    }
}
