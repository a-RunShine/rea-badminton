package cn.edu.swun.badminton.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * 凭证主密钥。要求系统随机 IV，不要求用户认证：
 * 17:50 无人值守时也要能解密，所以不能绑指纹/锁屏密码。
 *
 * 每个账号一把独立密钥，别名绑定本机账号 id；删除账号时删除密钥。
 */
object AndroidKeystoreKeys {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val PREFIX = "cn.edu.swun.badminton.credentials."

    fun aliasFor(accountId: String): String = PREFIX + accountId

    fun getOrCreate(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    fun exists(alias: String): Boolean {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.containsAlias(alias)
    }

    fun delete(alias: String) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }
}

class KeystoreSecretBoxProvider : SecretBoxProvider {
    override fun forAccount(accountId: String): SecretBox =
        AesGcmBox(AndroidKeystoreKeys.getOrCreate(AndroidKeystoreKeys.aliasFor(accountId)))

    override fun destroy(accountId: String) {
        AndroidKeystoreKeys.delete(AndroidKeystoreKeys.aliasFor(accountId))
    }
}
