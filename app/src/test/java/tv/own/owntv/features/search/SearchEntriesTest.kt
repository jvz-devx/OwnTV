package tv.own.owntv.features.search

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.content.ProgrammeSearchResult
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchResults
import tv.own.owntv.core.content.SearchStep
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
        assertEquals(listOf("h-MOVIES", "row-m1"), entries.map { it.key })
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
    fun anItemIsFoundOnItsLine() {
        val alone = searchEntries(results(movies = 12), grouped = false, capChannels = false, columns = 5)
        assertEquals(1 to 2, alone.placeOf("m8"))
        assertNull(alone.placeOf("m99"))
        val places = alone.placeMap()
        assertEquals(1 to 2, places["m8"])
        assertNull(places["m99"])
    }

    @Test
    fun nothingFoundAndZeroCountsWaitForTypedQueryAndPendingProgrammes() {
        // Stale step from an older query: never shows "Nothing found" or 0 counts for the new query.
        val stale = searchDisplay("matrix", SearchStep("old", SearchResults(), programmesPending = false), emptySet())
        assertFalse(stale.showNothingFound)
        assertFalse(stale.showTotalCount)
        SearchKind.entries.forEach { assertFalse(stale.showTabCount(it)) }

        // First step with films found while the guide is still searching: films show, On TV hides 0.
        val firstWithMovies = searchDisplay(" matrix ", SearchStep("matrix", results(movies = 3), programmesPending = true), emptySet())
        assertFalse(firstWithMovies.showNothingFound)
        assertTrue(firstWithMovies.showTotalCount)
        assertTrue(firstWithMovies.showTabCount(SearchKind.MOVIES))
        assertTrue(firstWithMovies.showTabCount(SearchKind.LIVE))
        assertTrue(firstWithMovies.showTabCount(SearchKind.SERIES))
        assertFalse(firstWithMovies.showTabCount(SearchKind.TV_SHOWS))

        // First step with nothing found yet while the guide is still searching: no "Nothing found" or 0 total.
        val firstEmpty = searchDisplay("matrix", SearchStep("matrix", SearchResults(), programmesPending = true), emptySet())
        assertFalse(firstEmpty.showNothingFound)
        assertFalse(firstEmpty.showTotalCount)
        assertFalse(firstEmpty.showTabCount(SearchKind.TV_SHOWS))

        // First step with TV_SHOWS filter active: hides "Nothing found" and 0 total until programmes arrive.
        val tvOnlyPending = searchDisplay("matrix", SearchStep("matrix", results(movies = 3), programmesPending = true), setOf(SearchKind.TV_SHOWS))
        assertFalse(tvOnlyPending.showNothingFound)
        assertFalse(tvOnlyPending.showTotalCount)
        assertFalse(tvOnlyPending.showTabCount(SearchKind.TV_SHOWS))

        // Second step done with programmes: On TV shows its count and existing entry keys keep their indices.
        val doneWithProgrammes = searchDisplay("matrix", SearchStep("matrix", results(movies = 3, programmes = 2), programmesPending = false), emptySet())
        assertFalse(doneWithProgrammes.showNothingFound)
        assertTrue(doneWithProgrammes.showTotalCount)
        assertTrue(doneWithProgrammes.showTabCount(SearchKind.TV_SHOWS))
        val before = searchEntries(firstWithMovies.shown, grouped = true, capChannels = true, columns = 5)
        val after = searchEntries(doneWithProgrammes.shown, grouped = true, capChannels = true, columns = 5)
        assertEquals(before.map { it.key }, after.take(before.size).map { it.key })

        // Second step done with nothing anywhere: now "Nothing found" and 0 counts appear.
        val doneEmpty = searchDisplay("matrix", SearchStep("matrix", SearchResults(), programmesPending = false), emptySet())
        assertTrue(doneEmpty.showNothingFound)
        assertTrue(doneEmpty.showTotalCount)
        SearchKind.entries.forEach { assertTrue(doneEmpty.showTabCount(it)) }
    }

    @Test
    fun twoStepSearchFlowShowsFilmsFirstAndAppendsProgrammesWithoutMovingKeys() = runBlocking {
        val steps = flowOf(
            SearchStep("matrix", results(channels = 1, movies = 2), programmesPending = true),
            SearchStep("matrix", results(channels = 1, movies = 2, programmes = 3), programmesPending = false),
        ).map { searchDisplay("matrix", it, emptySet()) }.toList()

        assertEquals(2, steps.size)
        assertFalse(steps[0].showTabCount(SearchKind.TV_SHOWS))
        assertTrue(steps[1].showTabCount(SearchKind.TV_SHOWS))
        val firstEntries = searchEntries(steps[0].shown, grouped = true, capChannels = true, columns = 5)
        val secondEntries = searchEntries(steps[1].shown, grouped = true, capChannels = true, columns = 5)
        assertEquals(firstEntries.map { it.key }, secondEntries.take(firstEntries.size).map { it.key })
        assertEquals(firstEntries.placeMap()["m2"], secondEntries.placeMap()["m2"])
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
