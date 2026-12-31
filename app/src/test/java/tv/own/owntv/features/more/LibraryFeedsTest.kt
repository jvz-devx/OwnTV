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
import kotlinx.coroutines.flow.Flow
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
import tv.own.owntv.core.customize.CustomizeKeys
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

    private fun source(id: Long, lastSyncAt: Long? = null) = SourceEntity(
        id = id,
        name = "Source $id",
        type = SourceType.M3U,
        url = "https://example.invalid/$id.m3u",
        lastSyncAt = lastSyncAt,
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

    private fun createFeeds(
        scope: CoroutineScope,
        activeProfileIds: Flow<Long>,
        activeSources: Flow<ActiveProfileSources>,
        observeVisibleSection: (profileId: Long, type: MediaType) -> Flow<SectionCustomizations> = { _, _ -> flowOf(SectionCustomizations()) },
        countItems: (source: LibrarySourceKey, type: MediaType, favorites: Boolean, sealedIds: Set<Long>) -> Flow<Int>,
        observeFavoriteOrder: (profileId: Long) -> Flow<Any?> = { flowOf(Unit) },
        loadFavouriteLive: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> Pair<List<ChannelEntity>, List<ChannelEntity>> = { _, _ -> emptyList<ChannelEntity>() to emptyList() },
        loadFavouriteMovies: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<MovieEntity> = { _, _ -> emptyList() },
        loadFavouriteSeries: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<SeriesEntity> = { _, _ -> emptyList() },
        loadOnNow: suspend (profileId: Long, rawLive: List<ChannelEntity>, liveCust: SectionCustomizations, atMs: Long) -> Map<Long, GuideSlot> = { _, _, _, _ -> emptyMap() },
        loadHistoryLive: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<HistoryEntry> = { _, _ -> emptyList() },
        loadHistoryMovies: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<HistoryEntry> = { _, _ -> emptyList() },
        loadHistorySeries: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<HistoryEntry> = { _, _ -> emptyList() },
        onProfileChanged: () -> Unit = {},
        onScopeInvalidated: (LibraryScope) -> Unit = {},
        stopTimeoutMs: Long = 5_000L,
    ) = LibraryFeeds(
        scope = scope,
        activeProfileIds = activeProfileIds,
        activeSources = activeSources,
        observeVisibleSection = observeVisibleSection,
        countItems = countItems,
        observeFavoriteOrder = observeFavoriteOrder,
        loadFavouriteLive = loadFavouriteLive,
        loadFavouriteMovies = loadFavouriteMovies,
        loadFavouriteSeries = loadFavouriteSeries,
        loadOnNow = loadOnNow,
        loadHistoryLive = loadHistoryLive,
        loadHistoryMovies = loadHistoryMovies,
        loadHistorySeries = loadHistorySeries,
        onProfileChanged = onProfileChanged,
        onScopeInvalidated = onScopeInvalidated,
        ioDispatcher = Dispatchers.Default,
        stopTimeoutMs = stopTimeoutMs,
    )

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

            val feeds = createFeeds(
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
                loadFavouriteLive = { src, visible ->
                    val sealed = LibrarySealed(visible)
                    val raw = if (src.profileId == 1L) listOf(aChan) else listOf(bOpen, bLocked)
                    val kept = raw.filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
                    kept to kept
                },
                loadHistoryLive = { src, _ ->
                    listOf(HistoryEntry(MediaType.LIVE, src.profileId, "History ${src.profileId}", null, null, null, null, 100L, 0L, 0L))
                },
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
            val guideCall = AtomicInteger(0)

            val feeds = createFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = sourcesFlow,
                countItems = { _, type, _, _ ->
                    // Equal counts on A and B.
                    flowOf(if (type == MediaType.LIVE) 1 else 0)
                },
                loadFavouriteLive = { src, _ ->
                    val rows = if (src.profileId == 1L) listOf(aChan) else listOf(bChan)
                    rows to rows
                },
                loadOnNow = { pid, _, _, _ ->
                    val call = guideCall.incrementAndGet()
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
                loadHistoryLive = { src, _ ->
                    listOf(HistoryEntry(MediaType.LIVE, src.profileId, "H-${src.profileId}", null, null, null, null, 1L, 0L, 0L))
                },
                onProfileChanged = { profileChangedCount.incrementAndGet() },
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

            val feeds = createFeeds(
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
                loadFavouriteLive = { _, visible ->
                    val sealed = LibrarySealed(visible)
                    val kept = listOf(openChan, adultChan).filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
                    kept to kept
                },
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

            val feeds = createFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = currentSources,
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
                loadFavouriteLive = { src, _ ->
                    favLoadCalls.incrementAndGet()
                    val count = liveCount.value
                    val rows = (1..count).map { idx -> channel(idx.toLong(), src.live.first(), "Ch $idx") }
                    rows to rows
                },
                loadOnNow = { _, rawLive, _, _ ->
                    rawLive.associate { it.id to slot(it.sourceId, "epg-${it.id}", "Now ${it.id}") }
                },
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
            val liveLoadCalls = AtomicInteger(0)
            val movieLoadCalls = AtomicInteger(0)
            val onNowCalls = AtomicInteger(0)
            val seenEpgIds = mutableListOf<String?>()

            val feeds = createFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = flowOf(ActiveProfileSources(1L, listOf(source(1L)))),
                countItems = { _, type, _, _ ->
                    when (type) {
                        MediaType.LIVE -> liveCount
                        MediaType.MOVIE -> movieCount
                        else -> flowOf(0)
                    }
                },
                observeFavoriteOrder = { orderUpdates },
                loadFavouriteLive = { _, _ ->
                    liveLoadCalls.incrementAndGet()
                    val chs = currentChannels.get()
                    chs to chs
                },
                loadFavouriteMovies = { _, _ ->
                    movieLoadCalls.incrementAndGet()
                    currentMovies.get()
                },
                loadOnNow = { _, rawLive, _, _ ->
                    onNowCalls.incrementAndGet()
                    synchronized(seenEpgIds) { seenEpgIds.add(rawLive.firstOrNull()?.epgChannelId) }
                    rawLive.associate { ch ->
                        val epg = ch.epgChannelId ?: "none"
                        ch.id to slot(ch.sourceId, epg, "Prog-$epg")
                    }
                },
            )

            val collector = scope.launch { feeds.favouriteLists.collect() }
            awaitUntil {
                feeds.favouriteLists.value.live.map { it.name } == listOf("Old News") &&
                    feeds.favouriteLists.value.onNow[1L]?.now?.title == "Prog-epg-old" &&
                    feeds.favouriteLists.value.movies.map { it.name } == listOf("Movie A")
            }
            assertEquals(1, onNowCalls.get())

            // 1. Same-count movie replacement: updates movies without reloading live channels or guide.
            val liveBeforeMovie = liveLoadCalls.get()
            currentMovies.set(listOf(MovieEntity(id = 11L, sourceId = 1L, name = "Movie B", streamUrl = "https://example.invalid/m/11")))
            movieCount.emit(1)
            awaitUntil { feeds.favouriteLists.value.movies.map { it.name } == listOf("Movie B") }
            assertEquals("movie-only change must not reload live channels", liveBeforeMovie, liveLoadCalls.get())
            assertEquals("movie-only change must not re-query the guide", 1, onNowCalls.get())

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
            val loadsBeforeUnrelated = liveLoadCalls.get()
            liveCount.emit(1)
            awaitUntil { liveLoadCalls.get() > loadsBeforeUnrelated }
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
            val liveLoadsBeforeTick = liveLoadCalls.get()
            val movieLoadsBeforeTick = movieLoadCalls.get()
            val onNowBeforeTick = onNowCalls.get()
            feeds.refreshOnNow()
            awaitUntil { onNowCalls.get() > onNowBeforeTick }
            delay(40L)
            assertEquals("minute tick must not reload live favorites", liveLoadsBeforeTick, liveLoadCalls.get())
            assertEquals("minute tick must not reload movie favorites", movieLoadsBeforeTick, movieLoadCalls.get())

            collector.cancel()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `timestamp-only source update and same-scope display rename keep counts and rows intact`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            val sources = MutableStateFlow(ActiveProfileSources(1L, listOf(source(1L, lastSyncAt = 100L))))
            val liveVis = MutableStateFlow(SectionCustomizations())
            val ch = channel(1L, 1L, "Provider Name", categoryId = 1L)
            val visibilityStarts = AtomicInteger(0)
            val countStarts = AtomicInteger(0)
            val movieLoads = AtomicInteger(0)
            val renameGate = CompletableDeferred<Unit>()
            val delaySecondLiveLoad = AtomicBoolean(false)

            val feeds = createFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = sources,
                observeVisibleSection = { _, type ->
                    if (type == MediaType.LIVE) {
                        liveVis.onStart { visibilityStarts.incrementAndGet() }
                    } else {
                        flowOf(SectionCustomizations())
                    }
                },
                countItems = { _, type, _, _ ->
                    if (type == MediaType.LIVE) {
                        flowOf(1).onStart { countStarts.incrementAndGet() }
                    } else {
                        flowOf(0)
                    }
                },
                loadFavouriteLive = { _, visible ->
                    if (delaySecondLiveLoad.get()) renameGate.await()
                    val sealed = LibrarySealed(visible)
                    listOf(ch) to listOf(sealed.named(ch))
                },
                loadFavouriteMovies = { _, _ ->
                    movieLoads.incrementAndGet()
                    emptyList()
                },
            )

            val seenScopesReady = mutableListOf<Boolean>()
            val seenCounts = mutableListOf<Int>()
            val seenLiveSizes = mutableListOf<Int>()
            val collectors = listOf(
                scope.launch { feeds.activeScope.collect { synchronized(seenScopesReady) { seenScopesReady.add(it.ready) } } },
                scope.launch { feeds.favorites.collect { synchronized(seenCounts) { seenCounts.add(it.live) } } },
                scope.launch { feeds.favouriteLists.collect { synchronized(seenLiveSizes) { seenLiveSizes.add(it.live.size) } } },
            )

            awaitUntil { feeds.favouriteLists.value.live.map { it.name } == listOf("Provider Name") && feeds.favorites.value.live == 1 }
            synchronized(seenScopesReady) { seenScopesReady.clear() }
            synchronized(seenCounts) { seenCounts.clear() }
            synchronized(seenLiveSizes) { seenLiveSizes.clear() }

            // 1. Sync finishes and writes SourceEntity.lastSyncAt: must not restart visibility, counts, or empty lists.
            sources.value = ActiveProfileSources(1L, listOf(source(1L, lastSyncAt = 200L)))
            delay(50L)
            assertEquals("lastSyncAt must not restart visibility", 1, visibilityStarts.get())
            assertEquals("lastSyncAt must not restart counts", 1, countStarts.get())
            assertTrue(feeds.activeScope.value.ready)
            assertEquals(1, feeds.favorites.value.live)
            assertEquals(listOf("Provider Name"), feeds.favouriteLists.value.live.map { it.name })

            // 2. Same-scope display rename with delayed live load: old rows and counts stay intact while reloading.
            delaySecondLiveLoad.set(true)
            val moviesBeforeRename = movieLoads.get()
            liveVis.value = SectionCustomizations(itemNames = mapOf(CustomizeKeys.channel(ch) to "Custom Name"))
            delay(50L)
            assertTrue("same-scope rename must keep activeScope ready", feeds.activeScope.value.ready)
            assertEquals("same-scope rename must not clear counts", 1, feeds.favorites.value.live)
            assertEquals("same-scope rename must keep valid rows until refresh finishes", listOf("Provider Name"), feeds.favouriteLists.value.live.map { it.name })
            assertEquals("same-scope rename must not restart counts", 1, countStarts.get())

            renameGate.complete(Unit)
            awaitUntil { feeds.favouriteLists.value.live.map { it.name } == listOf("Custom Name") }
            assertEquals("live-only rename must not reload movies", moviesBeforeRename, movieLoads.get())
            assertFalse("scope must never drop to unready during lastSyncAt or display rename", synchronized(seenScopesReady) { false in seenScopesReady })
            assertFalse("counts must never flash to zero", synchronized(seenCounts) { 0 in seenCounts })
            assertFalse("rows must never flash empty", synchronized(seenLiveSizes) { 0 in seenLiveSizes })

            collectors.forEach { it.cancel() }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `column badge skips content_order, unrelated catalog writes skip other types, and favorite bursts avoid repeated reads`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeProfile = MutableStateFlow(1L)
            val favLiveCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(1) }
            val favMovieCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(1) }
            val favSeriesCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(0) }
            val histLiveCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(1) }
            val histMovieCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(0) }
            val histSeriesCount = MutableSharedFlow<Int>(replay = 1).apply { tryEmit(1) }
            val orderUpdates = MutableSharedFlow<List<String>>(replay = 1).apply { tryEmit(listOf("favorites")) }

            val orderSubStarts = AtomicInteger(0)
            val favLiveLoads = AtomicInteger(0)
            val favMovieLoads = AtomicInteger(0)
            val favSeriesLoads = AtomicInteger(0)
            val onNowCalls = AtomicInteger(0)
            val histLiveLoads = AtomicInteger(0)
            val histMovieLoads = AtomicInteger(0)
            val histSeriesLoads = AtomicInteger(0)

            val currentMovies = AtomicReference(listOf(MovieEntity(id = 10L, sourceId = 1L, name = "M1", streamUrl = "")))
            val ch = channel(1L, 1L, "Ch1")
            val histCh = HistoryEntry(MediaType.LIVE, 1L, "Ch1", null, ch, null, null, 100L, 0L, 0L)
            val histSeries = HistoryEntry(MediaType.SERIES, 2L, "Show", null, null, null, null, 200L, 0L, 0L)

            val feeds = createFeeds(
                scope = scope,
                activeProfileIds = activeProfile,
                activeSources = flowOf(ActiveProfileSources(1L, listOf(source(1L)))),
                countItems = { _, type, favorites, _ ->
                    when {
                        favorites && type == MediaType.LIVE -> favLiveCount
                        favorites && type == MediaType.MOVIE -> favMovieCount
                        favorites -> favSeriesCount
                        type == MediaType.LIVE -> histLiveCount
                        type == MediaType.MOVIE -> histMovieCount
                        else -> histSeriesCount
                    }
                },
                observeFavoriteOrder = { orderUpdates.onStart { orderSubStarts.incrementAndGet() } },
                loadFavouriteLive = { _, _ -> favLiveLoads.incrementAndGet(); listOf(ch) to listOf(ch) },
                loadFavouriteMovies = { _, _ -> favMovieLoads.incrementAndGet(); currentMovies.get() },
                loadFavouriteSeries = { _, _ -> favSeriesLoads.incrementAndGet(); emptyList() },
                loadOnNow = { _, _, _, _ -> onNowCalls.incrementAndGet(); emptyMap() },
                loadHistoryLive = { _, _ -> histLiveLoads.incrementAndGet(); listOf(histCh) },
                loadHistoryMovies = { _, _ -> histMovieLoads.incrementAndGet(); emptyList() },
                loadHistorySeries = { _, _ -> histSeriesLoads.incrementAndGet(); listOf(histSeries) },
            )

            // 1. Column badge alone (feeds.favorites without feeds.favouriteLists): 0 content_order subscriptions.
            val badgeJob = scope.launch { feeds.favorites.collect() }
            awaitUntil { feeds.favorites.value.total == 2 }
            delay(30L)
            assertEquals("column badge alone must not observe content_order", 0, orderSubStarts.get())

            // 2. Open History and trigger an unrelated movies table write: live and series loaders must not re-run.
            val histEmissions = AtomicInteger(0)
            val histJob = scope.launch { feeds.historyLists.collect { if (it.scope.ready) histEmissions.incrementAndGet() } }
            awaitUntil { feeds.historyLists.value.series.size == 1 }
            val histEmissionsBefore = histEmissions.get()

            histMovieCount.emit(0)
            awaitUntil { histMovieLoads.get() == 2 }
            delay(40L)
            assertEquals("unrelated movie write must not re-read history live", 1, histLiveLoads.get())
            assertEquals("unrelated movie write must not re-read history series", 1, histSeriesLoads.get())
            assertEquals("unchanged history must not emit to main thread", histEmissionsBefore, histEmissions.get())

            // 3. Open Favorites and simulate one favorite-movie write invalidating all three favorite count queries separately.
            val favJob = scope.launch { feeds.favouriteLists.collect() }
            awaitUntil { feeds.favouriteLists.value.movies.map { it.name } == listOf("M1") }
            assertEquals(1, orderSubStarts.get())
            assertEquals(1, favLiveLoads.get())
            assertEquals(1, favMovieLoads.get())
            assertEquals(1, favSeriesLoads.get())
            assertEquals(1, onNowCalls.get())

            currentMovies.set(
                listOf(
                    MovieEntity(id = 10L, sourceId = 1L, name = "M1", streamUrl = ""),
                    MovieEntity(id = 11L, sourceId = 1L, name = "M2", streamUrl = ""),
                ),
            )
            // Room invalidates all three favorite count queries on a favorites table write.
            favLiveCount.emit(1)
            favMovieCount.emit(2)
            favSeriesCount.emit(0)
            awaitUntil { feeds.favouriteLists.value.movies.map { it.name } == listOf("M1", "M2") }
            delay(40L)
            assertTrue("live should reload at most once in the burst, got ${favLiveLoads.get()}", favLiveLoads.get() <= 2)
            assertTrue("movies should reload at most once in the burst, got ${favMovieLoads.get()}", favMovieLoads.get() <= 2)
            assertTrue("series should reload at most once in the burst, got ${favSeriesLoads.get()}", favSeriesLoads.get() <= 2)
            assertEquals("unchanged live channels must not re-run loadOnNow", 1, onNowCalls.get())

            // 4. Order-only edit reloads snapshots once without restarting count subscriptions.
            val movieLoadsBeforeOrder = favMovieLoads.get()
            currentMovies.set(
                listOf(
                    MovieEntity(id = 11L, sourceId = 1L, name = "M2", streamUrl = ""),
                    MovieEntity(id = 10L, sourceId = 1L, name = "M1", streamUrl = ""),
                ),
            )
            orderUpdates.emit(listOf("favorites"))
            awaitUntil { feeds.favouriteLists.value.movies.map { it.name } == listOf("M2", "M1") }
            assertEquals(movieLoadsBeforeOrder + 1, favMovieLoads.get())

            badgeJob.cancel()
            histJob.cancel()
            favJob.cancel()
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

            val feeds = createFeeds(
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
                loadFavouriteLive = { _, visible ->
                    val sealed = LibrarySealed(visible)
                    val kept = listOf(openChan, lockedChan).filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
                    kept to kept
                },
                onScopeInvalidated = { nextScope ->
                    val current = moveState.get()
                    if (current != null && !current.matches(nextScope)) moveState.set(null)
                },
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
