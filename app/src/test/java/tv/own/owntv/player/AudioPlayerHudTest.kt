package tv.own.owntv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioPlayerHudTest {

    @Test
    fun ambientProgressBarFillsFromStartEdgeInLtrAndRtl() {
        val filled = ambientProgressWidthPx(widthPx = 1920f, positionMs = 25_000L, durationMs = 100_000L)
        assertEquals(480f, filled, 0f)
        assertEquals(0f, ambientProgressStartX(1920f, filled, rtl = false), 0f)
        assertEquals(1440f, ambientProgressStartX(1920f, filled, rtl = true), 0f)
    }

    @Test
    fun ambientProgressBarRoundsToWholePixelsAndClampsBounds() {
        // 1000 * (1 / 3) = 333.333 -> 333 px, matching Modifier.fillMaxWidth(fraction).
        val third = ambientProgressWidthPx(widthPx = 1000f, positionMs = 1_000L, durationMs = 3_000L)
        assertEquals(333f, third, 0f)
        assertEquals(667f, ambientProgressStartX(1000f, third, rtl = true), 0f)

        assertEquals(0f, ambientProgressWidthPx(widthPx = 1000f, positionMs = -500L, durationMs = 3_000L), 0f)
        assertEquals(0f, ambientProgressWidthPx(widthPx = 1000f, positionMs = 1_000L, durationMs = 0L), 0f)
        assertEquals(1000f, ambientProgressWidthPx(widthPx = 1000f, positionMs = 9_000L, durationMs = 3_000L), 0f)
    }
}
