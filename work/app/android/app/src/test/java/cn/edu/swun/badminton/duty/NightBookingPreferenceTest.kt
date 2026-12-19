package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.BookingRule
import cn.edu.swun.badminton.engine.EngineAccount
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.OrderStore
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.ParallelRoundBooker
import cn.edu.swun.badminton.engine.ReserveOutcome
import cn.edu.swun.badminton.engine.ReserveRequest
import cn.edu.swun.badminton.engine.SessionsQueryScheduler
import cn.edu.swun.badminton.engine.AccountSource
import cn.edu.swun.badminton.engine.SlotPreference
import cn.edu.swun.badminton.engine.VenueApi
import cn.edu.swun.badminton.engine.VenueFields
import cn.edu.swun.badminton.engine.VenueSession
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #40 后台值守每拍现读偏好：同一 NightBookingStep 在偏好变化后，下一拍即按新偏好选场。
 */
class NightBookingPreferenceTest {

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

    private class FakeApi(val sessions: List<VenueSession>, val maxSessions: Int = 3) : VenueApi {
        val reserveRequests = mutableListOf<ReserveRequest>()

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> =
            ApiResult.Success(BookingRule(maxSessions))

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> =
            ApiResult.Success(sessions.map { it.copy(openDate = date) })

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
            reserveRequests += request
            return ReserveOutcome.Booked("o-1")
        }
    }

    private class FakeOrders : OrderStore {
        override suspend fun bookedSessionIds(date: String): Set<String> = emptySet()
        override suspend fun save(order: BookedOrder) = Unit
    }

    @Test
    fun `each beat reads the latest preference`() = runTest {
        var preference = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.NORMAL,
                19 to SlotPreference.EXCLUDED,
                20 to SlotPreference.NORMAL,
                21 to SlotPreference.NORMAL,
            ),
        )
        val clock = FakeClock(at(18, 0, 2))
        val api = FakeApi(
            listOf(
                courtSession("c1-18", 18),
                courtSession("c1-19", 19),
            ),
        )
        val step = NightBookingStep(
            clock = clock,
            scheduler = SessionsQueryScheduler(
                clock = clock,
                api = api,
                accounts = AccountSource { listOf(EngineAccount("a1", "t1", "账号0001")) },
            ),
            roundBooker = ParallelRoundBooker(clock = clock, api = api, orders = FakeOrders()),
            offsetMillis = { 0L },
            cap = { BookingCap.Unlimited },
            bookedSessions = { 0 },
            orderingDisabled = { emptySet() },
            knownAccountIds = { setOf("a1") },
            preference = { preference },
        )

        step.step()
        step.drain()
        assertEquals(1, api.reserveRequests.size)
        assertTrue(
            "第一拍应按排除 19 点的偏好下单，实际=${api.reserveRequests.single().sessionIds}",
            "c1-19" !in api.reserveRequests.single().sessionIds,
        )

        // 用户在设置页把 19 点放行、18 点标为不抢：下一拍立即生效。
        preference = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.EXCLUDED,
                19 to SlotPreference.NORMAL,
                20 to SlotPreference.NORMAL,
                21 to SlotPreference.NORMAL,
            ),
        )
        clock.now += 5_600
        step.step()
        step.drain()

        assertEquals(2, api.reserveRequests.size)
        assertTrue(
            "第二拍应按新偏好下单（排除 18 点），实际=${api.reserveRequests[1].sessionIds}",
            "c1-18" !in api.reserveRequests[1].sessionIds,
        )
        assertTrue("c1-19" in api.reserveRequests[1].sessionIds)
    }

    @Test
    fun `night step submits one session per beat when max sessions is one`() = runTest {
        val clock = FakeClock(at(18, 0, 2))
        val api = FakeApi(
            listOf(
                courtSession("c1-18", 18),
                courtSession("c1-19", 19),
                courtSession("c1-20", 20),
            ),
            maxSessions = 1,
        )
        val step = NightBookingStep(
            clock = clock,
            scheduler = SessionsQueryScheduler(
                clock = clock,
                api = api,
                accounts = AccountSource { listOf(EngineAccount("a1", "t1", "账号0001")) },
            ),
            roundBooker = ParallelRoundBooker(clock = clock, api = api, orders = FakeOrders()),
            offsetMillis = { 0L },
            cap = { BookingCap.Unlimited },
            bookedSessions = { 0 },
            orderingDisabled = { emptySet() },
            knownAccountIds = { setOf("a1") },
            preference = { BookingPreference.Default },
        )

        step.step()
        step.drain()

        assertEquals(1, api.reserveRequests.size)
        assertEquals(1, api.reserveRequests.single().sessionIds.size)
    }
}
