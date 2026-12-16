package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockPickerTest {

    private fun session(
        start: String,
        place: String = "01号羽毛球场地",
        id: String = "$start-$place",
        date: String = "2026-12-09",
        status: String = "AVAILABLE",
        bookOrder: Int = 0,
        maxOrders: Int = 1,
        field: VenueField = VenueFields.field1to6,
    ) = VenueSession(
        id = id,
        openDate = date,
        startTime = "$start:00",
        endTime = "${start.toInt() + 1}:00:00",
        placeName = place,
        status = status,
        bookOrder = bookOrder,
        maxOrders = maxOrders,
        fieldId = field.id,
        fieldName = field.name,
    )

    private val blockMode = BookingPreference.Default.copy(singleSlotMode = false)

    @Test
    fun `longest block comes first`() {
        val sessions = listOf(session("18"), session("19"), session("20"), session("21"))

        val first = BlockPicker.pick(sessions, "2026-12-09", maxSessions = 3, preference = blockMode)

        assertEquals(listOf("18:00", "19:00", "20:00"), first!!.map { it.startTime.take(5) })
    }

    @Test
    fun `two sessions prefer no gap then earlier start`() {
        val sessions = listOf(session("18"), session("19"), session("20"), session("21"))

        val blocks = BlockPicker.candidates(sessions, "2026-12-09", maxSessions = 2, preference = blockMode)
        val firstTwo = blocks.first { it.size == 2 }

        assertEquals(listOf("18:00", "19:00"), firstTwo.map { it.startTime.take(5) })

        val contiguousLate = blocks.indexOfFirst {
            it.map { s -> s.startTime.take(5) }.toSet() == setOf("19:00", "20:00")
        }
        val gappedEarly = blocks.indexOfFirst {
            it.map { s -> s.startTime.take(5) }.toSet() == setOf("18:00", "20:00")
        }
        assertTrue(contiguousLate in 0 until gappedEarly)
    }

    @Test
    fun `same hour on two courts never mixes into one order`() {
        val sessions = listOf(
            session("18", place = "01号羽毛球场地", id = "court-1"),
            session("18", place = "02号羽毛球场地", id = "court-2"),
        )

        val blocks = BlockPicker.candidates(sessions, "2026-12-09", maxSessions = 3)

        assertTrue(blocks.isNotEmpty())
        assertTrue(blocks.all { block -> block.map { it.startMinutes }.toSet().size == block.size })
        assertEquals(1, blocks.maxOf { it.size })
    }

    @Test
    fun `window is 18 inclusive to 21 exclusive`() {
        val sessions = listOf(session("17"), session("18"), session("20"), session("21"))

        val blocks = BlockPicker.candidates(sessions, "2026-12-09", maxSessions = 3)
        val starts = blocks.flatten().map { it.startTime.take(5) }.toSet()

        assertEquals(setOf("18:00", "20:00"), starts)
    }

    @Test
    fun `full sessions and other dates are not candidates`() {
        val sessions = listOf(
            session("18", id = "ok"),
            session("19", id = "full", status = "FULLY_BOOKED"),
            session("20", id = "other-day", date = "2026-12-10"),
        )

        val picked = BlockPicker.pick(sessions, "2026-12-09", maxSessions = 3)!!

        assertEquals(listOf("ok"), picked.map { it.id })
    }

    @Test
    fun `booked and failed sessions are excluded`() {
        val sessions = listOf(session("18", id = "a"), session("19", id = "b"), session("20", id = "c"))

        val picked = BlockPicker.pick(
            sessions = sessions,
            date = "2026-12-09",
            maxSessions = 3,
            preference = blockMode,
            excludedSessionIds = setOf("b"),
        )!!

        assertEquals(listOf("a", "c"), picked.map { it.id })
    }

    @Test
    fun `one order never mixes two fields`() {
        val sessions = listOf(
            session("18", id = "a", field = VenueFields.field1to6),
            session("19", id = "b", field = VenueFields.field7to10),
        )

        val blocks = BlockPicker.candidates(sessions, "2026-12-09", maxSessions = 3)

        assertTrue(blocks.all { it.map { s -> s.fieldId }.toSet().size == 1 })
        assertEquals(1, blocks.maxOf { it.size })
    }

    @Test
    fun `each size has a fallback candidate and tried blocks are skipped`() {
        val sessions = listOf(session("18"), session("19"), session("20"))
        val candidates = BlockPicker.candidates(sessions, "2026-12-09", maxSessions = 3, preference = blockMode)

        assertTrue(candidates.any { it.size == 3 })
        assertTrue(candidates.any { it.size == 2 })
        assertTrue(candidates.any { it.size == 1 })

        val best = BlockPicker.pick(sessions, "2026-12-09", maxSessions = 3, preference = blockMode)!!
        val tried = setOf(BlockPicker.blockKey(best))
        val fallback = BlockPicker.pick(
            sessions = sessions,
            date = "2026-12-09",
            maxSessions = 3,
            preference = blockMode,
            triedBlockKeys = tried,
        )!!

        assertEquals(2, fallback.size)
    }

    @Test
    fun `no candidate when everything is booked`() {
        val sessions = listOf(session("18", id = "a"), session("19", id = "b"))

        val picked = BlockPicker.pick(
            sessions = sessions,
            date = "2026-12-09",
            maxSessions = 3,
            excludedSessionIds = setOf("a", "b"),
        )

        assertNull(picked)
    }

    @Test
    fun `single slot mode picks one session at a time and prefers uncovered hour then same court contiguous`() {
        val sessions = listOf(
            session("18", place = "02号羽毛球场地", id = "c2-18"),
            session("19", place = "01号羽毛球场地", id = "c1-19"),
            session("19", place = "02号羽毛球场地", id = "c2-19"),
            session("20", place = "01号羽毛球场地", id = "c1-20"),
        )
        val booked = listOf(SessionAnchor(startMinutes = 18 * 60, placeName = "01号羽毛球场地"))

        val picked = BlockPicker.pick(
            sessions = sessions,
            date = "2026-12-09",
            maxSessions = 3,
            preference = BookingPreference.Default,
            bookedAnchors = booked,
        )!!

        // 18 点已有 1 场，先挑还没覆盖的时段；19 点与 18 点紧挨着，且 01 号同场地最优先。
        assertEquals(listOf("c1-19"), picked.map { it.id })
    }

    @Test
    fun `single slot mode prefers cross-court contiguous over gapped hour`() {
        val sessions = listOf(
            session("19", place = "02号羽毛球场地", id = "c2-19"),
            session("20", place = "01号羽毛球场地", id = "c1-20"),
        )
        val booked = listOf(SessionAnchor(startMinutes = 18 * 60, placeName = "01号羽毛球场地"))

        val picked = BlockPicker.pick(
            sessions = sessions,
            date = "2026-12-09",
            maxSessions = 3,
            preference = BookingPreference.Default,
            bookedAnchors = booked,
        )!!

        // 01号 19 点不可订时，02号 19 点与 18 点紧挨着，排在隔开的 01号 20 点前面。
        assertEquals(listOf("c2-19"), picked.map { it.id })
    }

    @Test
    fun `single slot mode spreads pending slots across hours but still falls back to same hour when only one hour exists`() {
        val multiHour = listOf(
            session("18", place = "02号羽毛球场地", id = "c2-18"),
            session("19", place = "01号羽毛球场地", id = "c1-19"),
        )
        val pending = listOf(SessionAnchor(startMinutes = 18 * 60, placeName = "01号羽毛球场地"))

        // 多个时段可选时，避开本轮其他账号正在抢的 18 点，去抢相邻的 19 点。
        val spread = BlockPicker.pick(
            sessions = multiHour,
            date = "2026-12-09",
            maxSessions = 3,
            preference = BookingPreference.Default,
            pendingAnchors = pending,
        )!!
        assertEquals(listOf("c1-19"), spread.map { it.id })

        // 放场第一秒只有 18 点时，仍允许其他账号抢 18 点的其他场地兜底。
        val only18 = listOf(session("18", place = "02号羽毛球场地", id = "c2-18"))
        val fallback = BlockPicker.pick(
            sessions = only18,
            date = "2026-12-09",
            maxSessions = 3,
            preference = BookingPreference.Default,
            pendingAnchors = pending,
        )!!
        assertEquals(listOf("c2-18"), fallback.map { it.id })
    }

    @Test
    fun `single slot mode still picks a second court in same hour once all available hours are covered`() {
        val sessions = listOf(
            session("18", place = "02号羽毛球场地", id = "c2-18"),
        )
        val booked = listOf(SessionAnchor(startMinutes = 18 * 60, placeName = "01号羽毛球场地"))

        val picked = BlockPicker.pick(
            sessions = sessions,
            date = "2026-12-09",
            maxSessions = 3,
            preference = BookingPreference.Default,
            bookedAnchors = booked,
        )!!

        assertEquals(listOf("c2-18"), picked.map { it.id })
    }

    @Test
    fun `single slot adjacency uses actual session start and end times`() {
        val anchor = SessionAnchor(
            startMinutes = 18 * 60,
            endMinutes = 19 * 60 + 30,
            placeName = "01号羽毛球场地",
        )
        val adjacent = session("19", place = "01号羽毛球场地", id = "c1-1930").copy(
            startTime = "19:30:00",
            endTime = "20:30:00",
        )
        val nonAdjacent = session("19", place = "01号羽毛球场地", id = "c1-1900").copy(
            startTime = "19:00:00",
            endTime = "20:00:00",
        )

        val picked = BlockPicker.pick(
            sessions = listOf(nonAdjacent, adjacent),
            date = "2026-12-09",
            maxSessions = 3,
            preference = BookingPreference.Default,
            bookedAnchors = listOf(anchor),
        )!!

        // 18:00-19:30 后面紧挨着的是 19:30-20:30，而不是 19:00-20:00。
        assertEquals(listOf("c1-1930"), picked.map { it.id })
    }
}
