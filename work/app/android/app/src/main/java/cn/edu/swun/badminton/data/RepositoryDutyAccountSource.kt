package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.duty.DutyAccountRef
import cn.edu.swun.badminton.duty.DutyAccountSource

/**
 * 把 Room 里的账号（含失效账号）交给值守检查。
 *
 * 只有「可用」状态才去解 token；失效账号故意给空 token，
 * 让检查把它算成登录失效并尝试自动重登（#10 是占位实现）。
 */
class RepositoryDutyAccountSource(
    private val repository: AccountRepository,
) : DutyAccountSource {
    override suspend fun all(): List<DutyAccountRef> = repository.allAccounts().map { account ->
        val token = if (account.status == AccountStatus.AVAILABLE) {
            runCatching { repository.credentialFor(account.id)?.accessToken }
                .getOrNull()
                ?.trim()
                .orEmpty()
        } else {
            ""
        }
        DutyAccountRef(account.id, account.displayName, token.ifEmpty { null })
    }
}
