package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookingRule
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.ReserveOutcome
import cn.edu.swun.badminton.engine.ReserveRequest
import cn.edu.swun.badminton.engine.VenueApi
import cn.edu.swun.badminton.engine.VenueSession
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VenueAccountCheckerTest {

    private class FakeApi(
        private val handler: suspend (String) -> ApiResult<BookingRule>,
    ) : VenueApi {
        override suspend fun rule(accessToken: String): ApiResult<BookingRule> = handler(accessToken)

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())

        override suspend fun reserve(
            accessToken: String,
            request: ReserveRequest,
        ): ReserveOutcome = ReserveOutcome.Transient
    }

    private val accounts = listOf(
        DutyAccountRef("a1", "账号0001", "t1"),
        DutyAccountRef("a2", "账号0002", "t2"),
    )

    @Test
    fun `all accounts are probed in parallel with one rule request each`() = runTest {
        val started = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val api = FakeApi {
            started.incrementAndGet()
            gate.await()
            ApiResult.Success(BookingRule(3))
        }
        val checker = VenueAccountChecker({ accounts }, api)

        val job = async { checker.checkAll() }
        runCurrent()

        assertEquals(2, started.get())

        gate.complete(Unit)
        val checks = job.await()

        assertEquals(2, checks.size)
        assertTrue(checks.all { it.available })
    }

    @Test
    fun `auth failures mark the account expired and write the status`() = runTest {
        val statuses = mutableListOf<Pair<String, DutyAccountState>>()
        val api = FakeApi { token ->
            if (token == "t2") {
                ApiResult.Failure(FailureKind.AUTH, httpStatus = 403, message = "需要用户登录")
            } else {
                ApiResult.Success(BookingRule(3))
            }
        }
        val checker = VenueAccountChecker(
            accounts = { accounts },
            api = api,
            onStatus = { id, state -> statuses += id to state },
        )

        val checks = checker.checkAll()

        assertEquals(DutyAccountState.AVAILABLE, checks[0].state)
        assertEquals(DutyAccountState.AUTH_EXPIRED, checks[1].state)
        assertEquals(listOf("a1" to DutyAccountState.AVAILABLE, "a2" to DutyAccountState.AUTH_EXPIRED), statuses)
    }

    @Test
    fun `network failures are retried once and then reported as unconfirmed`() = runTest {
        val statuses = mutableListOf<Pair<String, DutyAccountState>>()
        val calls = AtomicInteger()
        val delays = mutableListOf<Long>()
        val api = FakeApi { calls.incrementAndGet(); ApiResult.Failure(FailureKind.NETWORK) }
        val checker = VenueAccountChecker(
            accounts = { accounts },
            api = api,
            onStatus = { id, state -> statuses += id to state },
            pause = { delays += it },
        )

        val checks = checker.checkAll()

        assertEquals(4, calls.get())
        assertEquals(listOf(5_600L, 5_600L), delays)
        assertTrue(checks.all { it.state == DutyAccountState.UNCONFIRMED })
        assertTrue(statuses.isEmpty())
    }

    @Test
    fun `a throttled check is retried once after one order interval`() = runTest {
        val calls = AtomicInteger()
        val delays = mutableListOf<Long>()
        val api = FakeApi {
            if (calls.incrementAndGet() == 1) {
                ApiResult.Failure(FailureKind.BUSINESS, httpStatus = 400, message = "请勿连续操作")
            } else {
                ApiResult.Success(BookingRule(3))
            }
        }
        val checker = VenueAccountChecker(
            accounts = { listOf(accounts[0]) },
            api = api,
            pause = { delays += it },
        )

        val check = checker.checkAll().single()

        assertEquals(2, calls.get())
        assertEquals(listOf(5_600L), delays)
        assertEquals(DutyAccountState.AVAILABLE, check.state)
    }

    @Test
    fun `a network error is retried once before giving up`() = runTest {
        val calls = AtomicInteger()
        val api = FakeApi {
            if (calls.incrementAndGet() == 1) {
                ApiResult.Failure(FailureKind.NETWORK)
            } else {
                ApiResult.Success(BookingRule(3))
            }
        }
        val checker = VenueAccountChecker(
            accounts = { listOf(accounts[0]) },
            api = api,
            pause = { },
        )

        assertEquals(DutyAccountState.AVAILABLE, checker.checkAll().single().state)
        assertEquals(2, calls.get())
    }

    @Test
    fun `a still throttled check is unconfirmed rather than invalid`() = runTest {
        val statuses = mutableListOf<Pair<String, DutyAccountState>>()
        val api = FakeApi {
            ApiResult.Failure(FailureKind.BUSINESS, httpStatus = 400, message = "请勿连续操作")
        }
        val checker = VenueAccountChecker(
            accounts = { listOf(accounts[0]) },
            api = api,
            onStatus = { id, state -> statuses += id to state },
            pause = { },
        )

        val check = checker.checkAll().single()

        assertEquals(DutyAccountState.UNCONFIRMED, check.state)
        assertTrue(statuses.isEmpty())
    }

    @Test
    fun `an ordinary 400 is reported as unconfirmed without a retry`() = runTest {
        val calls = AtomicInteger()
        val delays = mutableListOf<Long>()
        val api = FakeApi {
            calls.incrementAndGet()
            ApiResult.Failure(FailureKind.BUSINESS, httpStatus = 400, message = "参数错误")
        }
        val checker = VenueAccountChecker(
            accounts = { listOf(accounts[0]) },
            api = api,
            pause = { delays += it },
        )

        val check = checker.checkAll().single()

        assertEquals(1, calls.get())
        assertTrue(delays.isEmpty())
        assertEquals(DutyAccountState.UNCONFIRMED, check.state)
        assertEquals("参数错误", check.reason)
    }

    @Test
    fun `an auth failure is not retried`() = runTest {
        val calls = AtomicInteger()
        val delays = mutableListOf<Long>()
        val api = FakeApi {
            calls.incrementAndGet()
            ApiResult.Failure(FailureKind.AUTH, httpStatus = 403, message = "需要用户登录")
        }
        val checker = VenueAccountChecker(
            accounts = { listOf(accounts[0]) },
            api = api,
            pause = { delays += it },
        )

        val check = checker.checkAll().single()

        assertEquals(DutyAccountState.AUTH_EXPIRED, check.state)
        assertEquals(1, calls.get())
        assertTrue(delays.isEmpty())
    }

    @Test
    fun `one account retrying does not hold back the others`() = runTest {
        val api = FakeApi { token ->
            if (token == "t1") {
                ApiResult.Failure(FailureKind.NETWORK)
            } else {
                ApiResult.Success(BookingRule(3))
            }
        }
        val checker = VenueAccountChecker(
            accounts = { accounts },
            api = api,
            pause = { },
        )

        val checks = checker.checkAll()

        assertEquals(DutyAccountState.UNCONFIRMED, checks[0].state)
        assertEquals(DutyAccountState.AVAILABLE, checks[1].state)
    }

    @Test
    fun `missing token counts as an auth failure without a network call`() = runTest {
        val calls = AtomicInteger()
        val api = FakeApi { calls.incrementAndGet(); ApiResult.Success(BookingRule(3)) }
        val checker = VenueAccountChecker(
            accounts = { listOf(DutyAccountRef("a1", "账号0001", null)) },
            api = api,
        )

        val checks = checker.checkAll()

        assertEquals(0, calls.get())
        assertEquals(DutyAccountState.AUTH_EXPIRED, checks.single().state)
    }
}
