package cn.edu.swun.badminton.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cn.edu.swun.badminton.engine.BookingPreference
import cn.edu.swun.badminton.engine.SlotPreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * 抢场上限：一晚最多要几个场次，跨账号、跨轮次累计。
 * 没设置过和「不限」是两回事——没设置过按 6 场算，只有用户亲手关掉上限才是不限。
 */
sealed interface BookingCap {
    data class Limited(val sessions: Int) : BookingCap {
        init {
            require(sessions in MIN_SESSIONS..MAX_SESSIONS) { "抢场上限超出范围：$sessions" }
        }
    }

    data object Unlimited : BookingCap

    companion object {
        const val MIN_SESSIONS = 1
        const val MAX_SESSIONS = 60
        const val DEFAULT_SESSIONS = 6

        val Default: BookingCap = Limited(DEFAULT_SESSIONS)
    }
}

/** 已订场次数是否到了这个上限；「不限」永远没到。 */
fun BookingCap.reached(bookedSessions: Int): Boolean = when (this) {
    is BookingCap.Limited -> bookedSessions >= sessions
    BookingCap.Unlimited -> false
}

/**
 * 值守的长期状态。
 *
 * 开关存在 DataStore：打开后一直有效，重启手机、App 更新、进程被杀都还在，
 * 直到用户在界面上关掉。闹钟排/撤由 DutySwitch 负责，这里只落盘。
 * 抢场上限也放在同一个 DataStore 里。
 */
interface DutyStore {
    fun observe(): Flow<Boolean>

    suspend fun set(on: Boolean)

    /** 抢场上限。没设置过按 6 场算；实现不给默认值时也按默认值读。 */
    fun observeBookingCap(): Flow<BookingCap> = flowOf(BookingCap.Default)

    /** 写入抢场上限。默认实现什么也不做，方便只关心开关的旧实现平滑迁移。 */
    suspend fun setBookingCap(cap: BookingCap) = Unit

    /**
     * 关掉下单资格的账号 id。这些账号仍然参与查场 **轮换**，只是不提交订单；
     * 空集等于全部账号都可下单。
     */
    fun observeOrderingDisabled(): Flow<Set<String>> = flowOf(emptySet())

    /** 打开/关掉某个账号的下单资格。默认实现什么也不做。 */
    suspend fun setOrderingEnabled(accountId: String, enabled: Boolean) = Unit

    /** 账号被删除后清掉它的设置，避免以后 id 复用时残留。 */
    suspend fun forgetAccount(accountId: String) = Unit

    /**
     * 抢场偏好。没设置过按 [BookingPreference.Default] 读；
     * 实现不给默认值时也按默认值读。
     */
    fun observeBookingPreference(): Flow<BookingPreference> = flowOf(BookingPreference.Default)

    /** 写入抢场偏好。默认实现什么也不做，方便只关心开关的旧实现平滑迁移。 */
    suspend fun setBookingPreference(preference: BookingPreference) = Unit

    /** 恢复默认偏好（= 允许跨场 + 时段场地全选）。默认实现走 [setBookingPreference]。 */
    suspend fun resetBookingPreference() = setBookingPreference(BookingPreference.Default)
}

private val Context.dutyDataStore: DataStore<Preferences> by preferencesDataStore(name = "duty")

class DataStoreDutyStore(dataStore: DataStore<Preferences>) : DutyStore {
    constructor(context: Context) : this(context.applicationContext.dutyDataStore)

    private val dataStore = dataStore

    override fun observe(): Flow<Boolean> = dataStore.data.map { it[DUTY_KEY] ?: false }

    override suspend fun set(on: Boolean) {
        dataStore.edit { it[DUTY_KEY] = on }
    }

    override fun observeBookingCap(): Flow<BookingCap> = dataStore.data.map { prefs ->
        when (val stored = prefs[CAP_KEY]) {
            null -> BookingCap.Default
            UNLIMITED -> BookingCap.Unlimited
            // 文件被改坏时按没设置过算，不让界面因为一个越界数字崩掉。
            in BookingCap.MIN_SESSIONS..BookingCap.MAX_SESSIONS -> BookingCap.Limited(stored)
            else -> BookingCap.Default
        }
    }

