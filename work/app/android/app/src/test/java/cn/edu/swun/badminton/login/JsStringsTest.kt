package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class JsStringsTest {

    @Test
    fun `plain text is quoted`() {
        assertEquals("\"abc\"", JsStrings.quote("abc"))
    }

    @Test
    fun `quotes backslashes and newlines are escaped`() {
        assertEquals(
            "\"a\\\"b\\\\c\\nd\\re\\tf\"",
            JsStrings.quote("a\"b\\c\nd\re\tf"),
        )
    }

    @Test
    fun `markup cannot close the surrounding script`() {
        val quoted = JsStrings.quote("</script><script>alert(1)</script>")
        assertFalse(quoted.contains("</script>"))
        assertEquals(
            "\"\\u003c/script\\u003e\\u003cscript\\u003ealert(1)\\u003c/script\\u003e\"",
            quoted,
        )
    }

    @Test
    fun `line separators are escaped`() {
        assertEquals("\"a\\u2028b\\u2029c\"", JsStrings.quote("a\u2028b\u2029c"))
    }
}
