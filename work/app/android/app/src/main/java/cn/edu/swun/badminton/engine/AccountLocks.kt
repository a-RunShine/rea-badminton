package cn.edu.swun.badminton.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 每个账号一把锁。
 *
 * 同一个账号的 token 刷新、查场和下单走同一把锁：刷新凭证时不会同时拿旧 token 去下单，
 * 一个账号也不会同时有两个请求在途。不同账号各有各的锁，互不排队。
 */
class AccountLocks {
    private val locks = HashMap<String, Mutex>()

    fun lockFor(accountId: String): Mutex = synchronized(this) {
        locks.getOrPut(accountId) { Mutex() }
    }

    /** 这个账号当前是否正在查场、下单或刷新 token。 */
    fun isBusy(accountId: String): Boolean = synchronized(this) {
        locks[accountId]?.isLocked == true
    }

    suspend fun <T> withAccount(accountId: String, block: suspend () -> T): T =
        lockFor(accountId).withLock { block() }
}
