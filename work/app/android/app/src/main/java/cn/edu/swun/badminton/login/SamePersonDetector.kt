package cn.edu.swun.badminton.login

/**
 * 登录后用于识别「同一个人」的本机账号记录。
 * [memberId] 来自学校用户资料，[openId] 来自登录凭证；两者都为空时无法判断。
 */
data class AccountIdentity(
    val accountId: String,
    val displayName: String,
    val studentId: String,
    val memberId: String? = null,
    val openId: String? = null,
)

/**
 * 同一个人的不同登录方式（不同学号、微信/校内登录）会拿到相同的学校身份 id 或 openId。
 * 这里只做提醒，不阻止添加：两个账号其实是一个身份，会互相挤下线，
 * 也会让 5.6 秒节流的账号数虚高。
 */
object SamePersonDetector {
    fun findDuplicate(
        candidateAccountId: String?,
        candidateStudentId: String,
        candidateMemberId: String?,
        candidateOpenId: String?,
        known: List<AccountIdentity>,
    ): AccountIdentity? {
        val memberId = candidateMemberId?.trim().orEmpty()
        val openId = candidateOpenId?.trim().orEmpty()
        if (memberId.isEmpty() && openId.isEmpty()) return null

        return known.firstOrNull { existing ->
            existing.accountId != candidateAccountId &&
                existing.studentId != candidateStudentId &&
                (
                    (memberId.isNotEmpty() && existing.memberId?.trim() == memberId) ||
                        (openId.isNotEmpty() && existing.openId?.trim() == openId)
                    )
        }
    }

    fun warning(existing: AccountIdentity): String =
        "和「${existing.displayName}」是同一个人"
}
