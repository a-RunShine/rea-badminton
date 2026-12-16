package cn.edu.swun.badminton.ui.orders

import cn.edu.swun.badminton.engine.SyncReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncNoteTest {

    @Test
    fun `no failures and no school cancellation leaves the note empty`() {
        assertEquals("", SyncReport(syncedAccounts = 5, failedAccounts = emptyList()).noteOrEmpty())
    }

    @Test
    fun `school cancellations are named once`() {
        val note = SyncReport(
            syncedAccounts = 5,
            failedAccounts = emptyList(),
            cancelledOrders = 2,
        ).noteOrEmpty()
        assertTrue(note.contains("取消了 2 单"))
    }

    @Test
    fun `a sync failure and a school cancellation can both be shown`() {
        val note = SyncReport(
            syncedAccounts = 4,
            failedAccounts = listOf("阿凯"),
            cancelledOrders = 1,
        ).noteOrEmpty()
        assertTrue(note.contains("取消了 1 单"))
        assertTrue(note.contains("阿凯同步失败"))
    }
}
