package cn.edu.swun.badminton.engine

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunLogFormatTest {

    private fun at(hour: Int, minute: Int, second: Int, millis: Int = 0): Long =
        LocalDateTime.of(2026, 12, 9, hour, minute, second, millis * 1_000_000)
            .atZone(TargetDate.schoolZone)
            .toInstant()
            .toEpochMilli()

    private fun session(hour: Int) = VenueSession(
        id = "s$hour",
        openDate = "2026-12-10",
        startTime = "%02d:00:00".format(hour),
        endTime = "%02d:00:00".format(hour + 1),
        placeName = "01号羽毛球场地",
        status = "AVAILABLE",
        bookOrder = 0,
        maxOrders = 1,
        fieldId = VenueFields.field1to6.id,
        fieldName = VenueFields.field1to6.name,
    )

    @Test
    fun `query success line carries account name field and seen count`() {
        val line = RunLogFormat.query(
            at(18, 0, 0, 123),
            "账号90",
            "1~6号羽毛球区",
            ApiResult.Success(listOf(session(18), session(19))),
        )
        assertEquals("18:00:00.123 query acc=账号90 field=1~6号羽毛球区 seen=2 bookable=2", line)
    }

    @Test
    fun `query bookable only counts in-window bookable sessions`() {
        val line = RunLogFormat.query(
            at(18, 0, 0, 0),
            "账号90",
            "1~6号羽毛球区",
            ApiResult.Success(
                listOf(
                    session(10),
                    session(18),
                    session(19).copy(status = "FULLY_BOOKED"),
                ),
            ),
        )
        assertEquals(
            "18:00:00.000 query acc=账号90 field=1~6号羽毛球区 seen=3 bookable=1",
            line,
        )
    }

    @Test
    fun `query failure line carries kind and status`() {
        val line = RunLogFormat.query(
            at(18, 0, 0, 123),
            "账号90",
            "1~6号羽毛球区",
            ApiResult.Failure(FailureKind.NETWORK, 0),
        )
        assertEquals("18:00:00.123 query acc=账号90 field=1~6号羽毛球区 fail=NETWORK status=0", line)
    }

    @Test
    fun `submit line lists block times in order and the outcome with cost`() {
        val line = RunLogFormat.submit(
            at(18, 0, 1, 5),
            "账号90",
            listOf(session(19), session(18)),
            ReserveOutcome.Booked("order-1"),
            320,
        )
        assertEquals(
            "18:00:01.005 book acc=账号90 block=18:00,19:00 court=01号羽毛球场地 result=BOOKED cost=320ms",
            line,
        )
    }

    @Test
    fun `rejected line keeps a short school message`() {
        val line = RunLogFormat.submit(
            at(18, 0, 1, 5),
            "账号90",
            listOf(session(18)),
            ReserveOutcome.Rejected("18:00", "场次:18:0-19:0 已约满"),
            210,
        )
        assertTrue(line.contains("result=REJECTED"))
        assertTrue(line.contains("已约满"))
        assertTrue("长度要克制：$line", line.length < 200)
    }

    @Test
    fun `event line carries a timestamp like every other line`() {
        assertEquals(
            "18:00:00.000 evt run_start mode=SCHEDULED",
            RunLogFormat.event(at(18, 0, 0), "run_start", "mode=SCHEDULED"),
        )
    }

    @Test
    fun `a submission that throws still leaves a line`() {
        val line = RunLogFormat.submitError(
            at(18, 0, 1, 5),
            "账号90",
            listOf(session(18)),
            "SocketTimeoutException",
            1_500,
        )
        assertEquals(
            "18:00:01.005 book acc=账号90 block=18:00 result=ERROR(SocketTimeoutException) cost=1500ms",
            line,
        )
    }

    @Test
    fun `round line counts idle and assigned accounts`() {
        assertEquals(
            "18:00:00.000 round idle=5 assigned=4 candidates=6",
            RunLogFormat.round(at(18, 0, 0), idle = 5, assigned = 4, candidates = 6),
        )
    }
}
