package tv.own.owntv.features.more

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.live.GuideSlot
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.repository.ActiveProfileSources

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryFeedsTest {

    private fun source(id: Long) = SourceEntity(
        id = id,
        name = "Source $id",
        type = SourceType.M3U,
        url = "https://example.invalid/$id.m3u",
    )

    private fun channel(id: Long, sourceId: Long, name: String, categoryId: Long? = null, epgId: String? = null) =
        ChannelEntity(
            id = id,
            sourceId = sourceId,
            categoryId = categoryId,
            name = name,
            streamUrl = "https://example.invalid/live/$id",
            epgChannelId = epgId,
        )

    private fun slot(sourceId: Long, epgId: String, title: String) = GuideSlot(
        now = EpgProgrammeEntity(
            id = 1L,
            sourceId = sourceId,
            epgChannelId = epgId,
            startMs = 0L,
            stopMs = 60_000L,
            title = title,
        ),
        next = null,
    )

    private suspend fun awaitUntil(timeoutMs: Long = 3_000L, check: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!check()) delay(5L)
        }
    }

    @Test
    fun `missing section visibility fails closed`() {
        val partial = LibrarySealed(mapOf(MediaType.LIVE to SectionCustomizations()))
        assertFalse(partial.holds(MediaType.LIVE, 10L))
        assertTrue(partial.holds(MediaType.MOVIE, 10L))
        assertTrue(partial.holds(MediaType.SERIES, null))

        val locked = LibrarySealed(
            mapOf(
                MediaType.LIVE to SectionCustomizations(
                    lockedCategories = setOf("1:10"),
                    sealedCategories = setOf("1:10"),
                    sealedCategoryIds = setOf(10L),
                ),
            ),
        )
        assertTrue(locked.holds(MediaType.LIVE, 10L))
        assertFalse(locked.holds(MediaType.LIVE, 20L))
    }

    @Test
    fun `switching to slow profile B with no live subscriber never replays A's titles or counts`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            val bGate = CompletableDeferred<Unit>()
            val source1 = source(1L)
            val source2 = source(2L)

            val sourcesFlow = activeProfile.flatMapLatest { pid ->
                flow {
                    if (pid == 2L) bGate.await()
                    emit(ActiveProfileSources(pid, if (pid == 1L) listOf(source1) else listOf(source2)))
                }
            }

            val aChan = channel(101L, 1L, "Profile A Secret Channel", categoryId = 1L)
            val bOpen = channel(201L, 2L, "Profile B Public Channel", categoryId = 2L)
            val bLocked = channel(202L, 2L, "Profile B Locked Channel", categoryId = 99L)
            val visB = SectionCustomizations(
                lockedCategories = setOf("2:99"),
                sealedCategories = setOf("2:99"),
                sealedCategoryIds = setOf(99L),
            )

            val feeds = LibraryFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = sourcesFlow,
                observeVisibleSection = { pid, type ->
                    flowOf(if (pid == 2L && type == MediaType.LIVE) visB else SectionCustomizations())
                },
                countItems = { _, type, _, _ ->
                    // Equal counts (1 live, 0 movies, 0 series) on both profiles.
                    flowOf(if (type == MediaType.LIVE) 1 else 0)
                },
                loadFavourites = { ctx, visible, libScope ->
                    val sealed = LibrarySealed(visible)
                    val raw = if (ctx.profileId == 1L) listOf(aChan) else listOf(bOpen, bLocked)
                    val kept = raw.filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
                    LoadedFavourites(libScope, kept, visible.getValue(MediaType.LIVE), kept, emptyList(), emptyList())
                },
                loadOnNow = { _, _, _, _ -> emptyMap() },
                loadHistory = { ctx, _, libScope ->
                    val entry = HistoryEntry(MediaType.LIVE, ctx.profileId, "History ${ctx.profileId}", null, null, null, null, 100L, 0L, 0L)
                    HistoryLists(live = listOf(entry), scope = libScope)
                },
                ioDispatcher = Dispatchers.Default,
                stopTimeoutMs = 40L,
            )

            // Warm A with live collectors, then leave past stopTimeoutMs.
            val warmJobs = listOf(
                scope.launch { feeds.activeScope.collect() },
                scope.launch { feeds.favorites.collect() },
                scope.launch { feeds.favouriteLists.collect() },
                scope.launch { feeds.history.collect() },
                scope.launch { feeds.historyLists.collect() },
            )
            awaitUntil {
                feeds.favouriteLists.value.live.map { it.name } == listOf("Profile A Secret Channel") &&
                    feeds.historyLists.value.live.map { it.title } == listOf("History 1")
            }
            warmJobs.forEach { it.cancel() }
            awaitUntil {
                feeds.favouriteLists.value.live.isEmpty() &&
                    feeds.favorites.value.total == 0 &&
                    feeds.historyLists.value.live.isEmpty() &&
                    !feeds.activeScope.value.ready
            }

            // Switch to slow B while unsubscribed, then re-open as B.
            activeProfile.value = 2L
            delay(20L)
            assertEquals(emptyList<ChannelEntity>(), feeds.favouriteLists.value.live)
            assertEquals(0, feeds.favorites.value.total)
            assertEquals(emptyList<HistoryEntry>(), feeds.historyLists.value.live)
            assertFalse(feeds.favouriteLists.value.matches(feeds.activeScope.value))

            val seenUnderB = mutableListOf<String>()
            val bJobs = listOf(
                scope.launch { feeds.activeScope.collect() },
                scope.launch { feeds.favorites.collect() },
                scope.launch {
                    feeds.favouriteLists.collect { lists ->
                        if (lists.matches(feeds.activeScope.value)) {
                            synchronized(seenUnderB) { seenUnderB.addAll(lists.live.map { it.name }) }
                        }
                    }
                },
            )
            delay(40L)
            assertTrue("A's titles must never match B's scope", synchronized(seenUnderB) { seenUnderB.isEmpty() })
            assertEquals(emptyList<ChannelEntity>(), feeds.favouriteLists.value.live)

            // Let B finish and verify B's locked channel is filtered out.
            bGate.complete(Unit)
            awaitUntil {
                feeds.favouriteLists.value.matches(feeds.activeScope.value) &&
                    feeds.favouriteLists.value.live.map { it.name } == listOf("Profile B Public Channel")
            }
            assertEquals(1, feeds.favorites.value.live)
            assertFalse(synchronized(seenUnderB) { "Profile A Secret Channel" in seenUnderB })
            assertFalse(synchronized(seenUnderB) { "Profile B Locked Channel" in seenUnderB })
            bJobs.forEach { it.cancel() }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `switching to slow profile B with live subscriber cancels A's work and clears A's rows immediately`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            val bSourcesGate = CompletableDeferred<Unit>()
            val aGuideStarted = CompletableDeferred<Unit>()
            val aGuideCancelled = AtomicBoolean(false)
            val profileChangedCount = AtomicInteger(0)

            val sourcesFlow = activeProfile.flatMapLatest { pid ->
                flow {
                    if (pid == 2L) bSourcesGate.await()
                    emit(ActiveProfileSources(pid, listOf(source(pid))))
                }
            }

            val aChan = channel(1L, 1L, "A Private", categoryId = 10L)
            val bChan = channel(2L, 2L, "B Safe", categoryId = 20L)
            var guideCall = 0

            val feeds = LibraryFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = sourcesFlow,
                observeVisibleSection = { _, _ -> flowOf(SectionCustomizations()) },
                countItems = { _, type, _, _ ->
                    // Equal counts on A and B.
                    flowOf(if (type == MediaType.LIVE) 1 else 0)
                },
                loadFavourites = { ctx, visible, libScope ->
                    val rows = if (ctx.profileId == 1L) listOf(aChan) else listOf(bChan)
                    LoadedFavourites(libScope, rows, visible.getValue(MediaType.LIVE), rows, emptyList(), emptyList())
                },
                loadOnNow = { pid, _, _, _ ->
                    val call = ++guideCall
                    if (pid == 1L && call == 2) {
                        aGuideStarted.complete(Unit)
                        try {
                            delay(60_000L)
                        } catch (c: CancellationException) {
                            aGuideCancelled.set(true)
                            throw c
                        }
                    }
                    emptyMap()
                },
                loadHistory = { ctx, _, libScope ->
                    HistoryLists(
                        live = listOf(HistoryEntry(MediaType.LIVE, ctx.profileId, "H-${ctx.profileId}", null, null, null, null, 1L, 0L, 0L)),
                        scope = libScope,
                    )
                },
                onProfileChanged = { profileChangedCount.incrementAndGet() },
                ioDispatcher = Dispatchers.Default,
                stopTimeoutMs = 5_000L,
            )

            val collectors = listOf(
                scope.launch { feeds.activeScope.collect() },
                scope.launch { feeds.favorites.collect() },
                scope.launch { feeds.favouriteLists.collect() },
                scope.launch { feeds.history.collect() },
                scope.launch { feeds.historyLists.collect() },
            )

            awaitUntil { feeds.favouriteLists.value.live.map { it.name } == listOf("A Private") }

            // Start an in-flight guide call for A, then switch to slow B.
            feeds.refreshOnNow()
            withTimeout(2_000L) { aGuideStarted.await() }

            activeProfile.value = 2L
            awaitUntil { aGuideCancelled.get() }

            assertEquals(1, profileChangedCount.get())
            assertEquals(2L, feeds.activeScope.value.profileId)
            assertFalse(feeds.activeScope.value.ready)
            assertEquals(emptyList<ChannelEntity>(), feeds.favouriteLists.value.live)
            assertEquals(0, feeds.favorites.value.total)
            assertEquals(emptyList<HistoryEntry>(), feeds.historyLists.value.live)
            assertFalse(feeds.favouriteLists.value.matches(feeds.activeScope.value))

            // Let slow B arrive and check only B is published.
            bSourcesGate.complete(Unit)
            awaitUntil {
                feeds.favouriteLists.value.matches(feeds.activeScope.value) &&
                    feeds.favouriteLists.value.live.map { it.name } == listOf("B Safe")
            }
            assertEquals(listOf("H-2"), feeds.historyLists.value.live.map { it.title })
            collectors.forEach { it.cancel() }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `relocking a category drops sealed titles and invalidates previous scope immediately`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            val liveVis = MutableStateFlow(SectionCustomizations())
            val openChan = channel(1L, 1L, "News", categoryId = 1L)
            val adultChan = channel(2L, 1L, "Locked Show", categoryId = 99L)

            val feeds = LibraryFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = flowOf(ActiveProfileSources(1L, listOf(source(1L)))),
                observeVisibleSection = { _, type -> if (type == MediaType.LIVE) liveVis else flowOf(SectionCustomizations()) },
                countItems = { _, type, _, sealedIds ->
                    flowOf(
                        if (type != MediaType.LIVE) 0
                        else listOf(openChan, adultChan).count { it.categoryId !in sealedIds },
                    )
                },
                loadFavourites = { _, visible, libScope ->
                    val sealed = LibrarySealed(visible)
                    val kept = listOf(openChan, adultChan).filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
                    LoadedFavourites(libScope, kept, visible.getValue(MediaType.LIVE), kept, emptyList(), emptyList())
                },
                loadOnNow = { _, _, _, _ -> emptyMap() },
                loadHistory = { _, _, libScope -> HistoryLists(scope = libScope) },
                ioDispatcher = Dispatchers.Default,
                stopTimeoutMs = 5_000L,
            )

            val collectors = listOf(
                scope.launch { feeds.activeScope.collect() },
                scope.launch { feeds.favorites.collect() },
                scope.launch { feeds.favouriteLists.collect() },
            )
            awaitUntil { feeds.favouriteLists.value.live.size == 2 }
            val unlockedSnapshot = feeds.favouriteLists.value

            // Relock category 99.
            liveVis.value = SectionCustomizations(
                lockedCategories = setOf("1:99"),
                sealedCategories = setOf("1:99"),
                sealedCategoryIds = setOf(99L),
            )
            awaitUntil {
                feeds.favouriteLists.value.matches(feeds.activeScope.value) &&
                    feeds.favouriteLists.value.live.map { it.name } == listOf("News")
            }
            assertFalse(unlockedSnapshot.matches(feeds.activeScope.value))
            assertEquals(1, feeds.favorites.value.live)
            collectors.forEach { it.cancel() }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `shared counts and single timeout avoid duplicate DAO loads on cold, warm, away, and playlist switch`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            val currentSources = MutableStateFlow(ActiveProfileSources(1L, listOf(source(1L))))
            val liveCount = MutableStateFlow(1)
            val countSubStarts = AtomicInteger(0)
            val activeCountSubs = AtomicInteger(0)
            val favLoadCalls = AtomicInteger(0)

            val feeds = LibraryFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = currentSources,
                observeVisibleSection = { _, _ -> flowOf(SectionCustomizations()) },
                countItems = { _, type, _, _ ->
                    if (type == MediaType.LIVE) {
                        liveCount
                            .onStart {
                                countSubStarts.incrementAndGet()
                                activeCountSubs.incrementAndGet()
                            }
                            .onCompletion { activeCountSubs.decrementAndGet() }
                    } else {
                        flowOf(0)
                    }
                },
                loadFavourites = { ctx, visible, libScope ->
                    favLoadCalls.incrementAndGet()
                    val count = liveCount.value
                    val rows = (1..count).map { idx -> channel(idx.toLong(), ctx.sources.first().id, "Ch $idx") }
                    LoadedFavourites(libScope, rows, visible.getValue(MediaType.LIVE), rows, emptyList(), emptyList())
                },
                loadOnNow = { _, rawLive, _, _ ->
                    rawLive.associate { it.id to slot(it.sourceId, "epg-${it.id}", "Now ${it.id}") }
                },
                loadHistory = { _, _, libScope -> HistoryLists(scope = libScope) },
                ioDispatcher = Dispatchers.Default,
                stopTimeoutMs = 250L,
            )

            // 1. Cold open collecting BOTH favorites counts and favouriteLists: only 1 live count sub, 1 load.
            var c1 = scope.launch { feeds.favorites.collect() }
            var c2 = scope.launch { feeds.favouriteLists.collect() }
            awaitUntil { feeds.favouriteLists.value.live.size == 1 && feeds.favorites.value.live == 1 }
            assertEquals("favorites and favouriteLists must share one count subscription", 1, countSubStarts.get())
            assertEquals("cold open must load favorites once", 1, favLoadCalls.get())

            // 2. Warm return within stopTimeoutMs (unchanged): 0 extra DAO starts or loads.
            c1.cancel(); c2.cancel()
            delay(30L)
            c1 = scope.launch { feeds.favorites.collect() }
            c2 = scope.launch { feeds.favouriteLists.collect() }
            delay(300L)
            assertEquals("warm return inside timeout keeps existing subscription", 1, countSubStarts.get())
            assertEquals("warm return inside timeout does not reload", 1, favLoadCalls.get())

            // 3. Leave past one stopTimeoutMs: upstream cancels immediately after one timeout (no chained tail).
            c1.cancel(); c2.cancel()
            awaitUntil(timeoutMs = 1_500L) { activeCountSubs.get() == 0 && feeds.favouriteLists.value.live.isEmpty() }

            // Membership changes while away; returning must run exactly 1 new count sub and 1 load.
            liveCount.value = 2
            c1 = scope.launch { feeds.favorites.collect() }
            c2 = scope.launch { feeds.favouriteLists.collect() }
            awaitUntil { feeds.favouriteLists.value.live.size == 2 && feeds.favorites.value.live == 2 }
            assertEquals(2, countSubStarts.get())
            assertEquals("return after change while away must load once", 2, favLoadCalls.get())

            // 4. Same-profile playlist switch: cancels old playlist and loads new playlist once.
            currentSources.value = ActiveProfileSources(1L, listOf(source(2L)))
            awaitUntil {
                feeds.favouriteLists.value.matches(feeds.activeScope.value) &&
                    feeds.favouriteLists.value.live.firstOrNull()?.sourceId == 2L
            }
            assertEquals("playlist switch must load once, not twice", 3, favLoadCalls.get())

            c1.cancel(); c2.cancel()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `same-count replacement, channel rename, guide id update, and reorder refresh open favorites`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            // MutableSharedFlow(replay = 1) models Room's createFlow, which re-emits equal counts on table writes.
            val liveCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(1) }
            val movieCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(1) }
            val orderUpdates = MutableSharedFlow<List<String>>(replay = 1).apply { tryEmit(listOf("favorites")) }

            val currentChannels = AtomicReference(listOf(channel(1L, 1L, "Old News", epgId = "epg-old")))
            val currentMovies = AtomicReference(listOf(MovieEntity(id = 10L, sourceId = 1L, name = "Movie A", streamUrl = "https://example.invalid/m/10")))
            val favLoadCalls = AtomicInteger(0)
            val onNowCalls = AtomicInteger(0)
            val seenEpgIds = mutableListOf<String?>()

            val feeds = LibraryFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = flowOf(ActiveProfileSources(1L, listOf(source(1L)))),
                observeVisibleSection = { _, _ -> flowOf(SectionCustomizations()) },
                countItems = { _, type, _, _ ->
                    when (type) {
                        MediaType.LIVE -> liveCount
                        MediaType.MOVIE -> movieCount
                        else -> flowOf(0)
                    }
                },
                observeFavoriteOrder = { orderUpdates },
                loadFavourites = { _, visible, libScope ->
                    favLoadCalls.incrementAndGet()
                    val chs = currentChannels.get()
                    LoadedFavourites(libScope, chs, visible.getValue(MediaType.LIVE), chs, currentMovies.get(), emptyList())
                },
                loadOnNow = { _, rawLive, _, _ ->
                    onNowCalls.incrementAndGet()
                    synchronized(seenEpgIds) { seenEpgIds.add(rawLive.firstOrNull()?.epgChannelId) }
                    rawLive.associate { ch ->
                        val epg = ch.epgChannelId ?: "none"
                        ch.id to slot(ch.sourceId, epg, "Prog-$epg")
                    }
                },
                loadHistory = { _, _, libScope -> HistoryLists(scope = libScope) },
                ioDispatcher = Dispatchers.Default,
                stopTimeoutMs = 5_000L,
            )

            val collector = scope.launch { feeds.favouriteLists.collect() }
            awaitUntil {
                feeds.favouriteLists.value.live.map { it.name } == listOf("Old News") &&
                    feeds.favouriteLists.value.onNow[1L]?.now?.title == "Prog-epg-old" &&
                    feeds.favouriteLists.value.movies.map { it.name } == listOf("Movie A")
            }
            assertEquals(1, onNowCalls.get())

            // 1. Same-count movie replacement (e.g. local sync swaps Movie A for Movie B).
            currentMovies.set(listOf(MovieEntity(id = 11L, sourceId = 1L, name = "Movie B", streamUrl = "https://example.invalid/m/11")))
            movieCount.emit(1)
            awaitUntil { feeds.favouriteLists.value.movies.map { it.name } == listOf("Movie B") }

            // 2. Provider renames favorite channel and fixes its guide ID with count still 1.
            currentChannels.set(listOf(channel(1L, 1L, "Renamed News", epgId = "epg-fixed")))
            liveCount.emit(1)
            awaitUntil {
                feeds.favouriteLists.value.live.map { it.name } == listOf("Renamed News") &&
                    feeds.favouriteLists.value.onNow[1L]?.now?.title == "Prog-epg-fixed"
            }
            assertTrue(synchronized(seenEpgIds) { seenEpgIds.last() == "epg-fixed" })

            // 3. Same-count channel replacement (channel 1 replaced by channel 2).
            currentChannels.set(listOf(channel(2L, 1L, "Channel Two", epgId = "epg-two")))
            liveCount.emit(1)
            awaitUntil {
                feeds.favouriteLists.value.live.map { it.id } == listOf(2L) &&
                    feeds.favouriteLists.value.onNow[2L]?.now?.title == "Prog-epg-two"
            }

            // 4. Unrelated channel table write (favorite rows unchanged): loadOnNow must not re-run.
            val onNowBeforeUnrelated = onNowCalls.get()
            val loadsBeforeUnrelated = favLoadCalls.get()
            liveCount.emit(1)
            awaitUntil { favLoadCalls.get() > loadsBeforeUnrelated }
            delay(40L)
            assertEquals("unchanged favorites must not re-query the guide", onNowBeforeUnrelated, onNowCalls.get())

            // 5. External order change in content_order (same count, reversed list).
            currentChannels.set(
                listOf(
                    channel(3L, 1L, "Channel Three", epgId = "epg-three"),
                    channel(2L, 1L, "Channel Two", epgId = "epg-two"),
                ),
            )
            orderUpdates.emit(listOf("favorites"))
            awaitUntil { feeds.favouriteLists.value.live.map { it.id } == listOf(3L, 2L) }

            // 6. Minute tick refreshes only the guide, never the favorite snapshots.
            val loadsBeforeTick = favLoadCalls.get()
            val onNowBeforeTick = onNowCalls.get()
            feeds.refreshOnNow()
            awaitUntil { onNowCalls.get() > onNowBeforeTick }
            delay(40L)
            assertEquals("minute tick must not reload favorite snapshots", loadsBeforeTick, favLoadCalls.get())

            collector.cancel()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `history skips auxiliary timestamp, progress, and latest-episode queries when no visible movies or series survive`() = runBlocking {
        val watchedCalls = AtomicInteger(0)
        val movieProgressCalls = AtomicInteger(0)
        val latestEpisodesCalls = AtomicInteger(0)

        val sealedAll = mapOf(
            MediaType.LIVE to SectionCustomizations(),
            MediaType.MOVIE to SectionCustomizations(
                lockedCategories = setOf("1:10"),
                sealedCategories = setOf("1:10"),
                sealedCategoryIds = setOf(10L),
            ),
            MediaType.SERIES to SectionCustomizations(
                lockedCategories = setOf("1:20"),
                sealedCategories = setOf("1:20"),
                sealedCategoryIds = setOf(20L),
            ),
        )
        val scope = scopeOf(ActiveProfileSources(1L, listOf(source(1L))), sealedAll)
        val lockedMovie = MovieEntity(id = 1L, sourceId = 1L, categoryId = 10L, name = "Locked Film", streamUrl = "")
        val lockedSeries = SeriesEntity(id = 2L, sourceId = 1L, categoryId = 20L, name = "Locked Show")

        val result = buildHistoryLists(
            profileId = 1L,
            libScope = scope,
            visible = sealedAll,
            loadLive = { emptyList() },
            loadMovies = { listOf(lockedMovie) },
            loadSeries = { listOf(lockedSeries) },
            loadWatched = { watchedCalls.incrementAndGet(); emptyList() },
            loadMovieProgress = { movieProgressCalls.incrementAndGet(); emptyList() },
            loadLatestEpisodes = { latestEpisodesCalls.incrementAndGet(); emptyList() },
        )

        assertTrue(result.movies.isEmpty())
        assertTrue(result.series.isEmpty())
        assertEquals(0, watchedCalls.get())
        assertEquals(0, movieProgressCalls.get())
        assertEquals(0, latestEpisodesCalls.get())
    }

    @Test
    fun `relocking on the same profile clears an open Move and hides a saved menu target`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            val liveVis = MutableStateFlow(SectionCustomizations())
            val openChan = channel(1L, 1L, "News", categoryId = 1L)
            val lockedChan = channel(2L, 1L, "Secret Channel", categoryId = 99L)
            val moveState = AtomicReference<FavouriteMove?>(null)

            val feeds = LibraryFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = flowOf(ActiveProfileSources(1L, listOf(source(1L)))),
                observeVisibleSection = { _, type -> if (type == MediaType.LIVE) liveVis else flowOf(SectionCustomizations()) },
                countItems = { _, type, _, sealedIds ->
                    flowOf(
                        if (type != MediaType.LIVE) 0
                        else listOf(openChan, lockedChan).count { it.categoryId !in sealedIds },
                    )
                },
                loadFavourites = { _, visible, libScope ->
                    val sealed = LibrarySealed(visible)
                    val kept = listOf(openChan, lockedChan).filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
                    LoadedFavourites(libScope, kept, visible.getValue(MediaType.LIVE), kept, emptyList(), emptyList())
                },
                loadOnNow = { _, _, _, _ -> emptyMap() },
                loadHistory = { _, _, libScope -> HistoryLists(scope = libScope) },
                onScopeInvalidated = { nextScope ->
                    val current = moveState.get()
                    if (current != null && !current.matches(nextScope)) moveState.set(null)
                },
                ioDispatcher = Dispatchers.Default,
                stopTimeoutMs = 5_000L,
            )

            val collectors = listOf(
                scope.launch { feeds.activeScope.collect() },
                scope.launch { feeds.favouriteLists.collect() },
            )
            awaitUntil { feeds.favouriteLists.value.live.size == 2 && feeds.activeScope.value.ready }

            val unlockedScope = feeds.activeScope.value
            val startedMove = FavouriteMove(
                type = MediaType.LIVE,
                ids = listOf(1L, 2L),
                names = listOf("News", "Secret Channel"),
                index = 1,
                scope = unlockedScope,
            )
            moveState.set(startedMove)

            val savedMenu = (MediaType.LIVE to 2L) to "Secret Channel"
            val unlockedKeys = listOf(MediaType.LIVE to 1L, MediaType.LIVE to 2L)
            assertEquals(savedMenu, visibleMenuTarget(savedMenu, unlockedScope, unlockedKeys))
            assertEquals(startedMove, commitMoveIfValid(startedMove, unlockedScope))

            // Relock category 99 while Move and long-press menu are open (same profile).
            liveVis.value = SectionCustomizations(
                lockedCategories = setOf("1:99"),
                sealedCategories = setOf("1:99"),
                sealedCategoryIds = setOf(99L),
            )
            awaitUntil {
                feeds.activeScope.value != unlockedScope &&
                    feeds.activeScope.value.ready &&
                    feeds.favouriteLists.value.live.map { it.id } == listOf(1L)
            }

            // Open Move is cleared by scope invalidation, and stale Move cannot commit.
            assertEquals(null, moveState.get())
            assertEquals(null, commitMoveIfValid(startedMove, feeds.activeScope.value))

            // Saved menu target for the newly sealed row is hidden immediately.
            val relockedKeys = feeds.favouriteLists.value.live.map { MediaType.LIVE to it.id }
            assertEquals(null, visibleMenuTarget(savedMenu, feeds.activeScope.value, relockedKeys))

            collectors.forEach { it.cancel() }
        } finally {
            scope.cancel()
        }
    }
}
