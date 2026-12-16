package cn.edu.swun.badminton.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountLimitsTest {

    @Test
    fun `adding up to twenty accounts has no warning`() {
        assertNull(AccountLimits.warning(existing = 19, adding = 1))
        assertNull(AccountLimits.warning(existing = 0, adding = 20))
    }

    @Test
    fun `going over twenty warns about denser polling and rate limiting`() {
        val warning = AccountLimits.warning(existing = 20, adding = 1)

        assertEquals("已经 21 个账号，查场会变密，可能被学校限流", warning)
    }

    @Test
    fun `batch paste counts every entry towards the limit`() {
        val warning = AccountLimits.warning(existing = 17, adding = 5)

        assertTrue(warning!!.contains("22 个账号"))
        assertTrue(warning.contains("查场会变密，可能被学校限流"))
    }

    @Test
    fun `soft limit is twenty`() {
        assertEquals(20, AccountLimits.SOFT_LIMIT)
    }
}
