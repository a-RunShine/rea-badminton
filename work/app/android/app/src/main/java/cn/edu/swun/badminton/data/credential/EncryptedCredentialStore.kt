package cn.edu.swun.badminton.data.credential

import cn.edu.swun.badminton.data.crypto.SecretBoxProvider
import java.util.Base64

/**
 * 凭证 = JSON → AES-GCM(AAD=账号 id) → Base64 → SharedPreferences。
 * 任何解密失败（密钥失效、密文被改、换账号）都当作“没有凭证”，让用户重登。
 *
 * 删除账号时先删密文，再删这个账号的 Keystore 密钥；密钥没了，残留密文也解不开。
 */
class EncryptedCredentialStore(
    private val blobs: BlobStore,
    private val boxes: SecretBoxProvider,
) : CredentialStore {

    override fun save(accountId: String, credential: Credential) {
        require(accountId.isNotBlank()) { "accountId must not be blank" }
        val sealed = boxes.forAccount(accountId).seal(
            plaintext = CredentialCodec.encode(credential),
            aad = aad(accountId),
        )
        blobs.put(keyOf(accountId), Base64.getEncoder().encodeToString(sealed))
    }

    override fun load(accountId: String): Credential? {
        if (accountId.isBlank()) return null
        val encoded = blobs.get(keyOf(accountId)) ?: return null
        return runCatching {
            val sealed = Base64.getDecoder().decode(encoded)
            CredentialCodec.decode(boxes.forAccount(accountId).open(sealed, aad(accountId)))
        }.getOrNull()
    }

    override fun delete(accountId: String) {
        if (accountId.isBlank()) return
        blobs.remove(keyOf(accountId))
        runCatching { boxes.destroy(accountId) }
    }

    override fun deleteAll() {
        blobs.keys()
            .filter { it.startsWith(KEY_PREFIX) }
            .forEach { key ->
                blobs.remove(key)
                runCatching { boxes.destroy(key.removePrefix(KEY_PREFIX)) }
            }
    }

    private fun keyOf(accountId: String) = KEY_PREFIX + accountId

    private fun aad(accountId: String) = accountId.toByteArray(Charsets.UTF_8)

    private companion object {
        const val KEY_PREFIX = "credential."
    }
}
