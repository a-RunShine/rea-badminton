package cn.edu.swun.badminton.cardkey

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 正式版：没有测试专用卡密策略，测试卡密也必须走服务器并被判无效。 */
class ProdNoTestCardKeyTest {

    private class MemoryStore : CardKeyStore {
        var state = CardKeyState(installId = "install-1")
        override fun load(): CardKeyState = state
        override fun save(state: CardKeyState) {
            this.state = state
        }
    }

    private class FakeClient : CardKeyClient {
        val calls = mutableListOf<String>()
        override suspend fun activate(cardKey: String, installId: String, deviceName: String?): CardKeyOutcome {
            calls += cardKey
            return CardKeyOutcome.Invalid
        }

        override suspend fun verify(installId: String): CardKeyOutcome = CardKeyOutcome.Revoked
    }

    @Test
    fun `production has no local test card policy`() {
        assertNull(TestCardKeys.policy)
        assertFalse(TestCardKeys.matches("REATEST00000001"))
    }

    @Test
    fun `test card in production goes to the server and is rejected`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient()
        val activation = CardKeyActivation(store, client, testCardKeys = TestCardKeys.policy)

        val result = activation.activate("REA-TEST-0000-0001")

        assertEquals(CardKeyActivation.Result.Failed("卡密无效，请检查后重试"), result)
        assertEquals(listOf("REATEST00000001"), client.calls)
        assertFalse(store.state.activated)
    }
}
