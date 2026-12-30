package tv.own.owntv.features.watchback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.features.groups.GroupSection

class WatchbackStateTest {

    private val now = System.currentTimeMillis()

    private fun channel(id: Long, days: Int = 7) = WatchbackChannel(
        ChannelEntity(id = id, sourceId = 1, categoryId = 1, name = "C$id", streamUrl = "http://x/$id.ts", remoteId = "$id", catchup = true, catchupDays = days), "C$id", setOf(id, id + 100),
    )

    private fun state() = WatchbackState().apply {
        tick(now)
        take(
            WatchbackList(
                listOf(WatchbackGroup(WatchbackHeading.Favorites, listOf(channel(1), channel(2, days = 2))), WatchbackGroup(WatchbackHeading.Section(GroupSection.General), listOf(channel(3)))),
                listOf(WatchbackGroup(WatchbackHeading.Section(GroupSection.OtherLanguage("de")), listOf(channel(4)))),
            ),
        )
    }

    /** A day of programs of an hour each. */
    private fun WatchbackState.read() {
        val from = dayStart()
        val list = (0 until 24).map { h -> EpgProgrammeEntity(sourceId = 1, epgChannelId = "c", startMs = from + h * HOUR, stopMs = from + (h + 1) * HOUR, title = "P$h") }
        loaded(WatchbackDay(channel!!.channel.id, from, list, isAsking = false))
    }

    @Test
    fun `opens on the first channel, and steps over the headings`() {
        val s = state()
        assertEquals(1L, s.channel?.channel?.id)
        s.step(1); s.step(1)
        assertEquals(3L, s.channel?.channel?.id)
        s.step(1)
        assertTrue(s.rows[s.row] is WatchbackRow.Others)
        // The channel on screen stays while the cursor is on the row that folds the others.
        assertEquals(3L, s.channel?.channel?.id)
        s.press(); s.step(1)
        assertEquals(4L, s.channel?.channel?.id)
        s.step(1)
        assertEquals(4L, s.channel?.channel?.id)
    }

    @Test
    fun `the arrows to the side walk through the columns, and only the last press leaves`() {
        val s = state()
        s.forward(); assertEquals(WatchbackColumn.DAYS, s.column)
        s.forward(); assertEquals("nothing is read yet", WatchbackColumn.DAYS, s.column)
        s.read()
        s.forward(); assertEquals(WatchbackColumn.PROGRAMS, s.column)
        assertTrue(s.back()); assertTrue(s.back()); assertFalse(s.back())
    }

    @Test
    fun `last night on the first channel is right, down, right and OK`() {
        val s = state()
        assertNull(s.press())
        s.step(1); s.read()
        assertNull(s.press())
        assertEquals("P14", (s.press() as WatchbackEntry.Program).programme.title) // 6 + 14 = 20:00
    }

    @Test
    fun `another channel keeps the day and the time, another day opens in the evening again`() {
        val s = state()
        s.forward(); s.step(1); s.read(); s.forward()
        s.moveTo(5)
        s.back(); s.back(); s.step(1); s.read()
        assertEquals(2L, s.channel?.channel?.id)
        assertEquals(1, s.wantedDay)
        assertEquals(5, s.index)
        s.forward(); s.step(1); s.read()
        assertEquals(2, s.wantedDay)
    }

    @Test
    fun `a channel that does not go back that far does not lose the day`() {
        val s = state()
        s.forward(); repeat(5) { s.step(1) }
        assertEquals(5, s.wantedDay)
        s.back(); s.step(1)
        assertTrue(s.isShort)
        s.step(1)
        assertFalse(s.isShort)
        assertEquals(5, s.wantedDay)
        // Going into the days of the short one is choosing its oldest day.
        s.step(-1); s.forward()
        assertEquals(s.oldestDay, s.wantedDay)
    }

    @Test
    fun `asked for from a channel it opens on what is on now, whichever version it was`() {
        val s = state()
        s.open(channel(1).channel.copy(id = 103))
        assertEquals(3L, s.channel?.channel?.id)
        assertEquals(WatchbackColumn.PROGRAMS, s.column)
        s.read()
        assertTrue(now in s.entry!!.startMs until s.entry!!.stopMs)
    }

    @Test
    fun `asked for before the list is there it finds its row later`() {
        val s = WatchbackState()
        s.open(channel(4).channel, evening = true)
        assertEquals(1, s.wantedDay)
        s.take(state().let { WatchbackList(listOf(WatchbackGroup(WatchbackHeading.Favorites, listOf(channel(1)))), listOf(WatchbackGroup(WatchbackHeading.Section(GroupSection.OtherLanguage("de")), listOf(channel(4))))) })
        assertEquals(4L, s.channel?.channel?.id)
        assertEquals("in its own place only", 1, s.rows.count { it is WatchbackRow.Channel && it.channel.channel.id == 4L })
    }

