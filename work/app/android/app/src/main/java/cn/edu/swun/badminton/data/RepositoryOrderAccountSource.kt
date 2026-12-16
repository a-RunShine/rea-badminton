package cn.edu.swun.badminton.data

import cn.edu.swun.badminton.engine.OrderAccount
import cn.edu.swun.badminton.engine.OrderAccountSource

/**
 * 订单同步/取消要用的账号名单和 token。token 只在这里解密后直接交给网络层，
 * 不进界面、不落订单库。单个账号解不开凭证时只影响它自己。
 */
class RepositoryOrderAccountSource(
    private val repository: AccountRepository,
) : OrderAccountSource {

    override suspend fun accounts(): List<OrderAccount> = runCatching {
        repository.allAccounts().map { OrderAccount(it.id, it.displayName) }
    }.getOrDefault(emptyList())

    override suspend fun accessToken(accountId: String): String? = runCatching {
        repository.credentialFor(accountId)
            ?.accessToken
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
