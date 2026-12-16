package cn.edu.swun.badminton.ui.home

import androidx.lifecycle.viewModelScope
import cn.edu.swun.badminton.data.BookingCap
import cn.edu.swun.badminton.data.DutyStore
import cn.edu.swun.badminton.domain.Account
import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.duty.DutyAlarmPort
import cn.edu.swun.badminton.duty.DutyState
import cn.edu.swun.badminton.duty.DutySwitch
import cn.edu.swun.badminton.engine.ApiResult
import cn.edu.swun.badminton.engine.BookedOrder
import cn.edu.swun.badminton.engine.BookingRule
import cn.edu.swun.badminton.engine.EngineAccount
import cn.edu.swun.badminton.engine.EngineClock
import cn.edu.swun.badminton.engine.FailureKind
import cn.edu.swun.badminton.engine.ReserveOutcome
import cn.edu.swun.badminton.engine.ReserveRequest
import cn.edu.swun.badminton.engine.VenueApi
import cn.edu.swun.badminton.engine.VenueField
import cn.edu.swun.badminton.engine.VenueFields
import cn.edu.swun.badminton.engine.VenueSession
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #36 首页只读化：打开刷新一次、手动刷新、手动订场、订阅状态机只读状态流。
 *
 * 反例锁死：停留首页推进时间时，不再产生新的查场请求，也绝不自动下单。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private class FakeClock(var now: Long) : EngineClock {
        override fun nowMillis(): Long = now
    }

    private class FakeAccounts(
        accounts: List<Account> = emptyList(),
        var available: List<EngineAccount> = emptyList(),
    ) : HomeAccountSource {
        private val flow = MutableStateFlow(accounts)
        val restoredIds = mutableListOf<String>()

        override fun observe(): Flow<List<Account>> = flow.asStateFlow()

        override suspend fun count(): Int = flow.value.size

        override suspend fun restoreInvalid(accountId: String) {
            restoredIds += accountId
            available = available.filterNot { it.id == accountId }
        }

        override suspend fun current(): List<EngineAccount> = available

        fun emit(accounts: List<Account>) {
            flow.value = accounts
        }
    }

    private class FakeApi : VenueApi {
        data class SessionsCall(val token: String, val fieldId: String, val date: String)

        val sessionsCalls = mutableListOf<SessionsCall>()
        var sessionsResult: ApiResult<List<VenueSession>> = ApiResult.Success(emptyList())
        val ruleCalls = mutableListOf<String>()
        var ruleResult: ApiResult<BookingRule> = ApiResult.Success(BookingRule(3))
        val reserveCalls = mutableListOf<Pair<String, ReserveRequest>>()
        var reserveResult: ReserveOutcome = ReserveOutcome.Transient

        override suspend fun rule(accessToken: String): ApiResult<BookingRule> {
            ruleCalls += accessToken
            return ruleResult
        }

        override suspend fun sessions(
            accessToken: String,
            fieldId: String,
            date: String,
        ): ApiResult<List<VenueSession>> {
            sessionsCalls += SessionsCall(accessToken, fieldId, date)
            return sessionsResult
        }

        override suspend fun reserve(accessToken: String, request: ReserveRequest): ReserveOutcome {
            reserveCalls += accessToken to request
            return reserveResult
        }
    }

    private class FakeDutyStore(initial: Boolean = false) : DutyStore {
        private val state = MutableStateFlow(initial)
        override fun observe(): Flow<Boolean> = state.asStateFlow()
        override suspend fun set(on: Boolean) {
            state.value = on
        }
        fun persisted(): Boolean = state.value
    }

    private class FakeAlarms : DutyAlarmPort {
        var scheduled = 0
        var cancelled = 0
        override fun schedule() {
            scheduled++
        }
        override fun cancel() {
            cancelled++
        }
        override fun runNow() = Unit
    }

    private class FakeOrders : HomeOrderSource {
        private val flow = MutableStateFlow(emptyList<BookedOrder>())
        val saved = mutableListOf<BookedOrder>()

        override fun observeOrders(date: String): Flow<List<BookedOrder>> = flow.asStateFlow()

        override fun observeOrdersBetween(startDate: String, endDate: String): Flow<List<BookedOrder>> =
            flowOf(emptyList())

        override suspend fun save(order: BookedOrder) {
            saved += order
            flow.value = flow.value + order
        }
    }

    /**
     * 每测共用 runTest 的虚拟时钟：Main 挂到同一 scheduler 上，
     * 首页的 1 秒 tick 只会按推进的时间走，不会让测试无限空转。
     * 用 runCurrent() 只放行当前已到期的任务，绝不用 runCurrent()。
     */
    private fun kotlinx.coroutines.test.TestScope.setTestMain() {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    }

    private fun account(id: String = "acc-1", status: AccountStatus = AccountStatus.AVAILABLE) =
        Account(
            id = id,
            displayName = "账号$id",
            studentId = "20260001",
            status = status,
            createdAt = 0L,
        )

    private fun session(id: String = "s-18", start: String = "18:00:00") = VenueSession(
        id = id,
        openDate = "2026-12-09",
        startTime = start,
        endTime = "19:00:00",
        placeName = "01号羽毛球场地",
        status = "AVAILABLE",
        bookOrder = 0,
        maxOrders = 1,
        fieldId = VenueFields.field1to6.id,
        fieldName = VenueFields.field1to6.name,
    )

    /** 白天：不在 17:50~18:05 窗口里，开关不会顺手拉服务。 */
    private fun noonMillis(): Long = LocalDate.of(2026, 12, 9)
        .atTime(12, 0)
        .toInstant(ZoneOffset.ofHours(8))
        .toEpochMilli()

    private var activeVm: HomeViewModel? = null

    private fun viewModel(
        clock: FakeClock,
        api: FakeApi,
        accounts: FakeAccounts,
        store: FakeDutyStore,
        orders: FakeOrders,
        dutyStage: MutableStateFlow<DutyState>,
        alarms: FakeAlarms = FakeAlarms(),
    ): HomeViewModel = HomeViewModel(
        accounts = accounts,
        venueApi = api,
        dutyStore = store,
        orders = orders,
        dutySwitch = DutySwitch(store, alarms) { noonMillis() },
        dutyStage = dutyStage.asStateFlow(),
        clock = clock,
    ).also { activeVm = it }

    @After
    fun tearDown() {
        activeVm?.viewModelScope?.cancel()
        activeVm = null
        Dispatchers.resetMain()
    }

    /**
     * 放行当前已到期的任务，不推进虚拟时间。
     * 首页的 1 秒时钟 tick 是无限循环，绝不能用 advanceUntilIdle 去泵它。
     */
    private fun kotlinx.coroutines.test.TestScope.pumpMain() {
        testScheduler.runCurrent()
    }

    @Test
    fun `opening the home page refreshes sessions exactly once`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session(), session("s-19", "19:00:00")))
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val vm = viewModel(clock, api, accounts, FakeDutyStore(), FakeOrders(), MutableStateFlow(DutyState.Idle))

        vm.onOpen()
        runCurrent()

        assertEquals(1, api.sessionsCalls.size)
        assertEquals(2, vm.state.value.sessions.size)
        assertEquals(HomePhase.HAS_SESSIONS, vm.state.value.phase)
        assertNotNull(vm.state.value.lastQueriedAt)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `staying on home makes no further query requests and never auto books`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session()))
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val store = FakeDutyStore(initial = true)
        val vm = viewModel(clock, api, accounts, store, FakeOrders(), MutableStateFlow(DutyState.Idle))

        vm.onOpen()
        runCurrent()
        assertEquals(1, api.sessionsCalls.size)

        // 停留 10 分钟：时钟照走，但不再碰查场接口，更不下单。
        clock.now += 600_000L
        advanceTimeBy(600_000L)
        runCurrent()

        assertEquals(1, api.sessionsCalls.size)
        assertTrue(api.reserveCalls.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `no auto booking inside the release window without manual action`() = runTest {
        setTestMain()
        // 放场窗口内（18:01）开着值守：旧的自动下单循环必须不存在。
        val clock = FakeClock(
            LocalDate.of(2026, 12, 9).atTime(18, 1).toInstant(ZoneOffset.ofHours(8)).toEpochMilli(),
        )
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session()))
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val vm = viewModel(
            clock, api, accounts,
            FakeDutyStore(initial = true), FakeOrders(), MutableStateFlow(DutyState.Booking),
        )

        vm.onOpen()
        runCurrent()
        clock.now += 120_000L
        advanceTimeBy(120_000L)
        runCurrent()

        assertTrue(api.reserveCalls.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `manual refresh queries again`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session()))
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val vm = viewModel(clock, api, accounts, FakeDutyStore(), FakeOrders(), MutableStateFlow(DutyState.Idle))

        vm.onOpen()
        runCurrent()
        assertEquals(1, api.sessionsCalls.size)

        vm.refresh()
        runCurrent()

        assertEquals(2, api.sessionsCalls.size)
        assertEquals(HomePhase.HAS_SESSIONS, vm.state.value.phase)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `manual booking submits only the chosen session`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session(), session("s-19", "19:00:00")))
        api.reserveResult = ReserveOutcome.Booked("order-1")
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val orders = FakeOrders()
        val vm = viewModel(clock, api, accounts, FakeDutyStore(), orders, MutableStateFlow(DutyState.Idle))

        vm.onOpen()
        runCurrent()
        vm.bookSession("s-19")
        runCurrent()

        assertEquals(1, api.reserveCalls.size)
        assertEquals(listOf("s-19"), api.reserveCalls.single().second.sessionIds)
        assertEquals("order-1", orders.saved.single().orderId)
        assertNull(vm.state.value.bookingSessionId)
        assertNotNull(vm.state.value.notice)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `manual booking with expired login marks the account invalid`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session()))
        api.reserveResult = ReserveOutcome.AuthExpired
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val vm = viewModel(clock, api, accounts, FakeDutyStore(), FakeOrders(), MutableStateFlow(DutyState.Idle))

        vm.onOpen()
        runCurrent()
        vm.bookSession("s-18")
        runCurrent()

        assertEquals(listOf("acc-1"), accounts.restoredIds)
        assertNotNull(vm.state.value.notice)
        assertNull(vm.state.value.bookingSessionId)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `refresh auth failure marks the account and shows login invalid`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Failure(FailureKind.AUTH, message = "需要用户登录")
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val vm = viewModel(clock, api, accounts, FakeDutyStore(), FakeOrders(), MutableStateFlow(DutyState.Idle))

        vm.onOpen()
        runCurrent()

        assertEquals(listOf("acc-1"), accounts.restoredIds)
        assertEquals(HomePhase.LOGIN_INVALID, vm.state.value.phase)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `duty switch persists and the state machine stage is observed read only`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val store = FakeDutyStore(initial = false)
        val alarms = FakeAlarms()
        val dutyStage = MutableStateFlow(DutyState.Idle)
        val vm = viewModel(clock, api, accounts, store, FakeOrders(), dutyStage, alarms)
        runCurrent()

        vm.setDuty(true)
        runCurrent()
        pumpMain()
        assertTrue(store.persisted())
        assertEquals(1, alarms.scheduled)

        // 状态机推进到正在抢场：首页只读订阅到，不触发任何查场或下单。
        val queriesBefore = api.sessionsCalls.size
        dutyStage.value = DutyState.Booking
        pumpMain()
        assertEquals(DutyState.Booking, vm.state.value.dutyStage)
        assertEquals(queriesBefore, api.sessionsCalls.size)
        assertTrue(api.reserveCalls.isEmpty())

        vm.setDuty(false)
        runCurrent()
        pumpMain()
        assertTrue(!store.persisted())
        assertEquals(1, alarms.cancelled)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `duty stage labels cover the read only display`() {
        assertEquals("已关闭", dutyStageLabel(DutyState.Booking, dutyOn = false))
        assertEquals("等待放场", dutyStageLabel(DutyState.WaitingForWindow, dutyOn = true))
        assertEquals("正在抢场", dutyStageLabel(DutyState.Booking, dutyOn = true))
        assertEquals("已收工", dutyStageLabel(DutyState.Finished, dutyOn = true))
    }

    @Test
    fun `booking cap default still applies without any auto loop`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session()))
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val vm = viewModel(clock, api, accounts, FakeDutyStore(), FakeOrders(), MutableStateFlow(DutyState.Idle))
        runCurrent()

        // 上限默认值（6 场）照常从 DutyStore 读到，不经过自动循环。
        assertEquals(BookingCap.Default, vm.state.value.bookingCap)
        assertTrue(api.reserveCalls.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `querying all live fields fans out once per field`() = runTest {
        setTestMain()
        val clock = FakeClock(noonMillis())
        val api = FakeApi()
        api.sessionsResult = ApiResult.Success(listOf(session()))
        val accounts = FakeAccounts(
            accounts = listOf(account()),
            available = listOf(EngineAccount("acc-1", "token-1", "账号acc-1")),
        )
        val vm = HomeViewModel(
            accounts = accounts,
            venueApi = api,
            dutyStore = FakeDutyStore(),
            orders = FakeOrders(),
            dutySwitch = DutySwitch(FakeDutyStore(), FakeAlarms()) { noonMillis() },
            dutyStage = MutableStateFlow(DutyState.Idle).asStateFlow(),
            clock = clock,
            fields = VenueFields.all,
        ).also { activeVm = it }

        vm.onOpen()
        runCurrent()

        assertEquals(setOf(VenueFields.field1to6.id), api.sessionsCalls.map { it.fieldId }.toSet())
        vm.viewModelScope.cancel()
    }
}
