package cn.edu.swun.badminton.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionsStoreTest {

    private fun session(
        id: String,
        start: String = "18:00:00",
        status: String = "AVAILABLE",
        field: VenueField = VenueFields.field1to6,
    ) = VenueSession(
        id = id,
        openDate = "2026-12-09",
        startTime = start,
        endTime = "19:00:00",
        placeName = "01号羽毛球场地",
        status = status,
        bookOrder = 0,
        maxOrders = 1,
        fieldId = field.id,
        fieldName = field.name,
    )

    @Test
    fun `a late old response does not overwrite a newer snapshot`() {
        val store = SessionsStore()
        assertTrue(store.publish(2, VenueFields.field1to6, listOf(session("new")), 200L))
        assertFalse(store.publish(1, VenueFields.field1to6, listOf(session("old")), 100L))

        assertEquals(listOf("new"), store.allSessions().map { it.id })
        assertEquals(2L, store.latestSequence())
        assertEquals(200L, store.latestQueriedAt())
    }

    @Test
    fun `fields keep their own snapshots`() {
        val store = SessionsStore()
        store.publish(1, VenueFields.field1to6, listOf(session("a")), 100L)
        store.publish(2, VenueFields.field7to10, listOf(session("b", field = VenueFields.field7to10)), 200L)

        assertEquals(2, store.snapshots().size)
        assertEquals(setOf("a", "b"), store.allSessions().map { it.id }.toSet())
    }

    @Test
    fun `rejected sequence is ignored per field`() {
        val store = SessionsStore()
        store.publish(5, VenueFields.field1to6, listOf(session("a")), 100L)
        assertFalse(store.publish(5, VenueFields.field1to6, listOf(session("b")), 200L))
        assertEquals(listOf("a"), store.allSessions().map { it.id })
    }

    @Test
    fun `available sessions only keep in-window bookable ones`() {
        val store = SessionsStore()
        store.publish(
            1,
            VenueFields.field1to6,
            listOf(
                session("day", start = "10:00:00"),
                session("evening", start = "18:00:00"),
                session("full", start = "19:00:00", status = "FULLY_BOOKED"),
            ),
            100L,
        )

        assertEquals(listOf("evening"), store.availableSessions().map { it.id })
    }
}
