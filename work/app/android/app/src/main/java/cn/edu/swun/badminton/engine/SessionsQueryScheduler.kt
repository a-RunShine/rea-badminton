package cn.edu.swun.badminton.engine

import kotlin.math.max

/**
 * 查场调度器。
 *
 * - 每拍按账号名单轮换，拍间隔 = 5.6 秒 ÷ 可用账号数；单账号时就是 5.6 秒。
 * - 同一账号、同一个接口两次请求至少隔 5.6 秒；没到间隔就跳过这一拍，不补发。
 * - 登录失效的账号移出轮换；网络/5xx 不影响账号，等下一拍重试。
 * - 只查 1~6 号片区。
 *
 * 时钟、接口、账号来源全部由构造函数注入，引擎不依赖 Android。
 */
class SessionsQueryScheduler(
    private val clock: EngineClock,
    private val api: VenueApi,
    private val accounts: AccountSource,
    fields: List<VenueField> = VenueFields.live,
    private val gapMillis: Long = DEFAULT_GAP_MILLIS,
    private val targetDate: (Long) -> String = TargetDate::tomorrow,
    val store: SessionsStore = SessionsStore(),
    private val accountLocks: AccountLocks = AccountLocks(),
    /** 值守运行日志：每一拍查到什么、为什么跳过。界面里的循环传 [RunLog.NONE]。 */
    private val runLog: RunLog = RunLog.NONE,
) {
    private val queryFields: List<VenueField> = VenueFields.liveOnly(fields).ifEmpty { VenueFields.live }
    private val lastRequestAt = HashMap<String, Long>()
    private val invalidIds = LinkedHashSet<String>()
    private var tickIndex = 0
    private var sequence = 0L

    /** 单账号 5.6 秒。账号越多，拍越密。 */
    fun tickIntervalMillis(availableAccountCount: Int): Long =
        gapMillis / max(1, availableAccountCount)

    @Synchronized
    fun invalidAccountIds(): Set<String> = invalidIds.toSet()

    @Synchronized
    fun markInvalid(accountId: String) {
        invalidIds += accountId
    }

    @Synchronized
    fun restoreAccount(accountId: String) {
        invalidIds -= accountId
    }

    suspend fun availableAccounts(): List<EngineAccount> =
        accounts.current().filterNot { it.id in invalidAccountIds() }

    /** 启动时确认登录：只调规则接口，不碰场次接口。 */
    suspend fun probeLogin(): LoginProbe {
        val available = availableAccounts()
        if (available.isEmpty()) return LoginProbe.NoAccounts
        val account = available.first()
        val now = clock.nowMillis()
        if (accountLocks.isBusy(account.id)) return LoginProbe.Throttled
        if (!allow("${account.id}/rule", now)) return LoginProbe.Throttled

        return accountLocks.withAccount(account.id) {
            val result = api.rule(account.accessToken)
            if (result is ApiResult.Failure && result.kind == FailureKind.AUTH) {
                markInvalid(account.id)
            }
            safeLog(RunLogFormat.rule(clock.nowMillis(), account.name, result))
            LoginProbe.Probed(account, result)
        }
    }

    /**
     * 走一拍：选账号、选片区、查场、写快照。
     *
     * 这一拍轮到谁由共享节拍器决定；同一个账号正在下单或刷新 token 时跳过这一拍，
     * 不补发，避免和下单抢同一个 5.6 秒额度。
     */
    suspend fun runBeat(): QueryBeat {
        val available = availableAccounts()
        if (available.isEmpty()) return QueryBeat.NoAccounts

        val index = tickIndex++
        val account = available[index % available.size]
        val field = queryFields[index % queryFields.size]

        if (accountLocks.isBusy(account.id)) {
            safeLog(RunLogFormat.beatSkipped(clock.nowMillis(), account.name, "busy"))
            return QueryBeat.Busy
        }

        val now = clock.nowMillis()
        if (!allow("${account.id}/sessions", now)) {
            safeLog(RunLogFormat.beatSkipped(now, account.name, "throttled"))
            return QueryBeat.Throttled
        }

        return accountLocks.withAccount(account.id) {
            val date = targetDate(now)
            // 序号在发请求时取，不是在收到响应后取：先发出的查询即使晚回来，
            // 也带着更小的序号，不会覆盖后发出、先回来的新快照。
            val sequenceAtRequest = synchronized(this) { ++sequence }
            val result = api.sessions(account.accessToken, field.id, date)
            if (result is ApiResult.Failure && result.kind == FailureKind.AUTH) {
                markInvalid(account.id)
            }
            if (result is ApiResult.Success) {
                store.publish(sequenceAtRequest, field, result.value, now)
            }
            safeLog(RunLogFormat.query(clock.nowMillis(), account.name, field.name, result))
            QueryBeat.Queried(account, field, date, result)
        }
    }

    /** 日志实现出问题不能反过来打断查场。 */
    private fun safeLog(line: String) {
        runCatching { runLog.write(line) }
    }

    private fun allow(key: String, now: Long): Boolean {
        val last = lastRequestAt[key]
        if (last != null && now - last < gapMillis) return false
        lastRequestAt[key] = now
        return true
    }

    companion object {
        /** 学校限制：同一账号同一接口 5 秒内重复调用会返回 400。留 0.6 秒余量。 */
        const val DEFAULT_GAP_MILLIS = 5_600L
    }
}

sealed interface QueryBeat {
    data object NoAccounts : QueryBeat
    data object Throttled : QueryBeat

    /** 轮到这一拍，但这个账号正在下单/刷新 token，跳过不补。 */
    data object Busy : QueryBeat

    data class Queried(
        val account: EngineAccount,
        val field: VenueField,
        val date: String,
        val result: ApiResult<List<VenueSession>>,
    ) : QueryBeat
}

sealed interface LoginProbe {
    data object NoAccounts : LoginProbe
    data object Throttled : LoginProbe

    data class Probed(
        val account: EngineAccount,
        val result: ApiResult<BookingRule>,
    ) : LoginProbe
}
