package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginTokenParserTest {

    @Test
    fun `token is read from the callback query string`() {
        val snapshot = LoginTokenParser.fromUrl(
            "http://zhcgm.swun.edu.cn/pages/login/login/loginSelect?token=abc123&openId=open-1",
        )
        assertEquals("abc123", snapshot.accessToken)
        assertEquals("open-1", snapshot.openId)
    }

    @Test
    fun `accessToken spelling is accepted`() {
        val snapshot = LoginTokenParser.fromUrl("https://zhcgm.swun.edu.cn/callback?accessToken=tok-2")
        assertEquals("tok-2", snapshot.accessToken)
    }

    @Test
    fun `token in fragment is accepted`() {
        val snapshot = LoginTokenParser.fromUrl("https://zhcgm.swun.edu.cn/#token=frag-token")
        assertEquals("frag-token", snapshot.accessToken)
    }

    @Test
    fun `url encoded token is decoded`() {
        val snapshot = LoginTokenParser.fromUrl("https://zhcgm.swun.edu.cn/cb?token=a%2Bb%3D")
        assertEquals("a+b=", snapshot.accessToken)
    }

    @Test
    fun `empty and missing tokens are not treated as login`() {
        assertNull(LoginTokenParser.fromUrl("https://zhcgm.swun.edu.cn/cb?token=").accessToken)
        assertNull(LoginTokenParser.fromUrl("https://zhcgm.swun.edu.cn/cb").accessToken)
        assertNull(LoginTokenParser.fromUrl("not a url").accessToken)
    }

    @Test
    fun `storage json supplies token openId and refresh token`() {
        val snapshot = LoginTokenParser.fromStorageJson(
            """{"t":"tok-store","o":"open-store","r":"refresh-store"}""",
        )
        assertEquals("tok-store", snapshot.accessToken)
        assertEquals("open-store", snapshot.openId)
        assertEquals("refresh-store", snapshot.refreshToken)
    }

    @Test
    fun `broken storage json yields an empty snapshot`() {
        val snapshot = LoginTokenParser.fromStorageJson("not json")
        assertNull(snapshot.accessToken)
        assertNull(snapshot.openId)
    }

    @Test
    fun `token is read from a json response page`() {
        val snapshot = LoginTokenParser.fromPageText(
            """{"code":200,"data":{"token":"tok-page","openId":"open-page"}}""",
        )
        assertEquals("tok-page", snapshot.accessToken)
        assertEquals("open-page", snapshot.openId)
    }

    @Test
    fun `token is read from a cookie header`() {
        val snapshot = LoginTokenParser.fromCookieHeader(
            "JSESSIONID=x; accessToken=cookie-token; Path=/",
        )
        assertEquals("cookie-token", snapshot.accessToken)
    }

    @Test
    fun `detector prefers url token then storage then page text`() {
        val fromUrl = LoginDetector.detect(
            url = "https://zhcgm.swun.edu.cn/cb?token=url-token",
            storageJson = """{"t":"storage-token"}""",
            pageText = """{"token":"page-token"}""",
            cookieHeader = "accessToken=cookie-token",
        )
        assertEquals("url-token", fromUrl.accessToken)

        val fromStorage = LoginDetector.detect(
            url = "https://zhcgm.swun.edu.cn/cb",
            storageJson = """{"t":"storage-token"}""",
            pageText = """{"token":"page-token"}""",
            cookieHeader = "accessToken=cookie-token",
        )
        assertEquals("storage-token", fromStorage.accessToken)

        val fromPage = LoginDetector.detect(
            url = "https://zhcgm.swun.edu.cn/cb",
            storageJson = null,
            pageText = """{"token":"page-token"}""",
            cookieHeader = null,
        )
        assertEquals("page-token", fromPage.accessToken)

        val fromCookie = LoginDetector.detect(
            url = "https://zhcgm.swun.edu.cn/cb",
            storageJson = null,
            pageText = null,
            cookieHeader = "accessToken=cookie-token",
        )
        assertEquals("cookie-token", fromCookie.accessToken)
    }

    @Test
    fun `detector fills openId from any source`() {
        val snapshot = LoginDetector.detect(
            url = "https://zhcgm.swun.edu.cn/cb?token=t",
            storageJson = """{"o":"open-store"}""",
            pageText = null,
            cookieHeader = null,
        )
        assertEquals("open-store", snapshot.openId)
    }
}
