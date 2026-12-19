package cn.edu.swun.badminton.data

import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cn.edu.swun.badminton.R
import cn.edu.swun.badminton.data.credential.Credential
import cn.edu.swun.badminton.data.credential.CredentialStore
import cn.edu.swun.badminton.data.credential.EncryptedCredentialStore
import cn.edu.swun.badminton.data.credential.SharedPreferencesBlobStore
import cn.edu.swun.badminton.data.credential.mergeCredential
import cn.edu.swun.badminton.cardkey.CardKeyActivation
import cn.edu.swun.badminton.cardkey.CardKeyClient
import cn.edu.swun.badminton.cardkey.CardKeyHttpsClient
import cn.edu.swun.badminton.cardkey.SharedPreferencesCardKeyStore
import cn.edu.swun.badminton.cardkey.TestCardKeys
import cn.edu.swun.badminton.data.crypto.KeystoreSecretBoxProvider
import cn.edu.swun.badminton.data.crypto.SecretBoxException
import cn.edu.swun.badminton.data.db.AppDatabase
import cn.edu.swun.badminton.domain.AccountStatus
import cn.edu.swun.badminton.duty.AccountRefresher
import cn.edu.swun.badminton.duty.AndroidDutyStatus
import cn.edu.swun.badminton.duty.AutoLoginRefresher
import cn.edu.swun.badminton.duty.ClockSync
import cn.edu.swun.badminton.duty.DutyAccountState
import cn.edu.swun.badminton.duty.DutyAlarmScheduler
import cn.edu.swun.badminton.duty.DutyCoordinator
import cn.edu.swun.badminton.duty.DutyCoordinatorAlarms
import cn.edu.swun.badminton.duty.DutyForegroundService
import cn.edu.swun.badminton.duty.DutyLog
import cn.edu.swun.badminton.duty.DutyLogRepository
import cn.edu.swun.badminton.duty.DutyLogStorage
import cn.edu.swun.badminton.duty.DutyNotice
import cn.edu.swun.badminton.duty.DutyNotificationTexts
import cn.edu.swun.badminton.duty.DutyNotifications
import cn.edu.swun.badminton.duty.DutyNotifier
import cn.edu.swun.badminton.duty.DutyRunFileLog
import cn.edu.swun.badminton.duty.DutyRunLog
import cn.edu.swun.badminton.duty.DutyRunLogRecorder
import cn.edu.swun.badminton.duty.DutySchedule
import cn.edu.swun.badminton.duty.DutyServiceControl
import cn.edu.swun.badminton.duty.DutySwitch
import cn.edu.swun.badminton.duty.DutyWakeStage
import cn.edu.swun.badminton.duty.NightBookingStep
import cn.edu.swun.badminton.duty.RefreshAccount
import cn.edu.swun.badminton.duty.VenueAccountChecker
import cn.edu.swun.badminton.duty.WebViewAutoLoginDriver
import cn.edu.swun.badminton.engine.AccountLocks
import cn.edu.swun.badminton.engine.OrderApi
import cn.edu.swun.badminton.engine.OrderService
import cn.edu.swun.badminton.engine.ParallelRoundBooker
import cn.edu.swun.badminton.engine.RunLog
import cn.edu.swun.badminton.engine.RunLogFormat
import cn.edu.swun.badminton.engine.SessionsQueryScheduler
import cn.edu.swun.badminton.engine.SystemEngineClock
import cn.edu.swun.badminton.engine.VenueApi
import cn.edu.swun.badminton.network.OrderApiClient
import cn.edu.swun.badminton.network.UserInfoClient
import cn.edu.swun.badminton.network.VenueApiClient
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database by lazy { AppDatabase.build(appContext) }

    private val credentialStore: CredentialStore by lazy {
        runCatching {
            EncryptedCredentialStore(
                blobs = SharedPreferencesBlobStore(
                    appContext.getSharedPreferences("credentials", Context.MODE_PRIVATE),
                ),
                boxes = KeystoreSecretBoxProvider(),
            )
        }.getOrElse { UnavailableCredentialStore(it) }
    }

    val accountRepository: AccountRepository by lazy {
        AccountRepository(
            dao = database.accountDao(),
            credentials = credentialStore,
        )
    }

    val orderRepository: OrderRepository by lazy {
        OrderRepository(database.orderDao())
    }

    val userInfoClient: UserInfoClient by lazy { UserInfoClient() }

    // ---- 首次打开卡密激活 ----

    val cardKeyStore = SharedPreferencesCardKeyStore(appContext)

    /** 卡密 HTTPS 客户端：只信任随包的公开证书（res/raw/cardkey_cert.pem）。 */
    private val cardKeyClient: CardKeyClient by lazy {
        val pem = appContext.resources.openRawResource(R.raw.cardkey_cert).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
        CardKeyHttpsClient(
            client = CardKeyHttpsClient.defaultClient(
                CardKeyHttpsClient.parseCertificate(pem),
            ),
        )
    }

    val cardKeyActivation: CardKeyActivation by lazy {
        CardKeyActivation(
            store = cardKeyStore,
            client = cardKeyClient,
            testCardKeys = TestCardKeys.policy,
            // 激活时上报系统机型；拿不到就是 null，不上报。
            deviceName = { android.os.Build.MODEL },
        )
    }

    /**
     * 服务端时间校准：样本来自场馆接口响应头的 `Date`（账号检查、查场、下单都会回调），
     * 不再单独发 HEAD 请求。
     */
    val clockSync: ClockSync by lazy {
        ClockSync(clock = SystemEngineClock)
    }

    val venueApi: VenueApi by lazy {
        VenueApiClient(onClockSample = { offsetMillis, roundTripMillis ->
            clockSync.recordSample(offsetMillis, roundTripMillis)
        })
    }

    val orderApi: OrderApi by lazy { OrderApiClient() }

    val orderService: OrderService by lazy {
        OrderService(
            accounts = RepositoryOrderAccountSource(accountRepository),
            store = orderRepository,
            api = orderApi,
        )
    }

    val dutyStore: DutyStore by lazy { DataStoreDutyStore(appContext) }

    // ---- 值守与定时 ----

    val dutyRunLog: DutyRunLog by lazy { DutyRunLog(appContext) }

    /** 运行日志的读取入口；和写入侧共用同一个目录。 */
    val dutyLogRepository: DutyLogRepository by lazy {
        DutyLogRepository(dutyLogsDir)
    }

    private val dutyLogsDir: File
        get() = File(appContext.filesDir, DutyLogStorage.DIR_NAME)

    val dutyAlarmScheduler: DutyAlarmScheduler by lazy {
        DutyAlarmScheduler(
            appContext,
            offsetMillis = { runCatching { clockSync.offsetMillis }.getOrDefault(0L) },
        )
    }

    /** 状态机唯一的运行协程挂在这个 scope 下：服务被杀不影响当晚运行。 */
    private val dutyScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    /** 值守运行日志：写完就落盘，抢场夜的每一步都能事后复盘。 */
    private val dutyRunFile: RunLog by lazy { DutyRunFileLog(dutyLogsDir, SystemEngineClock) }

    /** 服务收尾时看一眼：抢满才留一条结果通知，其他情况直接收掉。 */
    @Volatile
    var lastDutyNotice: DutyNotice? = null
        private set

    private val dutyNotifier: DutyNotifier by lazy {
        DutyNotifier { notice ->
            lastDutyNotice = notice
            val text = DutyNotificationTexts.of(notice)
            runCatching {
                NotificationManagerCompat.from(appContext).notify(
                    DutyNotifications.NOTIFICATION_ID,
                    DutyNotifications.build(appContext, text),
                )
            }
        }
    }

    private val dutyServiceControl: DutyServiceControl by lazy {
        AndroidDutyServiceControl(appContext)
    }

    /**
     * 唯一的值守状态机（#34 深模块，#35 接入闹钟/服务/开关）。
     * 同一时刻至多一个活跃运行协程；高阶段闹钟确定性打断旧等待，不靠外部锁。
     */
    val dutyCoordinator: DutyCoordinator by lazy {
        DutyCoordinator(
            clock = SystemEngineClock,
            clockSync = clockSync,
            checker = dutyAccountChecker,
            refresher = autoLoginRefresher,
            booking = newNightBookingStep(dutyRunFile),
            notifier = dutyNotifier,
            probe = dutyStatus,
            alarms = DutyCoordinatorAlarms { dutyAlarmScheduler.cancelRemaining() },
            log = DutyLog { name, detail ->
                dutyRunFile.write(RunLogFormat.event(SystemEngineClock.nowMillis(), name, detail))
            },
            // 18:05 收工并等完在途订单后，按账号同步学校订单；单个账号失败在 OrderService 内隔离。
            syncOrders = { orderService.sync() },
            // 主流程开始/收工/异常写运行记录，历史页每天那行用它显示失败原因。
            runRecorder = DutyRunLogRecorder(dutyRunLog),
            scope = dutyScope,
        )
    }

    val dutySwitch: DutySwitch by lazy {
        DutySwitch(dutyStore, dutyAlarmScheduler, dutyCoordinator, dutyServiceControl)
    }

    private val dutyStatus: AndroidDutyStatus by lazy { AndroidDutyStatus(appContext) }

    /** 17:50/17:58 的登录检查；结果写回账号状态（网络错误不改状态）。 */
    val dutyAccountChecker: VenueAccountChecker by lazy {
        VenueAccountChecker(
            accounts = RepositoryDutyAccountSource(accountRepository),
            api = venueApi,
            onStatus = { accountId, state ->
                when (state) {
                    DutyAccountState.AVAILABLE ->
                        accountRepository.restoreStatus(accountId, AccountStatus.AVAILABLE)
                    DutyAccountState.AUTH_EXPIRED ->
                        accountRepository.restoreStatus(accountId, AccountStatus.INVALID)
                    DutyAccountState.UNREACHABLE,
                    DutyAccountState.UNCONFIRMED,
                    -> Unit
                }
            },
        )
    }

    /** 值守运行日志：写完就落盘，抢场夜的每一步都能事后复盘。 */
    private fun newRunLog(): RunLog =
        DutyRunFileLog(dutyLogsDir, SystemEngineClock)

    fun newNightBookingStep(runLog: RunLog = dutyRunFile): NightBookingStep {
        val accountLocks = AccountLocks()
        return NightBookingStep(
            clock = SystemEngineClock,
            scheduler = SessionsQueryScheduler(
                clock = SystemEngineClock,
                api = venueApi,
                accounts = RepositoryAccountSource(accountRepository),
                accountLocks = accountLocks,
                // 查场日期和服务端时钟对齐；偏移取当前校准结果。
                targetDate = { now -> DutySchedule.targetDate(now, clockSync.offsetMillis) },
                runLog = runLog,
            ),
            roundBooker = ParallelRoundBooker(
                clock = SystemEngineClock,
                api = venueApi,
                orders = orderRepository,
                accountLocks = accountLocks,
                runLog = runLog,
            ),
            offsetMillis = { clockSync.offsetMillis },
            // 上限每拍现读：用户运行中调低上限，下一拍就按新值收工。
            cap = { dutyStore.observeBookingCap().first() },
            // 已订场次口径只有一个：目标日期、未取消订单的场次数（含白天手动抢的）。
            bookedSessions = { date -> orderRepository.bookedSessionIds(date).size },
            // 关掉的账号只影响发单名单，不影响查场轮换；每拍现读。
            orderingDisabled = { dutyStore.observeOrderingDisabled().first() },
            // 「一个都没选」要按整个账号名单判断，不能只看当前可用的那几个。
            knownAccountIds = {
                accountRepository.observeAccounts().first().map { it.id }.toSet()
            },
            // 抢场偏好每拍现读：用户在设置页改完，下一拍立即按新偏好选场。
            preference = { dutyStore.observeBookingPreference().first() },
        )
    }

    /**
     * 17:50 的自动重登：用隐藏 WebView，拿加密存储里的密码走校内登录。
     * 单账号 60 秒；任何失败都降级成「要你重登」，不抛异常。
     */
    val autoLoginRefresher: AccountRefresher by lazy {
        AutoLoginRefresher(
            loadAccount = { accountId ->
                val account = accountRepository.accountById(accountId)
                if (account == null) {
                    null
                } else {
                    val credential = runCatching {
                        accountRepository.credentialFor(accountId)
                    }.getOrNull()
                    RefreshAccount(
                        accountId = account.id,
                        displayName = account.displayName,
                        studentId = account.studentId,
                        password = credential?.password.orEmpty(),
                        openId = credential?.openId,
                    )
                }
            },
            driver = WebViewAutoLoginDriver(appContext),
            fetchProfile = { token -> userInfoClient.fetch(token) },
            onSuccess = { account, snapshot, profile ->
                val existing = runCatching {
                    accountRepository.credentialFor(account.accountId)
                }.getOrNull()
                accountRepository.reloginSucceeded(
                    accountId = account.accountId,
                    credential = mergeCredential(
                        existing = existing,
                        password = existing?.password?.takeIf { it.isNotBlank() }
                            ?: account.password,
                        accessToken = snapshot.accessToken.orEmpty(),
                        openId = snapshot.openId?.takeIf { it.isNotBlank() } ?: profile?.openId,
                        refreshToken = snapshot.refreshToken,
                        memberId = profile?.memberId,
                        savedAt = System.currentTimeMillis(),
                    ),
                )
            },
        )
    }

}

/** 用 Context 拉起/停止值守前台服务；测试用假实现。 */
private class AndroidDutyServiceControl(
    private val context: Context,
) : DutyServiceControl {
    override fun start(stage: DutyWakeStage?) {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                DutyForegroundService.intentFor(context, stage),
            )
        }
    }

    override fun stop() {
        runCatching { context.stopService(Intent(context, DutyForegroundService::class.java)) }
    }
}

/** Keystore 不可用时宁可拒绝保存，也不退回明文或可备份存储。 */
private class UnavailableCredentialStore(private val cause: Throwable) : CredentialStore {
    override fun save(accountId: String, credential: Credential) {
        throw SecretBoxException("secure storage is unavailable", cause)
    }

    override fun load(accountId: String): Credential? = null

    override fun delete(accountId: String) = Unit

    override fun deleteAll() = Unit
}
