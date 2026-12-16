package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #46 选场引擎固定排序：场数最多 → ⭐最优先命中/偏好分 → 断档少 → 开始早 → 同场地优先。
 * allowCrossCourt 只做组单过滤：关闭时同单不混装不同场地。
 */
class BlockPickerPreferenceTest {

    private fun session(
        hour: Int,
        court: Int = 1,
        id: String = "h$hour-c$court",
        date: String = "2026-12-12",
        field: VenueField = VenueFields.field1to6,
    ) = VenueSession(
        id = id,
        openDate = date,
        startTime = "%02d:00:00".format(hour),
        endTime = "%02d:00:00".format(hour + 1),
        placeName = "%02d号羽毛球场地".format(court),
        status = "AVAILABLE",
        bookOrder = 0,
        maxOrders = 1,
        fieldId = field.id,
        fieldName = field.name,
    )

    private val saturday = "2026-12-12"
    private val sunday = "2026-12-13"
    private val monday = "2026-12-14"

    @Test
    fun `weekend daytime enters candidates while weekday daytime is excluded`() {
        val weekendSessions = listOf(session(10, date = saturday), session(18, date = saturday))
        val weekendBlocks = BlockPicker.candidates(
            sessions = weekendSessions,
            date = saturday,
            maxSessions = 3,
            preference = BookingPreference.Default,
        )
        val weekendHours = weekendBlocks.flatten().map { it.startMinutes / 60 }.toSet()
        assertTrue("周六白天 10 点应进入候选，实际=$weekendHours", 10 in weekendHours)

        val weekdaySessions = listOf(session(10, date = monday), session(18, date = monday))
        val weekdayBlocks = BlockPicker.candidates(
            sessions = weekdaySessions,
            date = monday,
            maxSessions = 3,
            preference = BookingPreference.Default,
        )
        val weekdayHours = weekdayBlocks.flatten().map { it.startMinutes / 60 }.toSet()
        assertTrue("工作日白天 10 点不应进入候选，实际=$weekdayHours", 10 !in weekdayHours)
        assertTrue(18 in weekdayHours)
    }

    @Test
    fun `sunday also enables weekend hours`() {
        val sessions = listOf(session(9, date = sunday), session(18, date = sunday))
        val blocks = BlockPicker.candidates(sessions, sunday, 3, BookingPreference.Default)
        val hours = blocks.flatten().map { it.startMinutes / 60 }.toSet()
        assertTrue(9 in hours)
    }

