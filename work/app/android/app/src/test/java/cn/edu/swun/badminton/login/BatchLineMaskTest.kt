package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Test

class BatchLineMaskTest {

    @Test
    fun `password after a space is masked but the student id stays visible`() {
        assertEquals("1000000101 ••••••", BatchLineMask.mask("1000000101 secret"))
    }

    @Test
    fun `comma and full width comma separators keep the tail masked`() {
        assertEquals("1000000102,•••••", BatchLineMask.mask("1000000102,密码123"))
        assertEquals("1000000103，••", BatchLineMask.mask("1000000103，pw"))
    }

    @Test
    fun `comment lines and lines without a separator are untouched`() {
        assertEquals("# 1000000101 secret", BatchLineMask.mask("# 1000000101 secret"))
        assertEquals("  # 1000000101 secret", BatchLineMask.mask("  # 1000000101 secret"))
        assertEquals("1000000101", BatchLineMask.mask("1000000101"))
    }

    @Test
    fun `leading whitespace does not hide the student id`() {
        assertEquals("  1000000101 ••••••", BatchLineMask.mask("  1000000101 secret"))
    }

    @Test
    fun `masked text keeps the same length so the cursor does not move`() {
        val text = "1000000101 secret\n1000000102,密码123\n# 说明\n\n"
        val masked = BatchLineMask.mask(text)

        assertEquals(text.length, masked.length)
        assertEquals(4, masked.count { it == '\n' })
        assertEquals(text.count { it == '\n' }, masked.count { it == '\n' })
    }
}
