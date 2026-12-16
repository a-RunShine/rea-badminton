package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.login.LoginSnapshot
import cn.edu.swun.badminton.network.SchoolProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** 自动重登需要的本机信息；密码只在内存里用一次。 */
data class RefreshAccount(
    val accountId: String,
    val displayName: String,
    val studentId: String,
    val password: String,
    val openId: String?,
)

data class AutoLoginRequest(
    val studentId: String,
    val password: String,
    val openId: String?,
)

/** 走一遍校内登录并返回拿到的凭证；页面走不通返回 null。 */
fun interface AutoLoginDriver {
    suspend fun login(request: AutoLoginRequest): LoginSnapshot?
}

/**
 * 17:50 前台服务里的自动重登。
 *
 * - 用加密存储里存下的密码，走和手动登录同一条隐藏 WebView 路径；
 * - 单账号限时 60 秒（[timeoutMillis]），超时、页面走不通、学号对不上都只回到
 *   「需要人工重登」，不抛异常，也不影响其他账号；
 * - 一次只开一个隐藏 WebView：同一进程里的 WebView 共用 Cookie 和 localStorage，
 *   两个 CAS 登录同时进行会互相清掉会话；
 * - 一整批重登共用 [budgetMillis]（默认 6 分钟）：20 个账号逐个卡满 60 秒会把
 *   17:58 复查和 17:59:50 开始抢场挤掉，超出预算的账号直接降级为人工重登。
 */
class AutoLoginRefresher(
    private val loadAccount: suspend (String) -> RefreshAccount?,
    private val driver: AutoLoginDriver,
    private val fetchProfile: suspend (String) -> SchoolProfile?,
    private val onSuccess: suspend (RefreshAccount, LoginSnapshot, SchoolProfile?) -> Unit,
    private val timeoutMillis: Long = 60_000L,
    private val budgetMillis: Long = 6 * 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) : AccountRefresher {

    private val gate = Mutex()
    private val burstLock = Any()
    private var burstStartedAt = 0L

    override suspend fun refresh(accountId: String): RefreshResult {
        val account = runCatching { loadAccount(accountId) }.getOrNull()
            ?: return RefreshResult.NeedsManualLogin("本机找不到这个账号")
        if (account.password.isBlank()) {
            return RefreshResult.NeedsManualLogin("本机没有存密码")
        }

        // 所有账号在 17:50 一起发起重登，以最早一次到达作为这一批的起点。
        val arrivedAt = clock()
        val startedAt = synchronized(burstLock) {
            if (burstStartedAt == 0L || arrivedAt - burstStartedAt >= budgetMillis) {
                burstStartedAt = arrivedAt
            }
            burstStartedAt
        }

        return gate.withLock {
            val remaining = budgetMillis - (clock() - startedAt)
            if (remaining <= 0) {
                return@withLock RefreshResult.NeedsManualLogin("重登超时")
            }

            val snapshot = try {
                withTimeout(minOf(timeoutMillis, remaining)) {
                    driver.login(
                        AutoLoginRequest(
                            studentId = account.studentId,
                            password = account.password,
                            openId = account.openId,
                        ),
                    )
                }
            } catch (timeout: TimeoutCancellationException) {
                return@withLock RefreshResult.NeedsManualLogin("重登超时")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                return@withLock RefreshResult.NeedsManualLogin("自动重登没走通")
            } ?: return@withLock RefreshResult.NeedsManualLogin("学校页面没返回登录凭证")

            val token = snapshot.accessToken?.trim().orEmpty()
            if (token.isEmpty()) {
                return@withLock RefreshResult.NeedsManualLogin("学校页面没返回登录凭证")
            }

            val profile = runCatching { fetchProfile(token) }.getOrNull()
            val profileStudentId = profile?.studentId?.trim()
            if (!profileStudentId.isNullOrEmpty() &&
                profileStudentId.all(Char::isDigit) &&
                profileStudentId.length == account.studentId.length &&
                profileStudentId != account.studentId
            ) {
                return@withLock RefreshResult.NeedsManualLogin("学校返回的学号对不上")
            }

            runCatching { onSuccess(account, snapshot, profile) }
                .getOrElse { return@withLock RefreshResult.NeedsManualLogin("保存登录凭证失败") }
            RefreshResult.Refreshed
        }
    }
}
