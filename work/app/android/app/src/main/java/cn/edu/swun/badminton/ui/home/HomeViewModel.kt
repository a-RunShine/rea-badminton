package cn.edu.swun.badminton.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.edu.swun.badminton.data.AccountRepository
import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.data.DutyStore
import cn.edu.swun.badminton.data.OrderRepository
import cn.edu.swun.badminton.data.RepositoryAccountSource
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.duty.DutyState
import cn.edu.swun.badminton.duty.DutySwitch
import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookedSession
import cn.edu.swun.badminton.engine.BookingWindow
import cn.edu.swun.badminton.engine.Countdown
import cn.edu.swun.badminton.engine.EngineAccount
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.ReserveOutcome
import cn.edu.swun.badminton.engine.ReserveRequest
import cn.edu.swun.badminton.engine.SystemEngineClock
import cn.edu.swun.badminton.engine.TargetDate
import cn.edu.swun.badminton.engine.VenueApi
import cn.edu.swun.badminton.engine.VenueField
import cn.edu.swun.badminton.engine.VenueFields
import cn.edu.swun.badminton.engine.VenueSession
import cn.edu.swun.badminton.engine.WeekStats
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HomeState(
    val dutyOn: Boolean = false,
    /** 没设置过按 6 场算，和值守设置存在同一个地方。 */
    val bookingCap: BookingCap = BookingCap.Default,
    val accounts: List<Account> = emptyList(),
    val phase: HomePhase = HomePhase.NO_ACCOUNTS,
    val sessions: List<VenueSession> = emptyList(),
    val nowMillis: Long = 0L,
    val lastQueriedAt: Long? = null,
    val orders: List<BookedOrder> = emptyList(),
    val lastWeekSessions: Int = 0,
    val dayChanged: Boolean = false,
    /** 直接订阅的值守状态机只读状态；首页只展示，不驱动它。 */
    val dutyStage: DutyState = DutyState.Idle,
    /** 正在手动刷新：防重复点击，不代表后台有轮询。 */
    val refreshing: Boolean = false,
    /** 正在手动订的场次 id；同一时间只下一单。 */
    val bookingSessionId: String? = null,
    /** 手动刷新/手动订场的结果提示，读过或下一次动作时清掉。 */
    val notice: String? = null,
)

fun HomeState.toUiState(device: HomeDevice = HomeDevice()): HomeUiState {
    val resultSessionCount = orders.sumOf { it.sessions.size }
    val inBookingWindow = BookingWindow.isOpen(nowMillis)
    val resolved = resolvePhase(phase, dutyOn, nowMillis, resultSessionCount)

    return HomeUiState(
        bookingCap = bookingCap,
        dutyOn = dutyOn,
        accounts = accounts.toHomeChips(),
        phase = resolved,
        countdownMillis = Countdown.remainingMillis(nowMillis),
        nowMillis = nowMillis,
        inBookingWindow = inBookingWindow,
        sessions = sessions,
        sessionCount = sessions.size,
        bookableCount = sessions.count { it.isBookable && it.isInWindow },
        lastQueriedAt = lastQueriedAt,
        resultRows = orders.toHomeRows(),
        resultSessionCount = resultSessionCount,
        lastRound = null,
        lastWeekSessions = lastWeekSessions,
        missedReason = if (resolved == HomePhase.MISSED) missedReasonFor(phase) else null,
        device = device,
        dayChanged = dayChanged,
        dutyStage = dutyStage,
        dutyStageLabel = dutyStageLabel(dutyStage, dutyOn),
        refreshing = refreshing,
        bookingSessionId = bookingSessionId,
        notice = notice,
    )
}

/**
 * 首页的数据接缝：账号列表、可用账号（含 token）、失效标记。
 * 生产用 [RepositoryHomeAccounts]，单测用假实现。
 */
interface HomeAccountSource {
    fun observe(): Flow<List<Account>>

    suspend fun count(): Int

    suspend fun restoreInvalid(accountId: String)

    suspend fun current(): List<EngineAccount>
}

/**
 * 首页的订单接缝：订阅今晚订单、订阅上周订单、保存手动订的一单。
 * 生产用 [RepositoryHomeOrders]，单测用假实现。
 */
