package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpiringSetTest {

    private class FakeClock(var now: Long = 1_000L) : EngineClock {
        override fun nowMillis(): Long = now
    }

    @Test
    fun `a mark is live until its ttl has passed`() {
        val clock = FakeClock()
        val marks = ExpiringSet<String>(ttlMillis = 120_000L, clock = clock)
        marks.add("c1-18")

        clock.now += 119_999L
        assertEquals(setOf("c1-18"), marks.live())

        clock.now += 1L
        assertTrue(marks.live().isEmpty())
    }

    @Test
    fun `marks expire from their own add time`() {
        val clock = FakeClock()
        val marks = ExpiringSet<String>(ttlMillis = 120_000L, clock = clock)
        marks.add("early")

        clock.now += 60_000L
        marks.add("late")

        clock.now += 60_000L
        assertEquals(setOf("late"), marks.live())
    }

    @Test
    fun `clearAll removes every mark`() {
        val clock = FakeClock()
        val marks = ExpiringSet<String>(ttlMillis = 120_000L, clock = clock)
        marks.add("a")
        marks.add("b")

        assertEquals(setOf("a", "b"), marks.live())

        marks.clearAll()
        assertTrue(marks.live().isEmpty())
    }
}
