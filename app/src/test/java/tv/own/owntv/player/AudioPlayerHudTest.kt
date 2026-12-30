package tv.own.owntv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.files.AudioDetails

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

    @Test
    fun rectangularQueueCoverFallsBackToFullDecodeWhenShortEdgeIsUndersized() {
        val target4k = 98
        val request4k = queueCoverRequestPx(target4k)
        assertEquals(200, request4k)
        // 1024x512 sampled to 128x64 at 200 px limit has short edge 64 < 98 at 4K -> falls back.
        assertTrue(needsLargerQueueCover(width = 128, height = 64, targetPx = target4k, requestedPx = request4k))
        // Square 1024x1024 sampled to 128x128 stays >= 98 -> keeps small decode.
        assertFalse(needsLargerQueueCover(width = 128, height = 128, targetPx = target4k, requestedPx = request4k))
        // 1080p target (49 px) keeps 128x64 since both edges exceed 49.
        assertFalse(needsLargerQueueCover(width = 128, height = 64, targetPx = 49, requestedPx = queueCoverRequestPx(49)))
        // Already at full COVER_PX does not loop.
        assertFalse(needsLargerQueueCover(width = 64, height = 64, targetPx = target4k, requestedPx = AudioDetails.COVER_PX))
    }
}
