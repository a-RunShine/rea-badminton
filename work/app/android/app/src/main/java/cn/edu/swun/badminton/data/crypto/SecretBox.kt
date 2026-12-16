package cn.edu.swun.badminton.data.crypto

import java.security.GeneralSecurityException

/** 对称加解密的最小接口；测试和正式实现都在这个边界上。 */
interface SecretBox {
    fun seal(plaintext: ByteArray, aad: ByteArray): ByteArray
    fun open(sealed: ByteArray, aad: ByteArray): ByteArray
}

/**
 * 每个账号一把独立密钥。删除账号时连密钥一起删，密文即使残留在闪存上也无法再解。
 */
interface SecretBoxProvider {
    fun forAccount(accountId: String): SecretBox
    fun destroy(accountId: String)
}

/**
 * 故意不带任何明文、长度之外的细节：这条异常会进崩溃信息。
 */
class SecretBoxException(message: String, cause: Throwable? = null) :
    GeneralSecurityException(message, cause)
