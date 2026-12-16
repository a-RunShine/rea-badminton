package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.TargetDate
import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 写入侧的落盘规则：一天一个文件、含今天共 7 天、无关文件不碰。 */
class DutyRunFileLogTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val now: Long = LocalDateTime.of(2026, 12, 10, 17, 50)
        .atZone(TargetDate.schoolZone)
        .toInstant()
        .toEpochMilli()

    private fun dayFile(day: Int): File =
        File(temp.root, "duty-2026-12-%02d.log".format(day))

    @Test
    fun `construction keeps today and the previous six days`() {
        (1..10).forEach { dayFile(it).writeText("old\n") }
        File(temp.root, "notes.txt").writeText("not a log\n")

        DutyRunFileLog(temp.root, EngineClock { now })

        assertEquals(
            (4..10).map { dayFile(it).name }.sorted() + "notes.txt",
            temp.root.listFiles()!!.map { it.name }.sorted(),
        )
    }

    @Test
    fun `write appends to the school-zone day file`() {
        DutyRunFileLog(temp.root, EngineClock { now }).write("18:00:00.000 evt run_start")

        assertEquals(
            "18:00:00.000 evt run_start\n",
            File(temp.root, "duty-2026-12-10.log").readText(),
        )
    }
}
