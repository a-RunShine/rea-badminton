package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.engine.AccountSource
import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.BookingRule
import cn.edu.swun.badminton.engine.EngineAccount
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.OrderStore
import cn.edu.swun.badminton.engine.ParallelRoundBooker
import cn.edu.swun.badminton.engine.ReserveOutcome
import cn.edu.swun.badminton.engine.ReserveRequest
import cn.edu.swun.badminton.engine.SessionsQueryScheduler
import cn.edu.swun.badminton.engine.VenueApi
import cn.edu.swun.badminton.engine.VenueFields
import cn.edu.swun.badminton.engine.VenueSession
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NightBookingStepTest {

    private val zone: ZoneOffset = ZoneOffset.ofHours(8)

    private fun at(hour: Int, minute: Int, second: Int = 0): Long =
        LocalDate.of(2026, 12, 8)
            .atTime(hour, minute, second)
            .toInstant(zone)
            .toEpochMilli()

    private class FakeClock(var now: Long) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private fun courtSession(id: String, hour: Int, court: Int = 1): VenueSession = VenueSession(
        id = id,
        openDate = "",
        startTime = "%02d:00:00".format(hour),
        endTime = "%02d:00:00".format(hour + 1),
        placeName = "%02d号羽毛球场地".format(court),
        status = "AVAILABLE",
        bookOrder = 0,
        maxOrders = 1,
        fieldId = VenueFields.field1to6.id,
        fieldName = VenueFields.field1to6.name,
    )

    private class FakeApi(
        private val sessions: List<VenueSession> = listOf(
            VenueSession(
                id = "c1-18",
                openDate = "",
                startTime = "18:00:00",
                endTime = "19:00:00",
                placeName = "01号羽毛球场地",
                status = "AVAILABLE",
                bookOrder = 0,
                maxOrders = 1,
                fieldId = VenueFields.field1to6.id,
                fieldName = VenueFields.field1to6.name,
            ),
        ),
    ) : VenueApi {
        val reserveRequests = mutableListOf<ReserveRequest>()
        val reserveTokens = mutableListOf<String>()
        val queryTokens = mutableListOf<String>()
        var ruleCalls = 0
        var sessionQueries = 0

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> {
            ruleCalls++
            return ApiResult.Success(BookingRule(3))
        }

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> {
            sessionQueries++
            queryTokens += accessToken
            return ApiResult.Success(sessions.map { it.copy(openDate = date) })
        }

        override suspend fun reserve(
            accessToken: String,
            request: ReserveRequest,
        ): ReserveOutcome {
            reserveRequests += request
            reserveTokens += accessToken
            return ReserveOutcome.Booked("o-1")
        }
    }

    private class FakeOrders : OrderStore {
        override suspend fun bookedSessionIds(date: String): Set<String> = emptySet()

        override suspend fun save(order: BookedOrder) = Unit
    }

    /** 下单可以卡住不回包的接口：用来验证在途下单不挡查场。 */
    private class GatedApi(
        private val sessions: List<VenueSession>,
        private val reserveGate: CompletableDeferred<Unit>,
    ) : VenueApi {
        val sessionsAt = mutableListOf<Long>()
        val reservesAt = mutableListOf<Long>()
        var clock: FakeClock? = null

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
            ApiResult.Success(BookingRule(3))

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> {
            sessionsAt += clock?.now ?: -1L
            return ApiResult.Success(sessions.map { it.copy(openDate = date) })
        }

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
            reservesAt += clock?.now ?: -1L
            reserveGate.await()
            return ReserveOutcome.Booked("o-${request.sessionIds.joinToString("-")}")
        }
    }

    private class Harness(offsetMillis: Long, nowMillis: Long) {
        val clock = FakeClock(nowMillis)
        val api = FakeApi()
        val step = NightBookingStep(
            clock = clock,
            scheduler = SessionsQueryScheduler(
                clock = clock,
                api = api,
                accounts = AccountSource { listOf(EngineAccount("a1", "t1", "账号0001")) },
                targetDate = { now -> DutySchedule.targetDate(now, offsetMillis) },
            ),
            roundBooker = ParallelRoundBooker(clock = clock, api = api, orders = FakeOrders()),
            offsetMillis = { offsetMillis },
        )
    }

    /** 带上限和已订场次的接线；上限和已订数都是现读，模拟运行中可改。 */
    private class CapHarness(
        nowMillis: Long,
        var cap: BookingCap,
        var booked: Int = 0,
        accounts: List<EngineAccount> = listOf(EngineAccount("a1", "t1", "账号0001")),
        disabledAccountIds: Set<String> = emptySet(),
        knownAccountIds: Set<String> = accounts.map { it.id }.toSet(),
        sessions: List<VenueSession>? = null,
        preference: BookingPreference = BookingPreference.Default,
    ) {
        val clock = FakeClock(nowMillis)
        val api = if (sessions == null) FakeApi() else FakeApi(sessions)
        val step = NightBookingStep(
            clock = clock,
            scheduler = SessionsQueryScheduler(
                clock = clock,
                api = api,
                accounts = AccountSource { accounts },
            ),
            roundBooker = ParallelRoundBooker(clock = clock, api = api, orders = FakeOrders()),
            offsetMillis = { 0L },
            cap = { cap },
            bookedSessions = { booked },
            orderingDisabled = { disabledAccountIds },
            knownAccountIds = { knownAccountIds },
            preference = { preference },
        )
    }

    @Test
    fun `a server clock ahead of local reaches the release gate early`() = runTest {
        // 本机 17:59:58.6 + 3 秒 = 服务端 18:00:01.6，正好过放场后 1.5 秒的首次查场点。
        val harness = Harness(offsetMillis = 3_000L, nowMillis = at(17, 59, 58) + 600L)

        harness.step.step()
        harness.step.drain()

        assertEquals(1, harness.api.reserveRequests.size)
    }

    @Test
    fun `the same local time without an offset is still before the window`() = runTest {
        val harness = Harness(offsetMillis = 0L, nowMillis = at(17, 59, 47))

        harness.step.step()
        harness.step.drain()

        assertEquals(0, harness.api.reserveRequests.size)
    }

    @Test
    fun `no session query goes out before server release plus the safety margin`() = runTest {
        val harness = Harness(offsetMillis = 0L, nowMillis = at(17, 59, 50))

        // 17:59:50 进入抢场循环、首次登录检查已走过，但 18:00 放场前查场只会拿到 400。
        harness.step.step()
        harness.clock.now = at(18, 0, 0)
        harness.step.step()
        harness.step.drain()

        assertEquals(0, harness.api.sessionQueries)
        assertEquals(0, harness.api.reserveRequests.size)
        assertEquals(1, harness.api.ruleCalls)
    }

    @Test
    fun `first query fires right at release plus the safety margin`() = runTest {
        val harness = Harness(
            offsetMillis = 0L,
            nowMillis = at(18, 0, 1) + DutySchedule.QUERY_START_DELAY_MILLIS,
        )

        harness.step.step()
        harness.step.drain()

        assertEquals(1, harness.api.sessionQueries)
        assertEquals(1, harness.api.reserveRequests.size)
    }

    @Test
    fun `offset shift moves the release gate`() = runTest {
        // 本机 17:59:58.4、服务端快 3.2 秒 = 18:00:01.6：刚好过闸，可以查场。
        val ahead = Harness(offsetMillis = 3_200L, nowMillis = at(17, 59, 58) + 400L)
        ahead.step.step()
        ahead.step.drain()
        assertEquals(1, ahead.api.sessionQueries)

        // 同样的本机时刻、服务端慢 2 秒：服务端才 17:59:56.4，不能发查场。
        val behind = Harness(offsetMillis = -2_000L, nowMillis = at(17, 59, 58) + 400L)
        behind.step.step()
        behind.step.drain()
        assertEquals(0, behind.api.sessionQueries)
    }

    @Test
    fun `slow query does not hold up the next beat or the first round`() = runTest {
        // 第一拍查场卡在网关上不回；节拍照常推进，第二个账号的查询同一时刻发出去。
        val clock = FakeClock(at(18, 0, 2))
        val queryGate = CompletableDeferred<Unit>()
        val api = object : VenueApi {
            val sessionsAt = mutableListOf<Long>()

            override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
                ApiResult.Success(BookingRule(3))

            override suspend fun sessions(
                accessToken: String,
                fieldId: String,
                date: String,
            ): ApiResult<List<VenueSession>> {
                sessionsAt += clock.now
                if (sessionsAt.size == 1) queryGate.await()
                return ApiResult.Success(emptyList())
            }

            override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome =
                ReserveOutcome.Transient
        }
        val accounts = listOf(
            EngineAccount("a1", "t1", "账号0001"),
            EngineAccount("a2", "t2", "账号0002"),
            EngineAccount("a3", "t3", "账号0003"),
        )
        val step = NightBookingStep(
            clock = clock,
            scheduler = SessionsQueryScheduler(
                clock = clock,
                api = api,
                accounts = AccountSource { accounts },
            ),
            roundBooker = ParallelRoundBooker(clock = clock, api = api, orders = FakeOrders()),
            offsetMillis = { 0L },
        )

        step.step()
        assertEquals(1, api.sessionsAt.size)

        // 上一拍还挂着没回包，约 1.87 秒后下一拍照样发出。
        clock.now += 1_867L
        step.step()
        assertEquals(listOf(at(18, 0, 2), at(18, 0, 2) + 1_867L), api.sessionsAt)

        queryGate.complete(Unit)
        step.drain()
    }

    @Test
    fun `queries keep happening while an earlier round is still in flight`() = runTest {
        val clock = FakeClock(at(18, 0, 2))
        val gate = CompletableDeferred<Unit>()
        val api = GatedApi(listOf(courtSession("c1-18", 18)), gate)
        api.clock = clock
        val accounts = listOf(
            EngineAccount("a1", "t1", "账号0001"),
            EngineAccount("a2", "t2", "账号0002"),
            EngineAccount("a3", "t3", "账号0003"),
        )
        val step = NightBookingStep(
            clock = clock,
            scheduler = SessionsQueryScheduler(
                clock = clock,
                api = api,
                accounts = AccountSource { accounts },
            ),
            roundBooker = ParallelRoundBooker(clock = clock, api = api, orders = FakeOrders()),
            offsetMillis = { 0L },
        )

        // 第一拍：查到 1 场可约，a1 的下单发出后卡在网关上不回来。
        step.step()
        assertEquals(1, api.sessionsAt.size)
        assertEquals(1, api.reservesAt.size)

        // 第二拍（约 1.87 秒后，轮到 a2）：上一轮还挂在网关上，查场照样发生。
        clock.now += 1_867L
        step.step()
        assertEquals(2, api.sessionsAt.size)
        assertEquals(1, api.reservesAt.size)

        gate.complete(Unit)
        step.drain()
    }

    @Test
    fun `accounts on different courts submit in the same round at the same moment`() = runTest {
        val clock = FakeClock(at(18, 0, 2))
        val api = GatedApi(
            sessions = listOf(courtSession("c1-18", 18), courtSession("c2-18", 18, court = 2)),
            reserveGate = CompletableDeferred(Unit),
        )
        api.clock = clock
        val accounts = listOf(
            EngineAccount("a1", "t1", "账号0001"),
            EngineAccount("a2", "t2", "账号0002"),
        )
        val step = NightBookingStep(
            clock = clock,
            scheduler = SessionsQueryScheduler(
                clock = clock,
                api = api,
                accounts = AccountSource { accounts },
            ),
            roundBooker = ParallelRoundBooker(clock = clock, api = api, orders = FakeOrders()),
            offsetMillis = { 0L },
        )

        step.step()

        // 两个账号分到不同场地，在同一毫秒出手；没有 0.93 秒式的错开。
        assertEquals(2, api.reservesAt.size)
        assertEquals(1, api.reservesAt.toSet().size)
        step.drain()
    }

    @Test
    fun `a night already at the cap queries nothing and submits nothing`() = runTest {
        val harness = CapHarness(nowMillis = at(18, 0, 2), cap = BookingCap.Limited(2), booked = 2)

        harness.step.step()
        harness.step.drain()

        assertEquals(0, harness.api.ruleCalls)
        assertEquals(0, harness.api.sessionQueries)
        assertTrue(harness.api.reserveRequests.isEmpty())
        assertEquals(2, harness.step.capBookedSessions())
    }

    @Test
    fun `one session remaining truncates a three hour block to one`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Limited(3),
            booked = 2,
            sessions = listOf(
                courtSession("c1-18", 18),
                courtSession("c1-19", 19),
                courtSession("c1-20", 20),
            ),
        )

        harness.step.step()
        harness.step.drain()

        assertEquals(listOf(1), harness.api.reserveRequests.map { it.sessionIds.size })
        assertNull(harness.step.capBookedSessions())
    }

    @Test
    fun `two sessions remaining truncate a three hour block to two`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Limited(3),
            booked = 1,
            sessions = listOf(
                courtSession("c1-18", 18),
                courtSession("c1-19", 19),
                courtSession("c1-20", 20),
            ),
            preference = BookingPreference.Default.copy(singleSlotMode = false),
        )

        harness.step.step()
        harness.step.drain()

        assertEquals(listOf(2), harness.api.reserveRequests.map { it.sessionIds.size })
        assertNull(harness.step.capBookedSessions())
    }

    @Test
    fun `one round never books more than the remaining budget across accounts`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Limited(5),
            booked = 3,
            accounts = listOf(
                EngineAccount("a1", "t1", "账号0001"),
                EngineAccount("a2", "t2", "账号0002"),
                EngineAccount("a3", "t3", "账号0003"),
            ),
            sessions = (1..5).map { courtSession("c$it-18", 18, court = it) },
        )

        harness.step.step()
        harness.step.drain()

        assertEquals(2, harness.api.reserveRequests.size)
    }

    @Test
    fun `accounts turned off never submit`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Unlimited,
            accounts = listOf(
                EngineAccount("a1", "t1", "账号0001"),
                EngineAccount("a2", "t2", "账号0002"),
            ),
            disabledAccountIds = setOf("a1"),
            sessions = (1..2).map { courtSession("c$it-18", 18, court = it) },
        )

        harness.step.step()
        harness.step.drain()

        assertEquals(1, harness.api.reserveRequests.size)
        assertEquals(listOf("t2"), harness.api.reserveTokens)
    }

    @Test
    fun `a turned off account keeps querying while never submitting`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Unlimited,
            accounts = listOf(
                EngineAccount("a1", "t1", "账号0001"),
                EngineAccount("a2", "t2", "账号0002"),
            ),
            disabledAccountIds = setOf("a1"),
            sessions = listOf(courtSession("c1-18", 18), courtSession("c2-18", 18, court = 2)),
        )

        repeat(3) {
            harness.step.step()
            harness.step.drain()
            harness.clock.now += 5_600
        }

        // 关掉的 a1 仍在查场轮换里，只是从不发单。
        assertTrue("t1" in harness.api.queryTokens)
        assertTrue(harness.api.reserveTokens.isNotEmpty())
        assertTrue("t1" !in harness.api.reserveTokens)
    }

    @Test
    fun `an account that reaches 3 sessions keeps querying while stopping orders`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Unlimited,
            accounts = listOf(
                EngineAccount("a1", "t1", "账号0001"),
                EngineAccount("a2", "t2", "账号0002"),
            ),
            sessions = (1..6).flatMap { court ->
                (18..20).map { hour -> courtSession("c$court-$hour", hour, court = court) }
            },
        )

        // 跑 4 轮：a1 前 3 轮各抢 1 场后满 3 场，第 4 轮不再给 a1 派单，但 a1 仍继续查场。
        repeat(4) {
            harness.step.step()
            harness.step.drain()
            harness.clock.now += 5_600L
        }

        assertEquals(3, harness.api.reserveTokens.count { it == "t1" })
        assertEquals(3, harness.api.reserveTokens.count { it == "t2" })

        // 再走几拍，确认 t1 仍在查场轮换里且不再下单。
        val queriesBefore = harness.api.queryTokens.count { it == "t1" }
        repeat(4) {
            harness.step.step()
            harness.step.drain()
            harness.clock.now += 2_800L
        }
        assertTrue("满 3 场后仍应继续查场", harness.api.queryTokens.count { it == "t1" } > queriesBefore)
        assertEquals(3, harness.api.reserveTokens.count { it == "t1" })
    }

    @Test
    fun `turning every account off treats them all as allowed`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Unlimited,
            accounts = listOf(
                EngineAccount("a1", "t1", "账号0001"),
                EngineAccount("a2", "t2", "账号0002"),
            ),
            disabledAccountIds = setOf("a1", "a2"),
            sessions = listOf(courtSession("c1-18", 18), courtSession("c2-18", 18, court = 2)),
        )

        harness.step.step()
        harness.step.drain()

        assertEquals(2, harness.api.reserveRequests.size)
    }

    @Test
    fun `an unlimited cap keeps booking like before`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Unlimited,
            booked = 100,
            sessions = listOf(courtSession("c1-18", 18)),
        )

        harness.step.step()
        harness.step.drain()

        assertEquals(1, harness.api.reserveRequests.size)
        assertNull(harness.step.capBookedSessions())
    }

    @Test
    fun `lowering the cap mid-run stops the next beat`() = runTest {
        val harness = CapHarness(
            nowMillis = at(18, 0, 2),
            cap = BookingCap.Limited(10),
            booked = 2,
            sessions = listOf(courtSession("c1-18", 18), courtSession("c2-18", 18, court = 2)),
        )

        harness.step.step()
        harness.step.drain()
        assertEquals(1, harness.api.reserveRequests.size)
        assertNull(harness.step.capBookedSessions())

        // 用户把上限调到已经订到的场次数：下一拍就收工，不再查场、不再下单。
        harness.cap = BookingCap.Limited(2)
        harness.clock.now += 5_600
        val queriesBefore = harness.api.sessionQueries

        harness.step.step()
        harness.step.drain()

        assertEquals(queriesBefore, harness.api.sessionQueries)
        assertEquals(1, harness.api.reserveRequests.size)
        assertEquals(2, harness.step.capBookedSessions())
    }
}
