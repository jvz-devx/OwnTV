package tv.own.owntv.features.search

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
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
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.repository.ActiveProfileSources

class SearchFindingTest {
    private fun scope(profile: Long = 1, playlist: Long = 10, updatedAt: Long = 1) = SearchScope(
        ActiveProfileSources(profile, listOf(SourceEntity(id = playlist, name = "P$playlist", type = SourceType.M3U, url = "", lastSyncAt = updatedAt))),
    )

    private fun films(vararg names: String) = SearchResults(
        movies = names.mapIndexed { i, name -> MovieEntity(id = i + 1L, sourceId = 10, name = name, streamUrl = "") },
    )

    private val news = ProgrammeSearchResult(
        EpgProgrammeEntity(id = 1, sourceId = 10, epgChannelId = "a", startMs = 0, stopMs = 1, title = "News"),
        ChannelEntity(id = 1, sourceId = 10, name = "One", streamUrl = ""),
    )

    private val matrix = SearchRequest("matrix", null)

    /** The page with its search running: [page] is what it was given last, [searched] who asked for what. */
    private inner class Running(
        scopes: Flow<SearchScope?>,
        val steps: suspend (ActiveProfileSources, String) -> List<SearchStep> = { _, text -> listOf(SearchStep(text, films(text), false)) },
        val asked: MutableStateFlow<SearchRequest> = MutableStateFlow(matrix),
    ) {
        val searched = CopyOnWriteArrayList<Pair<Long, String>>()
        val given = CopyOnWriteArrayList<SearchFound?>()
        val page = MutableStateFlow<SearchFound?>(null)
        private val found = searchFound(
            scopes = scopes,
            requests = asked,
            last = { page.value },
            steps = { sources, text ->
                flow {
                    searched += sources.profileId to text
                    steps(sources, text).forEach { emit(it) }
                }
            },
            list = { sources, intent -> searched += sources.profileId to intent.name; films("list of ${sources.profileId}") },
            typingMs = 40,
        )

        fun openIn(scope: CoroutineScope) = scope.launch(Dispatchers.Default) { found.collect { given += it; page.value = it } }

        suspend fun until(what: (SearchFound?) -> Boolean) = withTimeout(5_000) { page.first(what) }
    }

    @Test
    fun aPlaylistThatFinishedAnUpdateIsSearchedAgainWhileItsRowsStay() = runBlocking {
        val before = scope(updatedAt = 1)
        val after = scope(updatedAt = 2)
        val scopes = MutableStateFlow<SearchScope?>(before)
        val secondRead = CompletableDeferred<Unit>()
        var catalogue = films("The Matrix", "Moved to a locked folder")
        val search = Running(scopes, steps = { sources, text ->
            if (sources == after.sources) secondRead.await()
            listOf(SearchStep(text, catalogue, false))
        })
        val job = search.openIn(this)
        search.until { it?.results?.movies?.size == 2 }

        catalogue = films("The Matrix")
        scopes.value = after
        withTimeout(5_000) { while (search.searched.size < 2) delay(5) }
        assertTrue("the rows go away during an update", search.page.value!!.isFor(matrix, after))

        secondRead.complete(Unit)
        val now = search.until { it?.scope == after }
        assertEquals(listOf("The Matrix"), now!!.results.movies.map { it.name })
        assertTrue(search.given.none { it == null })
        job.cancelAndJoin()
    }

    @Test
    fun rowsAreNotShownUnderOtherRules() {
        val mine = scope()
        val found = SearchFound(mine, matrix, films("The Matrix"))
        assertTrue(found.isFor(matrix, mine))
        assertFalse("before it is known who is looking", found.isFor(matrix, null))
        assertFalse("another profile", found.isFor(matrix, scope(profile = 2)))
        assertFalse("another playlist", found.isFor(matrix, scope(playlist = 11)))
        assertFalse("a section switched off", found.isFor(matrix, mine.copy(sources = mine.sources.copy(sources = mine.sources.sources.map { it.copy(syncMovies = false) }))))
        assertFalse("a kids profile", found.isFor(matrix, mine.copy(isKids = true)))
        val sealed = SectionCustomizations(sealedCategories = setOf("10:1"), sealedCategoryIds = setOf(1))
        assertFalse("a lock that closed", found.isFor(matrix, mine.copy(movies = sealed)))
        assertFalse(found.isFor(matrix, mine.copy(live = sealed)))
        assertFalse(found.isFor(matrix, mine.copy(series = sealed)))
    }

    @Test
    fun rowsStayUntilTheyAreSearchedAgainWhenNoLockClosed() {
        val locked = SectionCustomizations(sealedCategories = setOf("10:1"), sealedCategoryIds = setOf(1))
        val mine = scope().copy(live = locked)
        val found = SearchFound(mine, matrix, films("The Matrix"))
        assertTrue("a new name", found.isFor(matrix, mine.copy(live = locked.copy(itemNames = mapOf("10:a" to "One")))))
        assertTrue("another guide", found.isFor(matrix, mine.copy(live = locked.copy(epgMatches = mapOf("10:a" to "one.nl")))))
        assertTrue("a new folder an update hid", found.isFor(matrix, mine.copy(movies = SectionCustomizations(hiddenCategories = setOf("10:2")))))
        assertTrue("a lock the PIN opened", found.isFor(matrix, mine.copy(live = SectionCustomizations())))
        assertFalse("one more lock", found.isFor(matrix, mine.copy(live = locked.copy(sealedCategories = setOf("10:1", "10:2")))))
    }

