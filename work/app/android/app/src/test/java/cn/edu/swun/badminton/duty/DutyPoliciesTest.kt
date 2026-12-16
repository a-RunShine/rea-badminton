package cn.edu.swun.badminton.duty

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DutyPoliciesTest {

    @Test
    fun `boot update timezone and time changes trigger a reschedule`() {
        assertTrue(DutyReschedule.shouldReschedule(DutyReschedule.ACTION_BOOT_COMPLETED))
        assertTrue(DutyReschedule.shouldReschedule(DutyReschedule.ACTION_MY_PACKAGE_REPLACED))
        assertTrue(DutyReschedule.shouldReschedule(DutyReschedule.ACTION_TIMEZONE_CHANGED))
        assertTrue(DutyReschedule.shouldReschedule(DutyReschedule.ACTION_TIME_SET))
    }

    @Test
    fun `unrelated broadcasts do not reschedule`() {
        assertFalse(DutyReschedule.shouldReschedule("android.intent.action.BATTERY_LOW"))
        assertFalse(DutyReschedule.shouldReschedule(null))
    }
}
