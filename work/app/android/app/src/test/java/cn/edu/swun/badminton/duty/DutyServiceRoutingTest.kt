package cn.edu.swun.badminton.duty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #35 服务路由：闹钟阶段透传与 Idle/Finished 自动收尾。
 */
class DutyServiceRoutingTest {

    @Test
    fun `stage names round-trip through the intent extra`() {
        assertEquals(DutyWakeStage.Initial, DutyForegroundService.parseStage("INITIAL"))
        assertEquals(DutyWakeStage.Recheck, DutyForegroundService.parseStage("RECHECK"))
        assertEquals(DutyWakeStage.Booking, DutyForegroundService.parseStage("BOOKING"))
        assertNull(DutyForegroundService.parseStage(null))
        assertNull(DutyForegroundService.parseStage("BOGUS"))
    }

    @Test
    fun `alarm extras map to the same stages`() {
        assertEquals(DutyWakeStage.Initial, DutyAlarmScheduler.stageOf("INITIAL"))
        assertEquals(DutyWakeStage.Recheck, DutyAlarmScheduler.stageOf("RECHECK"))
        assertEquals(DutyWakeStage.Booking, DutyAlarmScheduler.stageOf("BOOKING"))
        assertNull(DutyAlarmScheduler.stageOf(null))
        assertNull(DutyAlarmScheduler.stageOf("BOGUS"))
    }

    @Test
    fun `service stops on finished or on idle after work started`() {
        assertTrue(DutyForegroundService.shouldStop(DutyState.Finished, seenActive = false))
        assertTrue(DutyForegroundService.shouldStop(DutyState.Finished, seenActive = true))
        assertFalse(DutyForegroundService.shouldStop(DutyState.Idle, seenActive = false))
        assertTrue(DutyForegroundService.shouldStop(DutyState.Idle, seenActive = true))
        assertFalse(DutyForegroundService.shouldStop(DutyState.Booking, seenActive = true))
        assertFalse(DutyForegroundService.shouldStop(DutyState.WaitingForRecheck, seenActive = true))
    }
}