interface HomeOrderSource {
    fun observeOrders(date: String): Flow<List<BookedOrder>>

    fun observeOrdersBetween(startDate: String, endDate: String): Flow<List<BookedOrder>>

    suspend fun save(order: BookedOrder)
}

class RepositoryHomeAccounts(
    private val repository: AccountRepository,
) : HomeAccountSource {
    private val engine = RepositoryAccountSource(repository)

    override fun observe(): Flow<List<Account>> = repository.observeAccounts()

    override suspend fun count(): Int = runCatching { repository.count() }.getOrDefault(0)

    override suspend fun restoreInvalid(accountId: String) {
        runCatching { repository.restoreStatus(accountId, AccountStatus.INVALID) }
    }

    override suspend fun current(): List<EngineAccount> = engine.current()
}

class RepositoryHomeOrders(
    private val orders: OrderRepository,
) : HomeOrderSource {
    override fun observeOrders(date: String): Flow<List<BookedOrder>> = orders.observeOrders(date)

    override fun observeOrdersBetween(startDate: String, endDate: String): Flow<List<BookedOrder>> =
        orders.observeOrdersBetween(startDate, endDate)

    override suspend fun save(order: BookedOrder) {
        runCatching { orders.save(order) }
    }
}

/**
 * 首页只读化（#36）：不再有后台无限查场轮询与自动下单循环。
 *
 * - 进入首页/回到前台时刷一次场次（[onOpen]/[onForeground]），平时只走时钟 tick；
 * - 用户点刷新才再拉一次（[refresh]，在刷时不重复拉）；
 * - 用户选中具体场次可直接手动订场（[bookSession]），不受值守开关影响；
 * - 值守阶段只订阅状态机的只读状态流展示，不猜测、不驱动。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val accounts: HomeAccountSource,
    private val venueApi: VenueApi,
    private val dutyStore: DutyStore,
    private val orders: HomeOrderSource,
    private val dutySwitch: DutySwitch,
    dutyStage: StateFlow<DutyState>,
    private val clock: EngineClock = SystemEngineClock,
    private val fields: List<VenueField> = VenueFields.live,
) : ViewModel() {

    private val queryFields = VenueFields.liveOnly(fields).ifEmpty { VenueFields.live }

    /** 结果卡显示的目标日；和查场用的是同一个“学校明天”。跨天后跟着换到新的一天。 */
    private var targetDate = TargetDate.tomorrow(clock.nowMillis())
    private val targetDateFlow = MutableStateFlow(targetDate)

    private val _state = MutableStateFlow(HomeState(nowMillis = clock.nowMillis()))
    val state: StateFlow<HomeState> = _state.asStateFlow()

    private var opened = false
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            runCatching {
                accounts.observe().collect { all ->
                    _state.update {
                        it.copy(
                            accounts = all,
                            // 界面重建时账号读出来就要把初始的“还没有账号”纠正掉。
                            phase = phaseWithAccounts(it.phase, all.size),
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            runCatching {
                // 跨天时 targetDateFlow 会切到新的一天，结果卡跟着换，不继续显示昨晚那批。
                targetDateFlow.flatMapLatest { date -> orders.observeOrders(date) }
                    .collect { latest ->
                        _state.update { it.copy(orders = latest) }
                    }
            }
        }
        viewModelScope.launch {
            // 主页“上周”和历史页用同一个统计口径，结果页/历史页同步后这里也会跟着更新。
            val (weekStart, weekEnd) = WeekStats.lastCompleteWeek(clock.nowMillis())
            runCatching {
                orders
                    .observeOrdersBetween(
                        weekStart.minusDays(1).toString(),
                        weekEnd.plusDays(1).toString(),
                    )
                    .collect { history ->
                        val total = WeekStats.of(history, clock.nowMillis()).total
                        _state.update { it.copy(lastWeekSessions = total) }
                    }
            }
        }
        viewModelScope.launch {
            dutyStore.observe().collect { on ->
                _state.update { it.copy(dutyOn = on) }
            }
        }
        viewModelScope.launch {
            // 上限值守页也要显示：打开界面就读一次，用户中途改设置也能跟上。
            runCatching {
                dutyStore.observeBookingCap().collect { cap ->
                    _state.update { it.copy(bookingCap = cap) }
                }
            }
        }
        viewModelScope.launch {
            // 只读订阅：状态机推进时首页跟着变字，不触发任何查场或下单。
            dutyStage.collect { stage ->
                _state.update { it.copy(dutyStage = stage) }
            }
        }
        viewModelScope.launch {
            // 纯时钟 tick：只更新倒计时和跨天日期，不碰任何学校接口。
            while (currentCoroutineContext().isActive) {
                val now = clock.nowMillis()
                val nextTarget = TargetDate.tomorrow(now)
                if (nextTarget != targetDate) {
                    // 过了零点，“明天”变成新的一天：换目标日，结果卡跟着换。
                    targetDate = nextTarget
                    targetDateFlow.value = nextTarget
                    _state.update { it.copy(dayChanged = true) }
                }
                _state.update { it.copy(nowMillis = now) }
                delay(1_000L)
            }
        }
    }

    /** 进入首页时刷一次场次；重复调用直接返回（回到前台走 [onForeground]）。 */
    fun onOpen() {
        if (opened) return
        opened = true
        refresh()
    }

    /** 回到前台时刷一次；在刷就不重复拉。 */
    fun onForeground() {
        refresh()
    }

    /** 手动刷新：在刷就不重复拉。 */
    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch { runCatching { refreshOnce() } }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    /**
     * 手动订场：只提交选中的这一个场次。
     *
     * 同一时间只下一单；下完（无论成败）把在途标记清掉，结果写进 [HomeState.notice]。
     * 订上后立即落库，结果卡和结果页都能看到。
     */
    fun bookSession(sessionId: String, accountId: String? = null) {
        if (_state.value.bookingSessionId != null) return
        viewModelScope.launch {
            runCatching { bookOnce(sessionId, accountId) }
            _state.update { it.copy(bookingSessionId = null) }
        }
    }

    fun setDuty(on: Boolean) {
        _state.update { it.copy(dutyOn = on) }
        // 先落盘再排/撤闹钟：关掉时下一次 17:50 立刻取消。
        viewModelScope.launch { runCatching { dutySwitch.set(on) } }
    }

    /**
     * 单次查场：按账号名单轮换，一次把参与片区挨个问一遍。
     * 手动触发才跑，不在后台循环；失败只改 phase，不抛异常。
     */
    private suspend fun refreshOnce() {
        _state.update { it.copy(refreshing = true, notice = null) }
        try {
            val available = runCatching { accounts.current() }.getOrDefault(emptyList())
            if (available.isEmpty()) {
                updateNoAccountsPhase()
                return
            }
            _state.update { it.copy(phase = HomePhase.QUERYING) }
            val date = targetDate
            val all = mutableListOf<VenueSession>()
            var lastFailure: ApiResult.Failure? = null
            var sawSuccess = false
            queryFields.forEachIndexed { index, field ->
                val account = available[index % available.size]
                when (val result = venueApi.sessions(account.accessToken, field.id, date)) {
                    is ApiResult.Success -> {
                        sawSuccess = true
                        all += result.value
                    }
                    is ApiResult.Failure -> {
                        lastFailure = result
                        if (result.kind == FailureKind.AUTH) {
                            accounts.restoreInvalid(account.id)
                        }
                    }
                }
            }
            val failure = lastFailure
            if (!sawSuccess || failure != null && all.isEmpty()) {
                if (failure != null) applyFailure(failure)
                return
            }
            _state.update {
                it.copy(
                    phase = phaseForSessions(all.size),
                    sessions = all.sortedWith(compareBy({ s -> s.startMinutes }, { s -> s.placeName })),
                    lastQueriedAt = clock.nowMillis(),
                )
            }
        } finally {
            _state.update { it.copy(refreshing = false) }
        }
    }

    private suspend fun bookOnce(sessionId: String, accountId: String?) {
        _state.update { it.copy(bookingSessionId = sessionId, notice = null) }
        val session = _state.value.sessions.firstOrNull { it.id == sessionId }
        if (session == null) {
            _state.update { it.copy(notice = "场次已经不在列表里，刷新后再试") }
            return
        }
        val available = runCatching { accounts.current() }.getOrDefault(emptyList())
        val account = if (accountId != null) {
            available.firstOrNull { it.id == accountId }
        } else {
            available.firstOrNull()
        }
        if (account == null) {
            _state.update { it.copy(notice = "没有可用账号，先去账号页添加") }
            return
        }
        // number 始终是规则上限，不是本单场次数；拿不到规则时按 3 场发。
        val maxSessions = when (
            val rule = runCatching { venueApi.rule(account.accessToken) }.getOrNull()
        ) {
            is ApiResult.Success -> rule.value.maxSessions
            is ApiResult.Failure -> {
                if (rule.kind == FailureKind.AUTH) {
                    accounts.restoreInvalid(account.id)
                    _state.update { it.copy(notice = "账号登录失效了，去账号页重登") }
                    return
                }
                DEFAULT_MAX_SESSIONS
            }
            null -> DEFAULT_MAX_SESSIONS
        }
        val request = ReserveRequest(
            maxSessions = maxSessions,
            orderUseDate = TargetDate.midnightMillisUtc8(session.openDate.ifBlank { targetDate }),
            sessionIds = listOf(session.id),
            fieldId = session.fieldId,
            fieldName = session.fieldName,
            siteName = session.placeName,
        )
        val outcome = runCatching { venueApi.reserve(account.accessToken, request) }.getOrNull()
        when (outcome) {
            is ReserveOutcome.Booked -> {
                val order = BookedOrder(
                    orderId = outcome.orderId,
                    accountId = account.id,
                    accountName = account.name,
                    date = targetDate,
                    fieldId = session.fieldId,
                    fieldName = session.fieldName,
                    createdAt = clock.nowMillis(),
                    sessions = listOf(
                        BookedSession(
                            sessionId = session.id,
                            date = session.openDate.ifBlank { targetDate },
                            startTime = session.startTime,
                            endTime = session.endTime,
                            placeName = session.placeName,
                        ),
                    ),
                )
                // 学校已经订成了；落库失败也不能把这单当成失败再提交一次。
                runCatching { orders.save(order) }
                _state.update { it.copy(notice = "订上了 ${session.startTime} ${session.placeName}") }
            }
            ReserveOutcome.Throttled ->
                _state.update { it.copy(notice = "点得太快了，等几秒再试") }
            ReserveOutcome.Retired ->
                _state.update { it.copy(notice = "这个账号被学校限制了，换个账号试试") }
            ReserveOutcome.DailyLimitReached ->
                _state.update { it.copy(notice = "这个账号今天已订满，换个账号试试") }
            ReserveOutcome.AuthExpired -> {
                accounts.restoreInvalid(account.id)
                _state.update { it.copy(notice = "账号登录失效了，去账号页重登") }
            }
            ReserveOutcome.Transient, null ->
                _state.update { it.copy(notice = "网络不太好，稍后再试一次") }
            is ReserveOutcome.Rejected ->
                _state.update { it.copy(notice = outcome.message ?: "学校没让订，换个场次试试") }
        }
    }

    private suspend fun applyFailure(failure: ApiResult.Failure) {
        val hasRemaining = runCatching { accounts.current() }.getOrDefault(emptyList()).isNotEmpty()
        val phase = phaseForFailure(
            kind = failure.kind,
            hasRemainingAccounts = hasRemaining,
            message = failure.message,
        )
        _state.update { it.copy(phase = phase) }
    }

    private suspend fun updateNoAccountsPhase() {
        val hasAny = runCatching { accounts.count() }.getOrDefault(0) > 0
        _state.update {
            it.copy(phase = if (hasAny) HomePhase.LOGIN_INVALID else HomePhase.NO_ACCOUNTS)
        }
    }

    companion object {
        private const val DEFAULT_MAX_SESSIONS = 3

        fun factory(
            repository: AccountRepository,
            venueApi: VenueApi,
            dutyStore: DutyStore,
            orderRepository: OrderRepository,
            dutySwitch: DutySwitch,
            dutyStage: StateFlow<DutyState>,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    accounts = RepositoryHomeAccounts(repository),
                    venueApi = venueApi,
                    dutyStore = dutyStore,
                    orders = RepositoryHomeOrders(orderRepository),
                    dutySwitch = dutySwitch,
                    dutyStage = dutyStage,
                )
            }
        }
    }
}
