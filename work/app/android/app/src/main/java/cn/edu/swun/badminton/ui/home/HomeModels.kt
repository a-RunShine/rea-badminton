package cn.edu.swun.badminton.ui.home

import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.data.reached
import cn.edu.swun.badminton.engine.BookedSession
import cn.edu.swun.badminton.engine.BookingAttempt
import cn.edu.swun.badminton.ui.orders.courtLabel
import cn.edu.swun.badminton.engine.BookingWindow
import cn.edu.swun.badminton.engine.Countdown
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.RoundReport
import cn.edu.swun.badminton.engine.TargetDate
import cn.edu.swun.badminton.engine.VenueSession
import cn.edu.swun.badminton.ui.orders.timeLabel
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.duty.DutyState

/**
 * 主页状态。异常（断网、登录失效、学校 5xx、当天无场）各有各的 phase，
 * 文案和颜色都不同，不会混成一句“没场”。
 *
 * [GRABBING] 是 18:00 放场后的抢场中，[DONE] / [MISSED] 是 18:05 收工后的两种结果。
 */
enum class HomePhase {
    DUTY_OFF,
    NO_ACCOUNTS,
    WAITING,
    QUERYING,
    GRABBING,
    NETWORK_LOST,
    SERVER_ERROR,
    LOGIN_INVALID,
    NO_SESSIONS,
    HAS_SESSIONS,
    DONE,
    MISSED,
}

enum class HomeTone { INK, LIVE, ALERT, MUTED }

enum class HomeMainSize { COUNTDOWN, RESULT }

/** 设备状态：低电、省电模式、手机时区不是北京时间。只影响提示，不改四块卡。 */
data class HomeDevice(
    val batteryPercent: Int? = null,
    val powerSave: Boolean = false,
    val zoneIsSchool: Boolean = true,
) {
    val batteryLow: Boolean
        get() = batteryPercent != null && batteryPercent <= LOW_BATTERY_PERCENT

    val hasWarning: Boolean
        get() = batteryLow || powerSave || !zoneIsSchool

    companion object {
        const val LOW_BATTERY_PERCENT = 20
    }
}

data class HomeAccountChip(
    val name: String,
    val invalid: Boolean,
)

data class HomeOrderRow(
    val time: String,
    val court: String,
    val accountName: String,
    val orderId: String,
)

/** 一轮并行下单的结果摘要，放在倒计时卡备注槽里，不新增卡片、不改高度。 */
data class RoundSummary(
    val submitted: Int,
    val booked: Int,
)

fun RoundReport.toRoundSummary(): RoundSummary = RoundSummary(
    submitted = submissions.size,
    booked = submissions.count { it.attempt is BookingAttempt.Booked },
)

data class HomeUiState(
    val dutyOn: Boolean = false,
    val accounts: List<HomeAccountChip> = emptyList(),
    val phase: HomePhase = HomePhase.NO_ACCOUNTS,
    val countdownMillis: Long = 0L,
    val nowMillis: Long = 0L,
    val inBookingWindow: Boolean = false,
    val sessions: List<VenueSession> = emptyList(),
    val sessionCount: Int = 0,
    val bookableCount: Int = 0,
    val lastQueriedAt: Long? = null,
    val resultRows: List<HomeOrderRow> = emptyList(),
    val resultSessionCount: Int = 0,
    val lastRound: RoundSummary? = null,
    val lastWeekSessions: Int = 0,
    val missedReason: String? = null,
    val device: HomeDevice = HomeDevice(),
    val dayChanged: Boolean = false,
    /**
     * 抢场上限：有上限时状态行显示已抢进度（“正在抢，已抢 4 / 6 场”），
     * 到顶显示“已抢满，收工”。默认“不限”，老文案原样不动。
     */
    val bookingCap: BookingCap = BookingCap.Unlimited,
    /**
     * 状态机只读状态与展示文案：首页只订阅展示，不驱动。
     * 开关关着时文案固定是“已关闭”，不看状态机。
     */
    val dutyStage: DutyState = DutyState.Idle,
    val dutyStageLabel: String = dutyStageLabel(dutyStage, dutyOn),
    /** 正在手动刷新：按钮置灰，不代表后台有轮询。 */
    val refreshing: Boolean = false,
    /** 正在手动订的场次 id；同一时间只下一单。 */
    val bookingSessionId: String? = null,
    /** 手动刷新/手动订场的结果提示。 */
    val notice: String? = null,
) {
    /** 有上限且目标日期已订场次数够数，就不再发单。手动抢的场次在库里也算。 */
    val isCapReached: Boolean
        get() = bookingCap.reached(resultSessionCount)

    /**
     * 账号卡下面那一行：只有失效账号时才有字，没有就留空占位。
     * 全部失效时说“全部失效”，部分失效时点名，避免把两种情况混成一句。
     */
    val accountNote: String
        get() {
            if (accounts.isEmpty()) return ""
            val invalid = accounts.filter { it.invalid }.map { it.name }
            if (invalid.isEmpty()) return ""
            if (invalid.size == accounts.size) return "全部失效，要手动重登"
            return invalid.joinToString("、") + "待重登"
        }
}

