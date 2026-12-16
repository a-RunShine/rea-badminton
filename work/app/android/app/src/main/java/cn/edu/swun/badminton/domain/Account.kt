package cn.edu.swun.badminton.domain

/** 账号在界面上的三种状态；父规格里的“已停用”留给后续工单。 */
enum class AccountStatus(val label: String) {
    AVAILABLE("可用"),
    INVALID("失效"),
    RELOGGING("重登中"),
}

data class Account(
    val id: String,
    val displayName: String,
    val studentId: String,
    val status: AccountStatus,
    val createdAt: Long,
    val lastCheckedAt: Long? = null,
) {
    /** 界面只展示学号后四位。 */
    val studentSuffix: String
        get() = studentId.takeLast(4)
}

object AccountStatusPolicy {
    /**
     * 登录页开着时进程被杀，下次启动不可能还停在“重登中”；
     * 统一降为“失效”，提示用户重新登录。
     */
    fun afterRestart(status: AccountStatus): AccountStatus =
        if (status == AccountStatus.RELOGGING) AccountStatus.INVALID else status
}
