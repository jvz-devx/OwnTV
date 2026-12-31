package tv.own.owntv.features.more

import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.EpisodeEntity
import tv.own.owntv.core.live.GuideSlot
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.shell.MainSection

class LibraryRulesTest {

    @Test
    fun `channels have an item of their own and posters share one under a heading`() {
        val items = (0 until 9).map { favouriteItemOf(it, channels = 2, perRow = 5) }
        assertEquals(listOf(0, 1, 3, 3, 3, 3, 3, 4, 4), items)
    }

    @Test
    fun `posters without channels have no heading above them`() {
        assertEquals(listOf(0, 0, 0, 0, 0, 1), (0 until 6).map { favouriteItemOf(it, channels = 0, perRow = 5) })
    }

    @Test
    fun `an entry that is not in the list has no item`() {
        assertEquals(-1, favouriteItemOf(-1, channels = 0, perRow = 5))
        assertEquals(-1, favouriteItemOf(-1, channels = 3, perRow = 5))
    }

    @Test
    fun `the row after one that is gone gets its focus, or the one before it at the end`() {
        val before = listOf("a", "b", "c", "d")
        assertEquals("c", heirOf(before, listOf("a", "c", "d"), "b"))
        assertEquals("d", heirOf(before, listOf("a", "d"), "b"))
        assertEquals("c", heirOf(before, listOf("a", "b", "c"), "d"))
        assertEquals("x", heirOf(before, listOf("x"), "b"))
        assertEquals("a", heirOf(emptyList(), listOf("a"), "b"))
        assertNull(heirOf(before, emptyList(), "b"))
    }

    @Test
    fun `only a show without a watched episode opens instead of playing`() {
        fun entry(type: MediaType, episode: EpisodeEntity? = null) = HistoryEntry(type, 1, "A", null, null, null, episode, 0, 0, 0)
        assertTrue(entry(MediaType.LIVE).plays)
        assertTrue(entry(MediaType.MOVIE).plays)
        assertFalse(entry(MediaType.SERIES).plays)
        assertTrue(entry(MediaType.SERIES, EpisodeEntity(id = 1, seriesId = 1, seasonNumber = 1, episodeNumber = 1, name = "B", streamUrl = "")).plays)
    }

    @Test
    fun `another tab starts at its top`() {
        val place = ListPlace<String>().apply { row = "a"; firstItem = 7; firstItemOffset = 20 }
        place.open(MediaType.MOVIE)
        assertEquals(MediaType.MOVIE, place.tab)
        assertNull(place.row)
        assertEquals(0, place.firstItem)
        assertEquals(0, place.firstItemOffset)
    }

    private fun keep(before: List<Long>, now: List<Long>, kept: Set<Long>) = keepListed(before, now, kept) { it }

    @Test
    fun `a removed favorite stays at its place`() {
        assertEquals(listOf(1L, 2L, 3L), keep(before = listOf(1, 2, 3), now = listOf(1, 3), kept = setOf(2)))
        assertEquals(listOf(1L, 2L, 3L), keep(before = listOf(1, 2, 3), now = listOf(2, 3), kept = setOf(1)))
        assertEquals(listOf(1L, 2L, 3L), keep(before = listOf(1, 2, 3), now = listOf(1, 2), kept = setOf(3)))
    }

    @Test
    fun `removing neighbors keeps their order`() {
        assertEquals(listOf(1L, 2L, 3L, 4L), keep(before = listOf(1, 2, 3, 4), now = listOf(1, 4), kept = setOf(2, 3)))
        assertEquals(listOf(1L, 2L), keep(before = listOf(1, 2), now = emptyList(), kept = setOf(1, 2)))
    }

    @Test
    fun `putting it back changes nothing on screen`() {
        assertEquals(listOf(1L, 2L, 3L), keep(before = listOf(1, 2, 3), now = listOf(1, 2, 3), kept = setOf(2)))
    }

    @Test
    fun `what left the list by itself is not kept`() {
        assertEquals(listOf(1L, 4L), keep(before = listOf(1, 2, 3), now = listOf(1, 4), kept = emptySet()))
        assertEquals(listOf(1L, 2L), keep(before = listOf(1, 2, 3), now = listOf(1), kept = setOf(2)))
    }

