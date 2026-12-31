package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity

class GuideGridStateTest {
    private val min = 60_000L
    private val h = 60 * min

    // 21:14 on the day that starts at 0. The time line for now starts at 20:30.
    private val now = 21 * h + 14 * min
    private val home = 20 * h + 30 * min
    private val windowStart = -3 * h
    private val windowEnd = 48 * h
    private val fits = 4 * h

    private fun prog(start: Long, stop: Long) =
        EpgProgrammeEntity(id = start / min, sourceId = 1, epgChannelId = "c", startMs = start, stopMs = stop, title = "P")

    private fun channel(id: Long) = ChannelEntity(id = id, sourceId = 1, name = "C$id", streamUrl = "http://x/$id.ts", remoteId = "$id")

    private val hourly = (windowStart / h until windowEnd / h).map { prog(it * h, (it + 1) * h) }
    private val list = (1L..30L).map(::channel)

    private fun state(channels: List<ChannelEntity> = list, visible: Int = 10) =
        GuideGridState().apply { update("a", channels, visible, fits, windowStart, windowEnd, now) }

    private fun GuideGridState.reload(channels: List<ChannelEntity>, list: String = "a", at: Long = now) =
        update(list, channels, 10, fits, windowStart, windowEnd, at)

    @Test
    fun `opens on now, with the half hour before it`() {
        val s = state()
        assertEquals(home, s.viewStart)
        assertEquals(now, s.cursor)
        assertTrue(s.onNow)
    }

    @Test
    fun `the time line for now moves on with the clock, another time stays`() {
        val s = state()
        val later = now + 20 * min
        s.reload(list, at = later)
        assertEquals(later, s.cursor)
        assertEquals(21 * h, s.viewStart)
        s.later(hourly, later)
        val at = s.cursor
        s.reload(list, at = later + h)
        assertEquals(at, s.cursor)
    }

    @Test
    fun `later goes programme by programme and moves the time line in half hours`() {
        val s = state()
        s.later(hourly, now)
        assertEquals(22 * h, s.cursor)
        assertEquals(home, s.viewStart)
        s.later(hourly, now)
        s.later(hourly, now)
        s.later(hourly, now)
        assertEquals(25 * h, s.cursor)
        assertEquals(21 * h + 30 * min, s.viewStart)
        assertFalse(s.onNow)
    }

    @Test
    fun `later stops at the end of the guide`() {
        val s = state()
        repeat(80) { s.later(hourly, now) }
        val end = s.cursor
        assertEquals(47 * h, end)
        s.later(hourly, now)
        assertEquals(end, s.cursor)
        // Half an hour of it stays free at the edge, enough to read what it is.
        assertEquals(43 * h + 30 * min, s.viewStart)
    }

    @Test
    fun `earlier from later comes back to now and then leaves`() {
        val s = state()
        repeat(5) { s.later(hourly, now) }
        repeat(5) { assertTrue(s.earlier(hourly, now)) }
        assertTrue(s.onNow)
        assertEquals(now, s.cursor)
        // The one before it, 20:00 to 21:00, is on screen from 20:30.
        assertTrue(s.earlier(hourly, now))
        assertEquals(home, s.cursor)
        assertEquals(home, s.viewStart)
        assertTrue(s.leavesEarlier(hourly, now))
        assertFalse(s.earlier(hourly, now))
        assertEquals(home, s.cursor)
    }

    @Test
    fun `a row with nothing on leaves at once`() {
        assertTrue(state().leavesEarlier(emptyList(), now))
    }

    @Test
    fun `a row with nothing on can be crossed`() {
        val s = state()
        s.later(emptyList(), now)
        assertEquals(now + HALF_HOUR_MS, s.cursor)
    }

    @Test
    fun `the way back through nothing ends at now`() {
        val s = state()
        repeat(4) { s.later(emptyList(), now) }
        repeat(4) { assertTrue(s.earlier(emptyList(), now)) }
        assertTrue(s.onNow)
        assertFalse(s.earlier(emptyList(), now))
    }

    @Test
    fun `a finger moves the time line in half hours`() {
        val s = state()
        s.scrollTime(4, now)
        assertEquals(home + 2 * h, s.viewStart)
        assertEquals(home + 2 * h, s.cursor)
        assertFalse(s.onNow)
        s.scrollTime(-200, now)
        assertEquals(windowStart, s.viewStart)
    }

    @Test
    fun `from the past it goes back freely to the start of the guide`() {
        val s = state()
        s.showTime(10 * h + 20 * min)
        assertEquals(9 * h + 30 * min, s.viewStart)
        var steps = 0
        while (s.earlier(hourly, now)) steps++
        assertEquals(13, steps)
        assertEquals(windowStart, s.cursor)
        assertEquals(windowStart, s.viewStart)
    }

    @Test
    fun `a long programme that began before the time line does not drag it back`() {
        val s = state()
        val progs = listOf(prog(2 * h, 21 * h), prog(21 * h, 22 * h))
        assertTrue(s.earlier(progs, now))
        assertEquals(home, s.viewStart)
        assertEquals(home, s.cursor)
        assertFalse(s.earlier(progs, now))
    }

