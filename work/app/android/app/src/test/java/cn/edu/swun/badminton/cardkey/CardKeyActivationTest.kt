package cn.edu.swun.badminton.cardkey

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 卡密激活的纯逻辑：规范化、失败计数与冷却、测试卡密、响应解析。 */
class CardKeyActivationTest {

    private class MemoryStore(
        var state: CardKeyState = CardKeyState(installId = "install-1"),
    ) : CardKeyStore {
        var saved = 0
        override fun load(): CardKeyState = state
        override fun save(state: CardKeyState) {
            saved++
            this.state = state
        }
    }

    private class FakeClient(var outcome: CardKeyOutcome) : CardKeyClient {
        val calls = mutableListOf<Pair<String, String>>()
        val deviceNames = mutableListOf<String?>()
        val verifyCalls = mutableListOf<String>()
        var verifyOutcome: CardKeyOutcome = CardKeyOutcome.Valid("0022")

        override suspend fun activate(
            cardKey: String,
            installId: String,
            deviceName: String?,
        ): CardKeyOutcome {
            calls += cardKey to installId
            deviceNames += deviceName
            return outcome
        }

        override suspend fun verify(installId: String): CardKeyOutcome {
            verifyCalls += installId
            return verifyOutcome
        }
    }

    private class FakeTestKeys : TestCardKeyPolicy {
        override val display = "REA-TEST-0000-0001"
        private val normalized = CardKeyNormalizer.normalize(display)
        override fun matchesNormalized(normalized: String) = normalized == this.normalized
    }

    @Test
    fun `normalize strips spaces and hyphens and uppercases`() {
        assertEquals("REA0022ABCDEFGH", CardKeyNormalizer.normalize("  rea-0022-abcd-efgh "))
        assertEquals("REATEST00000001", CardKeyNormalizer.normalize("rea test - 0000 0001"))
        assertEquals("", CardKeyNormalizer.normalize("  - "))
    }

    @Test
    fun `parse valid response carries serial`() {
        assertEquals(
            CardKeyOutcome.Valid("0022"),
            CardKeyResponseParser.parse(200, """{"valid":true,"serial":"0022"}"""),
        )
    }

    @Test
    fun `parse invalid and disabled reasons`() {
        assertEquals(
            CardKeyOutcome.Invalid,
            CardKeyResponseParser.parse(200, """{"valid":false,"reason":"invalid"}"""),
        )
        assertEquals(
            CardKeyOutcome.Disabled,
            CardKeyResponseParser.parse(200, """{"valid":false,"reason":"disabled"}"""),
        )
    }

    @Test
    fun `parse bound and revoked reasons`() {
        assertEquals(
            CardKeyOutcome.Bound,
            CardKeyResponseParser.parse(200, """{"valid":false,"reason":"bound"}"""),
        )
        assertEquals(
            CardKeyOutcome.Revoked,
            CardKeyResponseParser.parse(200, """{"valid":false,"reason":"revoked"}"""),
        )
    }

    @Test
    fun `non 200 and malformed bodies are unreachable not invalid`() {
        assertEquals(CardKeyOutcome.Unreachable, CardKeyResponseParser.parse(400, """{"valid":false,"error":"bad"}"""))
        assertEquals(CardKeyOutcome.Unreachable, CardKeyResponseParser.parse(500, """{"valid":false,"error":"internal_error"}"""))
        assertEquals(CardKeyOutcome.Unreachable, CardKeyResponseParser.parse(200, "not json"))
        assertEquals(CardKeyOutcome.Unreachable, CardKeyResponseParser.parse(200, "{}"))
        assertEquals(CardKeyOutcome.Unreachable, CardKeyResponseParser.parse(200, """{"valid":false,"reason":"other"}"""))
    }