    @Test
    fun `the neighbor of a removed row`() {
        assertEquals("c", neighbourOf(listOf("a", "b", "c"), 1))
        assertEquals("b", neighbourOf(listOf("a", "b", "c"), 2))
        assertNull(neighbourOf(listOf("a"), 0))
    }

    @Test
    fun `downloads and files are their own sections`() {
        assertEquals(LibraryPage.DOWNLOADS, libraryPageFor(MainSection.DOWNLOADS, LibraryPage.HISTORY))
        assertEquals(LibraryPage.FILES, libraryPageFor(MainSection.FILES, LibraryPage.HISTORY))
        assertEquals(LibraryPage.HISTORY, libraryPageFor(MainSection.MORE, LibraryPage.HISTORY))
        LibraryPage.entries.forEach { assertEquals(it, libraryPageFor(it.section(), it)) }
    }

    @Test
    fun `history mixes the types by time`() {
        fun entry(type: MediaType, id: Long, at: Long) = HistoryEntry(type, id, "", null, null, null, null, at, 0L, 0L)
        val lists = HistoryLists(
            live = listOf(entry(MediaType.LIVE, 1, 50), entry(MediaType.LIVE, 2, 10)),
            movies = listOf(entry(MediaType.MOVIE, 3, 40)),
            series = listOf(entry(MediaType.SERIES, 4, 60)),
        )
        assertEquals(listOf(4L, 1L, 3L, 2L), lists.newestFirst().map { it.id })
    }

    @Test
    fun `row and cell focus modifiers are kept per key and pruned when keys leave`() {
        val rows = RowFocus(ListPlace<String>(), list = null, scope = CoroutineScope(EmptyCoroutineContext))
        val modA = rows.modifier("a")
        val cellA = rows.cellModifier("a")
        rows.modifier("b")
        rows.cellModifier("b")
        assertSame(modA, rows.modifier("a"))
        assertSame(cellA, rows.cellModifier("a"))
        assertEquals(2, rows.cachedKeyCount)

        rows.prune(setOf("a"))
        assertEquals(1, rows.cachedKeyCount)
        assertSame(modA, rows.modifier("a"))
        assertTrue(rows.modifier("b") !== rows.modifier("a"))
    }

    @Test
    fun `mergeFavouriteOnNow clears ended programmes on current channels while keeping retained removed rows`() {
        fun slot(id: Long, title: String) = GuideSlot(
            now = EpgProgrammeEntity(id = id, sourceId = 1L, epgChannelId = "epg-$id", startMs = 0L, stopMs = 1_000L, title = title),
            next = null,
        )
        val previous = mapOf(1L to slot(1L, "Ended"), 2L to slot(2L, "Removed"), 3L to slot(3L, "Old"))
        val fresh = mapOf(3L to slot(3L, "New"))

        val merged = mergeFavouriteOnNow(previous, fresh, retainedRemovedLiveIds = setOf(2L))
        assertNull("ended programme on current channel must clear", merged[1L])
        assertEquals("Removed", merged[2L]?.now?.title)
        assertEquals("New", merged[3L]?.now?.title)

        // When no channels are retained as removed, returns fresh directly.
        assertSame(fresh, mergeFavouriteOnNow(previous, fresh, retainedRemovedLiveIds = emptySet()))
    }

    @Test
    fun `history key index follows entry order even when maps compare equal`() {
        val a = HistoryEntry(MediaType.MOVIE, 1L, "Alpha", null, null, 2020, null, 100L, 0L, 0L)
        val b = HistoryEntry(MediaType.MOVIE, 2L, "Beta", null, null, 2021, null, 100L, 0L, 0L)
        val ab = historyKeyIndex(listOf(a, b))
        val ba = historyKeyIndex(listOf(b, a))

        assertEquals(ab.byKey, ba.byKey)
        assertEquals(listOf(rowKey(a), rowKey(b)), ab.keys)
        assertEquals(listOf(rowKey(b), rowKey(a)), ba.keys)
        assertFalse(ab == ba)
        assertEquals(a, ba.byKey[rowKey(a)])
        assertEquals(b, ba.byKey[rowKey(b)])
    }

