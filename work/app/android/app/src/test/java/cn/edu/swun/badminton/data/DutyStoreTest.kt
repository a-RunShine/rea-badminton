package cn.edu.swun.badminton.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 抢场上限落盘：没设置过按 6 场算，可以改数字，可以设成不限，
 * 重开以后都还在。用临时目录里的真 DataStore 测，不碰 Android。
 */
class DutyStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dutyFile: File by lazy { File(temp.root, "duty.preferences_pb") }
    private var scope: CoroutineScope? = null

    /** 每次调用都模拟一次「重启 App」：新作用域、新 DataStore，读同一个文件。 */
    private fun openStore(): DataStoreDutyStore {
        scope?.cancel()
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        return DataStoreDutyStore(
            PreferenceDataStoreFactory.create(scope = newScope, produceFile = { dutyFile }),
        )
    }

    @After
    fun tearDown() {
        scope?.cancel()
    }

    @Test
    fun `cap defaults to six sessions when never set`() = runTest {
        assertEquals(BookingCap.Limited(6), openStore().observeBookingCap().first())
    }

    @Test
    fun `cap survives setting a number and reopening`() = runTest {
        openStore().setBookingCap(BookingCap.Limited(12))

        assertEquals(BookingCap.Limited(12), openStore().observeBookingCap().first())
    }

    @Test
    fun `cap can be set to unlimited and stays unlimited after reopening`() = runTest {
        openStore().setBookingCap(BookingCap.Unlimited)

        assertEquals(BookingCap.Unlimited, openStore().observeBookingCap().first())
    }

    @Test
    fun `cap can go back from unlimited to a number`() = runTest {
        val store = openStore()
        store.setBookingCap(BookingCap.Unlimited)
        store.setBookingCap(BookingCap.Limited(3))

        assertEquals(BookingCap.Limited(3), openStore().observeBookingCap().first())
    }

    @Test
    fun `no account is turned off by default`() = runTest {
        assertEquals(emptySet<String>(), openStore().observeOrderingDisabled().first())
    }

    @Test
    fun `turning accounts off and back on survives reopening`() = runTest {
        openStore().apply {
            setOrderingEnabled("a1", false)
            setOrderingEnabled("a2", false)
        }

        assertEquals(setOf("a1", "a2"), openStore().observeOrderingDisabled().first())

        openStore().setOrderingEnabled("a1", true)
        assertEquals(setOf("a2"), openStore().observeOrderingDisabled().first())
    }

    @Test
    fun `deleting an account removes its ordering setting`() = runTest {
        val store = openStore()
        store.setOrderingEnabled("a1", false)
        store.forgetAccount("a1")

        assertEquals(emptySet<String>(), openStore().observeOrderingDisabled().first())
    }

    @Test
    fun `duty switch keeps its own value while cap is stored`() = runTest {
        val store = openStore()
        store.set(true)
        store.setBookingCap(BookingCap.Unlimited)

        val reopened = openStore()
        assertEquals(true, reopened.observe().first())
        assertEquals(BookingCap.Unlimited, reopened.observeBookingCap().first())
    }
}
