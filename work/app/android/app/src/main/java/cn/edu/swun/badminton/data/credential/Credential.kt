package cn.edu.swun.badminton.data.credential

import kotlinx.serialization.json.Json

/** 只在加密存储里出现的字段；数据库和界面都拿不到这里的内容。 */
@kotlinx.serialization.Serializable
data class Credential(
    val password: String = "",
    val accessToken: String,
    val openId: String? = null,
    val refreshToken: String? = null,
    /** 学校用户资料里的身份 id；同一个人换学号/登录方式时用它识别。 */
    val memberId: String? = null,
    val savedAt: Long,
)

object CredentialCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(credential: Credential): ByteArray =
        json.encodeToString(Credential.serializer(), credential).toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): Credential =
        json.decodeFromString(Credential.serializer(), bytes.toString(Charsets.UTF_8))
}
