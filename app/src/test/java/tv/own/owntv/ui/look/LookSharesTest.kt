package tv.own.owntv.ui.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookSharesTest {
    private val frame = 1000f / 60

    @Test
    fun `the easing starts fast and ends softly`() {
        assertEquals(0f, LookShares.ease(0f), 0f)
        assertEquals(1f, LookShares.ease(1f), 0f)
        assertTrue(LookShares.ease(0.25f) > 0.5f)
        assertTrue(LookShares.ease(0.9f) > 0.99f)
    }

    @Test
    fun `the panel of a screen comes up in a quarter of a second and does not jump after a slow moment`() {
        val panel = LookPanel()
        assertEquals("without a change it is there at once", 1f, panel.share)
        panel.begin()
        assertEquals(0f, panel.share)
        panel.step(900f)
        assertTrue("${panel.share}", panel.share in 0.3f..0.6f)
        var ms = LookShares.LONGEST_STEP_MS
        while (panel.share < 1f) {
            panel.step(frame)
            ms += frame
        }
        assertTrue("$ms", ms in 180f..260f)
    }

    @Test
    fun `the column goes from the one color to the other and never beyond`() {
        val page = 0xFF101418.toInt()
        val panel = 0xFF1C2430.toInt()
        assertEquals(page, between(page, panel, 0f))
        assertEquals(panel, between(page, panel, 1f))
        for (i in 0..20) for (shift in listOf(0, 8, 16, 24)) {
            val part = between(page, panel, i / 20f) ushr shift and 255
            assertTrue(part in (page ushr shift and 255)..(panel ushr shift and 255))
        }
    }
}
