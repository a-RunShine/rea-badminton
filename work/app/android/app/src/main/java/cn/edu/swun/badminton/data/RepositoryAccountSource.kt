package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.engine.AccountSource
import cn.edu.swun.badminton.engine.EngineAccount

/**
 * 把 Room 里的账号和加密存储里的 token 交给引擎。
 * 只有“可用”状态、且能解出 token 的账号参与查场；token 不经过界面。
 */
class RepositoryAccountSource(
    private val repository: AccountRepository,
) : AccountSource {
    override suspend fun current(): List<EngineAccount> = runCatching {
        repository.allAccounts()
            .filter { it.status == AccountStatus.AVAILABLE }
            .mapNotNull { account ->
                // 某个账号的 Keystore 解不开时只跳过它，不让整个查场循环停掉。
                val token = runCatching { repository.credentialFor(account.id) }
                    .getOrNull()
                    ?.accessToken
                    ?.trim()
                    .orEmpty()
                if (token.isEmpty()) {
                    null
                } else {
                    EngineAccount(account.id, token, account.displayName)
                }
            }
    }.getOrDefault(emptyList())
}
