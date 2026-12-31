package tv.own.owntv.ui.stage

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.features.shell.components.menuPlace

class PageMotionTest {

    /** Every frame comes [frameMs] after the one before it. */
    private class Frames(private val frameMs: Long) : MonotonicFrameClock {
        var count = 0
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            return onFrame(++count * frameMs * 1_000_000L)
        }
    }

    private fun steps(ms: Int, frameMs: Long): List<Float> = runBlocking {
        buildList { withContext(Frames(frameMs)) { glide(ms) { add(it) } } }
    }

    @Test
    fun `a movement goes fast at first and ends exactly in its place`() {
        val steps = steps(PageMotion.PAGE_MS, 16)
        assertEquals(1f, steps.last(), 0f)
        assertEquals(steps.sorted(), steps)
        assertTrue(steps[steps.size / 3] > 0.6f)
        assertEquals(PageMotion.PAGE_MS / 16f, steps.size.toFloat(), 1f)
    }

    @Test
    fun `a late frame moves a page no further than two normal ones`() {
        assertEquals(steps(PageMotion.PAGE_MS, 34).take(4), steps(PageMotion.PAGE_MS, 100).take(4))
    }

    @Test
    fun `on a slow device a movement still ends soon`() {
        // From the first frame that moves to the last one.
        fun took(ms: Int, frameMs: Long) = (steps(ms, frameMs).size - 1) * frameMs
        assertEquals(300L, took(220, 50))
        assertEquals(400L, took(220, 100))
        assertEquals(500L, took(260, 100))
        assertEquals(600L, took(220, 200))
        assertEquals(1f, steps(PageMotion.PAGE_MS, 200).last(), 0f)
    }

    @Test
    fun `the first frame of a movement already moves`() = assertTrue(steps(PageMotion.PAGE_MS, 100).first() > 0f)

    @Test
    fun `without animations it is there at once`() = assertEquals(listOf(1f), steps(0, 16))

    @Test
    fun `a page can be seen from its first frame and comes from the side it lies on`() {
        val page = PageArrival(null)
        assertTrue(page.isStill)
        page.begin(direction = 1)
        assertEquals(PageMotion.START, page.alpha, 0f)
        assertEquals(1f, page.shift, 0f)
        assertFalse(page.isStill)
        runBlocking { withContext(Frames(16)) { page.play(PageMotion.PAGE_MS) } }
        assertEquals(1f, page.alpha, 0f)
        assertEquals(0f, page.shift, 0f)
        assertTrue(page.isStill)
    }

    @Test
    fun `the page before it leaves the other way and is gone first`() = runBlocking {
        val page = PageArrival(null)
        page.begin(direction = 1, leaves = true)
        // Until the new one has its rows only the old one is seen.
        assertEquals(0f, page.alpha, 0f)
        assertEquals(1f, page.oldAlpha, 0f)
        assertEquals(0f, page.oldShift, 0f)
        val frames = Frames(16)
        val play = launch(frames) { page.play(PageMotion.PAGE_MS) }
        while (page.oldAlpha > 0f) yield()
        // Hardly there yet: two titles in one place cannot be read.
        assertTrue(page.alpha < 0.5f)
        assertEquals(-PageMotion.AWAY, page.oldShift, 0.001f)
        play.join()
        assertEquals(1f, page.alpha, 0f)
        assertEquals(0f, page.shift, 0f)
    }

    @Test
    fun `a page that is nearly there leaves from where it is`() = runBlocking {
        val page = PageArrival(null)
        page.begin(direction = 1, leaves = true)
        val frames = Frames(16)
        val first = launch(frames) { page.play(PageMotion.PAGE_MS) }
        while (page.alpha < 0.5f) yield()
        first.cancel()
        first.join()
        val alpha = page.alpha
        val shift = page.shift
        page.begin(direction = -1, leaves = true)
        assertEquals(alpha, page.oldAlpha, 0f)
        assertEquals(shift, page.oldShift, 0f)
        assertEquals(0f, page.alpha, 0f)
        assertEquals(-1f, page.shift, 0f)
    }

    @Test
    fun `a video and a column are also those of the page around it`() {
        val outer = PageArrival(null)
        val inner = PageArrival(outer)
        inner.column(true)
        assertTrue(outer.hasColumn)
        inner.column(false)
        assertFalse(outer.hasColumn)
    }

    @Test
    fun `another page while one is coming goes on from there`() = runBlocking {
        val page = PageArrival(null)
        page.begin(direction = 1)
        val frames = Frames(16)
        val first = launch(frames) { page.play(PageMotion.PAGE_MS) }
        while (frames.count < 5) yield()
        first.cancel()
        first.join()
        val alpha = page.alpha
        val shift = page.shift
        assertTrue(alpha > PageMotion.START && alpha < 1f)
        page.begin(direction = -1)
        assertEquals(alpha, page.alpha, 0f)
        assertEquals(shift, page.shift, 0f)
        withContext(Frames(16)) { page.play(PageMotion.PAGE_MS) }
        assertEquals(1f, page.alpha, 0f)
        assertTrue(page.isStill)
    }

    @Test
    fun `a held key puts a page that still waits for its rows in its place`() {
        val page = PageArrival(null)
        page.begin(direction = 1, leaves = true)
        assertEquals(1f, page.oldAlpha, 0f)
        page.settle()
        assertTrue(page.isStill)
        assertEquals(1f, page.alpha, 0f)
        assertEquals(0f, page.shift, 0f)
        assertEquals(0f, page.oldAlpha, 0f)
    }

    @Test
    fun `a page inside another one waits for both`() {
        val outer = PageArrival(null)
        val inner = PageArrival(outer)
        outer.begin(direction = 1)
        assertFalse(inner.isStill)
        inner.begin(direction = -1)
        assertEquals(0f, inner.wholeShift, 0f)
    }

    /** A column that has been on screen for a while, or a page without one. */
    private fun column(isThere: Boolean, inPicture: Boolean = false) = PageColumn(inPicture).apply {
        update(PageMotion.COLUMN_MS, inPicture)
        if (isThere) enter(inPicture)
        // Never ends by itself: it goes on looking at what the pages do.
        runBlocking {
            val frames = Frames(16)
            val follow = launch(frames) { follow() }
            while (frames.count < PageMotion.OPENING_FRAMES) yield()
            yield()
            follow.cancel()
        }
    }

    private fun PageColumn.moved(isThere: Boolean, inPicture: Boolean = false) =
        runBlocking { withContext(Frames(16)) { move(isThere, inPicture) } }

    @Test
    fun `the column a screen opens with is there at once`() = assertEquals(1f, column(isThere = true).open, 0f)

    @Test
    fun `the panel stands still between two pages that both have a column`() {
        val column = column(isThere = true)
        column.leave()
        column.enter(inPicture = false)
        assertEquals(1f, column.open, 0f)
        assertEquals(1f, column.paint, 0f)
    }

    @Test
    fun `the panel slides in for a page with a column and out for one without`() {
        val column = column(isThere = false)
        assertEquals(0f, column.open, 0f)
        column.enter(inPicture = false)
        assertEquals(0f, column.open, 0f)
        column.moved(isThere = true)
        assertEquals(1f, column.open, 0f)
        column.leave()
        assertEquals(1f, column.open, 0f)
        column.moved(isThere = false)
        assertEquals(0f, column.open, 0f)
    }

    @Test
    fun `a panel on its way out turns around where it is`() = runBlocking {
        val column = column(isThere = true)
        column.leave()
        val frames = Frames(16)
        val out = launch(frames) { column.move(isThere = false, inPicture = false) }
        while (column.open >= PageMotion.START) yield()
        out.cancel()
        out.join()
        val open = column.open
        assertTrue(open > 0f && open < PageMotion.START)
        column.enter(inPicture = false)
        assertEquals(open, column.open, 0f)
        column.moved(isThere = true)
        assertEquals(1f, column.open, 0f)
    }

    @Test
    fun `what is in the column fades once, and not with the page and the panel`() {
        val section = PageArrival(null)
        // The page of a show has its own arrival inside that of the section.
        val page = PageArrival(section)
        val column = column(isThere = false)
        section.begin(direction = 1)
        column.enter(inPicture = false)
        fun visible() = page.wholeAlpha * columnFade(column.open, page.wholeAlpha)
        // Its panel is not there yet.
        assertEquals(0f, visible(), 0f)
        // The page is there already and the panel comes later, or is nearly away.
        assertEquals(0.05f, columnFade(open = 0.05f, page = 1f), 0f)
        assertEquals(1f, columnFade(open = 0f, page = 0f), 0f)
        // Between two pages with a column only the page fades.
        assertEquals(1f, columnFade(open = 1f, page = 0.5f), 0f)
    }

    @Test
    fun `the panel gives its color to the picture and takes it back`() {
        val column = column(isThere = true)
        column.moved(isThere = true, inPicture = true)
        assertEquals(0f, column.paint, 0f)
        assertEquals(1f, column.open, 0f)
        // Leaving for a page without a column shows no panel on its way out.
        column.leave()
        column.moved(isThere = false, inPicture = false)
        assertEquals(0f, column.paint, 0f)
        // The next one starts with its own color.
        column.enter(inPicture = false)
        assertEquals(1f, column.paint, 0f)
    }

    @Test
    fun `without animations the panel is there or away at once`() {
        val column = column(isThere = false)
        column.update(ms = 0, inPicture = false)
        column.enter(inPicture = false)
        assertEquals(1f, column.open, 0f)
        column.leave()
        assertEquals(0f, column.open, 0f)
    }

    @Test
    fun `places follow the menu, and the pages of the library share one`() {
        val menu = listOf(
            MainSection.SEARCH, MainSection.HOME, MainSection.LIVE_TV, MainSection.EPG, MainSection.WATCH_BACK, MainSection.MOVIES,
            MainSection.SERIES, MainSection.SPORTS, MainSection.MORE, MainSection.SETTINGS,
        ).map(::menuPlace)
        assertEquals(menu.indices.toList(), menu)
        assertEquals(menuPlace(MainSection.MORE), menuPlace(MainSection.DOWNLOADS))
        assertEquals(menuPlace(MainSection.MORE), menuPlace(MainSection.FILES))
    }
}
