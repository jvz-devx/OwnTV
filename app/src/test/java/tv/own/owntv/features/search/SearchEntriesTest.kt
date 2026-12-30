package tv.own.owntv.features.search

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.content.ProgrammeSearchResult
import tv.own.owntv.core.content.SearchIntent
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchResults
import tv.own.owntv.core.content.SearchStep
import tv.own.owntv.core.customize.SectionCustomizations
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

    private fun ctx(
        profileId: Long = 1L,
        isKids: Boolean = false,
        sources: List<Long> = listOf(1L),
        movieCust: SectionCustomizations = SectionCustomizations(),
    ) = SearchContext(
        profileId = profileId,
        isKids = isKids,
        liveSourceIds = sources,
        movieSourceIds = sources,
        seriesSourceIds = sources,
        movieCust = movieCust,
    )

    @Test
    fun nothingFoundAndZeroCountsWaitForTypedQueryAndPendingProgrammes() {
        val current = ctx()
        val gen = 1L

        // Stale step from an older query: never shows "Nothing found" or 0 counts for the new query.
        val stale = searchDisplay("matrix", current, gen, ScopedSearchStep(current, gen, SearchStep("old", SearchResults(), programmesPending = false)), emptySet())
        assertFalse(stale.showNothingFound)
        assertFalse(stale.showTotalCount)
        SearchKind.entries.forEach { assertFalse(stale.showTabCount(it)) }

        // First step with films found while the guide is still searching: films show, all 0 tabs stay hidden.
        val firstWithMovies = searchDisplay(" matrix ", current, gen, ScopedSearchStep(current, gen, SearchStep("matrix", results(movies = 3), programmesPending = true)), emptySet())
        assertFalse(firstWithMovies.showNothingFound)
        assertTrue(firstWithMovies.showTotalCount)
        assertTrue(firstWithMovies.showTabCount(SearchKind.MOVIES))
        assertFalse(firstWithMovies.showTabCount(SearchKind.LIVE))
        assertFalse(firstWithMovies.showTabCount(SearchKind.SERIES))
        assertFalse(firstWithMovies.showTabCount(SearchKind.TV_SHOWS))

        // First step with nothing found yet while the guide is still searching: no "Nothing found" or 0 total.
        val firstEmpty = searchDisplay("matrix", current, gen, ScopedSearchStep(current, gen, SearchStep("matrix", SearchResults(), programmesPending = true)), emptySet())
        assertFalse(firstEmpty.showNothingFound)
        assertFalse(firstEmpty.showTotalCount)
        SearchKind.entries.forEach { assertFalse(firstEmpty.showTabCount(it)) }

        // First step with TV_SHOWS filter active: hides "Nothing found" and 0 total until programmes arrive.
        val tvOnlyPending = searchDisplay("matrix", current, gen, ScopedSearchStep(current, gen, SearchStep("matrix", results(movies = 3), programmesPending = true)), setOf(SearchKind.TV_SHOWS))
        assertFalse(tvOnlyPending.showNothingFound)
        assertFalse(tvOnlyPending.showTotalCount)
        assertFalse(tvOnlyPending.showTabCount(SearchKind.TV_SHOWS))

        // Second step done with programmes: On TV and empty tabs now show their counts; existing keys stay put.
        val doneWithProgrammes = searchDisplay("matrix", current, gen, ScopedSearchStep(current, gen, SearchStep("matrix", results(movies = 3, programmes = 2), programmesPending = false)), emptySet())
        assertFalse(doneWithProgrammes.showNothingFound)
        assertTrue(doneWithProgrammes.showTotalCount)
        SearchKind.entries.forEach { assertTrue(doneWithProgrammes.showTabCount(it)) }
        val before = searchEntries(firstWithMovies.shown, grouped = true, capChannels = true, columns = 5)
        val after = searchEntries(doneWithProgrammes.shown, grouped = true, capChannels = true, columns = 5)
        assertEquals(before.map { it.key }, after.take(before.size).map { it.key })

        // Second step done with nothing anywhere: now "Nothing found" and 0 counts appear.
        val doneEmpty = searchDisplay("matrix", current, gen, ScopedSearchStep(current, gen, SearchStep("matrix", SearchResults(), programmesPending = false)), emptySet())
        assertTrue(doneEmpty.showNothingFound)
        assertTrue(doneEmpty.showTotalCount)
        SearchKind.entries.forEach { assertTrue(doneEmpty.showTabCount(it)) }
    }

    @Test
    fun staleProfilePlaylistLockOrGenerationResultsAreRejectedEvenForSameQueryOrIntent() {
        val profileA = ctx(profileId = 1L, sources = listOf(10L))
        val profileB = ctx(profileId = 2L, isKids = true, sources = listOf(10L))
        val playlistB = ctx(profileId = 1L, sources = listOf(20L))
        val sealedA = ctx(profileId = 1L, sources = listOf(10L), movieCust = SectionCustomizations(sealedCategories = setOf("cat:1")))

        val stepA = ScopedSearchStep(profileA, 1L, SearchStep("matrix", results(movies = 2), programmesPending = false))
        val curatedA = ScopedCurated(profileA, 1L, SearchIntent.CONTINUE, results(movies = 2))

        // Repeating the exact same query on profile B rejects profile A's cached step.
        val layoutB = buildSearchLayout("matrix", null, emptySet(), 5, profileB, 2L, stepA, ScopedCurated.Empty)
        assertTrue(layoutB.entries.isEmpty())
        assertFalse(layoutB.showTotalCount)
        assertFalse(layoutB.showNothingFound)

        // Switching active playlists with the same query rejects old playlist's rows.
        val layoutPlaylistB = buildSearchLayout("matrix", null, emptySet(), 5, playlistB, 2L, stepA, ScopedCurated.Empty)
        assertTrue(layoutPlaylistB.entries.isEmpty())

        // Relocking a category or returning after A -> B -> A generation bump rejects gen 1.
        val layoutSealed = buildSearchLayout("matrix", null, emptySet(), 5, sealedA, 2L, stepA, ScopedCurated.Empty)
        assertTrue(layoutSealed.entries.isEmpty())
        val layoutReturnedA = buildSearchLayout("matrix", null, emptySet(), 5, profileA, 3L, stepA, ScopedCurated.Empty)
        assertTrue(layoutReturnedA.entries.isEmpty())

        // Curated results from profile A are also rejected on profile B for the same intent.
        val layoutCuratedB = buildSearchLayout("", SearchIntent.CONTINUE, emptySet(), 5, profileB, 2L, ScopedSearchStep.Empty, curatedA)
        assertTrue(layoutCuratedB.entries.isEmpty())
        assertFalse(layoutCuratedB.showTotalCount)
        assertFalse(layoutCuratedB.showNothingFound)

        // A previously built layout from profile A fails matches() once activeEnv advances to profile B.
        val builtA = buildSearchLayout("matrix", null, emptySet(), 5, profileA, 1L, stepA, ScopedCurated.Empty)
        assertTrue(builtA.matches(profileA, 1L, "matrix", null))
        assertFalse(builtA.matches(profileB, 2L, "matrix", null))
        assertFalse(builtA.matches(profileA, 3L, "matrix", null))
    }

    @Test
    fun refreshingSameSearchAfterSubscriberRestartKeepsFocusedProgrammeContinuouslyPresent() {
        val current = ctx()
        val gen = 4L
        val focusedKey = "p2-2"

        // Complete step before leaving Search to watch a channel.
        val initialComplete = ScopedSearchStep(
            current, gen,
            SearchStep("news", results(channels = 1, programmes = 2), programmesPending = false),
        )
        // Subscriber restarts and emits catalogue step 1 without programmes yet.
        val restartedPending = ScopedSearchStep(
            current, gen,
            SearchStep("news", results(channels = 1, programmes = 0), programmesPending = true),
        )
        val mergedPending = mergeRefreshStep(initialComplete, restartedPending)

        // Focused programme stays present in both all-kinds and TV_SHOWS-only layouts during the pending step.
        val allKindsLayout = buildSearchLayout("news", null, emptySet(), 5, current, gen, mergedPending, ScopedCurated.Empty)
        assertTrue(focusedKey in allKindsLayout.places)
        val tvOnlyLayout = buildSearchLayout("news", null, setOf(SearchKind.TV_SHOWS), 5, current, gen, mergedPending, ScopedCurated.Empty)
        assertTrue(focusedKey in tvOnlyLayout.places)
        assertFalse(tvOnlyLayout.entries.isEmpty())
        assertFalse(tvOnlyLayout.showNothingFound)

        // Final step replaces programmes cleanly once the guide search finishes.
        val finalComplete = ScopedSearchStep(
            current, gen,
            SearchStep("news", results(channels = 1, programmes = 3), programmesPending = false),
        )
        val mergedFinal = mergeRefreshStep(mergedPending, finalComplete)
        val finalLayout = buildSearchLayout("news", null, setOf(SearchKind.TV_SHOWS), 5, current, gen, mergedFinal, ScopedCurated.Empty)
        assertTrue(focusedKey in finalLayout.places)
        assertEquals(3, finalLayout.shown.programmes.size)

        // Changing query or generation never carries previous programmes into the pending step.
        val otherQueryPending = ScopedSearchStep(current, gen, SearchStep("sport", results(channels = 1), programmesPending = true))
        assertTrue(mergeRefreshStep(initialComplete, otherQueryPending).step.results.programmes.isEmpty())
        val nextGenPending = ScopedSearchStep(current, gen + 1, SearchStep("news", results(channels = 1), programmesPending = true))
        assertTrue(mergeRefreshStep(initialComplete, nextGenPending).step.results.programmes.isEmpty())
    }

    @Test
    fun pruneSearchStateKeepsCurrentAndOffScreenRowsWhileDroppingOldQueries() {
        val current = ctx()
        val first = buildSearchLayout(
            "alpha", null, emptySet(), 5, current, 1L,
            ScopedSearchStep(current, 1L, SearchStep("alpha", results(movies = 3), programmesPending = false)),
            ScopedCurated.Empty,
        )
        val second = buildSearchLayout(
            "beta", null, setOf(SearchKind.MOVIES), 2, current, 1L,
            ScopedSearchStep(current, 1L, SearchStep("beta", results(movies = 5), programmesPending = false)),
            ScopedCurated.Empty,
        )
        val itemFocus = mutableMapOf("m1" to "f1", "m2" to "f2", "m5" to "f5", "c99" to "old-channel", "p7-1" to "pending")
        val posterStates = mutableMapOf("row-m1" to "s1", "row-m3" to "s3", "row-m5" to "s5", "row-s99" to "old-row")

        assertTrue(first.entries.isNotEmpty())
        pruneSearchState(second.entries, second.places, pendingKey = "p7-1", itemFocus = itemFocus, posterStates = posterStates)

        // Current generation rows (including off-screen m5 / row-m5) and pending restoration key stay; old ones go.
        assertEquals(setOf("m1", "m2", "m5", "p7-1"), itemFocus.keys)
        assertEquals(setOf("row-m1", "row-m3", "row-m5"), posterStates.keys)
    }

    @Test
    fun twoStepSearchFlowShowsFilmsFirstAndAppendsProgrammesWithoutMovingKeys() = runBlocking {
        val current = ctx()
        val gen = 1L
        val steps = flowOf(
            ScopedSearchStep(current, gen, SearchStep("matrix", results(channels = 1, movies = 2), programmesPending = true)),
            ScopedSearchStep(current, gen, SearchStep("matrix", results(channels = 1, movies = 2, programmes = 3), programmesPending = false)),
        ).map { searchDisplay("matrix", current, gen, it, emptySet()) }.toList()

        assertEquals(2, steps.size)
        assertFalse(steps[0].showTabCount(SearchKind.TV_SHOWS))
        assertTrue(steps[1].showTabCount(SearchKind.TV_SHOWS))
        val firstEntries = searchEntries(steps[0].shown, grouped = true, capChannels = true, columns = 5)
        val secondEntries = searchEntries(steps[1].shown, grouped = true, capChannels = true, columns = 5)
        assertEquals(firstEntries.map { it.key }, secondEntries.take(firstEntries.size).map { it.key })
        assertEquals(firstEntries.placeMap()["m2"], secondEntries.placeMap()["m2"])
    }

    @Test
    fun searchSessionInvalidatesRetainedResultsOnProfileSwitchWithoutSubscribers() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val profileA = ctx(profileId = 1L, sources = listOf(10L))
            val profileB = ctx(profileId = 2L, isKids = true, sources = listOf(20L))
            val env = MutableStateFlow(SearchSessionEnv(profileA, 1L, 1L))
            val session = SearchSession(
                scope = scope,
                env = env,
                runSteps = { pid, _, q ->
                    flowOf(
                        SearchStep(
                            q,
                            if (pid == 1L) results(movies = 2) else results(series = 1),
                            programmesPending = false,
                        ),
                    )
                },
                runCurated = { pid, _, _ -> if (pid == 1L) results(movies = 1) else SearchResults() },
                debounceMs = 10L,
                stopTimeoutMs = 30L,
            )

            // Search in profile A, observe results, then leave Search long enough for upstream to stop.
            session.setQuery("matrix")
            val subA = launch { session.layout.collect {} }
            val readyA = withTimeout(2_000) {
                session.layout.first { it.context == profileA && it.shown.movies.size == 2 }
            }
            assertEquals(2, readyA.shown.movies.size)
            subA.cancel()
            delay(80)

            // Switch profile while Search has zero subscribers; retained results must clear at once.
            session.onProfileSwitched()
            env.value = SearchSessionEnv(profileB, 2L, 2L)
            withTimeout(2_000) {
                while (session.layout.value.entries.isNotEmpty()) delay(5)
            }
            assertTrue(session.layout.value.entries.isEmpty())

            // Home supplies the same query before Search opens again: profile A results never appear.
            session.setQuery("matrix")
            assertTrue(session.layout.value.entries.isEmpty())
            assertFalse(session.isCurrentContext(profileA, 1L))

            val seen = mutableListOf<SearchLayout>()
            val subB = launch { session.layout.collect { seen += it } }
            val readyB = withTimeout(2_000) {
                session.layout.first { it.context == profileB && it.shown.series.size == 1 }
            }
            subB.cancel()
            assertEquals(1, readyB.shown.series.size)
            assertTrue(seen.none { it.context == profileA && it.entries.isNotEmpty() })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun searchSessionKeepsFocusedProgrammeContinuouslyAcrossSubscriberRestart() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val current = ctx(profileId = 1L, sources = listOf(10L))
            val env = MutableStateFlow(SearchSessionEnv(current, 1L, 1L))
            var runs = 0
            val allowSecondFinal = CompletableDeferred<Unit>()
            val secondPendingEmitted = CompletableDeferred<Unit>()
            val session = SearchSession(
                scope = scope,
                env = env,
                runSteps = { _, _, q ->
                    flow {
                        val run = ++runs
                        emit(SearchStep(q, results(channels = 1, programmes = 0), programmesPending = true))
                        if (run >= 2) {
                            secondPendingEmitted.complete(Unit)
                            allowSecondFinal.await()
                        }
                        emit(SearchStep(q, results(channels = 1, programmes = if (run == 1) 2 else 3), programmesPending = false))
                    }
                },
                runCurated = { _, _, _ -> SearchResults() },
                debounceMs = 10L,
                stopTimeoutMs = 30L,
            )

            // Search and narrow to On TV only; wait for complete step with focused programme p2-2.
            session.setQuery("news")
            session.showOnly(SearchKind.TV_SHOWS)
            val focusedKey = "p2-2"
            val firstSub = launch { session.layout.collect {} }
            val initial = withTimeout(2_000) {
                session.layout.first { !it.display.programmesPending && focusedKey in it.places }
            }
            assertEquals(2, initial.shown.programmes.size)
            session.lastFocusKey = focusedKey

            // Leave Search long enough for WhileSubscribed to stop upstream completely.
            firstSub.cancel()
            delay(80)

            // Return to Search: collect every emission through pending step 1 and final step 2.
            val emissions = mutableListOf<SearchLayout>()
            val secondSub = launch { session.layout.collect { emissions += it } }
            withTimeout(2_000) { secondPendingEmitted.await() }
            // Give layout pipeline time to process the restarted pending step before completing step 2.
            delay(40)
            assertTrue(focusedKey in session.layout.value.places)
            assertFalse(session.layout.value.entries.isEmpty())

            allowSecondFinal.complete(Unit)
            val finalLayout = withTimeout(2_000) {
                session.layout.first { !it.display.programmesPending && it.shown.programmes.size == 3 }
            }
            secondSub.cancel()

            assertTrue(focusedKey in finalLayout.places)
            assertTrue(emissions.isNotEmpty())
            assertTrue("Focused programme disappeared during refresh", emissions.all { focusedKey in it.places && it.entries.isNotEmpty() })
        } finally {
            scope.cancel()
        }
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