    override suspend fun setBookingCap(cap: BookingCap) {
        dataStore.edit { prefs ->
            prefs[CAP_KEY] = when (cap) {
                is BookingCap.Limited -> cap.sessions
                BookingCap.Unlimited -> UNLIMITED
            }
        }
    }

    override fun observeOrderingDisabled(): Flow<Set<String>> =
        dataStore.data.map { it[NO_ORDER_KEY] ?: emptySet() }

    override suspend fun setOrderingEnabled(accountId: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[NO_ORDER_KEY] ?: emptySet()
            prefs[NO_ORDER_KEY] = if (enabled) current - accountId else current + accountId
        }
    }

    override suspend fun forgetAccount(accountId: String) {
        dataStore.edit { prefs ->
            val current = prefs[NO_ORDER_KEY] ?: emptySet()
            if (accountId in current) prefs[NO_ORDER_KEY] = current - accountId
        }
    }

    override fun observeBookingPreference(): Flow<BookingPreference> = dataStore.data.map { prefs ->
        // 旧版 goal/strategy 键（booking_pref_goal、booking_pref_strategy）已废弃：
        // 这里直接不读，残留也不崩溃，其余字段正常恢复。
        BookingPreference(
            singleSlotMode = prefs[PREF_SINGLE_SLOT] ?: BookingPreference.Default.singleSlotMode,
            allowCrossCourt = prefs[PREF_CROSS] ?: BookingPreference.Default.allowCrossCourt,
            weekdayHours = decodeHourMap(
                prefs[PREF_WEEKDAY],
                BookingPreference.WEEKDAY_HOURS,
                BookingPreference.Default.weekdayHours,
            ),
            weekendHours = decodeHourMap(
                prefs[PREF_WEEKEND],
                BookingPreference.WEEKEND_HOURS,
                BookingPreference.Default.weekendHours,
            ),
            courts = decodeHourMap(
                prefs[PREF_COURTS],
                BookingPreference.COURTS,
                BookingPreference.Default.courts,
            ),
        )
    }

    override suspend fun setBookingPreference(preference: BookingPreference) {
        dataStore.edit { prefs ->
            prefs[PREF_SINGLE_SLOT] = preference.singleSlotMode
            prefs[PREF_CROSS] = preference.allowCrossCourt
            prefs[PREF_WEEKDAY] = encodeHourMap(preference.weekdayHours)
            prefs[PREF_WEEKEND] = encodeHourMap(preference.weekendHours)
            prefs[PREF_COURTS] = encodeHourMap(preference.courts)
        }
    }

    private companion object {
        val DUTY_KEY = booleanPreferencesKey("duty_enabled")
        val CAP_KEY = intPreferencesKey("booking_cap_sessions")
        val NO_ORDER_KEY = stringSetPreferencesKey("accounts_not_ordering")
        val PREF_SINGLE_SLOT = booleanPreferencesKey("booking_pref_single_slot")
        val PREF_CROSS = booleanPreferencesKey("booking_pref_cross_court")
        val PREF_WEEKDAY = stringPreferencesKey("booking_pref_weekday")
        val PREF_WEEKEND = stringPreferencesKey("booking_pref_weekend")
        val PREF_COURTS = stringPreferencesKey("booking_pref_courts")

        /** 用一个不可能等于场次数的值表示「不限」，这样和「没设置过」区分得开。 */
        const val UNLIMITED = -1

        /** 时段/场地映射存成 "18:NORMAL,19:PREFERRED"；读坏的项跳过，用默认值补齐。 */
        fun encodeHourMap(map: Map<Int, SlotPreference>): String =
            map.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value.name}" }

        fun decodeHourMap(
            raw: String?,
            expected: IntRange,
            default: Map<Int, SlotPreference>,
        ): Map<Int, SlotPreference> {
            if (raw == null) return default
            val decoded = mutableMapOf<Int, SlotPreference>()
            raw.split(",").forEach { entry ->
                val key = entry.substringBefore(":").toIntOrNull() ?: return@forEach
                val value = runCatching { SlotPreference.valueOf(entry.substringAfter(":")) }.getOrNull()
                    ?: return@forEach
                if (key in expected) decoded[key] = value
            }
            if (decoded.isEmpty()) return default
            // 缺 key 的用默认值补齐，避免半截文件导致整晚无法下单。
            return expected.associateWith { decoded[it] ?: default.getValue(it) }
        }
    }
}
