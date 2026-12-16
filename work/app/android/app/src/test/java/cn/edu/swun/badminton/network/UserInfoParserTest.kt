package cn.edu.swun.badminton.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserInfoParserTest {

    @Test
    fun `profile is read from a wrapped data object`() {
        val profile = UserInfoParser.parse(
            """{"code":200,"msg":"ok","data":{"id":123,"name":"张三","studentNo":"1000000101","openId":"open-1"}}""",
        )
        assertEquals("张三", profile?.displayName)
        assertEquals("123", profile?.memberId)
        assertEquals("1000000101", profile?.studentId)
        assertEquals("open-1", profile?.openId)
    }

    @Test
    fun `only an openId is enough to count as a profile`() {
        val profile = UserInfoParser.parse("""{"data":{"openId":"open-only"}}""")
        assertEquals("open-only", profile?.openId)
    }

    @Test
    fun `profile is read from a bare object`() {
        val profile = UserInfoParser.parse(
            """{"memberId":"m-1","nickName":"阿凯"}""",
        )
        assertEquals("阿凯", profile?.displayName)
        assertEquals("m-1", profile?.memberId)
    }

    @Test
    fun `numeric ids are converted without losing digits`() {
        val profile = UserInfoParser.parse("""{"data":{"userId":9007199254740993}}""")
        assertEquals("9007199254740993", profile?.memberId)
    }

    @Test
    fun `missing name still yields a profile`() {
        val profile = UserInfoParser.parse("""{"data":{"id":1}}""")
        assertEquals(null, profile?.displayName)
        assertEquals("1", profile?.memberId)
    }

    @Test
    fun `non object json is rejected`() {
        assertNull(UserInfoParser.parse(""))
        assertNull(UserInfoParser.parse("not json"))
        assertNull(UserInfoParser.parse("[]"))
        assertNull(UserInfoParser.parse("""{"code":500,"data":null}"""))
    }
}
