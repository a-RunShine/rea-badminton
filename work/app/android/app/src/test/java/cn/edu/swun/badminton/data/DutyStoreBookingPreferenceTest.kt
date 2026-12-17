package cn.edu.swun.badminton.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.SlotPreference
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * #46 抢场偏好持久化（简化后）：读写往返、重启后还在、没设置过回落默认、
 * 旧版 goal/strategy 键残留时忽略不崩溃、文件被改坏也不崩溃。
 * 每个用例都用新作用域模拟一次「重启 App」。
 */
class DutyStoreBookingPreferenceTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dutyFile: File by lazy { File(temp.root, "duty-preference.preferences_pb") }
    private var scope: CoroutineScope? = null

    /** 旧作用域要取消并等它真正结束，旧 DataStore 退出后才放开同一个文件。 */
    private suspend fun openStore(): DataStoreDutyStore {
        scope?.coroutineContext?.get(Job)?.cancelAndJoin()
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        return DataStoreDutyStore(
            PreferenceDataStoreFactory.create(scope = newScope, produceFile = { dutyFile }),
        )
    }

    @After
    fun tearDown() {
        runBlocking { scope?.coroutineContext?.get(Job)?.cancelAndJoin() }
    }

    @Test
    fun `preference defaults when never set`() = runTest {
        assertEquals(BookingPreference.Default, openStore().observeBookingPreference().first())
    }

    @Test
    fun `preference defaults to single slot and cross court on`() = runTest {
        val loaded = openStore().observeBookingPreference().first()
        assertTrue(loaded.singleSlotMode)
        assertTrue(loaded.allowCrossCourt)
    }

    @Test
    fun `preference survives setting a custom preference and reopening`() = runTest {
        val custom = BookingPreference.Default.copy(
            singleSlotMode = false,
            allowCrossCourt = false,
            weekdayHours = mapOf(
                18 to SlotPreference.EXCLUDED,
                19 to SlotPreference.PREFERRED,
                20 to SlotPreference.NORMAL,
            ),
        )
        openStore().setBookingPreference(custom)

        assertEquals(custom, openStore().observeBookingPreference().first())
    }

    @Test
    fun `preference survives a custom weekend map and reopening`() = runTest {
        val custom = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.EXCLUDED,
                19 to SlotPreference.PREFERRED,
                20 to SlotPreference.NORMAL,
            ),
        )
        openStore().setBookingPreference(custom)

        assertEquals(custom, openStore().observeBookingPreference().first())
    }

    @Test
    fun `preference can be reset back to default`() = runTest {
        val store = openStore()
        store.setBookingPreference(BookingPreference.Default.copy(allowCrossCourt = false))
        store.resetBookingPreference()

        assertEquals(BookingPreference.Default, openStore().observeBookingPreference().first())
    }

    @Test
    fun `legacy goal and strategy keys are ignored without crashing`() = runTest {
        // 先写入一份带旧键的数据，模拟从旧版本升级上来的本地文件。
        val rawScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val raw = PreferenceDataStoreFactory.create(
                scope = rawScope,
                produceFile = { dutyFile },
            )
            raw.edit { prefs ->
                prefs[stringPreferencesKey("booking_pref_goal")] = "BEST_TIME"
                prefs[stringPreferencesKey("booking_pref_strategy")] = "SINGLE_FAST"
                prefs[booleanPreferencesKey("booking_pref_cross_court")] = false
                prefs[stringPreferencesKey("booking_pref_weekday")] = "18:PREFERRED,19:NORMAL,20:EXCLUDED"
            }
        } finally {
            rawScope.coroutineContext[Job]?.cancelAndJoin()
        }

        val loaded = openStore().observeBookingPreference().first()

        assertEquals(false, loaded.allowCrossCourt)
        assertEquals(SlotPreference.PREFERRED, loaded.weekdayHours[18])
        assertEquals(SlotPreference.NORMAL, loaded.weekdayHours[19])
        assertEquals(SlotPreference.EXCLUDED, loaded.weekdayHours[20])
        // 旧键不应影响其余字段的默认值恢复。
        assertEquals(BookingPreference.Default.weekendHours, loaded.weekendHours)
        assertEquals(BookingPreference.Default.courts, loaded.courts)
    }

    @Test
    fun `corrupted preference file falls back to default instead of crashing`() = runTest {
        // 直接往底层文件写垃圾，模拟用户手动改坏或旧版本残留；
        // 写完就关掉，保证同一时间只有一个 DataStore 在用这个文件。
        val rawScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val raw = PreferenceDataStoreFactory.create(
                scope = rawScope,
                produceFile = { dutyFile },
            )
            raw.edit { prefs ->
                prefs[stringPreferencesKey("booking_pref_goal")] = "NOT_A_GOAL"
                prefs[stringPreferencesKey("booking_pref_weekday")] = "garbage,,,"
            }
        } finally {
            rawScope.coroutineContext[Job]?.cancelAndJoin()
        }

        assertEquals(BookingPreference.Default, openStore().observeBookingPreference().first())
    }
}