    @Test
    fun `excluded hour never appears in any candidate`() {
        val pref = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.NORMAL,
                19 to SlotPreference.EXCLUDED,
                20 to SlotPreference.NORMAL,
            ),
        )
        val sessions = listOf(
            session(18, date = monday, id = "a"),
            session(19, date = monday, id = "b"),
            session(20, date = monday, id = "c"),
        )
        val blocks = BlockPicker.candidates(sessions, monday, 3, pref)
        val ids = blocks.flatten().map { it.id }.toSet()
        assertTrue("19 点已标不抢，不应出现，实际=$ids", "b" !in ids)
        assertTrue("a" in ids)
        assertTrue("c" in ids)
    }

    @Test
    fun `excluded court never appears in any candidate`() {
        val pref = BookingPreference.Default.copy(
            courts = (1..6).associateWith { if (it == 2) SlotPreference.EXCLUDED else SlotPreference.NORMAL },
        )
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "c1"),
            session(18, court = 2, date = monday, id = "c2"),
            session(19, court = 1, date = monday, id = "c3"),
        )
        val blocks = BlockPicker.candidates(sessions, monday, 3, pref)
        val ids = blocks.flatten().map { it.id }.toSet()
        assertTrue("2 号场已标不抢，实际=$ids", "c2" !in ids)
        assertTrue("c1" in ids)
    }

    @Test
    fun `all excluded returns empty without crashing`() {
        val pref = BookingPreference.Default.copy(
            weekdayHours = mapOf(
                18 to SlotPreference.EXCLUDED,
                19 to SlotPreference.EXCLUDED,
                20 to SlotPreference.EXCLUDED,
            ),
        )
        val sessions = listOf(session(18, date = monday), session(19, date = monday))
        val blocks = BlockPicker.candidates(sessions, monday, 3, pref)
        assertTrue(blocks.isEmpty())
        assertNull(BlockPicker.pick(sessions, monday, 3, pref))
    }

    @Test
    fun `cross court off never mixes places`() {
        val pref = BookingPreference.Default.copy(allowCrossCourt = false)
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "a"),
            session(19, court = 2, date = monday, id = "b"),
        )
        val blocks = BlockPicker.candidates(sessions, monday, 3, pref)
        assertTrue(blocks.isNotEmpty())
        assertTrue(
            "不允许跨场时不应混装不同场地，实际=${blocks.map { b -> b.map { it.id } }}",
            blocks.all { it.map { s -> s.placeName }.toSet().size == 1 },
        )
        assertEquals(1, blocks.maxOf { it.size })
    }

    @Test
    fun `cross court on allows mixing places`() {
        val pref = BookingPreference.Default.copy(singleSlotMode = false, allowCrossCourt = true)
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "a"),
            session(19, court = 2, date = monday, id = "b"),
        )
        val blocks = BlockPicker.candidates(sessions, monday, 3, pref)
        assertTrue("允许跨场时应能凑出跨场连场", blocks.any { it.size == 2 })
    }

    @Test
    fun `fixed order prefers larger block over preferred hits`() {
        val pref = BookingPreference.Default.copy(
            singleSlotMode = false,
            weekdayHours = mapOf(
                18 to SlotPreference.NORMAL,
                19 to SlotPreference.NORMAL,
                20 to SlotPreference.PREFERRED,
            ),
        )
        // 3 连场全普通 vs 含优先的组合：固定排序先比场数，3 场在前。
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "a"),
            session(19, court = 1, date = monday, id = "b"),
            session(20, court = 1, date = monday, id = "c"),
        )
        val picked = BlockPicker.pick(sessions, monday, 3, pref)!!
        assertEquals(3, picked.size)
    }

    @Test
    fun `fixed order breaks size ties by preferred hits`() {
        val pref = BookingPreference.Default.copy(
            singleSlotMode = false,
            weekdayHours = mapOf(
                18 to SlotPreference.NORMAL,
                19 to SlotPreference.PREFERRED,
                20 to SlotPreference.NORMAL,
            ),
        )
        // 两个 2 连场：18+19（含 1 个优先）vs 18+20（无优先），应选含优先的。
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "a"),
            session(19, court = 1, date = monday, id = "b"),
            session(20, court = 2, date = monday, id = "c"),
        )
        val blocks = BlockPicker.candidates(sessions, monday, 2, pref)
        val firstTwo = blocks.first { it.size == 2 }
        assertTrue("应优先含 19 点优先的组合，实际=${firstTwo.map { it.id }}", "b" in firstTwo.map { it.id })
    }

    @Test
    fun `fixed order prefers preferred court on size ties`() {
        val pref = BookingPreference.Default.copy(
            courts = (1..6).associateWith { if (it == 2) SlotPreference.PREFERRED else SlotPreference.NORMAL },
        )
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "a"),
            session(18, court = 2, date = monday, id = "b"),
        )
        val picked = BlockPicker.pick(sessions, monday, 1, pref)!!
        assertEquals(listOf("b"), picked.map { it.id })
    }

    @Test
    fun `fixed order prefers fewer gaps then earlier start`() {
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "a"),
            session(19, court = 1, date = monday, id = "b"),
            session(20, court = 1, date = monday, id = "c"),
        )
        val blocks = BlockPicker.candidates(
            sessions,
            monday,
            2,
            BookingPreference.Default.copy(singleSlotMode = false),
        )
        val firstTwo = blocks.first { it.size == 2 }
        // 18+19 与 19+20 都无断档：开始早的在前。
        assertEquals(listOf("a", "b"), firstTwo.map { it.id })
    }

    @Test
    fun `fixed order prefers same place when size and preference tie`() {
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "a"),
            session(19, court = 1, date = monday, id = "b"),
            session(19, court = 2, date = monday, id = "c"),
        )
        // 18+19 同场地 vs 18+19 跨场：同场地在前。
        val blocks = BlockPicker.candidates(
            sessions, monday, 2,
            BookingPreference.Default.copy(singleSlotMode = false, allowCrossCourt = true),
        )
        val firstTwo = blocks.first { it.size == 2 }
        assertEquals(setOf("a", "b"), firstTwo.map { it.id }.toSet())
    }

    @Test
    fun `court 7 and unrecognized names never enter candidates`() {
        val sessions = listOf(
            session(18, court = 1, date = monday, id = "c1"),
            session(18, court = 7, date = monday, id = "c7"),
            session(18, court = 1, date = monday, id = "weird").copy(placeName = "室外羽毛球场"),
        )
        val blocks = BlockPicker.candidates(sessions, monday, 3, BookingPreference.Default)
        val ids = blocks.flatten().map { it.id }.toSet()

        assertEquals("只有 1 号场应进入候选，实际=$ids", setOf("c1"), ids)
    }
}
