package cn.edu.swun.badminton.login

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginScriptsTest {

    @Test
    fun `cas fill targets the real page attributes`() {
        val js = LoginScripts.fillCas("1000000101", "password")

        assertTrue(js.contains("""input[name="username"]"""))
        assertTrue(js.contains("""input#password[name="passwordText"]"""))
        assertTrue(js.contains("saltPassword"))
        assertTrue(js.contains("login_submit"))
        assertFalse(js.contains("form.submit()"))
    }

    @Test
    fun `cas fill does not depend on chinese labels or layout size`() {
        val js = LoginScripts.fillCas("1000000101", "password")

        assertFalse(js.contains("校内登录"))
        assertFalse(js.contains("密码"))
        assertFalse(js.contains("offsetWidth"))
        assertFalse(js.contains("getClientRects"))
    }

    @Test
    fun `form ready uses the same stable selectors`() {
        val js = LoginScripts.FORM_READY

        assertTrue(js.contains("""input[name="username"]"""))
        assertTrue(js.contains("""input[name="passwordText"]"""))
        assertTrue(js.contains("""input[type="password"]"""))
        assertFalse(js.contains("offsetWidth"))
    }

    @Test
    fun `password is escaped and cannot close the script`() {
        val js = LoginScripts.fillCas("1000000101", "p\"w</script>\n")

        assertFalse(js.contains("p\"w</script>"))
        assertTrue(js.contains("p\\\"w\\u003c/script\\u003e\\n"))
    }
}
