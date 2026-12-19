package cn.edu.swun.badminton.duty

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class DutyScheduleTest {

    private val zone: ZoneOffset = ZoneOffset.ofHours(8)
    private val date: LocalDate = LocalDate.of(2026, 12, 8)

    private fun at(hour: Int, minute: Int, second: Int = 0, day: LocalDate = date): Long =
        day.atTime(hour, minute, second).toInstant(zone).toEpochMilli()

    @Test
    fun `next alarm is today 17_50 when it has not passed`() {
        assertEquals(at(17, 50), DutySchedule.nextAlarmMillis(at(12, 0)))
    }

    @Test
    fun `next alarm rolls to tomorrow once 17_50 has passed`() {
        assertEquals(
            at(17, 50, day = date.plusDays(1)),
            DutySchedule.nextAlarmMillis(at(17, 50)),
        )
        assertEquals(
            at(17, 50, day = date.plusDays(1)),
            DutySchedule.nextAlarmMillis(at(17, 51)),
        )
    }

    @Test
    fun `scheduled mode covers 17_40 until 18_05`() {
        assertEquals(DutyRunMode.SCHEDULED, DutySchedule.modeAt(at(17, 40)))
        assertEquals(DutyRunMode.SCHEDULED, DutySchedule.modeAt(at(17, 50)))
        assertEquals(DutyRunMode.SCHEDULED, DutySchedule.modeAt(at(18, 4, 59)))
        assertEquals(DutyRunMode.OFF_SCHEDULE, DutySchedule.modeAt(at(18, 5)))
        assertEquals(DutyRunMode.OFF_SCHEDULE, DutySchedule.modeAt(at(17, 39, 59)))
        assertEquals(DutyRunMode.OFF_SCHEDULE, DutySchedule.modeAt(at(12, 0)))
    }

    @Test
    fun `immediate start only inside the window after the alarm time`() {
        assertEquals(false, DutySchedule.shouldStartImmediately(at(17, 49, 59)))
        assertEquals(true, DutySchedule.shouldStartImmediately(at(17, 50)))
        assertEquals(true, DutySchedule.shouldStartImmediately(at(18, 4, 59)))
        assertEquals(false, DutySchedule.shouldStartImmediately(at(18, 5)))
        assertEquals(false, DutySchedule.shouldStartImmediately(at(12, 0)))
    }

    @Test
    fun `timeline seconds match the spec`() {
        assertEquals(17 * 3600 + 50 * 60, DutySchedule.ALARM_SECOND_OF_DAY)
        assertEquals(17 * 3600 + 58 * 60, DutySchedule.RECHECK_SECOND_OF_DAY)
        assertEquals(17 * 3600 + 59 * 60 + 50, DutySchedule.BOOKING_START_SECOND_OF_DAY)
        assertEquals(18 * 3600 + 5 * 60, DutySchedule.BOOKING_END_SECOND_OF_DAY)
    }

    @Test
    fun `booking start and end are converted from server time to local time`() {
        val now = at(17, 50)

        assertEquals(
            at(17, 59, 47),
            DutySchedule.atSecondOfDay(now, DutySchedule.BOOKING_START_SECOND_OF_DAY, 3_000L),
        )
        assertEquals(
            at(18, 4, 57),
            DutySchedule.atSecondOfDay(now, DutySchedule.BOOKING_END_SECOND_OF_DAY, 3_000L),
        )
        assertEquals(
            at(17, 59, 52),
            DutySchedule.atSecondOfDay(now, DutySchedule.BOOKING_START_SECOND_OF_DAY, -2_000L),
        )
        assertEquals(
            at(18, 5, 2),
            DutySchedule.atSecondOfDay(now, DutySchedule.BOOKING_END_SECOND_OF_DAY, -2_000L),
        )
    }

    @Test
    fun `the target date follows the server date`() {
        val local = at(23, 59, 59)

        assertEquals("2026-12-09", DutySchedule.targetDate(local))
        assertEquals("2026-12-10", DutySchedule.targetDate(local, 2_000L))
    }

    @Test
    fun `mode is decided on the server clock`() {
        val local = at(18, 4, 58)

        assertEquals(DutyRunMode.SCHEDULED, DutySchedule.modeAt(local))
        assertEquals(DutyRunMode.OFF_SCHEDULE, DutySchedule.modeAt(local, 3_000L))
    }

    @Test
    fun `first query waits until server release plus the safety margin`() {
        // 本机 17:59:58、服务端快 3 秒：本地 17:59:57 是服务端放场，再等 1.5 秒。
        val local = at(17, 59, 58)
        assertEquals(
            local + 500L,
            DutySchedule.queryStartAt(local, 3_000L),
        )
        // 本机 17:59:55 + 服务端慢 2 秒 = 服务端 17:59:53，首次查场在本机 18:00:03.5。
        assertEquals(
            at(18, 0, 3) + 500L,
            DutySchedule.queryStartAt(at(17, 59, 55), -2_000L),
        )
    }
}
