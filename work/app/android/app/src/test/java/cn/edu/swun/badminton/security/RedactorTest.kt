package cn.edu.swun.badminton.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RedactorTest {

    @Test
    fun `ten digit student ids are masked`() {
        val out = Redactor.redact("账号 1000000101 登录失败")
        assertEquals("账号 ********** 登录失败", out)
    }

    @Test
    fun `thirteen digit timestamps are not partially masked`() {
        val out = Redactor.redact("时间 1796719187162")
        assertEquals("时间 1796719187162", out)
    }

    @Test
    fun `six and twenty digit student ids are fully masked`() {
        assertEquals("******", Redactor.redact("123456"))
        assertEquals("*".repeat(20), Redactor.redact("1".repeat(20)))
        assertEquals("学号 ******* 登录", Redactor.redact("学号 1234567 登录"))
    }

    @Test
    fun `numbers outside six to twenty digits are left alone`() {
        assertEquals("12345", Redactor.redact("12345"))
        assertEquals("1".repeat(21), Redactor.redact("1".repeat(21)))
    }

    @Test
    fun `token and openId query values are masked`() {
        val out = Redactor.redact(
            "https://zhcgm.swun.edu.cn/cb?token=abc123&openId=open-1&x=1",
        )
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("open-1"))
        assertEquals(
            "https://zhcgm.swun.edu.cn/cb?token=***&openId=***&x=1",
            out,
        )
    }

    @Test
    fun `accessToken and password keys are masked case insensitively`() {
        val out = Redactor.redact("accessToken=Secret123&Password=pw456")
        assertEquals("accessToken=***&Password=***", out)
    }

    @Test
    fun `plain text without secrets is unchanged`() {
        assertEquals("正在打开学校登录页", Redactor.redact("正在打开学校登录页"))
    }
}
