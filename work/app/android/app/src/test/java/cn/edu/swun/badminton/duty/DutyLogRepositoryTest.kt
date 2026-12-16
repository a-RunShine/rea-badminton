package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.TargetDate
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 日志读取用临时目录 + 真实文件，不碰 Android，也不依赖内部文件格式以外的实现。
 */
class DutyLogRepositoryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val now: Long = LocalDateTime.of(2026, 12, 10, 9, 0)
        .atZone(TargetDate.schoolZone)
        .toInstant()
        .toEpochMilli()

    private val repository by lazy {
        DutyLogRepository(temp.root, EngineClock { now })
    }

    private fun date(day: Int): LocalDate = LocalDate.of(2026, 12, day)

    private fun write(day: LocalDate, text: String): File =
        File(temp.root, "duty-$day.log").apply { writeText(text) }

    private val sample = """
        18:00:00.200 query acc=账号90 field=1~6号羽毛球区 seen=12 bookable=10
        18:00:01.100 book acc=账号90 block=18:00,19:00 court=01号羽毛球场地 result=BOOKED cost=320ms
        18:00:06.000 round idle=5 assigned=0 candidates=3
    """.trimIndent() + "\n"

    @Test
    fun `day reads the real file and computes the summary`() {
        write(date(9), sample)

        val day = repository.day(date(9))

        assertEquals(date(9), day.date)
        assertEquals(
            listOf(LogLineType.QUERY, LogLineType.BOOK, LogLineType.ROUND),
            day.lines.map { it.type },
        )
        assertEquals(1, day.summary.queryCount)
        assertEquals(10, day.summary.bookablePeak)
        assertEquals(1, day.summary.submitCount)
        assertEquals(1, day.summary.bookedCount)
        assertEquals(1, day.summary.emptyRoundCount)
    }

    @Test
    fun `days lists existing logs newest first and keeps only the last seven calendar days`() {
        (1..10).forEach { write(date(it), sample) }
        write(date(3), sample)

        assertEquals(
            (10 downTo 4).map { date(it) },
            repository.days(),
        )
    }

    @Test
    fun `days ignores unrelated and malformed file names`() {
        write(date(9), sample)
        File(temp.root, "notes.txt").writeText("not a log")
        File(temp.root, "duty-not-a-date.log").writeText("not a log")
        File(temp.root, "duty-2026-13-40.log").writeText("not a log")

        assertEquals(listOf(date(9)), repository.days())
    }

    @Test
    fun `a missing day is empty instead of throwing`() {
        val day = repository.day(date(8))

        assertEquals(0, day.lines.size)
        assertEquals(LogSummary.EMPTY, day.summary)
        assertEquals("", repository.exportText(date(8)))
        assertNull(repository.exportFile(date(8)))
    }

    @Test
    fun `export returns the raw file text and the file itself`() {
        val file = write(date(9), sample)

        assertEquals(sample, repository.exportText(date(9)))
        assertEquals(file, repository.exportFile(date(9)))
    }
}
