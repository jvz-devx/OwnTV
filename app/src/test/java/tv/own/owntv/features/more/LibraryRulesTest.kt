package tv.own.owntv.features.more

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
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
        fun entry(type: MediaType, episode: EpisodeEntity? = null) = HistoryEntry(type, 1, "A", null, null, null, episode, 0, 0, 0, null)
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

    private fun channel(id: Long) = ChannelEntity(id = id, sourceId = 1, name = "Channel $id", streamUrl = "https://example.invalid/live/$id")
    private fun on(title: String) = GuideSlot(EpgProgrammeEntity(sourceId = 1, epgChannelId = "a", startMs = 0, stopMs = 100, title = title), null)
    private fun FavouriteLists.titles() = live.associate { it.id to onNow[it.id]?.now?.title }

    @Test
    fun `a channel whose heart was taken away keeps its programme`() {
        val before = FavouriteLists(live = listOf(channel(1), channel(2)), onNow = mapOf(1L to on("News"), 2L to on("Match")))
        val stored = FavouriteLists(live = listOf(channel(1)), onNow = mapOf(1L to on("Weather")))
        assertEquals(mapOf(1L to "Weather", 2L to "Match"), stored.keeping(before, setOf(MediaType.LIVE to 2L)).titles())
    }

    @Test
    fun `an ended programme goes, also when the heart was taken away and put back`() {
        val both = listOf(channel(1), channel(2))
        val touched = setOf(MediaType.LIVE to 2L)
        val opened = FavouriteLists(live = both, onNow = mapOf(1L to on("News"), 2L to on("Match")))
        val heartOff = FavouriteLists(live = listOf(channel(1)), onNow = mapOf(1L to on("News"))).keeping(opened, touched)
        val heartBack = opened.keeping(heartOff, touched)
        assertEquals(mapOf(1L to "News", 2L to "Match"), heartBack.titles())
        val ended = FavouriteLists(live = both).keeping(heartBack, touched)
        assertEquals(mapOf(1L to null, 2L to null), ended.titles())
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
        fun entry(type: MediaType, id: Long, at: Long) = HistoryEntry(type, id, "", null, null, null, null, at, 0L, 0L, null)
        val lists = HistoryLists(
            live = listOf(entry(MediaType.LIVE, 1, 50), entry(MediaType.LIVE, 2, 10)),
            movies = listOf(entry(MediaType.MOVIE, 3, 40)),
            series = listOf(entry(MediaType.SERIES, 4, 60)),
        )
        assertEquals(listOf(4L, 1L, 3L, 2L), lists.newestFirst().map { it.id })
    }
}
