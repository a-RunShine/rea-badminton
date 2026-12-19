package cn.edu.swun.badminton.engine

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallelRoundBookerTest {

    private class FakeClock(var now: Long = 1_000L) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private data class RequestRecord(
        val token: String,
        val request: ReserveRequest,
        val at: Long,
    )

    private class FakeReserveApi(
        private val handler: suspend (token: String, request: ReserveRequest) -> ReserveOutcome,
    ) : VenueApi {
        val requests = mutableListOf<RequestRecord>()
        var clock: FakeClock? = null

        /** 交错发射的测试按协程虚拟时间记录请求时刻，不依赖固定时钟。 */
        var nowProvider: (() -> Long)? = null

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
            ApiResult.Success(BookingRule(3))

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
            val at = nowProvider?.invoke() ?: clock?.now ?: -1L
            requests += RequestRecord(accessToken, request, at)
            return handler(accessToken, request)
        }
    }

    private class FakeOrderStore(
        initial: Set<String> = emptySet(),
        initialOrders: List<BookedOrder> = emptyList(),
    ) : OrderStore {
        val booked = initial.toMutableSet()
        val saved = initialOrders.toMutableList()

        override suspend fun bookedSessionIds(date: String): Set<String> = booked.toSet()

        override suspend fun bookedOrders(date: String): List<BookedOrder> =
            saved.filter { it.date == date }

        override suspend fun save(order: BookedOrder) {
            saved += order
            booked += order.sessions.map { it.sessionId }
        }
    }

    private val date = "2026-12-09"
    private val blockMode = BookingPreference.Default.copy(singleSlotMode = false)

    private fun accounts(count: Int): List<EngineAccount> =
        (1..count).map { EngineAccount("a$it", "t$it", "账号$it") }

    /** 一个片区的连场；同一片区的场次才可能进同一单。 */
    private fun session(
        court: Int,
        hour: Int,
        id: String = "c$court-$hour",
        fieldId: String = VenueFields.field1to6.id,
        fieldName: String = VenueFields.field1to6.name,
    ) = VenueSession(
        id = id,
        openDate = date,
        startTime = "%02d:00:00".format(hour),
        endTime = "%02d:00:00".format(hour + 1),
        placeName = "%02d号羽毛球场地".format(court),
        status = "AVAILABLE",
        bookOrder = 0,
        maxOrders = 1,
        fieldId = fieldId,
        fieldName = fieldName,
    )

    private fun booker(
        clock: FakeClock,
        api: FakeReserveApi,
        orders: OrderStore,
        gapMillis: Long = SessionsQueryScheduler.DEFAULT_GAP_MILLIS,
    ): ParallelRoundBooker {
        api.clock = clock
        return ParallelRoundBooker(
            clock = clock,
            api = api,
            orders = orders,
            gapMillis = gapMillis,
        )
    }

    private fun bookEverything(clock: FakeClock): FakeReserveApi = FakeReserveApi { _, request ->
        ReserveOutcome.Booked("o-" + request.sessionIds.joinToString("-"))
    }

    @Test
    fun `twenty accounts take twenty disjoint blocks in list order`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        // 只认 1–6 号场地：用片区分开 20 个同为 18 点的单场，避免同片区凑成连场。
        // id 也要带上片区，不然同 court 同 hour 的场次会被当成同一场去重。
        val sessions = (1..20).map {
            session(
                court = (it - 1) % 6 + 1,
                hour = 18,
                id = "f$it-18",
                fieldId = "field-$it",
                fieldName = "片区$it",
            )
        }
        val accounts = accounts(20)

        val report = booker(clock, api, orders).runRound(accounts, date, 3, sessions)

        assertEquals(20, report.submissions.size)
        assertEquals(accounts.map { it.id }, report.submissions.map { it.account.id })
        assertEquals(20, report.bookedCount)

        val sessionIds = report.submissions.flatMap { submission -> submission.block.map { it.id } }
        assertEquals(20, sessionIds.size)
        assertEquals(20, sessionIds.toSet().size)
        assertTrue(report.submissions.all { it.block.size == 1 })
        assertEquals(20, orders.saved.size)
        assertEquals(accounts.map { it.name }.toSet(), orders.saved.map { it.accountName }.toSet())
    }

    @Test
    fun `twenty five accounts submit at most twenty orders in list order`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        // 只认 1–6 号场地：25 个单场分属 25 个片区，前 20 个账号各拿一场。
        val sessions = (1..25).map {
            session(
                court = (it - 1) % 6 + 1,
                hour = 18,
                id = "f$it-18",
                fieldId = "field-$it",
                fieldName = "片区$it",
            )
        }
        val accounts = accounts(25)

        val report = booker(clock, api, orders).runRound(accounts, date, 3, sessions)

        assertEquals(20, report.submissions.size)
        assertEquals(accounts.take(20).map { it.id }, report.submissions.map { it.account.id })
        assertEquals(20, api.requests.size)
        assertEquals(20, orders.saved.size)
    }

    @Test
    fun `five accounts take five non overlapping three session blocks`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = (1..5).flatMap { court ->
            (18..20).map { hour ->
                session(
                    court = court,
                    hour = hour,
                    fieldId = "field-$court",
                    fieldName = "片区$court",
                )
            }
        }

        val report = booker(clock, api, orders)
            .runRound(accounts(5), date, 3, sessions, preference = blockMode)

        assertEquals(5, report.submissions.size)
        assertTrue(report.submissions.all { it.block.size == 3 })
        assertTrue(report.submissions.all { submission -> submission.block.map { it.fieldId }.toSet().size == 1 })

        val sessionIds = report.submissions.flatMap { submission -> submission.block.map { it.id } }
        assertEquals(15, sessionIds.size)
        assertEquals(15, sessionIds.toSet().size)
    }

    @Test
    fun `one round never submits more than the available account count`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = (1..5).map { session(court = it, hour = 18) }

        val report = booker(clock, api, orders).runRound(accounts(3), date, 3, sessions)

        assertEquals(3, report.submissions.size)
        assertEquals(listOf("a1", "a2", "a3"), report.submissions.map { it.account.id })
        assertEquals(setOf("账号1", "账号2", "账号3"), orders.saved.map { it.accountName }.toSet())
    }

    @Test
    fun `fewer blocks than accounts leaves the tail on standby`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = (1..2).map { session(court = it, hour = 18) }

        val report = booker(clock, api, orders)
            .runRound(accounts(5), date, 3, sessions, preference = blockMode)

        assertEquals(2, report.submissions.size)
        assertEquals(listOf("a1", "a2"), report.submissions.map { it.account.id })
    }

    @Test
    fun `all assigned accounts submit in parallel`() = runTest {
        val clock = FakeClock()
        val started = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        val api = FakeReserveApi { _, _ ->
            if (started.incrementAndGet() == 5) gate.complete(Unit)
            gate.await()
            ReserveOutcome.Booked("o-${started.get()}")
        }
        val orders = FakeOrderStore()
        val sessions = (1..5).map { session(court = it, hour = 18) }
        val subject = booker(clock, api, orders)

        val report = withTimeout(5_000L) {
            subject.runRound(accounts(5), date, 3, sessions)
        }

        assertEquals(5, report.submissions.size)
        assertEquals(5, report.bookedCount)
    }

    @Test
    fun `an account waits its own 5 point 6 second cooldown between rounds`() = runTest {
        val clock = FakeClock(1_000L)
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = listOf(session(court = 1, hour = 18), session(court = 2, hour = 18))
        val subject = booker(clock, api, orders)

        assertEquals(1, subject.runRound(accounts(1), date, 1, sessions, accountDailyLimit = 3).submissions.size)

        clock.now += 5_599
        assertEquals(0, subject.runRound(accounts(1), date, 1, sessions, accountDailyLimit = 3).submissions.size)

        clock.now += 1
        assertEquals(1, subject.runRound(accounts(1), date, 1, sessions, accountDailyLimit = 3).submissions.size)

        assertEquals(5_600L, api.requests[1].at - api.requests[0].at)
    }

    @Test
    fun `a throttled account only sits out its own round`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi { token, request ->
            if (token == "t1") ReserveOutcome.Throttled
            else ReserveOutcome.Booked("o-" + request.sessionIds.joinToString("-"))
        }
        val orders = FakeOrderStore()
        val sessions = (1..4).map { session(court = it, hour = 18) }
        val subject = booker(clock, api, orders)

        val report = subject.runRound(accounts(4), date, 3, sessions)

        assertEquals(listOf("a1"), report.throttledAccountIds)
        assertEquals(3, report.bookedCount)
        // 限流不标场次：a1 的那组下一轮还能再试。
        assertTrue(subject.failedSessionIds().isEmpty())
    }

    @Test
    fun `a slow response starts the cooldown when it returns, not when it is sent`() = runTest {
        val clock = FakeClock(1_000L)
        val api = FakeReserveApi { _, request ->
            clock.now += 10_000
            ReserveOutcome.Booked("o-" + request.sessionIds.joinToString("-"))
        }
        val orders = FakeOrderStore()
        val sessions = listOf(session(court = 1, hour = 18), session(court = 2, hour = 18))
        val subject = booker(clock, api, orders)

        // 1 秒发出，11 秒回包：冷却从 11 秒算，不能因为「发出去已过 10 秒」就当成好了。
        assertEquals(1, subject.runRound(accounts(1), date, 1, sessions, accountDailyLimit = 3).submissions.size)

        // 回包后 2 秒：仍在冷却，这一轮跳过该账号。
        clock.now = 13_000
        assertTrue(subject.startRound(accounts(1), date, 1, sessions, accountDailyLimit = 3) == null)

        // 回包后 5.6 秒：放开。
        clock.now = 16_600
        val third = subject.startRound(accounts(1), date, 1, sessions, accountDailyLimit = 3)
        assertTrue(third != null)
        third!!.await()
        assertEquals(2, api.requests.size)
    }

    @Test
    fun `a retired or auth expired account does not cancel the rest of the round`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi { token, request ->
            when (token) {
                "t1" -> ReserveOutcome.Retired
                "t2" -> ReserveOutcome.AuthExpired
                "t3" -> ReserveOutcome.Throttled
                else -> ReserveOutcome.Booked("o-" + request.sessionIds.joinToString("-"))
            }
        }
        val orders = FakeOrderStore()
        val sessions = (1..5).map { session(court = it, hour = 18) }

        val report = booker(clock, api, orders)
            .runRound(accounts(5), date, 3, sessions, preference = blockMode)

        assertEquals(5, report.submissions.size)
        assertEquals(listOf("a1"), report.retiredAccountIds)
        assertEquals(listOf("a2"), report.authExpiredAccountIds)
        assertEquals(listOf("a3"), report.throttledAccountIds)
        assertEquals(2, report.bookedCount)
        assertEquals(2, orders.saved.size)
    }

    @Test
    fun `a full rejection marks the named session and the next round falls back`() = runTest {
        val clock = FakeClock()
        val outcomes = ArrayDeque(
            listOf(
                ReserveOutcome.Rejected("19:00", "场次:19:0-20:0已约满"),
                ReserveOutcome.Booked("o-later"),
            ),
        )
        val api = FakeReserveApi { _, _ -> outcomes.removeFirst() }
        val orders = FakeOrderStore()
        val sessions = listOf(
            session(court = 1, hour = 18),
            session(court = 1, hour = 19),
            session(court = 1, hour = 20),
        )
        val subject = booker(clock, api, orders)
        val accounts = accounts(1)

        val first = subject.runRound(accounts, date, 3, sessions, preference = blockMode)
        assertEquals(3, (first.submissions.single().attempt as BookingAttempt.Rejected).block.size)

        clock.now += 5_600
        val second = subject.runRound(accounts, date, 3, sessions, preference = blockMode)

        assertTrue(second.submissions.single().attempt is BookingAttempt.Booked)
        assertEquals(
            listOf("c1-18", "c1-20"),
            api.requests[1].request.sessionIds.sorted(),
        )
    }

    @Test
    fun `a full session is not retried within 120 seconds and returns after`() = runTest {
        val clock = FakeClock()
        val outcomes = ArrayDeque(
            listOf(
                ReserveOutcome.Rejected("18:00", "场次:18:0-19:0已约满"),
                ReserveOutcome.Booked("o-later"),
            ),
        )
        val api = FakeReserveApi { _, _ -> outcomes.removeFirst() }
        val orders = FakeOrderStore()
        val sessions = listOf(session(court = 1, hour = 18))
        val subject = booker(clock, api, orders)
        val accounts = accounts(1)

        val first = subject.runRound(accounts, date, 3, sessions)
        assertTrue(first.submissions.single().attempt is BookingAttempt.Rejected)
        assertEquals(listOf("c1-18"), api.requests.single().request.sessionIds)
        assertEquals(setOf("c1-18"), subject.failedSessionIds())

        clock.now += 119_999L
        val stillMarked = subject.runRound(accounts, date, 3, sessions)

        assertTrue(stillMarked.submissions.isEmpty())
        assertEquals(1, api.requests.size)
        assertEquals(setOf("c1-18"), subject.failedSessionIds())

        clock.now += 1L
        val retried = subject.runRound(accounts, date, 3, sessions)

        assertTrue(retried.submissions.single().attempt is BookingAttempt.Booked)
        assertEquals(2, api.requests.size)
        assertEquals(listOf("c1-18"), api.requests[1].request.sessionIds)
        assertTrue(subject.failedSessionIds().isEmpty())
    }

    @Test
    fun `an expired tried block competes again in the next round`() = runTest {
        val clock = FakeClock()
        val outcomes = ArrayDeque(
            listOf(
                ReserveOutcome.Rejected(null, "已约满"),
                ReserveOutcome.Booked("o-later"),
            ),
        )
        val api = FakeReserveApi { _, _ -> outcomes.removeFirst() }
        val orders = FakeOrderStore()
        val sessions = listOf(session(court = 1, hour = 18), session(court = 1, hour = 19))
        val subject = booker(clock, api, orders)
        val accounts = accounts(1)

        subject.runRound(accounts, date, 3, sessions, preference = blockMode)
        assertEquals(listOf("c1-18", "c1-19"), api.requests.single().request.sessionIds)

        // 120 秒内整组已被标掉：既不能原样重提，也不能拆出别的组合。
        clock.now += 119_999L
        assertTrue(subject.runRound(accounts, date, 3, sessions, preference = blockMode).submissions.isEmpty())
        assertEquals(1, api.requests.size)

        clock.now += 1L
        val retried = subject.runRound(accounts, date, 3, sessions, preference = blockMode)

        assertTrue(retried.submissions.single().attempt is BookingAttempt.Booked)
        assertEquals(listOf("c1-18", "c1-19"), api.requests[1].request.sessionIds)
    }

    @Test
    fun `a transient error retries the same block on the same account`() = runTest {
        val clock = FakeClock()
        val outcomes = ArrayDeque(listOf(ReserveOutcome.Transient, ReserveOutcome.Booked("o-1")))
        val api = FakeReserveApi { _, _ -> outcomes.removeFirst() }
        val orders = FakeOrderStore()
        val sessions = listOf(session(court = 1, hour = 18), session(court = 1, hour = 19))
        val subject = booker(clock, api, orders)
        val accounts = accounts(1)

        assertTrue(subject.runRound(accounts, date, 3, sessions).submissions.single().attempt is BookingAttempt.Transient)
        clock.now += 5_600
        assertTrue(subject.runRound(accounts, date, 3, sessions).submissions.single().attempt is BookingAttempt.Booked)

        assertEquals(api.requests[0].request.sessionIds, api.requests[1].request.sessionIds)
    }

    @Test
    fun `sessions already in the database are not submitted again`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore(initial = setOf("c1-18"))
        val sessions = listOf(
            session(court = 1, hour = 18),
            session(court = 1, hour = 19),
        )

        booker(clock, api, orders).runRound(accounts(1), date, 3, sessions)

        assertEquals(listOf("c1-19"), api.requests.single().request.sessionIds)
    }

    @Test
    fun `accounts assigned to different courts fire at the same moment`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        api.nowProvider = { testScheduler.currentTime }
        val sessions = (1..5).map { session(court = it, hour = 18) }

        booker(clock, api, FakeOrderStore()).runRound(accounts(5), date, 3, sessions)

        // 不同场地、不同账号的一轮同时出手，不按账号错开发射（ADR-0003 / issue #17）。
        assertEquals(5, api.requests.size)
        assertEquals(setOf(0L), api.requests.map { it.at }.toSet())
    }

    @Test
    fun `a single account fires immediately`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        api.nowProvider = { testScheduler.currentTime }

        booker(clock, api, FakeOrderStore())
            .runRound(accounts(1), date, 3, listOf(session(court = 1, hour = 18)))

        assertEquals(listOf(0L), api.requests.map { it.at })
    }

    @Test
    fun `a round stuck in flight does not block the next round from assigning an idle account`() = runTest {
        val clock = FakeClock()
        val gate = CompletableDeferred<Unit>()
        val api = FakeReserveApi { token, request ->
            if (token == "t1") gate.await()
            ReserveOutcome.Booked("o-" + request.sessionIds.joinToString("-"))
        }
        val orders = FakeOrderStore()
        val sessions = (1..2).map { session(court = it, hour = 18) }
        val subject = booker(clock, api, orders)

        // 第一轮 a1、a2 同时发出；a1 卡住不回来，a2 很快成交。
        val first = subject.startRound(accounts(2), date, 3, sessions)!!
        val firstAwait = async { first.await() }
        runCurrent()

        // 第二轮不等第一轮的 a1：a1 还在途被跳过，a2 冷却未到也跳过——但前两单占掉的场次
        // 不会因为第一轮没回包而被再次分配出去。
        val second = subject.startRound(accounts(2), date, 3, sessions)
        assertTrue(second == null || second.assignments.none { it.block.any { s -> s.id in setOf("c1-18", "c2-18") } })

        gate.complete(Unit)
        val report = firstAwait.await()
        assertEquals(2, report.submissions.size)
        assertEquals(2, api.requests.size)
        assertEquals(2, orders.saved.size)
    }

    @Test
    fun `a round writes a summary and one line per submission`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val lines = mutableListOf<String>()

        ParallelRoundBooker(
            clock = clock,
            api = api,
            orders = FakeOrderStore(),
            runLog = RunLog { lines += it },
        ).runRound(accounts(2), date, 3, listOf(session(court = 1, hour = 18), session(court = 2, hour = 18)))

        assertTrue(lines.any { it.contains("round idle=2 assigned=2 candidates=2") })
        assertEquals(2, lines.count { it.contains("book acc=") })
        assertTrue(lines.filter { it.contains("book acc=") }.all { it.contains("result=BOOKED") })
    }

    @Test
    fun `a round never assigns more sessions than the total budget`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = (1..5).map { session(court = it, hour = 18) }

        val report = booker(clock, api, orders)
            .runRound(accounts(3), date, 3, sessions, totalBudget = 2)

        assertEquals(2, report.submissions.size)
        assertEquals(2, api.requests.size)
        assertEquals(2, report.submissions.sumOf { it.block.size })
        assertEquals(2, orders.saved.size)
    }

    @Test
    fun `a budget of zero assigns nothing`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val sessions = (1..3).map { session(court = it, hour = 18) }

        val report = booker(clock, api, FakeOrderStore())
            .runRound(accounts(3), date, 3, sessions, totalBudget = 0)

        assertTrue(report.submissions.isEmpty())
        assertTrue(api.requests.isEmpty())
    }

    @Test
    fun `an account booked in this round does not submit a second time`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = (1..4).map { session(court = it, hour = 18) }

        val report = booker(clock, api, orders).runRound(accounts(2), date, 3, sessions)

        assertEquals(2, report.submissions.size)
        assertEquals(report.submissions.map { it.account.id }.toSet().size, report.submissions.size)
        assertEquals(2, api.requests.size)
    }

    @Test
    fun `single slot mode spreads three accounts across contiguous hours on the same court`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = (1..2).flatMap { court ->
            (18..20).map { hour -> session(court = court, hour = hour) }
        }

        val report = booker(clock, api, orders).runRound(accounts(3), date, 3, sessions)

        assertEquals(3, report.submissions.size)
        assertTrue(report.submissions.all { it.block.size == 1 })
        // 账号1 拿 01号 18 点，账号2 自动顺接 01号 19 点，账号3 顺接 01号 20 点。
        assertEquals(
            listOf("c1-18", "c1-19", "c1-20"),
            report.submissions.map { it.block.single().id },
        )
    }

    @Test
    fun `an account that already booked 3 sessions is skipped for ordering while others keep booking`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val existingOrder = BookedOrder(
            orderId = "o-prev",
            accountId = "a1",
            accountName = "账号1",
            date = date,
            fieldId = VenueFields.field1to6.id,
            fieldName = VenueFields.field1to6.name,
            createdAt = 500L,
            sessions = listOf(
                BookedSession("prev-1", date, "18:00:00", "19:00:00", "01号羽毛球场地"),
                BookedSession("prev-2", date, "19:00:00", "20:00:00", "01号羽毛球场地"),
                BookedSession("prev-3", date, "20:00:00", "21:00:00", "01号羽毛球场地"),
            ),
        )
        val orders = FakeOrderStore(
            initial = setOf("prev-1", "prev-2", "prev-3"),
            initialOrders = listOf(existingOrder),
        )
        val sessions = listOf(session(court = 2, hour = 18))

        val report = booker(clock, api, orders).runRound(accounts(2), date, 3, sessions)

        // a1 已满 3 场不再派单，直接由 a2 拿下。
        assertEquals(1, report.submissions.size)
        assertEquals("a2", report.submissions.single().account.id)
        assertEquals(listOf("c2-18"), report.submissions.single().block.map { it.id })
    }

    @Test
    fun `daily limit outcome stops that account without marking the session failed`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi { token, _ ->
            if (token == "t1") ReserveOutcome.DailyLimitReached else ReserveOutcome.Booked("o-2")
        }
        val orders = FakeOrderStore()
        val sessions = listOf(session(court = 1, hour = 20))
        val subject = booker(clock, api, orders)
        val twoAccounts = accounts(2)

        val first = subject.runRound(twoAccounts, date, 3, sessions)
        assertEquals(listOf("a1"), first.dailyLimitAccountIds)
        assertTrue("满额拒单不能把场次误标成已约满", subject.failedSessionIds().isEmpty())

        // 下一轮 a1 不再派单，由 a2 抢下同一场次 c1-20。
        clock.now += 5_600L
        val second = subject.runRound(twoAccounts, date, 3, sessions)
        assertEquals(1, second.submissions.size)
        assertEquals("a2", second.submissions.single().account.id)
        assertTrue(second.submissions.single().attempt is BookingAttempt.Booked)
        assertEquals(listOf("c1-20"), second.submissions.single().block.map { it.id })
    }

    @Test
    fun `an external order saved mid-night updates the account quota on the next round`() = runTest {
        val clock = FakeClock()
        val api = bookEverything(clock)
        val orders = FakeOrderStore()
        val sessions = listOf(session(court = 1, hour = 18), session(court = 2, hour = 18))
        val subject = booker(clock, api, orders)
        val twoAccounts = accounts(2)

        // 第一轮 a1 订了 1 场。
        subject.runRound(twoAccounts.take(1), date, 3, sessions)

        // 模拟值守中途在首页手动用 a1 又订了 2 场并落库（此时 a1 已满 3 场）。
        orders.save(
            BookedOrder(
                orderId = "manual-1",
                accountId = "a1",
                accountName = "账号1",
                date = date,
                fieldId = VenueFields.field1to6.id,
                fieldName = VenueFields.field1to6.name,
                createdAt = clock.now,
                sessions = listOf(
                    BookedSession("ext-1", date, "19:00:00", "20:00:00", "03号羽毛球场地"),
                    BookedSession("ext-2", date, "20:00:00", "21:00:00", "03号羽毛球场地"),
                ),
            ),
        )

        clock.now += 5_600L
        val next = subject.runRound(twoAccounts, date, 3, sessions)
        // a1 满 3 场被跳过，剩下的 c2-18 直接分给 a2。
        assertEquals(1, next.submissions.size)
        assertEquals("a2", next.submissions.single().account.id)
        assertEquals(listOf("c2-18"), next.submissions.single().block.map { it.id })
    }
}
