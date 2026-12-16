package cn.edu.swun.badminton.duty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 日志行解析、摘要和筛选只认外部行为：给一段日志文本，断言分类、数字和筛选结果。
 * 不碰文件，也不认识界面。
 */
class DutyLogParsingTest {

    private val sample = """
        18:00:00.100 evt run_start mode=SCHEDULED
        18:00:00.200 query acc=账号90 field=1~6号羽毛球区 seen=12 bookable=10
        18:00:00.300 query acc=账号91 field=1~6号羽毛球区 fail=NETWORK status=0
        18:00:00.400 rule acc=账号90 max=3
        18:00:01.000 round idle=5 assigned=4 candidates=10
        18:00:01.100 book acc=账号90 block=18:00,19:00 court=01号羽毛球场地 result=BOOKED cost=320ms
        18:00:01.200 book acc=账号91 block=18:00 court=01号羽毛球场地 result=REJECTED msg=已约满 cost=210ms
        18:00:06.000 round idle=5 assigned=0 candidates=3
        18:00:06.100 beat skip acc=账号92 because=throttled
        line without a timestamp
    """.trimIndent()

    private fun lines() = DutyLogParser.lines(sample)

    @Test
    fun `line type comes from the prefix`() {
        val lines = lines()

        assertEquals(10, lines.size)
        assertEquals(LogLineType.EVENT, lines[0].type)
        assertEquals(LogLineType.QUERY, lines[1].type)
        assertEquals(LogLineType.OTHER, lines[3].type)
        assertEquals(LogLineType.ROUND, lines[4].type)
        assertEquals(LogLineType.BOOK, lines[5].type)
        assertEquals(LogLineType.BEAT_SKIP, lines[8].type)
        assertEquals(LogLineType.OTHER, lines[9].type)
    }

    @Test
    fun `time and message are split without losing the raw line`() {
        val lines = lines()

        assertEquals("18:00:06.100", lines[8].time)
        assertEquals(
            "query acc=账号90 field=1~6号羽毛球区 seen=12 bookable=10",
            lines[1].message,
        )
        assertEquals(
            "18:00:00.200 query acc=账号90 field=1~6号羽毛球区 seen=12 bookable=10",
            lines[1].text,
        )
        assertEquals("", lines[9].time)
        assertEquals("line without a timestamp", lines[9].message)
    }

    @Test
    fun `abnormal means failure or a non-booked result`() {
        val lines = lines()

        assertEquals(false, lines[1].isAbnormal)
        assertEquals(true, lines[2].isAbnormal)
        assertEquals(false, lines[5].isAbnormal)
        assertEquals(true, lines[6].isAbnormal)
        assertEquals(false, lines[8].isAbnormal)
    }

    @Test
    fun `empty round is only a round with zero assigned accounts`() {
        val lines = lines()

        assertEquals(false, lines[4].isEmptyRound)
        assertEquals(true, lines[7].isEmptyRound)
    }

    @Test
    fun `bookable reads the number after the key`() {
        val lines = lines()

        assertEquals(10, lines[1].bookable)
        assertNull(lines[2].bookable)
    }

    @Test
    fun `summary is computed from the whole night`() {
        val summary = LogSummary.of(lines())

        assertEquals(2, summary.queryCount)
        assertEquals(10, summary.bookablePeak)
        assertEquals(2, summary.submitCount)
        assertEquals(1, summary.bookedCount)
        assertEquals(1, summary.emptyRoundCount)
    }

    @Test
    fun `filters keep their own category`() {
        val lines = lines()

        assertEquals(10, LogFilter.ALL.matching(lines).size)
        assertEquals(2, LogFilter.QUERY.matching(lines).size)
        assertEquals(2, LogFilter.BOOK.matching(lines).size)
        assertEquals(1, LogFilter.EMPTY_ROUND.matching(lines).size)
        assertEquals(2, LogFilter.ABNORMAL.matching(lines).size)
        assertEquals(listOf("全部", "查场", "下单", "空轮", "异常"), LogFilter.entries.map { it.label })
    }
}