    @Test
    fun afterAProfileSwitchNothingIsSearchedUntilThePlaylistsOfTheNewOneAreRead() = runBlocking {
        val profile = MutableStateFlow(1L)
        val readB = CompletableDeferred<Unit>()
        val search = Running(searchScopes(profile) { id -> flow { if (id == 2L) readB.await(); emit(scope(id, playlist = id * 10)) } })
        val job = search.openIn(this)
        search.until { it?.scope?.sources?.profileId == 1L }

        profile.value = 2
        search.until { it == null }
        // Asked at once, from the launcher and then from Home, before the playlists of B are there.
        search.asked.value = SearchRequest("", SearchIntent.CONTINUE)
        delay(60)
        search.asked.value = SearchRequest("matrix ii", null)
        delay(120)
        assertEquals(listOf(1L to "matrix"), search.searched.toList())
        assertNull(search.page.value)

        readB.complete(Unit)
        assertEquals(2L, search.until { it != null }!!.scope.sources.profileId)
        assertEquals(listOf(1L to "matrix", 2L to "matrix ii"), search.searched.toList())
        job.cancelAndJoin()
    }

    @Test
    fun comingBackToThePageDoesNotTakeItsRowsAway() = runBlocking {
        val search = Running(searchScopes(MutableStateFlow(1L)) { flowOf(scope(it)) })
        search.openIn(this).let { first -> search.until { it != null }; first.cancelAndJoin() }
        search.given.clear()

        val again = search.openIn(this)
        withTimeout(5_000) { while (search.given.isEmpty()) delay(5) }
        assertTrue(search.given.all { it?.results == films("matrix") })
        again.cancelAndJoin()
    }

    @Test
    fun withoutAProfileNothingIsSearched() = runBlocking {
        assertNull(withTimeout(5_000) { searchScopes(flowOf(-1L)) { flowOf(scope(it)) }.first() })
    }

    @Test
    fun filmsAreThereBeforeTheGuideButTheSameSearchAgainKeepsTheProgramme() = runBlocking {
        val scopes = MutableStateFlow<SearchScope?>(scope(updatedAt = 1))
        val film = films("Newsies")
        val search = Running(scopes, steps = { _, text ->
            listOf(SearchStep(text, film, true), SearchStep(text, film.copy(programmes = listOf(news)), false))
        }, asked = MutableStateFlow(SearchRequest("news", null)))
        val job = search.openIn(this)
        search.until { it?.isPending == false }
        assertEquals(listOf(true, false), search.given.map { it!!.isPending })
        assertEquals("the films are counted, the guide is not known yet", listOf(1, null), search.given.first()!!.let { listOf(it.count(SearchKind.MOVIES), it.count(SearchKind.TV_SHOWS)) })
        assertEquals(1, search.given.last()!!.count(SearchKind.TV_SHOWS))

        search.given.clear()
        val updated = scope(updatedAt = 2)
        scopes.value = updated
        search.until { it?.scope == updated }
        assertTrue(search.given.all { it!!.results.programmes == listOf(news) })
        job.cancelAndJoin()
    }

    @Test
    fun afterAnUpdateAFilmThatMovedToALockedFolderGoesBeforeTheGuideIsRead() = runBlocking {
        val updated = scope(updatedAt = 2)
        val scopes = MutableStateFlow<SearchScope?>(scope(updatedAt = 1))
        val search = Running(scopes, steps = { sources, text ->
            if (sources == updated.sources) listOf(SearchStep(text, films("Newsies"), true))
            else listOf(SearchStep(text, films("Newsies", "Moved to a locked folder").copy(programmes = listOf(news)), false))
        })
        val job = search.openIn(this)
        search.until { it?.results?.movies?.size == 2 }

        scopes.value = updated
        val now = search.until { it?.scope == updated }!!
        assertEquals(listOf("Newsies"), now.results.movies.map { it.name })
        assertEquals("the programme in focus stays", listOf(news), now.results.programmes)
        assertFalse(now.isPending)
        job.cancelAndJoin()
    }

    @Test
    fun whileTypingTheRowsOfTheTextBeforeStayAndOnlyTheLastTextIsSearched() = runBlocking {
        val search = Running(MutableStateFlow(scope()))
        val job = search.openIn(this)
        search.until { it != null }

        search.asked.value = SearchRequest("matrix r", null)
        delay(5)
        val last = SearchRequest("matrix re", null)
        search.asked.value = last
        val old = search.page.value!!
        assertTrue(old.isFor(last, scope()))
        assertEquals("the counts of 0 stay too", listOf(0, 1, 0, 0), SearchKindOrder.map(old::count))
        assertEquals("matrix re", search.until { it?.request == last }!!.results.movies.single().name)
        assertEquals(listOf("matrix", "matrix re"), search.searched.map { it.second })

        search.asked.value = SearchRequest("", null)
        search.until { it == null }
        job.cancelAndJoin()
    }

    @Test
    fun aListAndATypedTextNeverShowEachOthersRows() {
        val list = SearchRequest("", SearchIntent.CONTINUE)
        assertFalse(SearchFound(scope(), matrix, films("a")).isFor(list, scope()))
        assertFalse(SearchFound(scope(), list, films("a")).isFor(matrix, scope()))
        assertFalse(SearchFound(scope(), list, films("a")).isFor(SearchRequest("", SearchIntent.UNWATCHED), scope()))
        assertTrue(SearchFound(scope(), list, films("a")).isFor(list, scope()))
    }

    @Test
    fun oneLetterIsNoSearch() {
        assertTrue(SearchRequest.of(" m ", null).isNothing)
        assertEquals(matrix, SearchRequest.of(" matrix ", null))
        assertEquals(matrix, SearchRequest.of("matrix", SearchIntent.CONTINUE))
        assertEquals(SearchRequest("", SearchIntent.CONTINUE), SearchRequest.of("m", SearchIntent.CONTINUE))
    }
}
