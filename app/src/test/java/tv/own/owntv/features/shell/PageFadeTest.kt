package tv.own.owntv.features.shell

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageFadeTest {
    private val screen = Size(1920f, 1080f)
    private val pane = IntRect(1200, 100, 1840, 460)
    private val row = Rect(300f, 500f, 1000f, 580f)

    /** Every frame comes [frameMs] after the one before it, and [seen] looks at what that one starts with. */
    private class Frames(private val frameMs: Long, private val seen: () -> Unit = {}) : MonotonicFrameClock {
        var count = 0
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            seen()
            return onFrame(++count * frameMs * 1_000_000L)
        }
    }

    private fun PageFade.seen(frameMs: Long): List<Float> {
        val open = mutableListOf<Float>()
        runBlocking { withContext(Frames(frameMs) { open += this@seen.open }) { play(PageFade.GOES_MS, PageFade.COMES_MS) } }
        return open
    }

    @Test
    fun `the video grows from its pane to the whole screen`() {
        val place = Rect(1200f, 100f, 1840f, 460f)
        assertEquals(place, PageFade.grown(place, screen, 0f))
        assertEquals(Rect(0f, 0f, 1920f, 1080f), PageFade.grown(place, screen, 1f))
        val half = PageFade.grown(place, screen, 0.5f)
        assertTrue(half.left < place.left && half.top < place.top && half.right > place.right && half.bottom > place.bottom)
    }

    @Test
    fun `the page around the video is solid while it moves and gone at the end`() {
        assertEquals(1f, PageFade.edge(0f), 0f)
        assertEquals(1f, PageFade.edge(0.5f), 0f)
        assertEquals(0f, PageFade.edge(1f), 0f)
    }

    @Test
    fun `what stands on the page is gone while the page itself still covers the player`() {
        assertEquals(0f, PageFade.words(0.5f), 0f)
        assertEquals(1f, PageFade.cover(0.5f), 0f)
        assertEquals(0f, PageFade.cover(1f), 0f)
    }

    @Test
    fun `also a slow television shows the movement`() {
        for (frameMs in listOf(16L, 50L, 100L)) {
            val fade = PageFade()
            fade.leave(pane)
            val between = fade.seen(frameMs).filter { it > 0.02f && it < 0.95f }.distinct()
            assertTrue("$frameMs ms: $between", between.size >= 5)
            assertEquals(between.sorted(), between)
            assertEquals(1f, fade.open, 0f)
            assertNull(fade.goes)
        }
    }

    @Test
    fun `without animations the page is away at once, and back at once`() {
        val fade = PageFade()
        val frames = Frames(16)
        fade.leave(null, row)
        runBlocking { withContext(frames) { fade.play(0, 0) } }
        assertEquals(1f, fade.open, 0f)
        fade.comeBack(null)
        runBlocking { withContext(frames) { fade.play(0, 0) } }
        assertEquals(0f, fade.open, 0f)
        assertEquals(0f, fade.sheet, 0f)
        assertNull(fade.goes)
        assertEquals(0, frames.count)
    }

    @Test
    fun `a video that goes on needs no item to grow from`() {
        val fade = PageFade()
        fade.leave(pane, row, pane)
        assertEquals(pane, fade.hole)
        assertNull(fade.from)
        assertNull(fade.pane)
    }

    @Test
    fun `back halfway goes the way it came, from where it is`() = runBlocking {
        val fade = PageFade()
        fade.leave(null, row, pane)
        val out = launch(Frames(16)) { fade.play(PageFade.GOES_MS, PageFade.COMES_MS) }
        while (fade.open < 0.4f) yield()
        out.cancel()
        out.join()
        val open = fade.open
        val turns = fade.turns
        fade.comeBack(null)
        assertEquals(open, fade.open, 0f)
        assertEquals(row, fade.from)
        assertEquals(pane, fade.pane)
        assertEquals(turns + 1, fade.turns)
        assertTrue(fade.seen(16).all { it <= open })
        assertEquals(0f, fade.open, 0f)
    }

    @Test
    fun `after a whole film the page only fades in, and can be seen at once`() {
        val fade = PageFade()
        fade.leave(null, row, pane)
        fade.seen(16)
        fade.comeBack(null)
        assertNull(fade.from)
        assertEquals(1f, fade.open, 0f)
        assertEquals(0f, fade.backdrop, 0f)
        runBlocking {
            val back = launch(Frames(16)) { fade.play(PageFade.GOES_MS, PageFade.COMES_MS) }
            while (fade.open == 1f) yield()
            assertTrue(fade.words > 0f)
            assertEquals(0f, fade.backdrop, 0f)
            back.join()
        }
        assertEquals(1f, fade.words, 0f)
        assertEquals(0f, fade.backdrop, 0f)
    }

    @Test
    fun `called back halfway the cover fades off before the end`() = runBlocking {
        val fade = PageFade()
        fade.leave(null, row, pane)
        val out = launch(Frames(16)) { fade.play(PageFade.GOES_MS, PageFade.COMES_MS) }
        while (fade.open < 0.4f) yield()
        out.cancel()
        out.join()
        assertTrue(fade.backdrop > 0f)
        fade.comeBack(null)
        val seenBackdrop = mutableListOf<Float>()
        withContext(Frames(16) { seenBackdrop += fade.backdrop }) { fade.play(PageFade.GOES_MS, PageFade.COMES_MS) }
        assertTrue(seenBackdrop.first() > 0f)
        assertEquals(0f, fade.backdrop, 0f)
    }

    @Test
    fun `only an item that can be seen has a place`() {
        assertEquals(row, pressedPlace(row, screen))
        assertNull(pressedPlace(Rect.Zero, screen))
        assertNull(pressedPlace(Rect(0f, 0f, 1920f, 1080f), screen))
        assertNull(pressedPlace(Rect(300f, 1200f, 1000f, 1280f), screen))
        assertEquals(Rect(300f, 1000f, 1000f, 1080f), pressedPlace(Rect(300f, 1000f, 1000f, 1160f), screen))
    }
}