    @Test
    fun `a list that comes again keeps the channel, and one without it starts at the first`() {
        val s = state()
        s.step(1)
        s.take(WatchbackList(listOf(WatchbackGroup(WatchbackHeading.Favorites, listOf(channel(3), channel(2)))), emptyList()))
        assertEquals(2L, s.channel?.channel?.id)
        s.take(WatchbackList(listOf(WatchbackGroup(WatchbackHeading.Favorites, listOf(channel(3)))), emptyList()))
        assertEquals(3L, s.channel?.channel?.id)
        s.take(WatchbackList(emptyList(), emptyList()))
        assertNull(s.channel)
    }

    @Test
    fun `an answer for a day that is not on screen is not used, and asking shows as not known yet`() {
        val s = state()
        s.loaded(WatchbackDay(2, s.dayStart(), emptyList(), isAsking = false))
        s.loaded(WatchbackDay(1, s.dayStart(1), emptyList(), isAsking = false))
        assertNull(s.entries)
        s.loaded(WatchbackDay(1, s.dayStart(), emptyList(), isAsking = true))
        assertNull(s.entries)
        s.loaded(WatchbackDay(1, s.dayStart(), emptyList(), isAsking = false))
        assertTrue(s.entries.orEmpty().all { it is WatchbackEntry.Time })
    }

    @Test
    fun `opened again on the same channel it does not stay where the last visit was`() {
        val s = state()
        s.forward(); s.step(1); s.read(); s.forward(); s.moveTo(3)
        s.open(channel(1).channel)
        assertEquals(0, s.wantedDay)
        s.tick(now); s.read()
        assertTrue(now in s.entry!!.startMs until s.entry!!.stopMs)
        s.open(channel(1).channel, evening = true)
        s.tick(now); s.read()
        assertEquals("P14", (s.entry as WatchbackEntry.Program).programme.title)
        s.open(channel(1).channel, atMs = s.dayStart(1) + 9 * HOUR)
        s.read()
        assertEquals("P9", (s.entry as WatchbackEntry.Program).programme.title)
    }

    @Test
    fun `more of the guide moves the cursor to the evening until the user is among the programs`() {
        val s = state()
        s.forward(); s.step(1)
        val from = s.dayStart()
        fun hours(range: IntRange) = range.map { h -> EpgProgrammeEntity(sourceId = 1, epgChannelId = "c", startMs = from + h * HOUR, stopMs = from + (h + 1) * HOUR, title = "P$h") }
        s.loaded(WatchbackDay(1, from, hours(17..23), isAsking = true))
        assertEquals("P17", (s.entry as WatchbackEntry.Program).programme.title)
        s.loaded(WatchbackDay(1, from, hours(0..23), isAsking = false))
        assertEquals("P14", (s.entry as WatchbackEntry.Program).programme.title)
        s.forward()
        s.loaded(WatchbackDay(1, from, hours(3..23), isAsking = false))
        assertEquals("P14", (s.entry as WatchbackEntry.Program).programme.title)
    }

    @Test
    fun `folding the other languages keeps the cursor on that row`() {
        val s = state()
        s.step(1); s.step(1); s.step(1); s.press(); s.step(1); s.step(-1)
        assertEquals(4L, s.channel?.channel?.id)
        s.press()
        assertTrue(s.rows[s.row] is WatchbackRow.Others)
        assertEquals(3L, s.channel?.channel?.id)
    }

    @Test
    fun `a jump up passes a heading`() {
        val s = state()
        s.moveTo(4)
        assertEquals(3L, s.channel?.channel?.id)
        s.moveTo(3)
        assertEquals(2L, s.channel?.channel?.id)
        s.moveTo(0)
        assertEquals(1L, s.channel?.channel?.id)
    }

    @Test
    fun `the next viewer finds nothing of the last one`() {
        val s = state()
        s.open(channel(9).channel); s.read()
        s.forget()
        assertNull(s.channel); assertNull(s.entries); assertFalse(s.isRead)
        s.take(WatchbackList(listOf(WatchbackGroup(WatchbackHeading.Favorites, listOf(channel(3)))), emptyList()))
        assertEquals(listOf(3L), s.rows.filterIsInstance<WatchbackRow.Channel>().map { it.channel.channel.id })
    }

    private companion object { const val HOUR = 3_600_000L }
}