data class HomeHeroText(
    val label: String,
    val main: String,
    val mainSize: HomeMainSize,
    val mainTone: HomeTone,
    val status: String,
    val statusTone: HomeTone,
    val note: String,
)

object HomeHeroCopy {
    private const val LABEL = "距 18:00"
    private const val NIGHT_LABEL = "今晚"
    private const val TOMORROW = "明天 17:50 再来"

    /** 到顶即收工：上线这句话盖掉一切进行中和成功态，不进失败色。 */
    private const val CAPPED_STATUS = "已抢满，收工"

    fun of(state: HomeUiState): HomeHeroText {
        if (!state.dutyOn) return dutyOff(state)
        if (state.isCapReached &&
            state.phase != HomePhase.DUTY_OFF &&
            state.phase != HomePhase.NO_ACCOUNTS
        ) {
            return capped(state)
        }

        return when (state.phase) {
            HomePhase.DUTY_OFF -> dutyOff(state)
            HomePhase.NO_ACCOUNTS -> hero(
                countdown(state), "还没有账号，去账号页添加", HomeTone.ALERT, "",
            )
            HomePhase.LOGIN_INVALID -> hero(
                countdown(state), "账号登录失效了，去账号页重登", HomeTone.ALERT, "",
            )
            HomePhase.NETWORK_LOST -> hero(
                countdown(state),
                if (state.inBookingWindow) "正在抢，网络断了" else "网络断了，没连上学校",
                HomeTone.ALERT,
                "会自动重试",
            )
            HomePhase.SERVER_ERROR -> hero(
                countdown(state), "学校服务暂时不可用", HomeTone.ALERT, "会自动重试",
            )
            HomePhase.QUERYING -> hero(
                countdown(state),
                "正在查明天 1~6 号区…",
                HomeTone.LIVE,
                if (state.sessionCount > 0) "已查到 ${state.sessionCount} 场" else "",
            )
            HomePhase.GRABBING -> hero(
                GRABBING_MAIN,
                grabbingStatus(state),
                HomeTone.LIVE,
                "",
            )
            HomePhase.HAS_SESSIONS -> hero(
                countdown(state),
                "正在值守中，明天查到 ${state.sessionCount} 场",
                HomeTone.LIVE,
                state.lastRound?.takeIf { it.submitted > 0 }?.let(::roundNote)
                    ?: "可订 ${state.bookableCount} 场",
            )
            HomePhase.NO_SESSIONS -> hero(
                countdown(state), "明天还没有可订场次", HomeTone.INK, "刚刚查过",
            )
            HomePhase.WAITING -> hero(
                countdown(state), "正在值守中，等待开场", HomeTone.LIVE, "",
            )
            HomePhase.DONE -> result(
                main = "抢到 ${state.resultSessionCount} 场",
                mainTone = HomeTone.INK,
                status = "收工了",
                statusTone = HomeTone.INK,
            )
            HomePhase.MISSED -> result(
                main = "没抢到",
                mainTone = HomeTone.ALERT,
                status = state.missedReason ?: "今晚没抢到",
                statusTone = HomeTone.INK,
            )
        }
    }

