package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SamePersonDetectorTest {

    private val known = listOf(
        AccountIdentity(
            accountId = "a1",
            displayName = "账号0101",
            studentId = "1000000101",
            memberId = "member-1",
            openId = "openid-1",
        ),
        AccountIdentity(
            accountId = "a2",
            displayName = "账号0202",
            studentId = "1000000202",
            memberId = "member-2",
            openId = null,
        ),
    )

    @Test
    fun `same member id under a different student id is the same person`() {
        val match = SamePersonDetector.findDuplicate(
            candidateAccountId = null,
            candidateStudentId = "1000000999",
            candidateMemberId = "member-1",
            candidateOpenId = null,
            known = known,
        )

        assertEquals("a1", match?.accountId)
    }

    @Test
    fun `same open id under a different login method is the same person`() {
        val match = SamePersonDetector.findDuplicate(
            candidateAccountId = null,
            candidateStudentId = "1000000999",
            candidateMemberId = null,
            candidateOpenId = "openid-1",
            known = known,
        )

        assertEquals("a1", match?.accountId)
    }

    @Test
    fun `different identities do not match`() {
        val match = SamePersonDetector.findDuplicate(
            candidateAccountId = null,
            candidateStudentId = "1000000999",
            candidateMemberId = "member-9",
            candidateOpenId = "openid-9",
            known = known,
        )

        assertNull(match)
    }

    @Test
    fun `empty identity fields never match`() {
        val match = SamePersonDetector.findDuplicate(
            candidateAccountId = null,
            candidateStudentId = "1000000999",
            candidateMemberId = "",
            candidateOpenId = "  ",
            known = known,
        )

        assertNull(match)
    }

    @Test
    fun `relogging the same account does not count as a duplicate person`() {
        val match = SamePersonDetector.findDuplicate(
            candidateAccountId = "a1",
            candidateStudentId = "1000000101",
            candidateMemberId = "member-1",
            candidateOpenId = "openid-1",
            known = known,
        )

        assertNull(match)
    }

    @Test
    fun `warning names the existing account`() {
        val match = SamePersonDetector.findDuplicate(
            candidateAccountId = null,
            candidateStudentId = "1000000999",
            candidateMemberId = "member-1",
            candidateOpenId = null,
            known = known,
        )

        assertEquals("和「账号0101」是同一个人", SamePersonDetector.warning(match!!))
    }
}