    @Test
    fun `valid response activates and persists only serial`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Valid("0022"))
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        val result = activation.activate(" rea-0022-abcd-efgh ")

        assertEquals(CardKeyActivation.Result.Activated("0022"), result)
        assertEquals(CardKeyState("install-1", activated = true, serial = "0022"), store.state)
        assertTrue(activation.isActivated())
        // 发送给服务端的是规范化后的卡密和本机 install_id。
        assertEquals(listOf("REA0022ABCDEFGH" to "install-1"), client.calls)
    }

    @Test
    fun `invalid and disabled give clear messages and count as failures`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Invalid)
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        assertEquals(CardKeyActivation.Result.Failed("卡密无效，请检查后重试"), activation.activate("REA-0000-AAAA-BBBB"))

        client.outcome = CardKeyOutcome.Disabled
        assertEquals(CardKeyActivation.Result.Failed("这张卡密已停用"), activation.activate("REA-0000-AAAA-BBBB"))
        assertFalse(store.state.activated)
        assertEquals(0, store.saved)
    }

    @Test
    fun `network error never activates and never counts as a card failure`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Unreachable)
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        repeat(6) {
            assertEquals(
                CardKeyActivation.Result.Failed("暂时无法验证，请检查网络后重试"),
                activation.activate("REA-0000-AAAA-BBBB"),
            )
        }
        assertEquals(0, activation.cooldownRemainingSeconds())
        assertFalse(store.state.activated)
    }

    @Test
    fun `blank input is a format error and counts as a failure`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Valid("0022"))
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        val result = activation.activate("   ")

        assertTrue(result is CardKeyActivation.Result.Failed)
        assertEquals("卡密格式不对，请检查后重试", (result as CardKeyActivation.Result.Failed).message)
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun `five consecutive failures trigger a thirty second cooldown that blocks submission`() = runBlocking {
        var now = 1_000L
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Invalid)
        val activation = CardKeyActivation(store, client, clock = { now }, testCardKeys = null)

        repeat(4) { activation.activate("REA-0000-AAAA-BBBB") }
        assertEquals(0, activation.cooldownRemainingSeconds(now))

        val fifth = activation.activate("REA-0000-AAAA-BBBB") as CardKeyActivation.Result.Failed
        assertEquals("卡密无效，请检查后重试", fifth.message)
        assertEquals(30, fifth.coolingDownSeconds)
        assertEquals(30, activation.cooldownRemainingSeconds(now))

        // 冷却期间直接拒绝，不再发请求也不计失败。
        val callCount = client.calls.size
        now += 10_000
        val blocked = activation.activate("REA-0022-ABCD-EFGH") as CardKeyActivation.Result.Failed
        assertEquals(20, blocked.coolingDownSeconds)
        assertEquals(callCount, client.calls.size)

        // 冷却结束可以继续尝试。
        now += 20_000
        assertEquals(0, activation.cooldownRemainingSeconds(now))
        client.outcome = CardKeyOutcome.Valid("0022")
        assertEquals(CardKeyActivation.Result.Activated("0022"), activation.activate("REA-0022-ABCD-EFGH"))
    }

    @Test
    fun `success resets the failure count before reaching five`() = runBlocking {
        val now = 1_000L
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Invalid)
        val activation = CardKeyActivation(store, client, clock = { now }, testCardKeys = null)

        repeat(4) { activation.activate("REA-0000-AAAA-BBBB") }
        client.outcome = CardKeyOutcome.Valid("0022")
        assertEquals(CardKeyActivation.Result.Activated("0022"), activation.activate("REA-0022-ABCD-EFGH"))

        // 成功清零后，再失败一次不应该立刻触发冷却。
        assertFalse(activation.isActivated() && activation.cooldownRemainingSeconds(now) > 0)
    }

    @Test
    fun `trial accepts the test-only card locally without network`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Invalid)
        val activation = CardKeyActivation(store, client, testCardKeys = FakeTestKeys())

        val result = activation.activate(" rea test 0000 0001 ")

        assertTrue(result is CardKeyActivation.Result.Activated)
        assertTrue(store.state.activated)
        assertEquals(0, client.calls.size)
    }

    @Test
    fun `production has no test card policy and rejects the test card through the server`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Invalid)
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        val result = activation.activate("REA-TEST-0000-0001")

        assertEquals(CardKeyActivation.Result.Failed("卡密无效，请检查后重试"), result)
        assertEquals(listOf("REATEST00000001" to "install-1"), client.calls)
        assertFalse(store.state.activated)
    }

    @Test
    fun `bound gives a clear message and counts as a failure`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Bound)
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        val result = activation.activate("REA-0000-AAAA-BBBB")

        assertEquals(
            CardKeyActivation.Result.Failed("这张卡密已在另一台手机上激活。要换手机请在后台解绑后再输入"),
            result,
        )
        assertFalse(store.state.activated)
    }

    @Test
    fun `five bound failures also trigger the cooldown`() = runBlocking {
        val now = 1_000L
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Bound)
        val activation = CardKeyActivation(store, client, clock = { now }, testCardKeys = null)

        repeat(4) { activation.activate("REA-0000-AAAA-BBBB") }
        assertEquals(0, activation.cooldownRemainingSeconds(now))
        val fifth = activation.activate("REA-0000-AAAA-BBBB") as CardKeyActivation.Result.Failed
        assertEquals(30, fifth.coolingDownSeconds)
    }

    @Test
    fun `activate passes the device name and defaults to none`() = runBlocking {
        val store = MemoryStore()
        val client = FakeClient(CardKeyOutcome.Valid("0022"))
        val named = CardKeyActivation(store, client, testCardKeys = null, deviceName = { "Pixel 6" })
        named.activate("REA-0022-ABCD-EFGH")
        assertEquals(listOf<String?>("Pixel 6"), client.deviceNames)

        val nullClient = FakeClient(CardKeyOutcome.Valid("0022"))
        val unnamed = CardKeyActivation(MemoryStore(), nullClient, testCardKeys = null)
        unnamed.activate("REA-0022-ABCD-EFGH")
        assertEquals(listOf<String?>(null), nullClient.deviceNames)
    }

    @Test
    fun `verify skips when not activated and when local test card is active`() = runBlocking {
        val inactive = MemoryStore()
        val inactiveClient = FakeClient(CardKeyOutcome.Valid("0022"))
        assertEquals(
            CardKeyActivation.VerifyResult.Skipped,
            CardKeyActivation(inactive, inactiveClient, testCardKeys = null).verifyOnOpen(),
        )
        assertTrue(inactiveClient.verifyCalls.isEmpty())

        val trialStore = MemoryStore(CardKeyState("install-1", activated = true, serial = "TEST"))
        val trialClient = FakeClient(CardKeyOutcome.Revoked)
        assertEquals(
            CardKeyActivation.VerifyResult.Skipped,
            CardKeyActivation(trialStore, trialClient, testCardKeys = FakeTestKeys()).verifyOnOpen(),
        )
        assertTrue(trialClient.verifyCalls.isEmpty())
        assertTrue(trialStore.state.activated)
    }

    @Test
    fun `verify valid keeps activation and updates serial`() = runBlocking {
        val store = MemoryStore(CardKeyState("install-1", activated = true, serial = "0022"))
        val client = FakeClient(CardKeyOutcome.Unreachable).apply { verifyOutcome = CardKeyOutcome.Valid("0023") }
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        assertEquals(CardKeyActivation.VerifyResult.Valid("0023"), activation.verifyOnOpen())
        assertEquals(listOf("install-1"), client.verifyCalls)
        assertEquals(CardKeyState("install-1", activated = true, serial = "0023"), store.state)
        assertTrue(activation.isActivated())
    }

    @Test
    fun `verify revoked or invalid clears local activation and sends back to card key page`() = runBlocking {
        for (outcome in listOf(CardKeyOutcome.Revoked, CardKeyOutcome.Invalid)) {
            val store = MemoryStore(CardKeyState("install-1", activated = true, serial = "0022"))
            val client = FakeClient(CardKeyOutcome.Unreachable).apply { verifyOutcome = outcome }
            val activation = CardKeyActivation(store, client, testCardKeys = null)

            val result = activation.verifyOnOpen()

            assertEquals(
                CardKeyActivation.VerifyResult.Revoked("这张卡密已失效（可能已在后台解绑），请重新输入卡密"),
                result,
            )
            assertEquals(CardKeyState("install-1", activated = false, serial = null), store.state)
            assertFalse(activation.isActivated())
        }
    }

    @Test
    fun `verify disabled clears local activation with disabled message`() = runBlocking {
        val store = MemoryStore(CardKeyState("install-1", activated = true, serial = "0022"))
        val client = FakeClient(CardKeyOutcome.Unreachable).apply { verifyOutcome = CardKeyOutcome.Disabled }
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        assertEquals(
            CardKeyActivation.VerifyResult.Disabled("这张卡密已停用"),
            activation.verifyOnOpen(),
        )
        assertEquals(CardKeyState("install-1", activated = false, serial = null), store.state)
    }

    @Test
    fun `verify network error keeps local activation does not count as failure and can retry`() = runBlocking {
        val store = MemoryStore(CardKeyState("install-1", activated = true, serial = "0022"))
        val client = FakeClient(CardKeyOutcome.Unreachable).apply { verifyOutcome = CardKeyOutcome.Unreachable }
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        repeat(6) {
            assertEquals(
                CardKeyActivation.VerifyResult.Unreachable("暂时无法验证，请检查网络后重试"),
                activation.verifyOnOpen(),
            )
        }
        assertEquals(CardKeyState("install-1", activated = true, serial = "0022"), store.state)
        assertEquals(0, activation.cooldownRemainingSeconds())
        assertEquals(6, client.verifyCalls.size)

        // 网络恢复后重试通过。
        client.verifyOutcome = CardKeyOutcome.Valid("0022")
        assertEquals(CardKeyActivation.VerifyResult.Valid("0022"), activation.verifyOnOpen())
        assertTrue(activation.isActivated())
    }

    @Test
    fun `verify unknown reason is treated as unreachable and keeps local activation`() = runBlocking {
        val store = MemoryStore(CardKeyState("install-1", activated = true, serial = "0022"))
        val outcome = CardKeyResponseParser.parse(200, """{"valid":false,"reason":"something_new"}""")
        val client = FakeClient(CardKeyOutcome.Unreachable).apply { verifyOutcome = outcome }
        val activation = CardKeyActivation(store, client, testCardKeys = null)

        assertEquals(
            CardKeyActivation.VerifyResult.Unreachable("暂时无法验证，请检查网络后重试"),
            activation.verifyOnOpen(),
        )
        assertTrue(store.state.activated)
        assertEquals("0022", store.state.serial)
    }

    @Test
    fun `device name sanitizer removes control chars trims and truncates to 100`() {
        assertEquals("Pixel6", CardKeyDeviceName.sanitize("  Pixel\n6\r\t "))
        assertEquals(null, CardKeyDeviceName.sanitize(null))
        assertEquals(null, CardKeyDeviceName.sanitize(""))
        assertEquals(null, CardKeyDeviceName.sanitize(" \n\t "))
        assertEquals("A".repeat(100), CardKeyDeviceName.sanitize("A".repeat(150)))
    }
}
