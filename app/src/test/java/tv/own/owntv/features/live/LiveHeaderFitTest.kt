package tv.own.owntv.features.live

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveHeaderFitTest {

    @Test
    fun `the header writes everything out up to the clock`() {
        val all = LiveHeaderFit(sortLabel = true, count = true, guideLabel = true)
        assertEquals(all, LiveHeaderFit.of(1074f, searching = false))
        assertEquals(all, LiveHeaderFit.of(1074f, searching = false, textScale = 1.2f))
        assertEquals(all, LiveHeaderFit.of(1074f, searching = true))
    }

    @Test
    fun `beside the bar of what plays the order and the count give way`() {
        assertEquals(LiveHeaderFit(sortLabel = false, count = false, guideLabel = true), LiveHeaderFit.of(781f, searching = false))
        assertEquals(LiveHeaderFit(sortLabel = false, count = false, guideLabel = true), LiveHeaderFit.of(740f, searching = false, textScale = 1.4f))
    }

    @Test
    fun `with the least room only the icons stay`() {
        assertEquals(LiveHeaderFit(sortLabel = false, count = false, guideLabel = false), LiveHeaderFit.of(450f, searching = false))
        // The count is not there in a search, so it takes nothing from the rest.
        assertEquals(LiveHeaderFit(sortLabel = false, count = true, guideLabel = false), LiveHeaderFit.of(781f, searching = true))
    }
}
