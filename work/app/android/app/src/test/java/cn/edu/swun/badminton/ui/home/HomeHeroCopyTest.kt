package cn.edu.swun.badminton.ui.home

import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.engine.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHeroCopyTest {

    private fun state(
        phase: HomePhase,
        sessionCount: Int = 0,
        bookableCount: Int = 0,
        dutyOn: Boolean = true,
    ) = HomeUiState(
        dutyOn = dutyOn,
        accounts = listOf(HomeAccountChip("阿凯", invalid = false)),
        phase = phase,
        countdownMillis = 3_723_000L,
        sessionCount = sessionCount,
        bookableCount = bookableCount,
    )

    @Test
    fun `countdown is the big number`() {
        val copy = HomeHeroCopy.of(state(HomePhase.WAITING))
        assertEquals("距 18:00", copy.label)
        assertEquals("01:02:03", copy.main)
        assertEquals(HomeMainSize.COUNTDOWN, copy.mainSize)
    }

    @Test
    fun `network auth server and empty day are four different states`() {
        val network = HomeHeroCopy.of(state(HomePhase.NETWORK_LOST))
        val auth = HomeHeroCopy.of(state(HomePhase.LOGIN_INVALID))
        val server = HomeHeroCopy.of(state(HomePhase.SERVER_ERROR))
        val empty = HomeHeroCopy.of(state(HomePhase.NO_SESSIONS))

        val statuses = listOf(network.status, auth.status, server.status, empty.status)
        assertEquals(statuses.size, statuses.toSet().size)

        assertTrue(network.status.contains("网络"))
        assertTrue(auth.status.contains("登录"))
        assertTrue(server.status.contains("服务"))
        assertTrue(empty.status.contains("场次"))

        assertEquals(HomeTone.ALERT, network.statusTone)
        assertEquals(HomeTone.ALERT, auth.statusTone)
        assertEquals(HomeTone.ALERT, server.statusTone)
        assertEquals(HomeTone.INK, empty.statusTone)

        assertNotEquals(network.status, empty.status)
        assertNotEquals(auth.status, empty.status)
        assertNotEquals(server.status, empty.status)
    }

    @Test
    fun `duty off wins over every error`() {
        val copy = HomeHeroCopy.of(state(HomePhase.NETWORK_LOST, dutyOn = false))
        assertEquals("值守关着，今晚不会自动抢", copy.status)
        assertEquals(HomeTone.MUTED, copy.statusTone)
        assertEquals(HomeTone.MUTED, copy.mainTone)
    }

    @Test
    fun `sessions show count and bookable count`() {
        val copy = HomeHeroCopy.of(state(HomePhase.HAS_SESSIONS, sessionCount = 12, bookableCount = 5))
        assertTrue(copy.status.contains("12 场"))
        assertTrue(copy.note.contains("可订 5 场"))
    }

    @Test
    fun `a finished parallel round is summarized in the note slot`() {
        val copy = HomeHeroCopy.of(
            state(HomePhase.HAS_SESSIONS, sessionCount = 12, bookableCount = 5).copy(
                lastRound = RoundSummary(submitted = 5, booked = 3),
            ),
        )

        assertEquals("本轮 5 个账号提交 · 抢到 3 单", copy.note)
    }

    @Test
    fun `an empty round summary keeps the bookable count note`() {
        val copy = HomeHeroCopy.of(
            state(HomePhase.HAS_SESSIONS, sessionCount = 12, bookableCount = 5).copy(
                lastRound = RoundSummary(submitted = 0, booked = 0),
            ),
        )

        assertTrue(copy.note.contains("可订 5 场"))
    }

    @Test
    fun `querying is a live state without a duplicate note`() {
        val copy = HomeHeroCopy.of(state(HomePhase.QUERYING))
        assertTrue(copy.status.contains("正在查"))
        assertEquals(HomeTone.LIVE, copy.statusTone)
        assertEquals("", copy.note)
    }

    @Test
    fun `querying lists what it already found`() {
        val copy = HomeHeroCopy.of(state(HomePhase.QUERYING, sessionCount = 4))
        assertEquals("已查到 4 场", copy.note)
    }

    @Test
    fun `grabbing shows zero countdown and the booked count`() {
        val copy = HomeHeroCopy.of(
            state(HomePhase.GRABBING).copy(inBookingWindow = true, resultSessionCount = 2),
        )
        assertEquals("00:00:00", copy.main)
        assertEquals("正在抢，已抢到 2 场", copy.status)
        assertEquals(HomeTone.LIVE, copy.statusTone)
    }

    @Test
    fun `a limited cap shows booked sessions over the limit while grabbing`() {
        val copy = HomeHeroCopy.of(
            state(HomePhase.GRABBING).copy(
                inBookingWindow = true,
                resultSessionCount = 4,
                bookingCap = BookingCap.Limited(6),
            ),
        )
        assertEquals("正在抢，已抢 4 / 6 场", copy.status)
        assertEquals(HomeTone.LIVE, copy.statusTone)
    }

    @Test
    fun `a capped night is closed not failed`() {
        val grabbing = HomeHeroCopy.of(
            state(HomePhase.GRABBING).copy(
                inBookingWindow = true,
                resultSessionCount = 6,
                bookingCap = BookingCap.Limited(6),
            ),
        )
        assertEquals("已抢满，收工", grabbing.status)
        assertEquals(HomeTone.INK, grabbing.statusTone)
    }

    @Test
    fun `a cap filled by manual bookings is closed before the window too`() {
        val waiting = HomeHeroCopy.of(
            state(HomePhase.WAITING).copy(
                resultSessionCount = 6,
                bookingCap = BookingCap.Limited(6),
            ),
        )
        assertEquals("已抢满，收工", waiting.status)
        assertEquals(HomeTone.INK, waiting.statusTone)
    }

    @Test
    fun `after the window a capped night says it is capped`() {
        val done = HomeHeroCopy.of(
            state(HomePhase.DONE).copy(
                resultSessionCount = 6,
                bookingCap = BookingCap.Limited(6),
            ),
        )
        assertEquals("抢到 6 场", done.main)
        assertEquals("已抢满，收工", done.status)
        assertEquals(HomeTone.INK, done.statusTone)
    }

    @Test
    fun `cap reached compares booked sessions with a limited cap`() {
        val cases = listOf(
            "不限" to Triple(BookingCap.Unlimited, 100, false),
            "没到顶" to Triple(BookingCap.Limited(6), 4, false),
            "刚到顶" to Triple(BookingCap.Limited(6), 6, true),
            "超额" to Triple(BookingCap.Limited(6), 7, true),
        )
        for ((name, case) in cases) {
            val ui = HomeUiState(
                bookingCap = case.first,
                resultSessionCount = case.second,
            )
            assertEquals(name, case.third, ui.isCapReached)
        }
    }

    @Test
    fun `the cap is carried into the ui state`() {
        val ui = HomeState(
            dutyOn = true,
            bookingCap = BookingCap.Limited(6),
        ).toUiState()
        assertEquals(BookingCap.Limited(6), ui.bookingCap)
    }

    @Test
    fun `after the window the result replaces the countdown`() {
        val done = HomeHeroCopy.of(
            state(HomePhase.DONE).copy(resultSessionCount = 3),
        )
        assertEquals("今晚", done.label)
        assertEquals("抢到 3 场", done.main)
        assertEquals(HomeMainSize.RESULT, done.mainSize)
        assertEquals(HomeTone.INK, done.mainTone)
        assertEquals("收工了", done.status)
        assertEquals("明天 17:50 再来", done.note)

        val missed = HomeHeroCopy.of(
            state(HomePhase.MISSED).copy(missedReason = "网络断了，没连上学校"),
        )
        assertEquals("没抢到", missed.main)
        assertEquals(HomeMainSize.RESULT, missed.mainSize)
        assertEquals(HomeTone.ALERT, missed.mainTone)
        assertEquals("网络断了，没连上学校", missed.status)
    }

    @Test
    fun `network loss during the grab says so`() {
        val copy = HomeHeroCopy.of(
            state(HomePhase.NETWORK_LOST).copy(inBookingWindow = true),
        )
        assertEquals("00:00:00", copy.main)
        assertEquals("正在抢，网络断了", copy.status)
    }

    @Test
    fun `an invalid account list is named as all invalid`() {
        val ui = HomeUiState(
            accounts = listOf(
                HomeAccountChip("阿凯", true),
                HomeAccountChip("小王", true),
            ),
        )
        assertEquals("全部失效，要手动重登", ui.accountNote)
    }

    @Test
    fun `phase resolution follows duty grabbing done missed waiting`() {
        val noon = at(12, 0)
        val grabbing = at(18, 0)
        val ended = at(18, 30)

        assertEquals(
            HomePhase.DUTY_OFF,
            resolvePhase(HomePhase.WAITING, dutyOn = false, nowMillis = noon, bookedSessions = 0),
        )
        assertEquals(
            HomePhase.GRABBING,
            resolvePhase(HomePhase.WAITING, dutyOn = true, nowMillis = grabbing, bookedSessions = 0),
        )
        assertEquals(
            HomePhase.NETWORK_LOST,
            resolvePhase(HomePhase.NETWORK_LOST, dutyOn = true, nowMillis = grabbing, bookedSessions = 0),
        )
        assertEquals(
            HomePhase.SERVER_ERROR,
            resolvePhase(HomePhase.SERVER_ERROR, dutyOn = true, nowMillis = grabbing, bookedSessions = 0),
        )
        assertEquals(
            HomePhase.DONE,
            resolvePhase(HomePhase.HAS_SESSIONS, dutyOn = true, nowMillis = ended, bookedSessions = 3),
        )
        assertEquals(
            HomePhase.MISSED,
            resolvePhase(HomePhase.NETWORK_LOST, dutyOn = true, nowMillis = ended, bookedSessions = 0),
        )
        assertEquals(
            HomePhase.NO_ACCOUNTS,
            resolvePhase(HomePhase.NO_ACCOUNTS, dutyOn = true, nowMillis = ended, bookedSessions = 0),
        )
        assertEquals(
            HomePhase.WAITING,
            resolvePhase(HomePhase.WAITING, dutyOn = true, nowMillis = noon, bookedSessions = 0),
        )
    }

    private fun at(hour: Int, minute: Int): Long =
        java.time.LocalDateTime.of(2026, 12, 8, hour, minute)
            .toInstant(cn.edu.swun.badminton.engine.TargetDate.schoolZone)
            .toEpochMilli()

    @Test
    fun `failure kinds map to four distinct phases`() {
        assertEquals(HomePhase.LOGIN_INVALID, phaseForFailure(FailureKind.AUTH, hasRemainingAccounts = false))
        assertEquals(HomePhase.WAITING, phaseForFailure(FailureKind.AUTH, hasRemainingAccounts = true))
        assertEquals(HomePhase.NETWORK_LOST, phaseForFailure(FailureKind.NETWORK, false))
        assertEquals(HomePhase.SERVER_ERROR, phaseForFailure(FailureKind.SERVER, true))
        assertEquals(HomePhase.SERVER_ERROR, phaseForFailure(FailureKind.BUSINESS, true))
    }

    @Test
    fun `not released yet is waiting not a server error`() {
        // 18:00 放场前查明天的场，学校固定返回 400「请勿超期预定」。
        // 这是“还没到时候”，不是学校挂了。
        val phase = phaseForFailure(
            FailureKind.BUSINESS,
            hasRemainingAccounts = true,
            message = "{\"message\":\"请勿超期预定\",\"status\":400}",
        )
        assertEquals(HomePhase.WAITING, phase)
        assertEquals("正在值守中，等待开场", HomeHeroCopy.of(state(phase)).status)
    }

    @Test
    fun `throttled is waiting not a server error`() {
        assertEquals(
            HomePhase.WAITING,
            phaseForFailure(
                FailureKind.BUSINESS,
                hasRemainingAccounts = true,
                message = "{\"message\":\"请勿连续操作,5秒后重试\",\"status\":400}",
            ),
        )
    }

    @Test
    fun `other business failures stay server errors`() {
        assertEquals(
            HomePhase.SERVER_ERROR,
            phaseForFailure(
                FailureKind.BUSINESS,
                hasRemainingAccounts = true,
                message = "{\"message\":\"场次已满\",\"status\":400}",
            ),
        )
    }

    @Test
    fun `accounts already loaded clear the empty state`() {
        // 值守服务在跑时重建界面，初始状态是“还没有账号”；
        // 账号读出来后必须纠正，否则整晚红字说没账号。
        assertEquals(HomePhase.WAITING, phaseWithAccounts(HomePhase.NO_ACCOUNTS, accountCount = 5))
        assertEquals(HomePhase.NO_ACCOUNTS, phaseWithAccounts(HomePhase.NO_ACCOUNTS, accountCount = 0))
        assertEquals(HomePhase.SERVER_ERROR, phaseWithAccounts(HomePhase.SERVER_ERROR, accountCount = 5))
    }

    @Test
    fun `empty success is an empty day and non empty success has sessions`() {
        assertEquals(HomePhase.NO_SESSIONS, phaseForSessions(0))
        assertEquals(HomePhase.HAS_SESSIONS, phaseForSessions(3))
    }

    @Test
    fun `account note lists only invalid accounts`() {
        val quiet = HomeUiState(accounts = listOf(HomeAccountChip("阿凯", false)))
        assertEquals("", quiet.accountNote)

        val loud = HomeUiState(
            accounts = listOf(
                HomeAccountChip("阿凯", true),
                HomeAccountChip("小李", false),
                HomeAccountChip("小王", true),
            ),
        )
        assertEquals("阿凯、小王待重登", loud.accountNote)
    }
}
