package tv.own.owntv.features.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.theme.UiZoom

class WizardFitTest {
    private fun designHeight(heightPx: Int, dpi: Int, zoom: Int): Float {
        val density = WizardFit.density(dpi / 160f * UiZoom.factor(zoom), heightPx)
        return heightPx / density * 1.8f
    }

    @Test
    fun `a short car screen at the largest zoom keeps the least height`() {
        assertEquals(864f, designHeight(720, 160, 150), 0.5f)
        assertEquals(640f, designHeight(720, 240, 150), 0.5f)
        assertEquals(640f, designHeight(720, 320, 150), 0.5f)
    }

    @Test
    fun `a TV is drawn exactly as its zoom says`() {
        assertEquals(1080f, designHeight(1080, 320, 90), 0.5f)
        assertEquals(1080f, designHeight(2160, 640, 90), 0.5f)
        assertEquals(648f, designHeight(1080, 320, 150), 0.5f)
        assertEquals(1f, WizardFit.roominess(1080f), 0f)
    }

    @Test
    fun `the shortest page keeps room for a row between the title and the buttons`() {
        assertEquals(0f, WizardFit.roominess(640f), 0f)
        // Top 20, bottom 64, buttons 8 + 62; title 78 and one line of text 4 + 53 + 14, both at 140 %.
        val scrolling = 640 - (20 + 64) - (8 + 62) - 78
        assertTrue(scrolling - (4 + 53 + 14) >= 110) // a row of 78 at 140 %
    }

    @Test
    fun `the step column is left out where it would squeeze the rows`() {
        assertTrue(WizardFit.showsColumn(1920f))
        assertFalse(WizardFit.showsColumn(1138f)) // a TV at the largest zoom
    }

    @Test
    fun `the zoom step stops where the wizard stops growing`() {
        assertEquals(100, WizardFit.maxZoom(2f, 720))
        assertEquals(135, WizardFit.maxZoom(1.5f, 720))
        assertEquals(150, WizardFit.maxZoom(1f, 720))
        assertEquals(150, WizardFit.maxZoom(2f, 1080))
        assertEquals(150, WizardFit.maxZoom(4f, 2160))
    }
}
