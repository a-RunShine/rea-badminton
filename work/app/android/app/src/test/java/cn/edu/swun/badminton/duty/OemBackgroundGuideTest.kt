package cn.edu.swun.badminton.duty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OemBackgroundGuideTest {

    @Test
    fun `brands are detected from manufacturer and brand strings`() {
        assertEquals(PhoneBrand.XIAOMI, OemBackgroundGuide.detect("Xiaomi", "Redmi"))
        assertEquals(PhoneBrand.XIAOMI, OemBackgroundGuide.detect("POCO", "POCO"))
        assertEquals(PhoneBrand.HUAWEI, OemBackgroundGuide.detect("HUAWEI", "HONOR"))
        assertEquals(PhoneBrand.OPPO, OemBackgroundGuide.detect("OPPO", "realme"))
        assertEquals(PhoneBrand.OPPO, OemBackgroundGuide.detect("OnePlus", "OnePlus"))
        assertEquals(PhoneBrand.VIVO, OemBackgroundGuide.detect("vivo", "iQOO"))
        assertEquals(PhoneBrand.SAMSUNG, OemBackgroundGuide.detect("samsung", "samsung"))
        assertEquals(PhoneBrand.OTHER, OemBackgroundGuide.detect("Google", "Pixel"))
    }

    @Test
    fun `every brand has concrete steps`() {
        PhoneBrand.entries.forEach { brand ->
            val steps = OemBackgroundGuide.steps(brand)
            assertTrue("$brand should have steps", steps.size >= 2)
            assertTrue(steps.all { it.isNotBlank() })
        }
    }

    @Test
    fun `xiaomi steps mention autostart and battery policy`() {
        val steps = OemBackgroundGuide.steps(PhoneBrand.XIAOMI).joinToString(" ")

        assertTrue(steps.contains("自启动"))
        assertTrue(steps.contains("省电策略"))
    }
}
