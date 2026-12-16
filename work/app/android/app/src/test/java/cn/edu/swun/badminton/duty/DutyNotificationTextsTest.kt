package cn.edu.swun.badminton.duty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DutyNotificationTextsTest {

    private fun notice(
        available: Int,
        total: Int = 5,
        networkUp: Boolean = true,
        battery: Int? = 62,
        invalid: List<String> = emptyList(),
        unconfirmed: List<String> = emptyList(),
        clockCalibrated: Boolean? = null,
        stage: DutyNoticeStage = DutyNoticeStage.WAITING,
        bookedSessions: Int? = null,
    ) = DutyNotice(
        availableCount = available,
        totalCount = total,
        networkUp = networkUp,
        batteryPercent = battery,
        invalidAccounts = invalid,
        stage = stage,
        clockCalibrated = clockCalibrated,
        unconfirmedAccounts = unconfirmed,
        bookedSessions = bookedSessions,
    )

    @Test
    fun `body carries available accounts network and battery`() {
        val text = DutyNotificationTexts.of(notice(available = 3))

        assertEquals("正在值守中，等待开场", text.title)
        assertEquals("3 个账号可用 · 网络正常 · 电量 62%", text.body)
        assertNull(text.detail)
    }

    @Test
    fun `network down and unknown battery are stated plainly`() {
        val text = DutyNotificationTexts.of(
            notice(available = 3, networkUp = false, battery = null),
        )

        assertEquals("3 个账号可用 · 网络断了 · 电量未知", text.body)
    }

    @Test
    fun `invalid accounts are named`() {
        val text = DutyNotificationTexts.of(
            notice(available = 1, invalid = listOf("账号0001", "账号0002")),
        )

        assertEquals("需要重登：账号0001、账号0002", text.detail)
    }

    @Test
    fun `no accounts at all says so`() {
        val text = DutyNotificationTexts.of(notice(available = 0, total = 0))

        assertEquals("0 个账号可用 · 网络正常 · 电量 62%", text.body)
        assertEquals("还没有账号，打开 App 添加", text.detail)
    }

    @Test
    fun `the clock calibration state is stated in the body`() {
        assertEquals(
            "3 个账号可用 · 网络正常 · 电量 62% · 时钟已校准",
            DutyNotificationTexts.of(notice(available = 3, clockCalibrated = true)).body,
        )
        assertEquals(
            "3 个账号可用 · 网络正常 · 电量 62% · 时钟未校准",
            DutyNotificationTexts.of(notice(available = 3, clockCalibrated = false)).body,
        )
    }

    @Test
    fun `unconfirmed accounts are stated separately from invalid ones`() {
        val text = DutyNotificationTexts.of(
            notice(
                available = 1,
                invalid = listOf("账号0001"),
                unconfirmed = listOf("账号0002"),
            ),
        )

        assertEquals(
            "需要重登：账号0001；未确认（被限流或网络出错，凭证多半没问题）：账号0002",
            text.detail,
        )
    }

    @Test
    fun `unconfirmed accounts alone are still named`() {
        val text = DutyNotificationTexts.of(
            notice(available = 2, unconfirmed = listOf("账号0003")),
        )

        assertEquals("未确认（被限流或网络出错，凭证多半没问题）：账号0003", text.detail)
    }

    @Test
    fun `reaching the cap says how many sessions were booked`() {
        val text = DutyNotificationTexts.of(
            notice(
                available = 3,
                stage = DutyNoticeStage.CAP_REACHED,
                bookedSessions = 6,
            ),
        )

        assertEquals("已抢满，提前收工", text.title)
        assertEquals("已抢满 6 场，今晚不再下单", text.body)
        assertNull(text.detail)
    }

    @Test
    fun `the cap notice still names accounts that need a relogin`() {
        val text = DutyNotificationTexts.of(
            notice(
                available = 2,
                invalid = listOf("账号0001"),
                stage = DutyNoticeStage.CAP_REACHED,
                bookedSessions = 6,
            ),
        )

        assertEquals("已抢满，提前收工", text.title)
        assertEquals("需要重登：账号0001", text.detail)
    }

    @Test
    fun `no available accounts with invalid names names them`() {
        val text = DutyNotificationTexts.of(
            notice(available = 0, invalid = listOf("账号0001")),
        )

        assertEquals("0 个账号可用 · 网络正常 · 电量 62%", text.body)
        assertEquals("需要重登：账号0001", text.detail)
    }
}
