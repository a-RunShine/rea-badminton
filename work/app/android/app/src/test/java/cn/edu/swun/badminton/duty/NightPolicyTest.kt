package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.data.BookingCap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightPolicyTest {

    private data class Case(
        val cap: BookingCap,
        val booked: Int,
        val ruleMax: Int,
        val remaining: Int,
        val perOrder: Int,
        val finished: Boolean,
    )

    @Test
    fun `cap and booked sessions decide the remaining budget and each order's limit`() {
        val cases = listOf(
            "不限" to Case(
                cap = BookingCap.Unlimited,
                booked = 100,
                ruleMax = 3,
                remaining = Int.MAX_VALUE,
                perOrder = 3,
                finished = false,
            ),
            "剩余 0" to Case(
                cap = BookingCap.Limited(6),
                booked = 6,
                ruleMax = 3,
                remaining = 0,
                perOrder = 0,
                finished = true,
            ),
            "已超额" to Case(
                cap = BookingCap.Limited(6),
                booked = 7,
                ruleMax = 3,
                remaining = 0,
                perOrder = 0,
                finished = true,
            ),
            "剩余小于规则上限" to Case(
                cap = BookingCap.Limited(6),
                booked = 5,
                ruleMax = 3,
                remaining = 1,
                perOrder = 1,
                finished = false,
            ),
            "剩余大于规则上限" to Case(
                cap = BookingCap.Limited(6),
                booked = 2,
                ruleMax = 3,
                remaining = 4,
                perOrder = 3,
                finished = false,
            ),
            "上限等于已订" to Case(
                cap = BookingCap.Limited(3),
                booked = 3,
                ruleMax = 3,
                remaining = 0,
                perOrder = 0,
                finished = true,
            ),
            "上限为 1" to Case(
                cap = BookingCap.Limited(1),
                booked = 0,
                ruleMax = 3,
                remaining = 1,
                perOrder = 1,
                finished = false,
            ),
        )

        for ((name, case) in cases) {
            val policy = NightPolicy(cap = case.cap, bookedSessions = case.booked)
            assertEquals("$name：剩余额度", case.remaining, policy.remaining)
            assertEquals("$name：这一单最多几场", case.perOrder, policy.perOrderLimit(case.ruleMax))
            assertEquals("$name：是否到顶", case.finished, policy.isFinished)
        }
    }

    @Test
    fun `a turned off account cannot submit while the others can`() {
        val policy = NightPolicy(
            cap = BookingCap.Unlimited,
            bookedSessions = 0,
            disabledAccountIds = setOf("a2"),
            knownAccountIds = setOf("a1", "a2"),
        )

        assertTrue(policy.canSubmit("a1"))
        assertFalse(policy.canSubmit("a2"))
    }

    @Test
    fun `turning every known account off treats them all as allowed`() {
        val policy = NightPolicy(
            cap = BookingCap.Limited(6),
            bookedSessions = 0,
            disabledAccountIds = setOf("a1", "a2"),
            knownAccountIds = setOf("a1", "a2"),
        )

        assertTrue(policy.canSubmit("a1"))
        assertTrue(policy.canSubmit("a2"))
    }

    @Test
    fun `the only available account stays off when others are merely unavailable`() {
        // a1 只是暂时失效、不在 available 里，但它仍然是「没被关掉」的账号；
        // 不能因为当前只有 a2 可用，就把「a2 被关掉」误判成「一个都没选」。
        val policy = NightPolicy(
            cap = BookingCap.Unlimited,
            bookedSessions = 0,
            disabledAccountIds = setOf("a2"),
            knownAccountIds = setOf("a1", "a2"),
        )

        assertFalse(policy.canSubmit("a2"))
    }

    @Test
    fun `nobody may submit once the cap is reached, even when allowed`() {
        val policy = NightPolicy(
            cap = BookingCap.Limited(2),
            bookedSessions = 2,
            disabledAccountIds = setOf("a2"),
            knownAccountIds = setOf("a1", "a2"),
        )

        assertFalse(policy.canSubmit("a1"))
    }
}