    /** 抢满的专用行：错开文案，不跟断网/没抢到混。 */
    private fun capped(state: HomeUiState): HomeHeroText = when (state.phase) {
        HomePhase.DONE -> result(
            main = "抢到 ${state.resultSessionCount} 场",
            mainTone = HomeTone.INK,
            status = CAPPED_STATUS,
            statusTone = HomeTone.INK,
        )
        HomePhase.GRABBING -> hero(GRABBING_MAIN, CAPPED_STATUS, HomeTone.INK, "")
        else -> hero(countdown(state), CAPPED_STATUS, HomeTone.INK, "")
    }

    /** 有上限时把“已抢 / 上限”带进状态行；不限时跟以前一字不差。 */
    private fun grabbingStatus(state: HomeUiState): String = when (val cap = state.bookingCap) {
        is BookingCap.Limited ->
            "正在抢，已抢 ${state.resultSessionCount} / ${cap.sessions} 场"
        BookingCap.Unlimited ->
            "正在抢，已抢到 ${state.resultSessionCount} 场"
    }

    private fun dutyOff(state: HomeUiState) = HomeHeroText(
        label = LABEL,
        main = countdown(state),
        mainSize = HomeMainSize.COUNTDOWN,
        mainTone = HomeTone.MUTED,
        status = "值守关着，今晚不会自动抢",
        statusTone = HomeTone.MUTED,
        note = "",
    )

    private fun hero(
        main: String,
        status: String,
        statusTone: HomeTone,
        note: String,
    ) = HomeHeroText(
        label = LABEL,
        main = main,
        mainSize = HomeMainSize.COUNTDOWN,
        mainTone = HomeTone.INK,
        status = status,
        statusTone = statusTone,
        note = note,
    )

    /** 18:05 收工后用结果当大数字：抢到几场，或者没抢到。 */
    private fun result(
        main: String,
        mainTone: HomeTone,
        status: String,
        statusTone: HomeTone,
    ) = HomeHeroText(
        label = NIGHT_LABEL,
        main = main,
        mainSize = HomeMainSize.RESULT,
        mainTone = mainTone,
        status = status,
        statusTone = statusTone,
        note = TOMORROW,
    )

    /** 放场窗口里倒计时已经归零，固定显示 00:00:00，不再跨到明天。 */
    private fun countdown(state: HomeUiState): String =
        if (state.inBookingWindow) GRABBING_MAIN else Countdown.format(state.countdownMillis)

    /** 一行说清这一轮几个人提交、抢到几单。 */
    private fun roundNote(round: RoundSummary): String =
        "本轮 ${round.submitted} 个账号提交 · 抢到 ${round.booked} 单"

    private const val GRABBING_MAIN = "00:00:00"
}

/** 状态机只读状态的展示文案；开关关着时固定是“已关闭”。 */
fun dutyStageLabel(stage: DutyState, dutyOn: Boolean): String {
    if (!dutyOn) return "已关闭"
    return when (stage) {
        DutyState.Idle -> "待命中"
        DutyState.CheckingInitial -> "正在初检账号"
        DutyState.WaitingForRecheck -> "今晚等待 17:58 复查"
        DutyState.Rechecking -> "正在复查"
        DutyState.WaitingForWindow -> "等待放场"
        DutyState.Booking -> "正在抢场"
        DutyState.Finishing -> "正在收工"
        DutyState.Finished -> "已收工"
    }
}

/**
 * 把“原始状态”和“现在几点”合成主页真正要显示的状态。
 *
 * 优先级：关闭值守 > 正在抢 > 收工 > 没抢到 > 其他异常 > 等待。
 * 18:05 之后不再把昨晚的失败当成“正在发生”，统一落到收工/没抢到。
 */
