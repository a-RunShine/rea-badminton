package cn.edu.swun.badminton.login

/** 一次登录可能拿到的凭证字段；任意来源都不保证齐全。 */
data class LoginSnapshot(
    val accessToken: String? = null,
    val openId: String? = null,
    val refreshToken: String? = null,
) {
    val hasToken: Boolean
        get() = !accessToken.isNullOrBlank()

    /** 只补空字段，不覆盖已有值。 */
    fun fillMissing(other: LoginSnapshot): LoginSnapshot = LoginSnapshot(
        accessToken = accessToken?.takeIf { it.isNotBlank() } ?: other.accessToken,
        openId = openId?.takeIf { it.isNotBlank() } ?: other.openId,
        refreshToken = refreshToken?.takeIf { it.isNotBlank() } ?: other.refreshToken,
    )
}
