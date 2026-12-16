package cn.edu.swun.badminton.data.credential

import cn.edu.swun.badminton.data.crypto.AesGcmBox
import cn.edu.swun.badminton.data.crypto.SecretBox
import cn.edu.swun.badminton.data.crypto.SecretBoxProvider
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedCredentialStoreTest {

    private val blobs = InMemoryBlobStore()
    private val boxes = FakeSecretBoxProvider(
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey(),
    )
    private val store = EncryptedCredentialStore(blobs = blobs, boxes = boxes)

    private fun credential(
        password: String = "hunter2",
        token: String = "token-abc-123",
    ) = Credential(
        password = password,
        accessToken = token,
        openId = "open-1",
        refreshToken = "refresh-1",
        savedAt = 1_700_000_000_000L,
    )

    @Test
    fun `save then load returns the same credential`() {
        val expected = credential()
        store.save("account-1", expected)
        assertEquals(expected, store.load("account-1"))
    }

    @Test
    fun `plaintext never appears in the stored blob`() {
        store.save("account-1", credential())

        val stored = blobs.values.single()
        assertFalse(stored.contains("hunter2"))
        assertFalse(stored.contains("token-abc-123"))

        val raw = Base64.getDecoder().decode(stored)
        val rawText = String(raw, Charsets.UTF_8)
        assertFalse(rawText.contains("hunter2"))
        assertFalse(rawText.contains("token-abc-123"))
    }

    @Test
    fun `missing account loads null`() {
        assertNull(store.load("nobody"))
    }

    @Test
    fun `delete removes the blob and the account key cannot be read back`() {
        store.save("account-1", credential())
        assertTrue(blobs.values.isNotEmpty())

        store.delete("account-1")

        assertNull(store.load("account-1"))
        assertTrue(blobs.values.isEmpty())
        assertEquals(setOf("account-1"), boxes.destroyed)
    }

    @Test
    fun `deleteAll removes every account and its key`() {
        store.save("account-1", credential())
        store.save("account-2", credential(token = "token-2"))

        store.deleteAll()

        assertNull(store.load("account-1"))
        assertNull(store.load("account-2"))
        assertTrue(blobs.values.isEmpty())
        assertEquals(setOf("account-1", "account-2"), boxes.destroyed)
    }

    @Test
    fun `blob from one account cannot be loaded as another`() {
        store.save("account-1", credential())

        val moved = blobs.get("credential.account-1")!!
        blobs.put("credential.account-2", moved)

        assertNull(store.load("account-2"))
    }

    @Test
    fun `tampered blob loads null instead of throwing`() {
        store.save("account-1", credential())
        val key = blobs.keys().single()
        val value = blobs.get(key)!!
        blobs.put(key, value.dropLast(4) + "AAAA")

        assertNull(store.load("account-1"))
    }
}

private class FakeSecretBoxProvider(private val key: SecretKey) : SecretBoxProvider {
    val destroyed = mutableSetOf<String>()

    override fun forAccount(accountId: String): SecretBox = AesGcmBox(key)

    override fun destroy(accountId: String) {
        destroyed += accountId
    }
}

private class InMemoryBlobStore : BlobStore {
    private val map = LinkedHashMap<String, String>()

    val values: List<String>
        get() = map.values.toList()

    override fun get(key: String): String? = map[key]

    override fun put(key: String, value: String) {
        map[key] = value
    }

    override fun remove(key: String) {
        map.remove(key)
    }

    override fun keys(): Set<String> = map.keys.toSet()
}
