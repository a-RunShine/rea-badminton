package cn.edu.swun.badminton.login

import org.htmlunit.BrowserVersion
import org.htmlunit.WebClient
import org.htmlunit.html.HtmlInput
import org.htmlunit.html.HtmlPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用公共 CAS 页面的 HTML 结构跑真实的填表脚本（HtmlUnit 执行 JS），
 * 夹具里没有真实凭证。
 */
class CasFormScriptTest {

    private fun open(fixture: String): HtmlPage {
        val client = WebClient(BrowserVersion.CHROME)
        client.options.isCssEnabled = false
        client.options.isThrowExceptionOnScriptError = false
        client.options.isThrowExceptionOnFailingStatusCode = false
        val url = requireNotNull(javaClass.getResource(fixture)) { "missing fixture $fixture" }
        return client.getPage<HtmlPage>(url)
    }

    private fun eval(page: HtmlPage, script: String): Any? =
        page.executeJavaScript(script).javaScriptResult

    private fun HtmlPage.input(id: String): HtmlInput = getHtmlElementById<HtmlInput>(id)

    @Test
    fun `english cas page with passwordText is filled and submitted`() {
        val page = open("/cas/cas-login-en.html")

        val result = eval(page, LoginScripts.fillCas("1000000101", "fixture-pass"))

        assertEquals("submitted", result)
        assertEquals("1000000101", page.input("username").value)
        assertEquals("fixture-pass", page.input("password").value)
        assertEquals(true, eval(page, "window.__submitted"))
    }

    @Test
    fun `hidden saltPassword is never written by the script`() {
        val page = open("/cas/cas-login-en.html")

        eval(page, LoginScripts.fillCas("1000000101", "fixture-pass"))

        assertEquals("", page.input("saltPassword").value)
    }

    @Test
    fun `form ready sees the english page`() {
        val page = open("/cas/cas-login-en.html")

        assertEquals(true, eval(page, LoginScripts.FORM_READY))
    }

    @Test
    fun `legacy userPassword form is still filled without passwordText`() {
        val page = open("/cas/cas-login-legacy-cn.html")

        val result = eval(page, LoginScripts.fillCas("1000000102", "fixture-pass-2"))

        assertEquals("submitted", result)
        assertEquals("1000000102", page.input("username").value)
        assertEquals("fixture-pass-2", page.input("userPassword").value)
        assertEquals(true, eval(page, "window.__legacySubmitted"))
    }

    @Test
    fun `a submit button outside the form is still clicked`() {
        val page = open("/cas/cas-login-en.html")
        eval(
            page,
            "var b=document.getElementById('login_submit');" +
                "b.removeAttribute('id');document.body.appendChild(b);",
        )

        val result = eval(page, LoginScripts.fillCas("1000000101", "fixture-pass"))

        assertEquals("submitted", result)
    }

    @Test
    fun `username is taken from the same form as the password`() {
        val page = open("/cas/cas-login-en.html")
        eval(
            page,
            "var d=document.createElement('input');d.name='username';d.id='decoy';" +
                "document.body.insertBefore(d, document.body.firstChild);",
        )

        val result = eval(page, LoginScripts.fillCas("1000000101", "fixture-pass"))

        assertEquals("submitted", result)
        assertEquals("1000000101", page.input("username").value)
        assertEquals("", page.getHtmlElementById<HtmlInput>("decoy").value)
    }

    @Test
    fun `a captcha hidden by its ancestor does not pause`() {
        val page = open("/cas/cas-login-en.html")
        eval(
            page,
            "document.getElementById('captcha').parentElement.style.display = 'none'",
        )

        val result = eval(page, LoginScripts.fillCas("1000000101", "fixture-pass"))

        assertEquals("submitted", result)
        assertEquals(true, eval(page, "window.__submitted"))
    }

    @Test
    fun `a visible empty captcha pauses instead of submitting`() {
        val page = open("/cas/cas-login-en.html")
        eval(page, "document.getElementById('captcha').style.display = 'block'")

        val result = eval(page, LoginScripts.fillCas("1000000101", "fixture-pass"))

        assertEquals("captcha-required", result)
        assertEquals(false, eval(page, "window.__submitted"))
    }

    @Test
    fun `a page without the username field reports form-missing`() {
        val page = open("/cas/cas-login-en.html")
        eval(page, "document.querySelector('input[name=username]').remove()")

        val result = eval(page, LoginScripts.fillCas("1000000101", "fixture-pass"))

        assertEquals("form-missing", result)
    }

    @Test
    fun `form ready is false before the form exists`() {
        val page = open("/cas/cas-login-en.html")
        eval(page, "document.querySelector('input[name=username]').remove()")

        assertEquals(false, eval(page, LoginScripts.FORM_READY))
    }

    @Test
    fun `password is still escaped when running in a real dom`() {
        val page = open("/cas/cas-login-en.html")

        val result = eval(page, LoginScripts.fillCas("1000000101", "p\"w</script>&"))

        assertEquals("submitted", result)
        assertEquals("p\"w</script>&", page.input("password").value)
        assertTrue(eval(page, "document.body.innerHTML").toString().contains("Password"))
    }
}
