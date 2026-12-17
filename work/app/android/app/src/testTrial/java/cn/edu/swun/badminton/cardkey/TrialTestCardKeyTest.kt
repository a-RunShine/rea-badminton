package cn.edu.swun.badminton.cardkey

import cn.edu.swun.badminton.TrialTestCardKeys
import cn.edu.swun.badminton.installTrialTestCardKeys
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 测试版里测试专用卡密本地通过；正式版源集里没有这个策略（见 testProd）。 */
class TrialTestCardKeyTest {

    private class MemoryStore : CardKeyStore {
        var state = CardKeyState(installId = "install-1")
        override fun load(): CardKeyState = state
        override fun save(state: CardKeyState) {
            this.state = state
        }
    }

    private class NeverCalledClient : CardKeyClient {
        var calls = 0
        override suspend fun activate(cardKey: String, installId: String, deviceName: String?): CardKeyOutcome {
            calls++
            return CardKeyOutcome.Invalid
        }

        override suspend fun verify(installId: String): CardKeyOutcome = CardKeyOutcome.Revoked
    }

    @After
    fun tearDown() {
        TestCardKeys.policy = null
    }

    @Test
    fun `trial installs the test card policy locally without network`() = runBlocking {
        installTrialTestCardKeys()
        val store = MemoryStore()
        val client = NeverCalledClient()
        val activation = CardKeyActivation(store, client, testCardKeys = TestCardKeys.policy)

        val result = activation.activate("  rea-test-0000-0001 ")

        assertTrue(result is CardKeyActivation.Result.Activated)
        assertEquals(0, client.calls)
        assertTrue(store.state.activated)
        assertEquals("REA-TEST-0000-0001", TrialTestCardKeys.display)
    }

    @Test
    fun `trial policy does not match other input`() {
        assertFalse(TrialTestCardKeys.matchesNormalized("REA0022ABCDEFGH"))
        assertFalse(TrialTestCardKeys.matchesNormalized("REATEST00000001X"))
    }
}