fun resolvePhase(
    raw: HomePhase,
    dutyOn: Boolean,
    nowMillis: Long,
    bookedSessions: Int,
): HomePhase {
    if (!dutyOn) return HomePhase.DUTY_OFF
    // 一个账号都没有时谈不上“抢没抢到”，首次启动要把“去添加账号”说清楚。
    if (raw == HomePhase.NO_ACCOUNTS) return HomePhase.NO_ACCOUNTS
    val second = secondOfSchoolDay(nowMillis)
    if (second >= BookingWindow.END_SECOND_OF_DAY) {
        return if (bookedSessions > 0) HomePhase.DONE else HomePhase.MISSED
    }
    if (second >= BookingWindow.START_SECOND_OF_DAY) {
        // 抢场时间里断网/服务异常不能被“正在抢”盖掉，否则等于把失败装成正常。
        return when (raw) {
            HomePhase.NETWORK_LOST,
            HomePhase.SERVER_ERROR,
            HomePhase.LOGIN_INVALID -> raw
            else -> HomePhase.GRABBING
        }
    }
    return raw
}

/** 收工后把晚上的失败原因写进状态行；没有失败就留空。 */
fun missedReasonFor(raw: HomePhase): String? = when (raw) {
    HomePhase.NETWORK_LOST -> "网络断了，没连上学校"
    HomePhase.SERVER_ERROR -> "学校服务暂时不可用"
    HomePhase.LOGIN_INVALID -> "账号都失效了"
    HomePhase.NO_ACCOUNTS -> "没有账号"
    else -> null
}

private fun secondOfSchoolDay(nowMillis: Long): Int =
    java.time.Instant.ofEpochMilli(nowMillis)
        .atZone(TargetDate.schoolZone)
        .toLocalTime()
        .toSecondOfDay()

/**
 * 放场前查明天的场，学校会返回 400「请勿超期预定」；同一账号 5 秒内查两次要等
 * 400「请勿连续操作」。这两种都是预期内的“还没到时候、稍后再来”，不是学校挂了，
 * 不能显示成“服务暂时不可用”。
 */
private val EXPECTED_BUSINESS_MARKERS = listOf("请勿超期预定", "请勿连续操作")

/** 查场失败的分类到主页状态。登录失效只有在没有可用账号时才算“全部失效”。 */
fun phaseForFailure(
    kind: FailureKind,
    hasRemainingAccounts: Boolean,
    message: String? = null,
): HomePhase = when {
    kind == FailureKind.BUSINESS &&
        message != null &&
        EXPECTED_BUSINESS_MARKERS.any { message.contains(it) } -> HomePhase.WAITING
    kind == FailureKind.AUTH ->
        if (hasRemainingAccounts) HomePhase.WAITING else HomePhase.LOGIN_INVALID
    kind == FailureKind.NETWORK -> HomePhase.NETWORK_LOST
    else -> HomePhase.SERVER_ERROR
}

/** 一次成功的查场：空列表是“当天没场”，不是错误。 */
fun phaseForSessions(sessionCount: Int): HomePhase =
    if (sessionCount == 0) HomePhase.NO_SESSIONS else HomePhase.HAS_SESSIONS

/**
 * 账号列表已经读出来了，就不再是“还没有账号”。
 *
 * 值守服务在跑时界面不再自查；如果界面恰好这时被系统回收后重建，初始的
 * [HomePhase.NO_ACCOUNTS] 会一直挂着，整晚红字说没账号，实际服务正常。
 */
fun phaseWithAccounts(phase: HomePhase, accountCount: Int): HomePhase =
    if (accountCount > 0 && phase == HomePhase.NO_ACCOUNTS) HomePhase.WAITING else phase

/** Room 账号 -> 主页账号圆牌；失效账号在账号卡上点名。 */
fun List<Account>.toHomeChips(): List<HomeAccountChip> = map { account ->
    HomeAccountChip(
        name = account.displayName,
        invalid = account.status != AccountStatus.AVAILABLE,
    )
}

/** 已落库的订单 -> 结果卡固定三行（时间、场地·账号、编号），按库里的创建时间顺序。 */
fun List<BookedOrder>.toHomeRows(): List<HomeOrderRow> = mapNotNull { order ->
    HomeOrderRow(
        time = order.timeLabel() ?: return@mapNotNull null,
        court = order.sessions.courtLabel(),
        accountName = order.accountName.ifBlank { "账号" },
        orderId = order.orderId,
    )
}
