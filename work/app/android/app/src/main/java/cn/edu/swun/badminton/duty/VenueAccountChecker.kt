package cn.edu.swun.badminton.duty

import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.SessionsQueryScheduler
import cn.edu.swun.badminton.engine.VenueApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope

/**
 * 一次账号检查失败的分类：既决定要不要隔一个下单间隔重试，也决定报哪个状态。
 *
 * 只有网络出错和学校明确限流（响应含「请勿连续操作」）值得再试一次；
 * 普通 400 之类的业务拒绝重试也是同样结果，白等 5.6 秒。
 */
enum class DutyCheckFailure(
    val retryable: Boolean,
    val state: DutyAccountState,
) {
    /** 登录失效，不重试。 */
    AUTH(retryable = false, state = DutyAccountState.AUTH_EXPIRED),

    /** 网络出错，隔一个下单间隔再试一次。 */
    NETWORK(retryable = true, state = DutyAccountState.UNCONFIRMED),

    /** 学校明确限流，再试一次。 */
    THROTTLED(retryable = true, state = DutyAccountState.UNCONFIRMED),

    /** 其他业务拒绝（如普通 400 参数错误），不重试，也不判账号失效。 */
    REJECTED(retryable = false, state = DutyAccountState.UNCONFIRMED),

    /** 学校 5xx，这次连不上，不改账号状态。 */
    SERVER(retryable = false, state = DutyAccountState.UNREACHABLE),
}

/** 学校限流的固定文案，和下单侧的判定保持一致。 */
private const val THROTTLED_MARKER = "请勿连续操作"

/** 把失败结果归到 [DutyCheckFailure]；成功返回 null。 */
internal fun ApiResult<*>.dutyCheckFailure(): DutyCheckFailure? = when (this) {
    is ApiResult.Success -> null
    is ApiResult.Failure -> when (kind) {
        FailureKind.AUTH -> DutyCheckFailure.AUTH
        FailureKind.NETWORK -> DutyCheckFailure.NETWORK
        FailureKind.SERVER -> DutyCheckFailure.SERVER
        FailureKind.BUSINESS ->
            if (message?.contains(THROTTLED_MARKER) == true) {
                DutyCheckFailure.THROTTLED
            } else {
                DutyCheckFailure.REJECTED
            }
    }
}

/** 检查登录只需要账号 id、显示名和 token；没有 token 说明本机凭证已经不可用。 */
data class DutyAccountRef(
    val id: String,
    val name: String,
    val accessToken: String?,
)

fun interface DutyAccountSource {
    suspend fun all(): List<DutyAccountRef>
}

/**
 * 17:50/17:58 的账号检查：每个账号一次规则请求，全部并行。
 *
 * - 有 token 且规则接口成功 → 可用。
 * - 规则接口返回登录失效 → 失效，写回账号状态。
 * - 被限流（「请勿连续操作」）或网络出错 → 隔一个下单间隔重试一次；
 *   仍拿不到结果就报「未确认」，不判账号失效，也不影响其他账号。
 * - 其他业务拒绝（普通 400 等）不重试，直接报「未确认」。
 * - 学校 5xx → 只算这次连不上，不改账号状态，也不触发重登。
 */
class VenueAccountChecker(
    private val accounts: DutyAccountSource,
    private val api: VenueApi,
    private val onStatus: suspend (accountId: String, state: DutyAccountState) -> Unit = { _, _ -> },
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val retryDelayMillis: Long = SessionsQueryScheduler.DEFAULT_GAP_MILLIS,
) : DutyAccountChecker {

    override suspend fun checkAll(): List<AccountCheck> = supervisorScope {
        accounts.all().map { account ->
            async { checkOne(account) }
        }.awaitAll()
    }

    private suspend fun checkOne(account: DutyAccountRef): AccountCheck {
        val token = account.accessToken?.trim().orEmpty()
        if (token.isEmpty()) {
            onStatus(account.id, DutyAccountState.AUTH_EXPIRED)
            return AccountCheck(
                id = account.id,
                name = account.name,
                state = DutyAccountState.AUTH_EXPIRED,
                reason = "本机没有可用的登录凭证",
            )
        }

        var result = api.rule(token)
        if (result.dutyCheckFailure()?.retryable == true) {
            pause(retryDelayMillis)
            result = api.rule(token)
        }

        return when (result) {
            is ApiResult.Success -> {
                onStatus(account.id, DutyAccountState.AVAILABLE)
                AccountCheck(account.id, account.name, DutyAccountState.AVAILABLE)
            }
            is ApiResult.Failure -> {
                val failure = result.dutyCheckFailure() ?: DutyCheckFailure.SERVER
                if (failure.state == DutyAccountState.AUTH_EXPIRED) {
                    onStatus(account.id, DutyAccountState.AUTH_EXPIRED)
                }
                AccountCheck(
                    id = account.id,
                    name = account.name,
                    state = failure.state,
                    reason = result.reasonFor(failure),
                )
            }
        }
    }

    private fun ApiResult.Failure.reasonFor(failure: DutyCheckFailure): String =
        message ?: when (failure) {
            DutyCheckFailure.AUTH -> "登录失效"
            DutyCheckFailure.NETWORK,
            DutyCheckFailure.THROTTLED,
            -> "被限流或网络出错，未确认登录状态"
            DutyCheckFailure.REJECTED -> "学校拒绝了这次检查，未确认登录状态"
            DutyCheckFailure.SERVER -> "学校接口暂时连不上"
        }
}
