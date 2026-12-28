package tv.own.owntv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StepClockTest {
    @Test
    fun `it goes there and back again`() {
        assertEquals(0f, thereAndBack(0, 700), 0f)
        assertEquals(0.5f, thereAndBack(350, 700), 0.001f)
        assertEquals(1f, thereAndBack(700, 700), 0f)
        assertEquals(0.5f, thereAndBack(1_050, 700), 0.001f)
        assertEquals(0f, thereAndBack(1_400, 700), 0f)
        assertEquals(thereAndBack(100, 700), thereAndBack(1_500, 700), 0f)
    }

    @Test
    fun `it never leaves its two ends`() {
        val day = 24 * 60 * 60_000L
        assertTrue((day..day + 100_000 step 137).all { thereAndBack(it, 40_000) in 0f..1f })
    }
}
