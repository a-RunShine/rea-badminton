package cn.edu.swun.badminton.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionsQuerySchedulerTest {

    private class FakeClock(var now: Long = 0L) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private class FakeApi(var result: ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())) : VenueApi {
        data class Call(val token: String, val fieldId: String, val date: String, val at: Long)

        val calls = mutableListOf<Call>()
        var ruleResult: ApiResult<BookingRule> = ApiResult.Success(BookingRule(3))
        val ruleCalls = mutableListOf<String>()

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> {
            ruleCalls += accessToken
            return ruleResult
        }

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> {
            calls += Call(accessToken, fieldId, date, clock?.now ?: -1L)
            return result
        }

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome =
            ReserveOutcome.Transient

        var clock: FakeClock? = null
    }

    private fun session(start: String) = VenueSession(
        id = "s-$start",
        openDate = "2026-12-09",
        startTime = start,
        endTime = "19:00:00",
        placeName = "01号羽毛球场地",
        status = "AVAILABLE",
        bookOrder = 0,
        maxOrders = 1,
        fieldId = VenueFields.field1to6.id,
        fieldName = VenueFields.field1to6.name,
    )

    private fun scheduler(
        clock: FakeClock,
        api: FakeApi,
        accounts: List<EngineAccount>,
        fields: List<VenueField> = VenueFields.live,
    ): SessionsQueryScheduler {
        api.clock = clock
        return SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { accounts },
            fields = fields,
        )
    }

    @Test
    fun `a beat writes a query line with account name and seen count`() = runTest {
        val clock = FakeClock(1_000L)
        val api = FakeApi(ApiResult.Success(listOf(session("18:00:00"))))
        val lines = mutableListOf<String>()
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "token-a", "账号90")) },
            fields = VenueFields.live,
            runLog = RunLog { lines += it },
        )

        scheduler.runBeat()

        assertTrue(lines.single().contains("query acc=账号90"))
        assertTrue(lines.single().contains("seen=1"))
    }

    @Test
    fun `a skipped beat is logged with the reason`() = runTest {
        val clock = FakeClock(1_000L)
        val api = FakeApi()
        val lines = mutableListOf<String>()
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "token-a", "账号90")) },
            fields = VenueFields.live,
            runLog = RunLog { lines += it },
        )

        scheduler.runBeat()
        scheduler.runBeat()

        assertTrue(lines.any { it.contains("beat skip acc=账号90 because=throttled") })
    }

    @Test
    fun `single account waits at least 5 point 6 seconds between queries`() = runTest {
        val clock = FakeClock(1_000L)
        val api = FakeApi()
        val accounts = listOf(EngineAccount("a", "token-a"))
        val scheduler = scheduler(clock, api, accounts)

        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
        assertEquals(1, api.calls.size)

        clock.now += 1_000
        assertEquals(QueryBeat.Throttled, scheduler.runBeat())
        clock.now += 4_599
        assertEquals(QueryBeat.Throttled, scheduler.runBeat())
        assertEquals(1, api.calls.size)

        clock.now += 1
        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
        assertEquals(2, api.calls.size)
        assertEquals(5_600L, api.calls[1].at - api.calls[0].at)
    }

    @Test
    fun `two accounts make the beat half the gap`() {
        val scheduler = scheduler(FakeClock(), FakeApi(), listOf(EngineAccount("a", "t"), EngineAccount("b", "t")))
        assertEquals(2_800L, scheduler.tickIntervalMillis(2))
        assertEquals(5_600L, scheduler.tickIntervalMillis(1))
        assertEquals(5_600L, scheduler.tickIntervalMillis(0))
    }

    @Test
    fun `accounts rotate in list order`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        val accounts = listOf(EngineAccount("a", "token-a"), EngineAccount("b", "token-b"))
        val scheduler = scheduler(clock, api, accounts)

        scheduler.runBeat()
        clock.now = 2_800
        scheduler.runBeat()
        clock.now = 5_600
        scheduler.runBeat()

        assertEquals(listOf("token-a", "token-b", "token-a"), api.calls.map { it.token })
    }

    @Test
    fun `only the 1 to 6 field is queried even when all fields are passed in`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        val scheduler = scheduler(clock, api, listOf(EngineAccount("a", "t")), VenueFields.all)

        scheduler.runBeat()
        clock.now = 5_600
        scheduler.runBeat()

        assertEquals(listOf(VenueFields.field1to6.id, VenueFields.field1to6.id), api.calls.map { it.fieldId })
    }

    @Test
    fun `query date is the school tomorrow`() = runTest {
        val clock = FakeClock(
            java.time.LocalDateTime.of(2026, 12, 8, 17, 0)
                .toInstant(TargetDate.schoolZone)
                .toEpochMilli(),
        )
        val api = FakeApi()
        scheduler(clock, api, listOf(EngineAccount("a", "t"))).runBeat()

        assertEquals("2026-12-09", api.calls.single().date)
    }

    @Test
    fun `auth failure removes the account from rotation`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi(ApiResult.Failure(FailureKind.AUTH, httpStatus = 401))
        val scheduler = scheduler(clock, api, listOf(EngineAccount("a", "t")))

        scheduler.runBeat()
        assertEquals(setOf("a"), scheduler.invalidAccountIds())
        assertEquals(QueryBeat.NoAccounts, scheduler.runBeat())
    }

    @Test
    fun `network and server failures keep the account`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi(ApiResult.Failure(FailureKind.NETWORK))
        val scheduler = scheduler(clock, api, listOf(EngineAccount("a", "t")))

        scheduler.runBeat()
        assertEquals(emptySet<String>(), scheduler.invalidAccountIds())

        api.result = ApiResult.Failure(FailureKind.SERVER, httpStatus = 503)
        clock.now = 5_600
        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
        assertEquals(2, api.calls.size)
        assertEquals(emptySet<String>(), scheduler.invalidAccountIds())
    }

    @Test
    fun `successful query publishes a snapshot`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi(ApiResult.Success(listOf(session("18:00:00"))))
        val scheduler = scheduler(clock, api, listOf(EngineAccount("a", "t")))

        scheduler.runBeat()

        assertEquals(1, scheduler.store.allSessions().size)
        assertEquals(1, scheduler.store.availableSessions().size)
        assertEquals(0L, scheduler.store.latestQueriedAt())
    }

    @Test
    fun `rule probe can mark an account invalid`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        api.ruleResult = ApiResult.Failure(FailureKind.AUTH, httpStatus = 403)
        val scheduler = scheduler(clock, api, listOf(EngineAccount("a", "t")))

        val probe = scheduler.probeLogin()

        assertTrue(probe is LoginProbe.Probed)
        assertEquals(setOf("a"), scheduler.invalidAccountIds())
        assertEquals(QueryBeat.NoAccounts, scheduler.runBeat())
    }

    @Test
    fun `rule probe has its own 5 point 6 second throttle`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        val scheduler = scheduler(clock, api, listOf(EngineAccount("a", "t")))

        assertTrue(scheduler.probeLogin() is LoginProbe.Probed)
        clock.now = 1_000
        assertEquals(LoginProbe.Throttled, scheduler.probeLogin())
        clock.now = 5_600
        assertTrue(scheduler.probeLogin() is LoginProbe.Probed)
        assertEquals(2, api.ruleCalls.size)
    }

    @Test
    fun `sessions and rule do not share the throttle`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        val scheduler = scheduler(clock, api, listOf(EngineAccount("a", "t")))

        scheduler.probeLogin()
        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
    }

    @Test
    fun `a late response from an older query cannot overwrite a newer snapshot`() = runTest {
        val clock = FakeClock(0L)
        val first = CompletableDeferred<ApiResult<List<VenueSession>>>()
        val second = CompletableDeferred<ApiResult<List<VenueSession>>>()
        var call = 0
        val api = object : VenueApi {
            override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
                ApiResult.Success(BookingRule(3))

            override suspend fun sessions(
                accessToken: String,
                fieldId: String,
                date: String,
            ): ApiResult<List<VenueSession>> {
                val index = call++
                return if (index == 0) first.await() else second.await()
            }

            override suspend fun reserve(
                accessToken: String,
                request: ReserveRequest,
            ): ReserveOutcome = ReserveOutcome.Transient
        }
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "ta"), EngineAccount("b", "tb")) },
            fields = listOf(VenueFields.field1to6),
        )

        // 第一拍先发出、但卡住；第二拍随后发出并先回来。
        val older = async { scheduler.runBeat() }
        runCurrent()
        val newer = async { scheduler.runBeat() }
        runCurrent()

        second.complete(ApiResult.Success(listOf(session("19:00:00"))))
        runCurrent()
        assertEquals(listOf("s-19:00:00"), scheduler.store.allSessions().map { it.id })

        // 旧查询晚回来，序号更小，不能覆盖已经发布的新快照。
        first.complete(ApiResult.Success(listOf(session("18:00:00"))))
        runCurrent()
        listOf(older, newer).awaitAll()

        assertEquals(listOf("s-19:00:00"), scheduler.store.allSessions().map { it.id })
    }

    @Test
    fun `a busy account's slot goes to the next free account in the same beat`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        val locks = AccountLocks()
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "ta", "账号01"), EngineAccount("b", "tb", "账号02")) },
            accountLocks = locks,
        )

        // a 正在下单：这一拍不该整拍空过，直接让 b 去查。
        val lock = locks.lockFor("a")
        assertTrue(lock.tryLock())
        try {
            assertTrue(scheduler.runBeat() is QueryBeat.Queried)
            assertEquals(listOf("tb"), api.calls.map { it.token })
        } finally {
            lock.unlock()
        }

        // 下一拍轮到 a（冷却已过）。
        clock.now = 5_600
        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
        assertEquals(listOf("tb", "ta"), api.calls.map { it.token })
    }

    @Test
    fun `a cooling account's slot also goes to the next free account`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "ta", "账号01"), EngineAccount("b", "tb", "账号02")) },
        )

        // b 暂不可用：a 在 0 秒查一拍、冷却结束 6 秒后再查一拍，轮换位置回到 a。
        scheduler.markInvalid("b")
        scheduler.runBeat()
        clock.now = 6_000
        scheduler.runBeat()
        scheduler.restoreAccount("b")

        // 6.1 秒轮到 a 的位置，a 还在 5.6 秒冷却里；b 从没查过，这一拍直接给 b。
        clock.now = 6_100
        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
        assertEquals(listOf("ta", "ta", "tb"), api.calls.map { it.token })
    }

    @Test
    fun `all accounts busy logs one skip with the first candidate`() = runTest {
        val clock = FakeClock(0L)
        val api = FakeApi()
        val locks = AccountLocks()
        val lines = mutableListOf<String>()
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "ta", "账号01"), EngineAccount("b", "tb", "账号02")) },
            accountLocks = locks,
            runLog = RunLog { lines += it },
        )

        val la = locks.lockFor("a")
        val lb = locks.lockFor("b")
        assertTrue(la.tryLock())
        assertTrue(lb.tryLock())
        try {
            assertEquals(QueryBeat.Busy, scheduler.runBeat())
            assertTrue(api.calls.isEmpty())
            assertTrue(lines.any { it.contains("beat skip acc=账号01 because=busy") })
        } finally {
            la.unlock()
            lb.unlock()
        }
    }

    @Test
    fun `cooldown starts when a slow query returns, not when it is sent`() = runTest {
        val clock = FakeClock(0L)
        val gate = CompletableDeferred<Unit>()
        val api = object : VenueApi {
            val callsAt = mutableListOf<Long>()

            override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
                ApiResult.Success(BookingRule(3))

            override suspend fun sessions(
                accessToken: String,
                fieldId: String,
                date: String,
            ): ApiResult<List<VenueSession>> {
                callsAt += clock.now
                if (callsAt.size == 1) {
                    clock.now += 10_000
                    gate.await()
                }
                return ApiResult.Success(emptyList())
            }

            override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome =
                ReserveOutcome.Transient
        }
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "ta")) },
        )

        // 0 秒发出，10 秒后才回包。
        val first = async { scheduler.runBeat() }
        runCurrent()
        clock.now = 10_000
        gate.complete(Unit)
        runCurrent()
        assertTrue(first.await() is QueryBeat.Queried)

        // 回包刚结束就再查（发请求后已过 10 秒）仍要等满 5.6 秒。
        clock.now = 10_001
        assertEquals(QueryBeat.Throttled, scheduler.runBeat())
        clock.now = 15_599
        assertEquals(QueryBeat.Throttled, scheduler.runBeat())
        clock.now = 15_600
        assertTrue(scheduler.runBeat() is QueryBeat.Queried)
        assertEquals(listOf(0L, 15_600L), api.callsAt)
    }

    @Test
    fun `login probe cooldown also starts at response completion`() = runTest {
        val clock = FakeClock(0L)
        val api = object : VenueApi {
            var calls = 0

            override suspend fun rule(accessToken: String): ApiResult<BookingRule> {
                calls++
                clock.now += 3_000
                return ApiResult.Success(BookingRule(3))
            }

            override suspend fun sessions(
                accessToken: String,
                fieldId: String,
                date: String,
            ): ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())

            override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome =
                ReserveOutcome.Transient
        }
        val scheduler = SessionsQueryScheduler(
            clock = clock,
            api = api,
            accounts = { listOf(EngineAccount("a", "ta")) },
        )

        assertTrue(scheduler.probeLogin() is LoginProbe.Probed)

        // 0 秒发出、3 秒回包：4 秒时还在冷却，8.6 秒（= 3 秒 + 5.6 秒）才放开。
        clock.now = 4_000
        assertEquals(LoginProbe.Throttled, scheduler.probeLogin())
        clock.now = 8_599
        assertEquals(LoginProbe.Throttled, scheduler.probeLogin())
        clock.now = 8_600
        assertTrue(scheduler.probeLogin() is LoginProbe.Probed)
        assertEquals(2, api.calls)
    }
}
