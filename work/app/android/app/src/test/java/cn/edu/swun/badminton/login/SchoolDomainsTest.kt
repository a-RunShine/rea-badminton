package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolDomainsTest {

    @Test
    fun `school subdomains are allowed`() {
        assertTrue(SchoolDomains.isAllowedHost("zhcgm.swun.edu.cn"))
        assertTrue(SchoolDomains.isAllowedHost("authserver.swun.edu.cn"))
        assertTrue(SchoolDomains.isAllowedHost("AUTHSERVER.SWUN.EDU.CN"))
        assertTrue(SchoolDomains.isAllowedHost("zhcgm.swun.edu.cn."))
    }

    @Test
    fun `bare school domain is allowed`() {
        assertTrue(SchoolDomains.isAllowedHost("swun.edu.cn"))
    }

    @Test
    fun `lookalike and foreign domains are rejected`() {
        assertFalse(SchoolDomains.isAllowedHost(null))
        assertFalse(SchoolDomains.isAllowedHost(""))
        assertFalse(SchoolDomains.isAllowedHost("evilswun.edu.cn"))
        assertFalse(SchoolDomains.isAllowedHost("swun.edu.cn.evil.com"))
        assertFalse(SchoolDomains.isAllowedHost("zhcgm.swun.edu.cn.evil.com"))
        assertFalse(SchoolDomains.isAllowedHost("swun.edu.cn@evil.com"))
        assertFalse(SchoolDomains.isAllowedHost("127.0.0.1"))
    }

    @Test
    fun `only http and https inside school domain stay in the webview`() {
        assertTrue(SchoolDomains.staysInWebView("https", "authserver.swun.edu.cn"))
        assertTrue(SchoolDomains.staysInWebView("http", "zhcgm.swun.edu.cn"))
        assertFalse(SchoolDomains.staysInWebView("https", "open.weixin.qq.com"))
        assertFalse(SchoolDomains.staysInWebView("weixin", "zhcgm.swun.edu.cn"))
        assertFalse(SchoolDomains.staysInWebView("intent", "zhcgm.swun.edu.cn"))
    }

    @Test
    fun `docking url keeps empty open id as an empty parameter`() {
        assertEquals(
            "http://zhcgm.swun.edu.cn:8099/api/docking/getLoginUserInfo?openId=",
            SchoolDomains.dockingUrl(null),
        )
        assertEquals(
            "http://zhcgm.swun.edu.cn:8099/api/docking/getLoginUserInfo?openId=abc",
            SchoolDomains.dockingUrl("abc"),
        )
    }
}
