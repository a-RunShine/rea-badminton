package cn.edu.swun.badminton.engine

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SingleAccountBookerTest {

    private class FakeClock(var now: Long = 1_000L) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private class FakeReserveApi(vararg outcomes: ReserveOutcome) : VenueApi {
        private val queue = ArrayDeque(outcomes.toList())
        val requests = mutableListOf<Pair<ReserveRequest, Long>>()
        var clock: FakeClock? = null

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
            ApiResult.Success(BookingRule(3))

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
            requests += request to (clock?.now ?: -1L)
            return queue.removeFirstOrNull() ?: ReserveOutcome.Transient
        }
    }

    private class FakeOrderStore(initial: Set<String> = emptySet()) : OrderStore {
        val booked = initial.toMutableSet()
        val saved = mutableListOf<BookedOrder>()

        override suspend fun bookedSessionIds(date: String): Set<String> = booked.toSet()

        override suspend fun save(order: BookedOrder) {
            saved += order
            booked += order.sessions.map { it.sessionId }
        }
    }

    private fun session(start: String, id: String = "s$start", place: String = "01号羽毛球场地") =
        VenueSession(
            id = id,
            openDate = "2026-12-09",
            startTime = "%02d:00:00".format(start.toInt()),
            endTime = "%02d:00:00".format(start.toInt() + 1),
            placeName = place,
            status = "AVAILABLE",
            bookOrder = 0,
            maxOrders = 1,
            fieldId = VenueFields.field1to6.id,
            fieldName = VenueFields.field1to6.name,
        )

    private fun booker(
        clock: FakeClock,
        api: FakeReserveApi,
        orders: OrderStore,
    ): SingleAccountBooker {
        api.clock = clock
        return SingleAccountBooker(
            clock = clock,
            api = api,
            orders = orders,
            pause = { clock.now += it },
        )
    }

    private val account = EngineAccount(id = "acc-1", accessToken = "token-1", name = "本人")
    private val date = "2026-12-09"
    private val blockMode = BookingPreference.Default.copy(singleSlotMode = false)

    @Test
    fun `successful order is persisted with the server order id and the block`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Booked("o-1"))
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"), session("19"), session("20"))

        val attempt = booker(clock, api, orders).attempt(account, date, 3, sessions, blockMode)

        assertTrue(attempt is BookingAttempt.Booked)
        attempt as BookingAttempt.Booked
        assertEquals("o-1", attempt.orderId)
        assertEquals(3, attempt.block.size)
        assertTrue(attempt.persisted)
        assertEquals(1, orders.saved.size)

        val order = orders.saved.single()
        assertEquals("o-1", order.orderId)
        assertEquals("acc-1", order.accountId)
        assertEquals("本人", order.accountName)
        assertEquals(date, order.date)
        assertEquals(VenueFields.field1to6.id, order.fieldId)
        assertEquals(VenueFields.field1to6.name, order.fieldName)
        assertEquals(listOf("s18", "s19", "s20"), order.sessions.map { it.sessionId })
        assertEquals(listOf("18:00:00", "19:00:00", "20:00:00"), order.sessions.map { it.startTime })
    }

    @Test
    fun `request always sends the rule limit and the school midnight millis`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Booked("o-1"))
        val orders = FakeOrderStore()

        booker(clock, api, orders).attempt(account, date, 3, listOf(session("20")))

        val request = api.requests.single().first
        assertEquals(3, request.maxSessions)
        assertEquals("1796745600000", request.orderUseDate)
        assertEquals(listOf("s20"), request.sessionIds)
        assertEquals(VenueFields.field1to6.id, request.fieldId)
        assertEquals(VenueFields.field1to6.name, request.fieldName)
        assertEquals("01号羽毛球场地", request.siteName)
        assertEquals("羽毛球", request.sportTypeName)
        assertEquals("2", request.sportTypeId)
    }

    @Test
    fun `sessions booked before the rerun are not submitted again`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Booked("o-1"))
        val orders = FakeOrderStore(initial = setOf("s18"))
        val sessions = listOf(session("18"), session("19"), session("20"))

        val attempt = booker(clock, api, orders).attempt(account, date, 3, sessions, blockMode)

        assertTrue(attempt is BookingAttempt.Booked)
        assertEquals(listOf("s19", "s20"), api.requests.single().first.sessionIds)
    }

    @Test
    fun `sessions booked in this run are excluded from the next order`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Booked("o-1"), ReserveOutcome.Booked("o-2"))
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"), session("19"), session("20"))
        val subject = booker(clock, api, orders)

        val first = subject.attempt(account, date, 2, sessions, blockMode, accountDailyLimit = 3) as BookingAttempt.Booked
        val second = subject.attempt(account, date, 2, sessions, blockMode, accountDailyLimit = 3) as BookingAttempt.Booked

        assertEquals(listOf("s18", "s19"), first.block.map { it.id })
        assertEquals(listOf("s20"), second.block.map { it.id })
        assertEquals(listOf("s20"), api.requests[1].first.sessionIds)
    }

    @Test
    fun `a full rejection marks the named session then falls back to two and one`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(
            ReserveOutcome.Rejected("19:00", "场次:19:0-20:0已约满"),
            ReserveOutcome.Rejected("18:00", "场次:18:0-19:0已约满"),
            ReserveOutcome.Booked("o-last"),
        )
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"), session("19"), session("20"))
        val subject = booker(clock, api, orders)

        val three = subject.attempt(account, date, 3, sessions, blockMode)
        val two = subject.attempt(account, date, 3, sessions, blockMode)
        val one = subject.attempt(account, date, 3, sessions, blockMode)

        assertTrue(three is BookingAttempt.Rejected)
        assertEquals(3, (three as BookingAttempt.Rejected).block.size)
        assertEquals(listOf("s18", "s20"), (two as BookingAttempt.Rejected).block.map { it.id })
        assertEquals(listOf("s20"), (one as BookingAttempt.Booked).block.map { it.id })
        assertEquals("o-last", one.orderId)
    }

    @Test
    fun `a rejection without a named session marks the whole block`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(
            ReserveOutcome.Rejected(null, "已约满"),
            ReserveOutcome.Booked("o-later"),
        )
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"), session("19"), session("20"))
        val subject = booker(clock, api, orders)

        subject.attempt(account, date, 2, sessions, blockMode)
        val next = subject.attempt(account, date, 2, sessions, blockMode)

        assertEquals(1, (next as BookingAttempt.Booked).block.size)
        assertEquals(listOf("s20"), next.block.map { it.id })
    }

    @Test
    fun `throttle keeps the same block for the next attempt`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Throttled, ReserveOutcome.Booked("o-1"))
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"), session("19"))
        val subject = booker(clock, api, orders)

        assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.Throttled)
        assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.Booked)

        assertEquals(api.requests[0].first.sessionIds, api.requests[1].first.sessionIds)
    }

    @Test
    fun `retired and auth outcomes are surfaced without marking sessions`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Retired, ReserveOutcome.AuthExpired)
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"))
        val subject = booker(clock, api, orders)

        assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.Retired)
        assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.AuthExpired)
        assertEquals(2, api.requests.size)
        assertEquals(api.requests[0].first.sessionIds, api.requests[1].first.sessionIds)
    }

    @Test
    fun `transient errors retry the same block`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Transient, ReserveOutcome.Booked("o-1"))
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"), session("19"))
        val subject = booker(clock, api, orders)

        assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.Transient)
        assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.Booked)

        assertEquals(api.requests[0].first.sessionIds, api.requests[1].first.sessionIds)
    }

    @Test
    fun `reserve attempts keep at least 5 point 6 seconds apart`() = runTest {
        val clock = FakeClock(1_000L)
        val api = FakeReserveApi(ReserveOutcome.Transient, ReserveOutcome.Transient, ReserveOutcome.Booked("o-1"))
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"))
        val subject = booker(clock, api, orders)

        subject.attempt(account, date, 3, sessions)
        subject.attempt(account, date, 3, sessions)
        subject.attempt(account, date, 3, sessions)

        assertEquals(5_600L, api.requests[1].second - api.requests[0].second)
        assertEquals(5_600L, api.requests[2].second - api.requests[1].second)
    }

    @Test
    fun `a newer snapshot is used instead of a late old one`() = runTest {
        val clock = FakeClock()
        val store = SessionsStore()
        store.publish(2, VenueFields.field1to6, listOf(session("18"), session("19")), 200L)
        store.publish(1, VenueFields.field1to6, listOf(session("21")), 100L)
        val api = FakeReserveApi(ReserveOutcome.Booked("o-1"))
        val orders = FakeOrderStore()

        val attempt = booker(clock, api, orders).attempt(account, date, 3, store.allSessions(), blockMode)

        assertEquals(listOf("s18", "s19"), (attempt as BookingAttempt.Booked).block.map { it.id })
    }

    @Test
    fun `no candidate does not call the school`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi()
        val orders = FakeOrderStore()

        val attempt = booker(clock, api, orders).attempt(account, date, 3, emptyList())

        assertEquals(BookingAttempt.NoCandidate, attempt)
        assertTrue(api.requests.isEmpty())
        assertFalse(orders.saved.isNotEmpty())
    }

    @Test
    fun `single account stops ordering after reaching 3 sessions`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(
            ReserveOutcome.Booked("o-1"),
            ReserveOutcome.Booked("o-2"),
            ReserveOutcome.Booked("o-3"),
            ReserveOutcome.Booked("o-4"),
        )
        val orders = FakeOrderStore()
        val sessions = listOf(
            session("18", id = "s18-1", place = "01号羽毛球场地"),
            session("19", id = "s19-1", place = "01号羽毛球场地"),
            session("20", id = "s20-1", place = "01号羽毛球场地"),
            session("18", id = "s18-2", place = "02号羽毛球场地"),
        )
        val subject = booker(clock, api, orders)

        repeat(3) {
            assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.Booked)
        }
        // 已满 3 场，第 4 次不再发请求。
        assertEquals(BookingAttempt.NoCandidate, subject.attempt(account, date, 3, sessions))
        assertEquals(3, api.requests.size)
    }

    @Test
    fun `daily limit response stops further attempts for that account`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.DailyLimitReached, ReserveOutcome.Booked("o-2"))
        val orders = FakeOrderStore()
        val sessions = listOf(session("18"), session("19"))
        val subject = booker(clock, api, orders)

        assertTrue(subject.attempt(account, date, 3, sessions) is BookingAttempt.DailyLimitReached)
        assertEquals(BookingAttempt.NoCandidate, subject.attempt(account, date, 3, sessions))
        assertEquals(1, api.requests.size)
    }
}
