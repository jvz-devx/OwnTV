package tv.own.owntv.features.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.content.ProgrammeSearchResult
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchResults
import tv.own.owntv.core.database.dao.ChannelSearchResult
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity

class SearchEntriesTest {
    private fun channel(id: Long) = ChannelEntity(id = id, sourceId = 1, name = "Channel $id", streamUrl = "")

    private fun results(channels: Int = 0, movies: Int = 0, series: Int = 0, programmes: Int = 0) = SearchResults(
        channels = (1L..channels).map { ChannelSearchResult(channel(it), null) },
        movies = (1L..movies).map { MovieEntity(id = it, sourceId = 1, name = "Film $it", streamUrl = "") },
        series = (1L..series).map { SeriesEntity(id = it, sourceId = 1, name = "Series $it") },
        programmes = (1L..programmes).map {
            ProgrammeSearchResult(EpgProgrammeEntity(id = it, sourceId = 1, epgChannelId = "a", startMs = 0, stopMs = 1, title = "Show $it"), channel(it))
        },
    )

    @Test
    fun kindsStandUnderEachOtherWithTheirHeading() {
        val entries = searchEntries(results(1, 2, 3, 1), grouped = true, capChannels = true, columns = 5)
        assertEquals(
            listOf(SearchKind.LIVE to 1, SearchKind.MOVIES to 2, SearchKind.SERIES to 3, SearchKind.TV_SHOWS to 1),
            entries.filterIsInstance<SearchEntry.Heading>().map { it.kind to it.count },
        )
        assertEquals(entries.size, entries.map { it.key }.toSet().size)
    }

    @Test
    fun aKindWithNothingFoundHasNoHeading() {
        val entries = searchEntries(results(movies = 1), grouped = true, capChannels = true, columns = 5)
        assertEquals(listOf("h-MOVIES", "row-MOVIES-0"), entries.map { it.key })
    }

    @Test
    fun manyChannelsAmongOtherKindsAreCutToFour() {
        val entries = searchEntries(results(channels = 9), grouped = true, capChannels = true, columns = 5)
        assertEquals(listOf("h-LIVE", "c1", "c2", "c3", "c4", "all-channels"), entries.map { it.key })
        assertEquals(9, (entries.last() as SearchEntry.AllChannels).count)
    }

    @Test
    fun fourChannelsNeedNoButton() {
        val entries = searchEntries(results(channels = 4), grouped = true, capChannels = true, columns = 5)
        assertTrue(entries.none { it is SearchEntry.AllChannels })
    }

    @Test
    fun aListThatIsNotCappedKeepsEveryChannel() {
        val entries = searchEntries(results(channels = 9), grouped = true, capChannels = false, columns = 5)
        assertEquals(9, entries.count { it is SearchEntry.Line })
    }

    @Test
    fun filmsShareOneLineAmongOthersAndFillAGridOnTheirOwn() {
        val grouped = searchEntries(results(movies = 12), grouped = true, capChannels = true, columns = 5)
        assertEquals(listOf(12), grouped.filterIsInstance<SearchEntry.Posters>().map { it.items.size })
        val alone = searchEntries(results(movies = 12), grouped = false, capChannels = false, columns = 5)
        assertEquals(listOf(5, 5, 2), alone.map { it.items.size })
        assertTrue(alone.all { it is SearchEntry.Posters && it.grid })
    }

    @Test
    fun aFilmThatComesFirstAfterAnUpdateLeavesTheLinesInPlace() {
        val before = results(movies = 12)
        val after = before.copy(movies = listOf(MovieEntity(id = 99, sourceId = 1, name = "A film", streamUrl = "")) + before.movies)
        val grid = { found: SearchResults -> searchEntries(found, grouped = false, capChannels = false, columns = 5) }
        assertEquals(grid(before).map { it.key }, grid(after).map { it.key })
        assertEquals(3, grid(after).map { it.key }.toSet().size)
        // The last film of a line is now the first of the next, which is where the focus has to follow it.
        assertEquals(0 to 4, grid(before).placeOf("m5"))
        assertEquals(1 to 0, grid(after).placeOf("m5"))

        val grouped = { found: SearchResults -> searchEntries(found, grouped = true, capChannels = true, columns = 5) }
        assertEquals(grouped(before).map { it.key }, grouped(after).map { it.key })
    }

    @Test
    fun anItemIsFoundOnItsLine() {
        val alone = searchEntries(results(movies = 12), grouped = false, capChannels = false, columns = 5)
        assertEquals(1 to 2, alone.placeOf("m8"))
        assertNull(alone.placeOf("m99"))
    }

    @Test
    fun theDetailsStandBesideTheResultsUntilTheZoomTakesTheirRoom() {
        // 1920 less the 148 of the menu.
        val normal = SearchFit.of(1772f)
        assertTrue(normal.showsDetails)
        assertEquals(1152f, normal.listWidth, 0.01f)
        assertEquals(5, normal.columns)

        val zoomed = SearchFit.of(1132f)
        assertFalse(zoomed.showsDetails)
        assertEquals(1040f, zoomed.listWidth, 0.01f)
    }

    @Test
    fun aProgrammeIsOnFromItsStartUntilItsEnd() {
        val minute = 60_000L
        assertEquals(OnNow(30, 0.5f), programmeOnNow(0, 60 * minute, 30 * minute))
        assertEquals(1L, programmeOnNow(0, 60 * minute, 60 * minute - 1)?.minutesLeft)
        assertNull(programmeOnNow(10 * minute, 60 * minute, 0))
        assertNull(programmeOnNow(0, 60 * minute, 60 * minute))
    }
}
