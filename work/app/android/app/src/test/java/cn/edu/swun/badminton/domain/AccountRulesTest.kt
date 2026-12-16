package cn.edu.swun.badminton.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountRulesTest {

    @Test
    fun `default name is prefix plus last four digits`() {
        assertEquals("账号0101", AccountRules.defaultDisplayName("1000000101"))
    }

    @Test
    fun `blank or missing name falls back to default`() {
        assertEquals("账号0101", AccountRules.effectiveDisplayName(null, "1000000101"))
        assertEquals("账号0101", AccountRules.effectiveDisplayName("   ", "1000000101"))
    }

    @Test
    fun `trimmed custom name is kept`() {
        assertEquals("阿凯", AccountRules.effectiveDisplayName("  阿凯  ", "1000000102"))
    }

    @Test
    fun `student id must be six to twenty digits`() {
        assertTrue(AccountRules.isValidStudentId("1000000101"))
        assertTrue(AccountRules.isValidStudentId(" 1000000101 "))
        assertFalse(AccountRules.isValidStudentId(""))
        assertFalse(AccountRules.isValidStudentId("12345"))
        assertFalse(AccountRules.isValidStudentId("10000001a1"))
        assertFalse(AccountRules.isValidStudentId("2023 110101"))
    }

    @Test
    fun `duplicate lookup ignores surrounding spaces`() {
        val existing = account(id = "a", studentId = "1000000101")
        assertSame(existing, AccountRules.duplicateOf(listOf(existing), " 1000000101 "))
        assertNull(AccountRules.duplicateOf(listOf(existing), "1000000102"))
    }

    @Test
    fun `interrupted relogin becomes invalid after restart`() {
        assertEquals(AccountStatus.INVALID, AccountStatusPolicy.afterRestart(AccountStatus.RELOGGING))
        assertEquals(AccountStatus.AVAILABLE, AccountStatusPolicy.afterRestart(AccountStatus.AVAILABLE))
        assertEquals(AccountStatus.INVALID, AccountStatusPolicy.afterRestart(AccountStatus.INVALID))
    }

    @Test
    fun `status labels are the words shown in the account list`() {
        assertEquals("可用", AccountStatus.AVAILABLE.label)
        assertEquals("失效", AccountStatus.INVALID.label)
        assertEquals("重登中", AccountStatus.RELOGGING.label)
    }

    @Test
    fun `account suffix is the last four characters`() {
        assertEquals("0101", account(studentId = "1000000101").studentSuffix)
    }

    private fun account(id: String = "a", studentId: String) = Account(
        id = id,
        displayName = "账号0101",
        studentId = studentId,
        status = AccountStatus.AVAILABLE,
        createdAt = 1L,
    )
}
