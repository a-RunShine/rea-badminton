package cn.edu.swun.badminton.data.credential

import org.junit.Assert.assertEquals
import org.junit.Test

class CredentialMergeTest {

    private val existing = Credential(
        password = "old-password",
        accessToken = "old-token",
        openId = "old-open",
        refreshToken = "old-refresh",
        memberId = "old-member",
        savedAt = 1_000L,
    )

    @Test
    fun `blank new fields keep the previous credential`() {
        val merged = mergeCredential(
            existing = existing,
            password = "",
            accessToken = "new-token",
            openId = "",
            refreshToken = null,
            memberId = null,
            savedAt = 2_000L,
        )

        assertEquals("old-password", merged.password)
        assertEquals("new-token", merged.accessToken)
        assertEquals("old-open", merged.openId)
        assertEquals("old-refresh", merged.refreshToken)
        assertEquals("old-member", merged.memberId)
        assertEquals(2_000L, merged.savedAt)
    }

    @Test
    fun `non blank new fields win`() {
        val merged = mergeCredential(
            existing = existing,
            password = "new-password",
            accessToken = "new-token",
            openId = "new-open",
            refreshToken = "new-refresh",
            memberId = "new-member",
            savedAt = 3_000L,
        )

        assertEquals("new-password", merged.password)
        assertEquals("new-token", merged.accessToken)
        assertEquals("new-open", merged.openId)
        assertEquals("new-refresh", merged.refreshToken)
        assertEquals("new-member", merged.memberId)
    }

    @Test
    fun `the first login has nothing to preserve`() {
        val merged = mergeCredential(
            existing = null,
            password = "password",
            accessToken = "token",
            openId = "open",
            refreshToken = null,
            memberId = null,
            savedAt = 4_000L,
        )

        assertEquals("password", merged.password)
        assertEquals("token", merged.accessToken)
        assertEquals("open", merged.openId)
        assertEquals(null, merged.refreshToken)
        assertEquals(null, merged.memberId)
    }
}