    @Test
    fun `pending enter waits for loaded data, falls back on loaded empty, and cancels on user navigation`() {
        val place = ListPlace<String>().apply { row = "row-20" }
        val rows = RowFocus(place, list = null, scope = CoroutineScope(EmptyCoroutineContext))
        var fallbackCalls = 0
        val toTabs = { fallbackCalls++; true }

        // Pending (not loaded yet): arm pending enter instead of falling back to tabs.
        assertTrue(rows.enter(emptyList(), loaded = false, otherwise = toTabs))
        assertTrue(rows.hasPendingEnter)
        assertEquals(0, fallbackCalls)

        // Still not loaded: consumePendingEnter is a no-op.
        assertFalse(rows.consumePendingEnter(emptyList(), loaded = false, fallback = toTabs))
        assertEquals(0, fallbackCalls)

        // Loaded and truly empty: consumePendingEnter invokes the tab fallback once.
        assertTrue(rows.consumePendingEnter(emptyList(), loaded = true, fallback = toTabs))
        assertFalse(rows.hasPendingEnter)
        assertEquals(1, fallbackCalls)

        // Pending enter cancelled by user navigation before data arrives: never steals focus later.
        assertTrue(rows.enter(emptyList(), loaded = false, otherwise = toTabs))
        assertTrue(rows.hasPendingEnter)
        place.cancelPendingEnter()
        assertFalse(rows.hasPendingEnter)
        assertFalse(rows.consumePendingEnter(listOf("row-1", "row-20"), loaded = true, fallback = toTabs))
        assertEquals(1, fallbackCalls)

        // Pending enter cancelled by focusing tabs/tools (rows.left()).
        assertTrue(rows.enter(emptyList(), loaded = false, otherwise = toTabs))
        rows.left()
        assertFalse(rows.hasPendingEnter)
        assertFalse(rows.consumePendingEnter(listOf("row-1", "row-20"), loaded = true, fallback = toTabs))
        assertEquals(1, fallbackCalls)
    }

    @Test
    fun `favourite heart hint tracks both remove and re-add toggles on the current scope holder`() {
        val key = MediaType.LIVE to 42L
        val unreadyRemoved = emptySet<FavouriteKey>()
        val readyRemovedAfterRemove = setOf(key)
        val readyRemovedAfterReAdd = emptySet<FavouriteKey>()

        assertEquals(FavouriteSpot(MediaType.LIVE, onHeart = true, removed = false), favouriteSpotOf(key, onCell = true, unreadyRemoved))
        assertEquals(FavouriteSpot(MediaType.LIVE, onHeart = true, removed = true), favouriteSpotOf(key, onCell = true, readyRemovedAfterRemove))
        assertEquals(FavouriteSpot(MediaType.LIVE, onHeart = true, removed = false), favouriteSpotOf(key, onCell = true, readyRemovedAfterReAdd))
        assertNull(favouriteSpotOf(null, onCell = true, readyRemovedAfterRemove))
    }

    @Test
    fun `guide refresh waits only the remaining interval after tab round trips and fires immediately when overdue`() {
        val loadedAt = 1_000_000L
        // Returned after 20 s, 40 s, and 59 s: deadline stays at loadedAt + 60 s.
        assertEquals(40_000L, remainingGuideDelayMs(loadedAt, loadedAt + 20_000L))
        assertEquals(20_000L, remainingGuideDelayMs(loadedAt, loadedAt + 40_000L))
        assertEquals(1_000L, remainingGuideDelayMs(loadedAt, loadedAt + 59_000L))
        // Exactly due or overdue: refresh immediately.
        assertEquals(0L, remainingGuideDelayMs(loadedAt, loadedAt + 60_000L))
        assertEquals(0L, remainingGuideDelayMs(loadedAt, loadedAt + 95_000L))
        // Uninitialized timestamp waits one interval.
        assertEquals(60_000L, remainingGuideDelayMs(0L, loadedAt))
    }
}
