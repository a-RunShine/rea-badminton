package cn.edu.swun.badminton.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.edu.swun.badminton.data.credential.Credential
import cn.edu.swun.badminton.data.credential.EncryptedCredentialStore
import cn.edu.swun.badminton.data.credential.SharedPreferencesBlobStore
import cn.edu.swun.badminton.data.crypto.AndroidKeystoreKeys
import cn.edu.swun.badminton.data.crypto.KeystoreSecretBoxProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机/模拟器上的 Android Keystore 路径：JVM 单测用的是普通 AES key，
 * 这里验证 Keystore 生成的 AES-256-GCM 密钥能加密、解密，并在删除账号时销毁密钥。
 */
@RunWith(AndroidJUnit4::class)
class KeystoreCredentialStoreTest {

    @Test
    fun keystoreRoundTripAndDelete() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val accountId = "account-${System.nanoTime()}"
        val prefsName = "keystore_test_${System.nanoTime()}"
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val alias = AndroidKeystoreKeys.aliasFor(accountId)
        AndroidKeystoreKeys.delete(alias)
        val store = EncryptedCredentialStore(
            blobs = SharedPreferencesBlobStore(prefs),
            boxes = KeystoreSecretBoxProvider(),
        )
        val credential = Credential(
            password = "plain-password",
            accessToken = "plain-token",
            openId = "open-1",
            refreshToken = null,
            savedAt = 123L,
        )

        store.save(accountId, credential)
        assertEquals(credential, store.load(accountId))
        assertTrue(AndroidKeystoreKeys.exists(alias))

        val encryptedOnce = prefs.all.values.single() as String
        assertFalse(encryptedOnce.contains("plain-password"))
        assertFalse(encryptedOnce.contains("plain-token"))

        store.save(accountId, credential)
        val encryptedTwice = prefs.all.values.single() as String
        assertNotEquals(encryptedOnce, encryptedTwice)

        store.delete(accountId)
        assertNull(store.load(accountId))
        assertFalse(AndroidKeystoreKeys.exists(alias))
        prefs.edit().clear().commit()
    }
}
