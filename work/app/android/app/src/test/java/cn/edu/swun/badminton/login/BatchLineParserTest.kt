package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchLineParserTest {

    @Test
    fun `parses space separated lines`() {
        val parsed = BatchLineParser.parse("1000000101 pass1\n1000000102 pass2")

        assertEquals(
            listOf(
                BatchEntry(1, "1000000101", "pass1"),
                BatchEntry(2, "1000000102", "pass2"),
            ),
            parsed.entries,
        )
        assertTrue(parsed.problems.isEmpty())
    }

    @Test
    fun `accepts comma and full width comma separators`() {
        val parsed = BatchLineParser.parse(
            """
            1000000101,pass1
            1000000102，pass2
            1000000103, pass3
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                BatchEntry(1, "1000000101", "pass1"),
                BatchEntry(2, "1000000102", "pass2"),
                BatchEntry(3, "1000000103", "pass3"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun `skips blank lines and comments and keeps original line numbers`() {
        val parsed = BatchLineParser.parse(
            """
            # 这是说明
            1000000101 pass1

              # 缩进的注释
            1000000102 pass2
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                BatchEntry(2, "1000000101", "pass1"),
                BatchEntry(5, "1000000102", "pass2"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun `keeps spaces inside the password`() {
        val parsed = BatchLineParser.parse("1000000101 pass word 1")

        assertEquals(listOf(BatchEntry(1, "1000000101", "pass word 1")), parsed.entries)
    }

    @Test
    fun `handles windows line endings and tabs`() {
        val parsed = BatchLineParser.parse("1000000101\tpass1\r\n1000000102\tpass2\r\n")

        assertEquals(
            listOf(
                BatchEntry(1, "1000000101", "pass1"),
                BatchEntry(2, "1000000102", "pass2"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun `bad student id and missing password become problems not entries`() {
        val parsed = BatchLineParser.parse(
            """
            12345 pass1
            1000000102
            1000000103 pass3
            """.trimIndent(),
        )

        assertEquals(listOf(BatchEntry(3, "1000000103", "pass3")), parsed.entries)
        assertEquals(listOf(1, 2), parsed.problems.map { it.lineNumber })
        assertTrue(parsed.problems[0].reason.contains("学号"))
        assertTrue(parsed.problems[1].reason.contains("密码"))
    }

    @Test
    fun `duplicate student id inside the paste is reported`() {
        val parsed = BatchLineParser.parse(
            """
            1000000101 pass1
            1000000101 pass2
            1000000102 pass3
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                BatchEntry(1, "1000000101", "pass1"),
                BatchEntry(3, "1000000102", "pass3"),
            ),
            parsed.entries,
        )
        assertEquals(2, parsed.problems.single().lineNumber)
        assertTrue(parsed.problems.single().reason.contains("重复"))
    }

    @Test
    fun `empty text parses to nothing`() {
        val parsed = BatchLineParser.parse("   \n\n # only a comment")

        assertTrue(parsed.entries.isEmpty())
        assertTrue(parsed.problems.isEmpty())
    }

    @Test
    fun `problem never echoes the password`() {
        val parsed = BatchLineParser.parse("12345 secret-pass")

        assertEquals(1, parsed.problems.size)
        assertTrue(!parsed.problems.single().reason.contains("secret-pass"))
    }
}
