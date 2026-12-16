package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #46 抢场偏好模型（简化后）：只保留跨场开关、时段与场地三态，
 * 默认开启跨场，摘要只含跨场/时段/场地，不含策略文案。
 */
class BookingPreferenceTest {

    @Test
    fun `default allows cross court and keeps legacy hours and courts`() {
        val def = BookingPreference.Default

        assertTrue(def.singleSlotMode)
        assertTrue(def.allowCrossCourt)
        // 工作日沿用原来的 18–21 点（18-19、19-20、20-21），默认全选。
        assertEquals(
            mapOf(18 to SlotPreference.NORMAL, 19 to SlotPreference.NORMAL, 20 to SlotPreference.NORMAL),
            def.weekdayHours,
        )
        // 周末默认 08–21 点（8-9 到 20-21），默认全选。
        assertEquals(
            (8..20).associateWith { SlotPreference.NORMAL },
            def.weekendHours,
        )
        // 场地默认 1–6 号一视同仁。
        assertEquals(
            (1..6).associateWith { SlotPreference.NORMAL },
            def.courts,
        )
    }

    @Test
    fun `slot cycles through selected preferred and excluded`() {
        assertEquals(SlotPreference.PREFERRED, SlotPreference.NORMAL.next())
        assertEquals(SlotPreference.EXCLUDED, SlotPreference.PREFERRED.next())
        assertEquals(SlotPreference.NORMAL, SlotPreference.EXCLUDED.next())
    }

    @Test
    fun `weekday and weekend hours are stored separately`() {
        val pref = BookingPreference.Default.copy(
            weekdayHours = mapOf(18 to SlotPreference.EXCLUDED, 19 to SlotPreference.PREFERRED, 20 to SlotPreference.NORMAL),
            weekendHours = (8..20).associateWith { SlotPreference.NORMAL },
        )

        assertEquals(SlotPreference.PREFERRED, pref.hourPreference(19, isWeekend = false))
        assertEquals(SlotPreference.NORMAL, pref.hourPreference(19, isWeekend = true))
        assertEquals(SlotPreference.EXCLUDED, pref.hourPreference(18, isWeekend = false))
        assertEquals(SlotPreference.NORMAL, pref.hourPreference(18, isWeekend = true))
    }

    @Test
    fun `weekday daytime falls back to excluded while weekend daytime is selectable`() {
        val def = BookingPreference.Default

        // 工作日白天不在 18–21 映射里：沿用老规则，不抢。
        assertEquals(SlotPreference.EXCLUDED, def.hourPreference(10, isWeekend = false))
        // 周末白天在映射里默认全选：放行。
        assertEquals(SlotPreference.NORMAL, def.hourPreference(10, isWeekend = true))
    }

    @Test
    fun `weekend is saturday or sunday`() {
        // 2026-12-12 是周六，2026-12-13 是周日，2026-12-14 是周一。
        assertTrue(BookingPreference.isWeekend("2026-12-12"))
        assertTrue(BookingPreference.isWeekend("2026-12-13"))
        assertFalse(BookingPreference.isWeekend("2026-12-14"))
        assertFalse(BookingPreference.isWeekend("not-a-date"))
    }

    @Test
    fun `default summary is one plain sentence without strategy wording`() {
        assertEquals(
            "单场逐个抢 · 工作日18-21点全选 · 周末8-21点全选 · 场地1-6全选",
            BookingPreference.Default.summary(),
        )
    }

    @Test
    fun `summary contains no strategy wording`() {
        val summary = BookingPreference.Default.summary()

        assertFalse("摘要不应再提主目标：$summary", summary.contains("多场优先"))
        assertFalse("摘要不应再提主目标：$summary", summary.contains("好时段"))
        assertFalse("摘要不应再提主目标：$summary", summary.contains("好场地"))
        assertFalse("摘要不应再提组单策略：$summary", summary.contains("尽量凑连场"))
        assertFalse("摘要不应再提组单策略：$summary", summary.contains("单场快抢"))
    }

    @Test
    fun `summary mentions preferred and excluded picks`() {
        val pref = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.EXCLUDED,
                19 to SlotPreference.PREFERRED,
                20 to SlotPreference.PREFERRED,
            ),
        )
        val summary = pref.summary()

        assertTrue("摘要要说清最优先：$summary", summary.contains("19") && summary.contains("20"))
        assertTrue("摘要要说清不抢：$summary", summary.contains("18"))
    }

    @Test
    fun `cross off changes the summary wording in block mode`() {
        val blockOn = BookingPreference.Default.copy(singleSlotMode = false, allowCrossCourt = true)
        val blockOff = BookingPreference.Default.copy(singleSlotMode = false, allowCrossCourt = false)

        assertTrue(blockOn.summary().contains("连场打包"))
        assertTrue(blockOff.summary().contains("仅同场地"))
        assertNotEquals(blockOn.summary(), blockOff.summary())
    }

    @Test
    fun `mode cross time and court summaries share the overview wording`() {
        val def = BookingPreference.Default

        assertEquals("单场逐个抢", def.modeSummary())
        assertEquals("允许跨场地连场", def.crossSummary())
        assertEquals("工作日18-21点全选｜周末8-21点全选", def.timeSummary())
        assertEquals("场地1-6全选", def.courtSummary())
        assertTrue(def.summary().contains(def.modeSummary()))
        assertTrue(def.summary().contains("工作日18-21点全选"))
        assertTrue(def.summary().contains(def.courtSummary()))

        val block = def.copy(singleSlotMode = false)
        assertEquals("连场打包", block.modeSummary())
        assertTrue(block.summary().contains(block.crossSummary()))
    }

    @Test
    fun `per-dimension summaries mention the same picks as the overview`() {
        val pref = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.EXCLUDED,
                19 to SlotPreference.PREFERRED,
                20 to SlotPreference.PREFERRED,
            ),
        )
        val overview = pref.summary()

        assertTrue("模式摘要与总览同源：$overview", overview.contains(pref.modeSummary()))
        assertTrue("时段摘要与总览同源：$overview", pref.timeSummary().contains("18点不抢"))
        assertTrue("时段摘要与总览同源：$overview", pref.timeSummary().contains("19"))
        assertTrue(overview.contains(pref.courtSummary()))
    }

    @Test
    fun `restoring default recovers single slot and cross-on behavior`() {
        var current = BookingPreference.Default.copy(singleSlotMode = false, allowCrossCourt = false)
        assertNotEquals(BookingPreference.Default, current)

        current = BookingPreference.Default

        assertEquals(BookingPreference.Default, current)
        assertTrue(current.singleSlotMode)
        assertTrue(current.allowCrossCourt)
    }
}
