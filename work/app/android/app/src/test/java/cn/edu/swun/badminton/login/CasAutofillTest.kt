package cn.edu.swun.badminton.login

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CasAutofillTest {

    @Test
    fun `does not fill before the form is ready`() {
        val gate = CasAutofill(maxAttempts = 3)

        assertFalse(gate.shouldAttempt("page-1", formReady = false))
        assertTrue(gate.canAttempt)
        assertTrue(gate.shouldAttempt("page-1", formReady = true))
    }

    @Test
    fun `fills each page once only`() {
        val gate = CasAutofill(maxAttempts = 3)

        assertTrue(gate.shouldAttempt("page-1", formReady = true))
        gate.markFilled("page-1")
        assertFalse(gate.shouldAttempt("page-1", formReady = true))
        assertTrue(gate.shouldAttempt("page-2", formReady = true))
    }

    @Test
    fun `a fill that missed the page is retried`() {
        val gate = CasAutofill(maxAttempts = 3)

        assertTrue(gate.shouldAttempt("page-1", formReady = true))
        // 填表时页面正在切换，返回 form-missing，没有 markFilled。
        assertTrue(gate.shouldAttempt("page-1", formReady = true))
        gate.markFilled("page-1")
        assertFalse(gate.shouldAttempt("page-1", formReady = true))
    }

    @Test
    fun `failed fills do not use up the attempt budget`() {
        val gate = CasAutofill(maxAttempts = 1)

        repeat(5) {
            assertTrue(gate.shouldAttempt("page-1", formReady = true))
        }
        gate.markFilled("page-1")
        assertFalse(gate.canAttempt)
    }

    @Test
    fun `stops after the attempt limit`() {
        val gate = CasAutofill(maxAttempts = 2)

        assertTrue(gate.shouldAttempt("page-1", formReady = true))
        gate.markFilled("page-1")
        assertTrue(gate.shouldAttempt("page-2", formReady = true))
        gate.markFilled("page-2")
        assertFalse(gate.canAttempt)
        assertFalse(gate.shouldAttempt("page-3", formReady = true))
    }
}
