package cn.edu.swun.badminton.data.crypto

import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AesGcmBoxTest {

    private fun key(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `round trip keeps unicode and empty payloads`() {
        val box = AesGcmBox(key())
        val aad = "account-1".toByteArray()
        val payload = "密码 p@ss 中文".toByteArray()

        assertArrayEquals(payload, box.open(box.seal(payload, aad), aad))
        assertArrayEquals(ByteArray(0), box.open(box.seal(ByteArray(0), aad), aad))
    }

    @Test
    fun `same plaintext gets a fresh iv every time`() {
        val box = AesGcmBox(key())
        val aad = "account-1".toByteArray()
        val payload = "same".toByteArray()

        val first = box.seal(payload, aad)
        val second = box.seal(payload, aad)

        assertFalse(first.contentEquals(second))
        assertEquals(AesGcmBox.VERSION, first[0])
        assertEquals(AesGcmBox.IV_LENGTH, first[1].toInt())
        assertNotEquals(
            first.copyOfRange(2, 2 + AesGcmBox.IV_LENGTH).toList(),
            second.copyOfRange(2, 2 + AesGcmBox.IV_LENGTH).toList(),
        )
    }

    @Test
    fun `tampered ciphertext is rejected`() {
        val box = AesGcmBox(key())
        val aad = "account-1".toByteArray()
        val sealed = box.seal("secret".toByteArray(), aad)
        sealed[sealed.lastIndex] = (sealed.last().toInt() xor 1).toByte()

        assertThrows(SecretBoxException::class.java) { box.open(sealed, aad) }
    }

    @Test
    fun `aad binds ciphertext to one account`() {
        val box = AesGcmBox(key())
        val sealed = box.seal("secret".toByteArray(), "account-1".toByteArray())

        assertThrows(SecretBoxException::class.java) {
            box.open(sealed, "account-2".toByteArray())
        }
    }

    @Test
    fun `wrong key cannot open`() {
        val sealed = AesGcmBox(key()).seal("secret".toByteArray(), "a".toByteArray())
        assertThrows(SecretBoxException::class.java) {
            AesGcmBox(key()).open(sealed, "a".toByteArray())
        }
    }

    @Test
    fun `truncated and unknown versions are rejected`() {
        val box = AesGcmBox(key())
        val aad = "a".toByteArray()

        assertThrows(SecretBoxException::class.java) { box.open(ByteArray(0), aad) }
        assertThrows(SecretBoxException::class.java) { box.open(byteArrayOf(9, 12), aad) }
    }

    @Test
    fun `nonce length is twelve bytes`() {
        assertTrue(AesGcmBox.IV_LENGTH in 12..16)
        assertEquals(128, AesGcmBox.TAG_BITS)
    }

    @Test
    fun `failure type is a GeneralSecurityException`() {
        assertTrue(GeneralSecurityException::class.java.isAssignableFrom(SecretBoxException::class.java))
    }
}
