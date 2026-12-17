package cn.edu.swun.badminton.duty

enum class DutyAccountState {
    AVAILABLE,

    /** 登录失效，需要重登。 */
    AUTH_EXPIRED,

    /** 网络/学校服务不可达，不代表账号失效，不点名也不触发重登。 */
    UNREACHABLE,

    /**
     * 被限流或网络出错，重试一次仍拿不到结果。凭证多半还是好的，
     * 所以不判失效、不改账号状态，只说这次没确认。
     */
    UNCONFIRMED,
}

/** 单个账号在 17:50/17:58 的登录检查结果。 */
data class AccountCheck(
    val id: String,
    val name: String,
    val state: DutyAccountState,
    val reason: String? = null,
) {
    val available: Boolean get() = state == DutyAccountState.AVAILABLE
}

/** 每个账号一次规则请求，实现负责真正并行。 */
fun interface DutyAccountChecker {
    suspend fun checkAll(): List<AccountCheck>
}

sealed interface RefreshResult {
    /** 自动重登成功，账号回到可用。 */
    data object Refreshed : RefreshResult

    /** 自动重登这条路走不通，提醒里点名，让用户手动处理。 */
    data class NeedsManualLogin(val reason: String = "需要人工重登") : RefreshResult
}

/**
 * 自动重登接缝。#10 只有占位实现（[ManualLoginRequiredRefresher]），
 * 真实的 WebView 自动重登由 #14 补上，前台服务和提醒文案不用改。
 */
fun interface AccountRefresher {
    suspend fun refresh(accountId: String): RefreshResult
}

/** 提醒正文里的网络和电量。 */
data class DutyEnvironment(
    val networkUp: Boolean,
    val batteryPercent: Int?,
)

fun interface DutyStatusProbe {
    fun probe(): DutyEnvironment
}

enum class DutyNoticeStage {
    WAITING,
    RECHECKED,
    FINISHED,

    /** 抢满上限，提前收工。 */
    CAP_REACHED,
}

/** 一次提醒的完整内容。前台服务把它变成常驻通知。 */
data class DutyNotice(
    val availableCount: Int,
    val totalCount: Int,
    val networkUp: Boolean,
    val batteryPercent: Int?,
    val invalidAccounts: List<String>,
    val stage: DutyNoticeStage = DutyNoticeStage.WAITING,
    /** 服务端时间是否校准成功；null 表示这次提醒不展示时钟状态。 */
    val clockCalibrated: Boolean? = null,
    /** 被限流或网络出错、这次没能确认的账号；不当作失效。 */
    val unconfirmedAccounts: List<String> = emptyList(),
    /** 抢满收工时已订到的场次数；其他阶段为 null。 */
    val bookedSessions: Int? = null,
)

fun interface DutyNotifier {
    fun update(notice: DutyNotice)
}

/**
 * 抢场循环的一步：查一拍，条件满足时再并行下一轮。
 * [step] 只负责推进查场节拍并把一轮下单分配出去；提交可以在后台在途，
 * 不能因为一轮下单还没回包就拖住下一拍查场。收工时由 [drain] 等在途请求回包落库。
 */
interface DutyBookingStep {
    suspend fun step()

    /** 18:05 之后不再发起新请求，等在途请求回包落库。 */
    suspend fun drain()

    /**
     * 是否已经到抢场上限；到顶时返回已订场次数，否则 null。
     * 到顶即收工：之后的 [step] 不再查场、不再提交。
     */
    suspend fun capBookedSessions(): Int? = null
}

/** 运行记录；只记事件名，不写账号、token 或密码。 */
fun interface DutyLog {
    fun event(name: String, detail: String)
}

/**
 * 当晚运行记录的写入口（线上是 DutyRunLog 的 SharedPreferences，单测用假实现）。
 *
 * - 主流程开始记一次开始，收工记一次完成；
 * - 每晚结果正常跑完传 null（清掉旧原因），异常时传一句原因，历史页按它显示。
 */
interface DutyRunRecorder {
    fun onMainStarted(dutyDate: String, atMillis: Long)

    fun onMainCompleted(dutyDate: String, atMillis: Long, summary: String)

    fun onNightOutcome(sessionDate: String, reason: String?)

    companion object {
        val Noop: DutyRunRecorder = object : DutyRunRecorder {
            override fun onMainStarted(dutyDate: String, atMillis: Long) = Unit

            override fun onMainCompleted(dutyDate: String, atMillis: Long, summary: String) = Unit

            override fun onNightOutcome(sessionDate: String, reason: String?) = Unit
        }
    }
}

data class DutyRunResult(
    val mode: DutyRunMode,
    val startedAt: Long,
    val endedAt: Long,
    /** 最近一次账号检查的结果（正常时间线下是 17:58 的复查）。 */
    val checks: List<AccountCheck>,
    val bookingSteps: Int,
    val stoppedByUser: Boolean,
    /** 当晚失败的一句话原因，写进运行记录供历史页显示；正常或用户主动停止时为 null。 */
    val failureReason: String? = null,
    /** 抢满上限提前收工时已订到的场次数；没触发上限为 null。 */
    val capBookedSessions: Int? = null,
)
