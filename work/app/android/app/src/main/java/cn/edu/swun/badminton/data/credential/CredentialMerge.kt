package cn.edu.swun.badminton.data.credential

/**
 * 登录或自动重登后落库的凭证：新拿到的非空字段优先，否则沿用旧凭证。
 *
 * 手动登录没填密码时不能把旧密码清掉；学校没返回 refreshToken/openId 时
 * 也不能丢掉上一次的值。手动登录和 17:50 自动重登共用这一份优先级。
 */
fun mergeCredential(
    existing: Credential?,
    password: String,
    accessToken: String,
    openId: String?,
    refreshToken: String?,
    memberId: String?,
    savedAt: Long,
): Credential = Credential(
    password = password.ifBlank { existing?.password.orEmpty() },
    accessToken = accessToken,
    openId = openId?.takeIf { it.isNotBlank() } ?: existing?.openId,
    refreshToken = refreshToken?.takeIf { it.isNotBlank() } ?: existing?.refreshToken,
    memberId = memberId?.takeIf { it.isNotBlank() } ?: existing?.memberId,
    savedAt = savedAt,
)
