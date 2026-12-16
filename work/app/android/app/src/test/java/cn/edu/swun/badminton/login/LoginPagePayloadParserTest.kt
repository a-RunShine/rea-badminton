package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginPagePayloadParserTest {

    @Test
    fun `body text is unescaped before token scanning`() {
        val raw = """{"t":"","o":"","r":"","body":"{\"token\":\"body-token\"}"}"""

        val payload = LoginPagePayloadParser.parse(raw)

        assertEquals("""{"token":"body-token"}""", payload.pageText)
        val snapshot = LoginDetector.detect(
            url = null,
            storageJson = payload.storageJson,
            pageText = payload.pageText,
            cookieHeader = null,
        )
        assertEquals("body-token", snapshot.accessToken)
    }

    @Test
    fun `storage fields still win over body text`() {
        val raw = """{"t":"storage-token","o":"open-1","r":"","body":"{\"token\":\"body-token\"}"}"""

        val payload = LoginPagePayloadParser.parse(raw)
        val snapshot = LoginDetector.detect(null, payload.storageJson, payload.pageText, null)

        assertEquals("storage-token", snapshot.accessToken)
        assertEquals("open-1", snapshot.openId)
    }

    @Test
    fun `missing body and broken payload are tolerated`() {
        assertNull(LoginPagePayloadParser.parse("""{"t":"tok"}""").pageText)
        assertNull(LoginPagePayloadParser.parse("not json").pageText)
        assertNull(LoginPagePayloadParser.parse(null).pageText)
    }
}
