package cn.edu.swun.badminton.login

import cn.edu.swun.badminton.domain.AccountStatus

/**
 * 一次登录的内存输入。密码只在这条链路上停留，不写进 Intent、SavedState 或日志。
 * [accountId] 为空表示新增账号，否则是给已有账号重登。
 */
data class LoginDraft(
    val accountId: String? = null,
    val displayName: String? = null,
    val studentId: String,
    val password: String,
    /** 重登时如果本机存过 openId，就带回去；新增账号为空。 */
    val openId: String? = null,
    val previousStatus: AccountStatus = AccountStatus.INVALID,
)
