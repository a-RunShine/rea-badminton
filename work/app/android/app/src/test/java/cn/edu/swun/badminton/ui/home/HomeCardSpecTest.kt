package cn.edu.swun.badminton.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeCardSpecTest {

    @Test
    fun `four card heights match the approved prototype`() {
        assertEquals(210f, HomeCardSpec.heroHeight.value, 0.001f)
        assertEquals(123f, HomeCardSpec.dutyHeight.value, 0.001f)
        assertEquals(92.5f, HomeCardSpec.accountsHeight.value, 0.001f)
        assertEquals(198f, HomeCardSpec.resultsHeight.value, 0.001f)
    }

    @Test
    fun `hero slots add up to the hero height`() {
        val slots = HomeCardSpec.heroSlotHeights.sumOf { it.value.toDouble() }.toFloat()
        assertEquals(HomeCardSpec.heroHeight.value, slots + 38f, 0.001f)
        assertEquals(listOf(20f, 72f, 56f, 24f), HomeCardSpec.heroSlotHeights.map { it.value })
    }

    @Test
    fun `result card fits exactly three 66dp rows`() {
        assertEquals(
            HomeCardSpec.resultsHeight.value,
            HomeCardSpec.resultRowHeight.value * 3,
            0.001f,
        )
    }

    @Test
    fun `state changes only fade alpha and colour for 160ms`() {
        assertEquals(160, HomeMotion.TRANSITION_MILLIS)
    }

    @Test
    fun `card and slot heights grow with the font scale`() {
        assertEquals(315f, HomeCardSpec.scaled(HomeCardSpec.heroHeight, 1.5f).value, 0.001f)
        assertEquals(184.5f, HomeCardSpec.scaled(HomeCardSpec.dutyHeight, 1.5f).value, 0.001f)
        assertEquals(138.75f, HomeCardSpec.scaled(HomeCardSpec.accountsHeight, 1.5f).value, 0.001f)
        assertEquals(297f, HomeCardSpec.scaled(HomeCardSpec.resultsHeight, 1.5f).value, 0.001f)
        assertEquals(
            listOf(30f, 108f, 84f, 36f),
            HomeCardSpec.heroSlotHeights.map { HomeCardSpec.scaled(it, 1.5f).value },
        )
    }
}
