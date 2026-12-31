package tv.own.owntv.features.more

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.ItemCategory
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.repository.ActiveProfileSources
import java.util.concurrent.CopyOnWriteArrayList

/** Who may see what in Favorites and History, and when the lists are read. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LibraryViewTest {

    private fun source(id: Long, syncedAt: Long? = null) =
        SourceEntity(id = id, name = "Playlist $id", type = SourceType.M3U, url = "https://example.invalid/$id", lastSyncAt = syncedAt)

    private fun channel(id: Long, categoryId: Long?) =
        ChannelEntity(id = id, sourceId = 1, categoryId = categoryId, name = "Channel $id", streamUrl = "https://example.invalid/live/$id")

    private fun movie(id: Long, categoryId: Long?) =
        MovieEntity(id = id, sourceId = 1, categoryId = categoryId, name = "Film $id", streamUrl = "https://example.invalid/film/$id")

    private fun viewOf(profileId: Long, shut: Map<MediaType, Set<Long>> = emptyMap(), syncedAt: Long? = null) = LibraryView(
        ActiveProfileSources(profileId, listOf(source(1, syncedAt))),
        listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES).associateWith { SectionCustomizations(sealedCategoryIds = shut[it].orEmpty()) },
    )

    private fun favourites(profileId: Long) = FavouriteLists(
        live = listOf(channel(1, 10), channel(2, 11)), movies = listOf(movie(3, 20), movie(4, null)), profileId = profileId,
    )

    /** Runs [block] with a scope for the flows it shares, and stops those at the end. */
    private fun check(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withTimeout(10_000) {
            block()
            coroutineContext.cancelChildren()
        }
    }

    private suspend fun settle() = delay(150)

    @Test
    fun `a category that is locked again takes its titles off the list at once`() {
        val open = favourites(1).visibleIn(viewOf(1))
        assertEquals(listOf(1L, 2L), open.live.map { it.id })
        val shut = favourites(1).visibleIn(viewOf(1, mapOf(MediaType.LIVE to setOf(10L), MediaType.MOVIE to setOf(20L))))
        assertEquals(listOf(2L), shut.live.map { it.id })
        assertEquals(listOf(4L), shut.movies.map { it.id })
    }

    @Test
    fun `history drops what was locked since it was read`() {
        fun entry(type: MediaType, id: Long, categoryId: Long?) = HistoryEntry(type, id, "", null, null, null, null, 0, 0, 0, categoryId)
        val lists = HistoryLists(
            live = listOf(entry(MediaType.LIVE, 1, 10)), movies = listOf(entry(MediaType.MOVIE, 2, 20)),
            series = listOf(entry(MediaType.SERIES, 3, 30), entry(MediaType.SERIES, 4, 31)), profileId = 1,
        )
        val shown = lists.visibleIn(viewOf(1, mapOf(MediaType.LIVE to setOf(10L), MediaType.SERIES to setOf(30L))))
        assertEquals(listOf(2L, 4L), shown.newestFirst().map { it.id })
    }

    @Test
    fun `lists and counts of another profile are never shown`() {
        assertEquals(FavouriteLists(), favourites(1).visibleIn(viewOf(2)))
        assertEquals(FavouriteLists(), favourites(1).visibleIn(null))
        assertEquals(HistoryLists(), HistoryLists(profileId = 1).visibleIn(viewOf(2)))
        assertEquals(0, TypeCounts(1, 2, 3, profileId = 1).visibleIn(viewOf(2)).total)
        assertEquals(6, TypeCounts(1, 2, 3, profileId = 1).visibleIn(viewOf(1)).total)
    }

    @Test
    fun `a finished sync leaves the rows as they are`() {
        val lists = favourites(1)
        assertSame(lists, lists.visibleIn(viewOf(1, syncedAt = 5)))
    }

    @Test
    fun `a favorite that is only kept goes when a sync moves it to a locked folder or drops it`() = runBlocking {
        val view = viewOf(1, mapOf(MediaType.MOVIE to setOf(21L)))
        val before = favourites(1).copy(movies = listOf(movie(3, 20), movie(4, 20), movie(5, 20)))
        val stored = before.copy(movies = emptyList())
        val touched = before.movies.map { MediaType.MOVIE to it.id }.toSet()
        // By the folder they were in before, none of them is locked.
        assertEquals(listOf(3L, 4L, 5L), stored.keeping(before, touched).visibleIn(view).movies.map { it.id })

        val gone = touched.goneFrom(view) { (_, id) -> if (id == 5L) ItemCategory.Unresolved else ItemCategory.Found(if (id == 3L) 21L else 20L) }
        assertEquals(listOf(4L), stored.keeping(before, touched - gone).visibleIn(view).movies.map { it.id })
    }

    @Test
    fun `a move ends when one of its titles left the list, not when another came`() {
        val lists = favourites(1)
        val move = FavouriteMove(MediaType.MOVIE, ids = listOf(4, 3), names = listOf("Film 4", "Film 3"), index = 0)
        assertTrue(move.isIn(lists))
        assertTrue(move.isIn(lists.copy(movies = lists.movies + movie(5, 20))))
        assertFalse(move.isIn(lists.copy(movies = lists.movies.drop(1))))
    }

    @Test
    fun `locks that are not known count as shut`() {
        val view = LibraryView(ActiveProfileSources(1, emptyList()), mapOf(MediaType.LIVE to SectionCustomizations()))
        assertTrue(view.holds(MediaType.MOVIE, 20))
        assertTrue(!view.holds(MediaType.LIVE, 10))
    }

    /** Profile 2 answers only when [ready]. */
    private fun CoroutineScope.shared(profile: StateFlow<Long>, ready: CompletableDeferred<Unit>): StateFlow<LibraryView?> = libraryView(
        profile,
        profile.flatMapLatest { pid -> flow { if (pid == 2L) ready.await(); emit(ActiveProfileSources(pid, listOf(source(pid)))) } },
    ) { pid, _ -> flow { if (pid == 2L) ready.await(); emit(SectionCustomizations()) } }.stateIn(this, SharingStarted.Eagerly, null)

    @Test
    fun `another profile shuts the pages before anything of it is known`() = check {
        val profile = MutableStateFlow(1L)
        val ready = CompletableDeferred<Unit>()
        val view = shared(profile, ready)
        assertEquals(1L, view.first { it != null }?.profileId)
        profile.value = 2
        view.first { it == null }
        settle()
        assertNull(view.value)
        ready.complete(Unit)
        assertEquals(2L, view.first { it != null }?.profileId)
    }

    @Test
    fun `nothing is shown while one section's locks are still unknown`() = check {
        val movies = CompletableDeferred<Unit>()
        val view = libraryView(flowOf(1L), flowOf(ActiveProfileSources(1, emptyList()))) { _, type ->
            flow { if (type == MediaType.MOVIE) movies.await(); emit(SectionCustomizations()) }
        }.stateIn(this, SharingStarted.Eagerly, null)
        settle()
        assertNull(view.value)
        movies.complete(Unit)
        assertEquals(1L, view.first { it != null }?.profileId)
    }

    @Test
    fun `the lists are read once, after the counts`() = check {
        val view = MutableStateFlow<LibraryView?>(null)
        val counts = MutableStateFlow(TypeCounts())
        val reads = CopyOnWriteArrayList<Long>()
        val lists = lists(view, counts) { reads += it.profileId; it.profileId }
        view.value = viewOf(1)
        settle()
        assertEquals(emptyList<Long>(), reads)
        counts.value = TypeCounts(live = 2, profileId = 1)
        lists.first { it == 1L }
        settle()
        assertEquals(listOf(1L), reads)
    }

    @Test
    fun `every change is read again`() = check {
        val view = MutableStateFlow<LibraryView?>(viewOf(1))
        val counts = MutableStateFlow(TypeCounts(live = 2, profileId = 1))
        val reload = MutableStateFlow(0)
        val reads = MutableStateFlow(0)
        lists(view, counts, reload) { reads.value++; it.profileId }
        reads.first { it == 1 }
        // A star, a move, a lock and a sync.
        counts.value = TypeCounts(live = 3, profileId = 1)
        reads.first { it == 2 }
        reload.value++
        reads.first { it == 3 }
        view.value = viewOf(1, mapOf(MediaType.LIVE to setOf(10L)))
        reads.first { it == 4 }
        view.value = viewOf(1, mapOf(MediaType.LIVE to setOf(10L)), syncedAt = 5)
        reads.first { it == 5 }
    }

    @Test
    fun `another profile stops a reading that is still going, also with the same counts`() = check {
        val view = MutableStateFlow<LibraryView?>(viewOf(1))
        val counts = MutableStateFlow(TypeCounts(live = 2, profileId = 1))
        val stopped = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val lists = lists(view, counts) {
            if (it.profileId == 1L) try { started.complete(Unit); awaitCancellation() } finally { stopped.complete(Unit) }
            it.profileId
        }
        started.await()
        view.value = null
        stopped.await()
        view.value = viewOf(2)
        settle()
        assertEquals(0L, lists.value)
        counts.value = TypeCounts(live = 2, profileId = 2)
        lists.first { it == 2L }
    }

    private fun CoroutineScope.lists(
        view: Flow<LibraryView?>, counts: Flow<TypeCounts>, reload: Flow<Int> = flowOf(0), load: suspend (LibraryView) -> Long,
    ): StateFlow<Long> = libraryLists(view, counts, reload, load).stateIn(this, SharingStarted.Eagerly, 0L)
}
