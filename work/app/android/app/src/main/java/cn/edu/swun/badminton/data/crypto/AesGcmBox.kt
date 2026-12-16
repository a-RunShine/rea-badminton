package cn.edu.swun.badminton.data.crypto

import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM，随机 IV，AAD 绑定账号 id。
 *
 * 加密时**不**自己传 IV：Android Keystore 的密钥默认要求 provider 生成随机 IV，
 * 手传 IV 会被 `InvalidAlgorithmParameterException` 拒绝。SunJCE 在同样调用下
 * 也会生成随机 IV，所以单测和真机走的是同一条代码路径。
 *
 * 存储格式：`[版本 1 字节][IV 长度 1 字节][IV][密文+16 字节 tag]`。
 */
class AesGcmBox(private val key: SecretKey) : SecretBox {

    override fun seal(plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
            ?: throw SecretBoxException("cipher did not provide an IV")
        if (iv.size !in MIN_IV_LENGTH..MAX_IV_LENGTH) {
            throw SecretBoxException("unexpected IV length")
        }
        cipher.updateAAD(aad)
        val encrypted = try {
            cipher.doFinal(plaintext)
        } catch (e: GeneralSecurityException) {
            throw SecretBoxException("cannot encrypt credentials", e)
        }

        return ByteArrayOutputStream(2 + iv.size + encrypted.size).use { out ->
            out.write(VERSION.toInt())
            out.write(iv.size)
            out.write(iv)
            out.write(encrypted)
            out.toByteArray()
        }
    }

    override fun open(sealed: ByteArray, aad: ByteArray): ByteArray {
        if (sealed.size < 2 + MIN_IV_LENGTH + TAG_BYTES) {
            throw SecretBoxException("credential blob is too short")
        }
        if (sealed[0] != VERSION) {
            throw SecretBoxException("unknown credential version")
        }
        val ivLength = sealed[1].toInt() and 0xFF
        if (ivLength !in MIN_IV_LENGTH..MAX_IV_LENGTH) {
            throw SecretBoxException("invalid IV length")
        }
        if (sealed.size < 2 + ivLength + TAG_BYTES) {
            throw SecretBoxException("credential blob is truncated")
        }

        val iv = sealed.copyOfRange(2, 2 + ivLength)
        val ciphertext = sealed.copyOfRange(2 + ivLength, sealed.size)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext)
        } catch (e: GeneralSecurityException) {
            throw SecretBoxException("cannot decrypt credentials", e)
        } catch (e: IllegalArgumentException) {
            throw SecretBoxException("cannot decrypt credentials", e)
        }
    }

    companion object {
        const val VERSION: Byte = 1
        const val IV_LENGTH = 12
        const val TAG_BITS = 128
        private const val MIN_IV_LENGTH = 12
        private const val MAX_IV_LENGTH = 16
        private const val TAG_BYTES = TAG_BITS / 8
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
