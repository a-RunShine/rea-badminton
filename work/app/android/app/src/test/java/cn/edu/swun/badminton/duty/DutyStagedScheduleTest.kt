package cn.edu.swun.badminton.duty

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #35 三段闹钟排程（纯时间规划，不碰 AlarmManager）。
 */
class DutyStagedScheduleTest {

    private val zone: ZoneOffset = ZoneOffset.ofHours(8)
    private val date: LocalDate = LocalDate.of(2026, 12, 8)

    private fun at(hour: Int, minute: Int, second: Int = 0, day: LocalDate = date): Long =
        day.atTime(hour, minute, second).toInstant(zone).toEpochMilli()

    @Test
    fun `stages map to 17_50 17_58 and 17_59_50`() {
        assertEquals(17 * 3600 + 50 * 60, DutySchedule.secondOfStage(DutyWakeStage.Initial))
        assertEquals(17 * 3600 + 58 * 60, DutySchedule.secondOfStage(DutyWakeStage.Recheck))
        assertEquals(
            17 * 3600 + 59 * 60 + 50,
            DutySchedule.secondOfStage(DutyWakeStage.Booking),
        )
    }

    @Test
    fun `tonight stages are today 17_50 17_58 17_59_50`() {
        val stages = DutySchedule.tonightStages(at(12, 0))
        assertEquals(
            listOf(
                DutyWakeStage.Initial to at(17, 50),
                DutyWakeStage.Recheck to at(17, 58),
                DutyWakeStage.Booking to at(17, 59, 50),
            ),
            stages,
        )
    }

    @Test
    fun `upcoming tonight keeps only stages after now`() {
        assertEquals(3, DutySchedule.upcomingTonight(at(12, 0)).size)
        assertEquals(
            listOf(DutyWakeStage.Recheck, DutyWakeStage.Booking),
            DutySchedule.upcomingTonight(at(17, 55)).map { it.first },
        )
        assertEquals(
            listOf(DutyWakeStage.Booking),
            DutySchedule.upcomingTonight(at(17, 59)).map { it.first },
        )
        assertTrue(DutySchedule.upcomingTonight(at(18, 0)).isEmpty())
        assertTrue(DutySchedule.upcomingTonight(at(18, 6)).isEmpty())
    }

    @Test
    fun `tomorrow stages are next day 17_50 17_58 17_59_50`() {
        val next = date.plusDays(1)
        assertEquals(
            listOf(
                DutyWakeStage.Initial to at(17, 50, day = next),
                DutyWakeStage.Recheck to at(17, 58, day = next),
                DutyWakeStage.Booking to at(17, 59, 50, day = next),
            ),
            DutySchedule.tomorrowStages(at(17, 55)),
        )
    }

    @Test
    fun `staged times follow the calibrated server offset`() {
        // 本机慢 3 秒时，服务端的 17:59:50 对应本机 17:59:47。
        val stages = DutySchedule.tonightStages(at(17, 50), 3_000L).toMap()
        assertEquals(at(17, 59, 47), stages[DutyWakeStage.Booking])
    }
}
