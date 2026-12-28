package tv.own.owntv.features.more

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.nav.MainSection

class LibraryRulesTest {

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
}
