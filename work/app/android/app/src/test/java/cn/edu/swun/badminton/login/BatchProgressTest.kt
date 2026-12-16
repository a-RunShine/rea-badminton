package cn.edu.swun.badminton.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchProgressTest {

    private val entries = listOf(
        BatchEntry(1, "1000000101", "pass1"),
        BatchEntry(2, "1000000102", "pass2"),
        BatchEntry(3, "1000000103", "pass3"),
    )

    @Test
    fun `first row starts logging in and the rest wait`() {
        val progress = BatchProgress.of(entries)

        assertEquals(BatchRowState.LOGGING_IN, progress.rows[0].state)
        assertEquals(BatchRowState.QUEUED, progress.rows[1].state)
        assertEquals(BatchRowState.QUEUED, progress.rows[2].state)
        assertEquals(listOf("正在登录", "排队中", "排队中"), progress.rows.map { it.state.label })
        assertEquals(0, progress.activeIndex)
    }

    @Test
    fun `success advances to the next queued row`() {
        val progress = BatchProgress.of(entries).succeed(0, "和「账号0100」是同一个人")

        assertEquals(BatchRowState.SUCCEEDED, progress.rows[0].state)
        assertEquals("和「账号0100」是同一个人", progress.rows[0].note)
        assertEquals(BatchRowState.LOGGING_IN, progress.rows[1].state)
        assertEquals(1, progress.activeIndex)
    }

    @Test
    fun `a failed row does not stop the rest`() {
        val progress = BatchProgress.of(entries)
            .fail(0, "学校返回的学号与输入不一致")
            .succeed(1)

        assertEquals(BatchRowState.FAILED, progress.rows[0].state)
        assertEquals("学校返回的学号与输入不一致", progress.rows[0].note)
        assertEquals(BatchRowState.SUCCEEDED, progress.rows[1].state)
        assertEquals(BatchRowState.LOGGING_IN, progress.rows[2].state)
        assertEquals(2, progress.activeIndex)
    }

    @Test
    fun `skipping a row also moves on`() {
        val progress = BatchProgress.of(entries).skipCurrent()

        assertEquals(BatchRowState.SKIPPED, progress.rows[0].state)
        assertEquals("跳过了", progress.rows[0].note)
        assertEquals(BatchRowState.LOGGING_IN, progress.rows[1].state)
    }

    @Test
    fun `finishing the last row leaves no active row`() {
        val progress = BatchProgress.of(entries)
            .succeed(0)
            .succeed(1)
            .fail(2, "登录超时")

        assertTrue(progress.finished)
        assertNull(progress.activeIndex)
        assertEquals(2, progress.succeededCount)
        assertEquals(1, progress.failedCount)
        assertEquals(0, progress.pendingCount)
    }

    @Test
    fun `on transition the failed and skipped rows are counted apart`() {
        val progress = BatchProgress.of(entries)
            .fail(0, "密码不对")
            .skipCurrent()
            .succeed(2)

        assertEquals(1, progress.succeededCount)
        assertEquals(1, progress.failedCount)
        assertEquals(1, progress.skippedCount)
        assertTrue(progress.finished)
    }

    @Test
    fun `finishing the same row twice is ignored`() {
        val once = BatchProgress.of(entries).succeed(0)
        val twice = once.succeed(0, "重复回调")

        assertEquals(once, twice)
        assertFalse(twice.rows[0].note == "重复回调")
    }
}
