package cn.edu.swun.badminton.engine

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #40 抢场链路每拍现读偏好：单账号、多账号并行下单都把最新偏好传给选场器。
 */
class BookingPreferenceLoopTest {

    private class FakeClock(var now: Long = 1_000L) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private fun session(hour: Int, court: Int = 1, id: String = "h$hour-c$court") =
        VenueSession(
            id = id,
            openDate = "2026-12-09",
            startTime = "%02d:00:00".format(hour),
            endTime = "%02d:00:00".format(hour + 1),
            placeName = "%02d号羽毛球场地".format(court),
            status = "AVAILABLE",
            bookOrder = 0,
            maxOrders = 1,
            fieldId = VenueFields.field1to6.id,
            fieldName = VenueFields.field1to6.name,
        )

    private class FakeReserveApi(vararg outcomes: ReserveOutcome) : VenueApi {
        private val queue = ArrayDeque(outcomes.toList())
        val requests = mutableListOf<ReserveRequest>()

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
            ApiResult.Success(BookingRule(3))

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
            requests += request
            return queue.removeFirstOrNull() ?: ReserveOutcome.Transient
        }
    }

    private class FakeParallelApi(
        private val handler: suspend (String, ReserveRequest) -> ReserveOutcome,
    ) : VenueApi {
        val requests = mutableListOf<ReserveRequest>()

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
            ApiResult.Success(BookingRule(3))

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
            requests += request
            return handler(accessToken, request)
        }
    }

    private class FakeOrderStore : OrderStore {
        override suspend fun bookedSessionIds(date: String): Set<String> = emptySet()
        override suspend fun save(order: BookedOrder) = Unit
    }

    private val account = EngineAccount(id = "acc-1", accessToken = "t1", name = "本人")
    private val date = "2026-12-09"

    @Test
    fun `single booker only picks one session when max sessions is one`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Booked("o-1"))
        val booker = SingleAccountBooker(clock, api, FakeOrderStore(), pause = {})
        val sessions = listOf(session(18, id = "a"), session(19, id = "b"), session(20, id = "c"))

        val attempt = booker.attempt(account, date, 1, sessions, BookingPreference.Default)

        assertTrue(attempt is BookingAttempt.Booked)
        assertEquals(1, (attempt as BookingAttempt.Booked).block.size)
    }

    @Test
    fun `single booker excludes preferred-excluded sessions`() = runTest {
        val clock = FakeClock()
        val api = FakeReserveApi(ReserveOutcome.Booked("o-1"))
        val booker = SingleAccountBooker(clock, api, FakeOrderStore(), pause = {})
        val pref = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.NORMAL,
                19 to SlotPreference.EXCLUDED,
                20 to SlotPreference.NORMAL,
                21 to SlotPreference.NORMAL,
            ),
        )
        val sessions = listOf(session(18, id = "a"), session(19, id = "b"))

        val attempt = booker.attempt(account, date, 3, sessions, pref) as BookingAttempt.Booked

        assertEquals(listOf("a"), attempt.block.map { it.id })
    }

    @Test
    fun `parallel booker only assigns singles when max sessions is one`() = runTest {
        val clock = FakeClock()
        val api = FakeParallelApi { _, request -> ReserveOutcome.Booked("o-" + request.sessionIds.joinToString("-")) }
        val subject = ParallelRoundBooker(clock, api, FakeOrderStore())
        val sessions = listOf(session(18, id = "a"), session(19, id = "b"), session(20, id = "c"))

        val report = subject.runRound(
            accounts = listOf(account),
            date = date,
            maxSessions = 1,
            sessions = sessions,
            preference = BookingPreference.Default,
        )

        assertEquals(1, report.submissions.size)
        assertEquals(1, report.submissions.single().block.size)
    }

    @Test
    fun `parallel booker applies a fresh preference every round`() = runTest {
        val clock = FakeClock()
        val outcomes = ArrayDeque(
            listOf(
                ReserveOutcome.Rejected(null, "已约满"),
                ReserveOutcome.Booked("o-later"),
            ),
        )
        val api = FakeParallelApi { _, _ -> outcomes.removeFirst() }
        val subject = ParallelRoundBooker(clock, api, FakeOrderStore())
        val accounts = listOf(account)
        val sessions = listOf(session(18, id = "a"), session(19, id = "b"))
        val excluding19 = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.NORMAL,
                19 to SlotPreference.EXCLUDED,
                20 to SlotPreference.NORMAL,
                21 to SlotPreference.NORMAL,
            ),
        )

        // 第一轮用排除 19 点的偏好：只剩 18 点可订。
        val first = subject.runRound(accounts, date, 3, sessions, preference = excluding19)
        assertEquals(listOf("a"), first.submissions.single().block.map { it.id })

        clock.now += 5_600
        // 第二轮换回默认偏好：同一批快照里 18+19 应能凑成连场候选（本轮因 tried 标记退到单场，不为空即可）。
        val second = subject.runRound(
            accounts,
            date,
            3,
            sessions,
            preference = BookingPreference.Default,
        )
        assertTrue(second.submissions.isNotEmpty())
    }
}
