package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.login.LoginSnapshot
import cn.edu.swun.badminton.network.SchoolProfile
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLoginRefresherTest {

    private val account = RefreshAccount(
        accountId = "a1",
        displayName = "账号0101",
        studentId = "1000000101",
        password = "stored-pass",
        openId = "openid-1",
    )

    private class Harness(
        val account: RefreshAccount?,
        val driver: suspend (AutoLoginRequest) -> LoginSnapshot?,
        val profile: SchoolProfile? = SchoolProfile(
            displayName = "阿凯",
            memberId = "member-1",
            studentId = "1000000101",
            openId = "openid-1",
        ),
        val timeoutMillis: Long = 60_000L,
    ) {
        val requests = mutableListOf<AutoLoginRequest>()
        val saved = mutableListOf<LoginSnapshot>()
        var profileCalls = 0

        val refresher = AutoLoginRefresher(
            loadAccount = { id -> account?.takeIf { it.accountId == id } },
            driver = AutoLoginDriver { request ->
                requests += request
                driver(request)
            },
            fetchProfile = { token ->
                profileCalls += 1
                if (token.isNotEmpty()) profile else null
            },
            onSuccess = { _, snapshot, _ -> saved += snapshot },
            timeoutMillis = timeoutMillis,
        )
    }

    @Test
    fun `successful relogin refreshes the account`() = runTest {
        val harness = Harness(
            account = account,
            driver = { LoginSnapshot(accessToken = "new-token", openId = "openid-1") },
        )

        val result = harness.refresher.refresh("a1")

        assertEquals(RefreshResult.Refreshed, result)
        assertEquals("1000000101", harness.requests.single().studentId)
        assertEquals("stored-pass", harness.requests.single().password)
        assertEquals("new-token", harness.saved.single().accessToken)
    }

    @Test
    fun `a missing local password asks for a manual login without opening the page`() = runTest {
        val harness = Harness(
            account = account.copy(password = ""),
            driver = { error("driver must not run") },
        )

        val result = harness.refresher.refresh("a1")

        assertTrue(result is RefreshResult.NeedsManualLogin)
        assertTrue(harness.requests.isEmpty())
    }

    @Test
    fun `a batch of stuck accounts shares one budget so the timeline still fits`() = runTest {
        val accounts = mapOf(
            "a1" to account,
            "a2" to account.copy(accountId = "a2", studentId = "1000000102"),
        )
        val refresher = AutoLoginRefresher(
            loadAccount = { accounts[it] },
            driver = AutoLoginDriver { awaitCancellation() },
            fetchProfile = { null },
            onSuccess = { _, _, _ -> },
            timeoutMillis = 60_000L,
            budgetMillis = 90_000L,
            clock = { testScheduler.currentTime },
        )

        val startedAt = testScheduler.currentTime
        val results = listOf("a1", "a2").map { id ->
            async { refresher.refresh(id) }
        }.awaitAll()

        // 一个账号 60 秒，第二个只拿到剩下的 30 秒；两者都降级，总耗时不超过预算。
        assertEquals(90_000L, testScheduler.currentTime - startedAt)
        assertTrue(results.all { it is RefreshResult.NeedsManualLogin })
    }

    @Test
    fun `a stuck page times out after sixty seconds and degrades`() = runTest {
        val harness = Harness(
            account = account,
            driver = { awaitCancellation() },
        )

        val result = harness.refresher.refresh("a1")

        assertEquals(RefreshResult.NeedsManualLogin("重登超时"), result)
        assertTrue(harness.saved.isEmpty())
    }

    @Test
    fun `a driver that cannot finish degrades instead of throwing`() = runTest {
        val harness = Harness(
            account = account,
            driver = { throw IllegalStateException("webview broken") },
        )

        val result = harness.refresher.refresh("a1")

        assertTrue(result is RefreshResult.NeedsManualLogin)
        assertTrue(harness.saved.isEmpty())
    }

    @Test
    fun `no token from the page means manual login`() = runTest {
        val harness = Harness(
            account = account,
            driver = { null },
        )

        val result = harness.refresher.refresh("a1")

        assertTrue(result is RefreshResult.NeedsManualLogin)
        assertTrue(harness.saved.isEmpty())
    }

    @Test
    fun `a token for a different student id is rejected`() = runTest {
        val harness = Harness(
            account = account,
            driver = { LoginSnapshot(accessToken = "new-token") },
            profile = SchoolProfile(
                displayName = "别人",
                memberId = "member-9",
                studentId = "1000000999",
                openId = null,
            ),
        )

        val result = harness.refresher.refresh("a1")

        assertEquals(RefreshResult.NeedsManualLogin("学校返回的学号对不上"), result)
        assertNull(harness.saved.firstOrNull())
    }

    @Test
    fun `an unknown account is skipped`() = runTest {
        val harness = Harness(account = account, driver = { error("driver must not run") })

        val result = harness.refresher.refresh("missing")

        assertTrue(result is RefreshResult.NeedsManualLogin)
        assertTrue(harness.requests.isEmpty())
    }
}
