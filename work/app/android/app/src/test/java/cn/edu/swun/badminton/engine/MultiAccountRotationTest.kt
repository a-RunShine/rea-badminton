package cn.edu.swun.badminton.engine

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 20 个账号的轮换节拍：每拍一个账号、按名单顺序、单账号间隔仍为 5.6 秒。
 * 账号失效后下一拍立即按剩下的账号数重算。
 */
class MultiAccountRotationTest {

    private class FakeClock(var now: Long = 0L) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private class FakeApi : VenueApi {
        val tokens = mutableListOf<String>()

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
            ApiResult.Success(BookingRule(3))

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> {
            tokens += accessToken
            return ApiResult.Success(emptyList())
        }

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome =
            ReserveOutcome.Transient
    }

    private fun accounts(count: Int) = (1..count).map { EngineAccount("a$it", "t$it") }

    private fun scheduler(
        clock: FakeClock,
        api: FakeApi,
        accounts: List<EngineAccount>,
        locks: AccountLocks = AccountLocks(),
    ) = SessionsQueryScheduler(
        clock = clock,
        api = api,
        accounts = { accounts },
        accountLocks = locks,
    )

    @Test
    fun `twenty accounts rotate in list order and each account still waits 5 point 6 seconds`() = runTest {
        val clock = FakeClock()
        val api = FakeApi()
        val scheduler = scheduler(clock, api, accounts(20))

        val interval = scheduler.tickIntervalMillis(20)
        assertEquals(280L, interval)

        repeat(40) { index ->
            clock.now = index * interval
            assertTrue(scheduler.runBeat() is QueryBeat.Queried)
        }

        val expected = (1..20).map { "t$it" } + (1..20).map { "t$it" }
        assertEquals(expected, api.tokens)

        val firstTurn = api.tokens.take(20)
        val secondTurn = api.tokens.drop(20)
        assertEquals(firstTurn.toSet().size, 20)
        assertEquals(firstTurn, secondTurn)
    }

    @Test
    fun `five accounts produce a 1 point 12 second beat`() {
        val scheduler = scheduler(FakeClock(), FakeApi(), accounts(5))

        assertEquals(1_120L, scheduler.tickIntervalMillis(5))
    }

    @Test
    fun `an invalid account is removed and the beat is recomputed from the remaining count`() = runTest {
        val clock = FakeClock()
        val api = FakeApi()
        val scheduler = scheduler(clock, api, accounts(5))

        scheduler.runBeat()
        scheduler.runBeat()
        scheduler.markInvalid("a2")
        scheduler.restoreAccount("a3")

        val available = scheduler.availableAccounts()
        assertEquals(listOf("a1", "a3", "a4", "a5"), available.map { it.id })
        assertEquals(1_400L, scheduler.tickIntervalMillis(available.size))

        val seen = mutableListOf<String>()
        repeat(20) { index ->
            clock.now = 1_400L + index * 1_400L
            val beat = scheduler.runBeat()
            if (beat is QueryBeat.Queried) seen += beat.account.id
        }

        assertTrue("a2" !in seen)
        assertEquals(setOf("a1", "a3", "a4", "a5"), seen.toSet())
    }

    @Test
    fun `a restored account comes back into the rotation`() = runTest {
        val clock = FakeClock()
        val api = FakeApi()
        val scheduler = scheduler(clock, api, accounts(3))

        scheduler.markInvalid("a2")
        assertEquals(listOf("a1", "a3"), scheduler.availableAccounts().map { it.id })

        scheduler.restoreAccount("a2")
        assertEquals(listOf("a1", "a2", "a3"), scheduler.availableAccounts().map { it.id })

        clock.now = 5_600
        repeat(3) { index ->
            clock.now = 5_600L + index * 1_866L
            scheduler.runBeat()
        }
        assertTrue("t2" in api.tokens)
    }

    @Test
    fun `an account busy with an order is skipped for that beat`() = runTest {
        val clock = FakeClock()
        val api = FakeApi()
        val locks = AccountLocks()
        val scheduler = scheduler(clock, api, accounts(1), locks)

        val lock = locks.lockFor("a1")
        assertTrue(lock.tryLock())
        try {
            assertEquals(QueryBeat.Busy, scheduler.runBeat())
            assertTrue(api.tokens.isEmpty())
        } finally {
            lock.unlock()
        }

        clock.now = 5_600
        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
    }

    @Test
    fun `all accounts invalid is the only stop condition`() = runTest {
        val clock = FakeClock()
        val api = FakeApi()
        val scheduler = scheduler(clock, api, accounts(20))

        (1..20).forEach { scheduler.markInvalid("a$it") }

        assertEquals(QueryBeat.NoAccounts, scheduler.runBeat())
        assertTrue(api.tokens.isEmpty())
        assertEquals(5_600L, scheduler.tickIntervalMillis(scheduler.availableAccounts().size))
    }
}