    @Test
    fun `rows move only when the cursor reaches an edge`() {
        val s = state()
        repeat(9) { s.step(+1) }
        assertEquals(0, s.firstRow)
        s.step(+1)
        assertEquals(1, s.firstRow)
        repeat(9) { s.step(-1) }
        assertEquals(1, s.firstRow)
        s.step(-1)
        assertEquals(0, s.firstRow)
        assertFalse(s.step(-1))
    }

    @Test
    fun `the last row can be reached and nothing after it`() {
        val s = state()
        s.moveTo(29)
        assertEquals(20, s.firstRow)
        assertFalse(s.step(+1))
        assertEquals(29, s.row)
    }

    @Test
    fun `a reload keeps the channel under the cursor`() {
        val s = state()
        s.moveTo(12)
        s.reload(list.drop(3))
        assertEquals(13L, s.channel?.id)
        assertEquals(9, s.row)
    }

    @Test
    fun `a channel that is gone hands the cursor to the one in its place`() {
        val s = state()
        s.moveTo(12)
        s.reload(list.filterNot { it.id == 13L })
        assertEquals(14L, s.channel?.id)
        s.moveTo(28)
        s.reload(list.take(4))
        assertEquals(4L, s.channel?.id)
        assertEquals(0, s.firstRow)
        s.reload(emptyList())
        assertNull(s.channel)
        s.reload(list)
        assertEquals(1L, s.channel?.id)
    }

    @Test
    fun `another list starts at the top and at now`() {
        val s = state()
        s.moveTo(12)
        s.showTime(5 * h)
        s.reload(list, list = "b")
        assertEquals(0, s.row)
        assertTrue(s.onNow)
    }

    @Test
    fun `what a search finds starts at the top, at the time on screen`() {
        val s = state()
        s.moveTo(12)
        s.showTime(5 * h)
        fun search(query: String, found: List<ChannelEntity>) = s.update("a", found, 10, fits, windowStart, windowEnd, now, query)
        search("c", list.drop(2))
        assertEquals(0, s.row)
        assertEquals(0, s.firstRow)
        assertEquals(5 * h, s.cursor)
        s.moveTo(4)
        // The same search read again keeps its place, and so does the channel when the search is cleared.
        search("c", list.drop(1))
        assertEquals(7L, s.channel?.id)
        search("", list)
        assertEquals(7L, s.channel?.id)
    }

    @Test
    fun `scrolling with a wheel takes the cursor along`() {
        val s = state()
        s.scrollRows(5)
        assertEquals(5, s.firstRow)
        assertEquals(5, s.row)
        s.scrollRows(100)
        assertEquals(20, s.firstRow)
        s.scrollRows(-1)
        assertEquals(20, s.row)
    }

    @Test
    fun `a pointer first selects and then acts`() {
        val s = state()
        assertFalse(s.point(3, 22 * h + 5 * min, hourly, now))
        assertEquals(3, s.row)
        assertTrue(s.point(3, 22 * h + 40 * min, hourly, now))
        assertFalse(s.point(4, null, hourly, now))
        assertTrue(s.point(4, null, hourly, now))
        assertFalse(s.point(99, null, hourly, now))
        s.point(4, 21 * h + 50 * min, hourly, now)
        assertTrue(s.onNow)
    }

    @Test
    fun `the programme under the cursor follows the row, the time and what is loaded`() {
        val s = state()
        assertNull(s.programme)
        s.loaded(2, hourly)
        assertNull(s.programme)
        s.loaded(1, hourly)
        assertEquals(21 * h, s.programme?.startMs)
        s.later(hourly, now)
        assertEquals(22 * h, s.programme?.startMs)
        s.step(+1)
        assertEquals(22 * h, s.programme?.startMs)
        s.step(+1)
        assertNull(s.programme)
        s.reload(emptyList())
        assertNull(s.programme)
    }

    @Test
    fun `only whole rows are counted`() {
        assertEquals(10, rowsThatFit(720f, 64f, 4f))
        assertEquals(9, rowsThatFit(628f, 64f, 4f))
        assertEquals(10, rowsThatFit(676f, 64f, 4f))
        assertEquals(9, rowsThatFit(675f - 1f, 64f, 4f))
        assertEquals(1, rowsThatFit(10f, 64f, 4f))
    }

    @Test
    fun `the time line moves no further than needed`() {
        assertEquals(home, viewShowing(home + fits - HALF_HOUR_MS, home, fits))
        assertEquals(home + HALF_HOUR_MS, viewShowing(home + fits - HALF_HOUR_MS + min, home, fits))
        assertEquals(19 * h, viewShowing(19 * h + 10 * min, home, fits))
    }

    @Test
    fun `loaded rows retain a bidirectional buffer around the viewport while pruning distant rows`() {
        val s = state((1L..40L).map(::channel))
        // Scroll down so firstRow = 10, visibleRows = 10 (visible channels 11..20, buffer 7..24).
        s.scrollRows(10)
        assertEquals(10, s.firstRow)
        for (id in 1L..35L) s.loaded(id, hourly)
        // Rows just above (7..10) and visible (11..20) and just below (21..24) stay cached; far rows (1..6) were pruned.
        assertNull(s.programmesOfChannel(1L))
        assertNull(s.programmesOfChannel(6L))
        assertEquals(hourly, s.programmesOfChannel(7L))
        assertEquals(hourly, s.programmesOfChannel(10L))
        assertEquals(hourly, s.programmesOfChannel(15L))
        assertEquals(hourly, s.programmesOfChannel(24L))
    }
}
