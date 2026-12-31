package tv.own.owntv.features.more

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.sealsItemIn
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.live.GuideSlot
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.ActiveProfileSources

/** Current active profile, enabled source ids per section, and sealed category stamp. */
data class LibraryScope(
    val profileId: Long = -1L,
    val sectionSources: List<List<Long>> = emptyList(),
    val lockKey: List<Pair<Set<String>, Set<Long>>> = emptyList(),
    val ready: Boolean = false,
)

/**
 * Profile id and ordered enabled source ids per section.
 *
 * Projected from [ActiveProfileSources] before observing visibility so source-row metadata writes such
 * as `lastSyncAt` never restart Library queries or clear valid rows on screen.
 */
internal data class LibrarySourceKey(
    val profileId: Long = -1L,
    val live: List<Long> = emptyList(),
    val movies: List<Long> = emptyList(),
    val series: List<Long> = emptyList(),
    val playlistCount: Int = 0,
) {
    fun sourceIdsFor(type: MediaType): List<Long> = when (type) {
        MediaType.LIVE -> live
        MediaType.MOVIE -> movies
        MediaType.SERIES, MediaType.EPISODE -> series
    }

    val sectionSources: List<List<Long>> get() = listOf(live, movies, series)
}

internal fun ActiveProfileSources.toLibrarySourceKey(): LibrarySourceKey = LibrarySourceKey(
    profileId = profileId,
    live = liveSourceIds,
    movies = movieSourceIds,
    series = seriesSourceIds,
    playlistCount = sources.size,
)

internal val LIBRARY_TYPES = listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)

internal fun scopeOf(source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>): LibraryScope =
    LibraryScope(
        profileId = source.profileId,
        sectionSources = source.sectionSources,
        lockKey = LIBRARY_TYPES.map { type ->
            val section = visible[type]
            (section?.sealedCategories ?: emptySet()) to (section?.sealedCategoryIds ?: emptySet())
        },
        ready = source.profileId >= 0L && LIBRARY_TYPES.all { it in visible },
    )

internal fun scopeOf(ctx: ActiveProfileSources, visible: Map<MediaType, SectionCustomizations>): LibraryScope =
    scopeOf(ctx.toLibrarySourceKey(), visible)

/** Display renames and fail-closed lock checks derived from one profile's visibility snapshot. */
internal class LibrarySealed(private val visible: Map<MediaType, SectionCustomizations>) {
    /** Fail-closed: if a section's visibility is missing, treat every item in it as sealed. */
    fun holds(type: MediaType, categoryId: Long?): Boolean {
        val section = visible[type] ?: return true
        return section.sealsItemIn(categoryId)
    }

    fun named(ch: ChannelEntity): ChannelEntity = visible[MediaType.LIVE]?.let { ch.copy(name = it.displayName(ch)) } ?: ch
    fun named(m: MovieEntity): MovieEntity = visible[MediaType.MOVIE]?.let { m.copy(name = it.displayName(m)) } ?: m
    fun named(s: SeriesEntity): SeriesEntity = visible[MediaType.SERIES]?.let { s.copy(name = it.displayName(s)) } ?: s
}

/**
 * Profile-, source-, and lock-scoped flows for the Library's Favorites and History pages.
 *
 * Switching the active profile, ordered section source selection, or lock state cancels any in-flight reads
 * immediately, clears retained state, and notifies [onScopeInvalidated]. Non-access updates within the same
 * scope (such as a sync finishing and writing `lastSyncAt`, or a display rename) keep valid rows on screen
 * while refreshing only the affected type off the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class LibraryFeeds(
    private val scope: CoroutineScope,
    activeProfileIds: Flow<Long>,
    activeSources: Flow<ActiveProfileSources>,
    private val observeVisibleSection: (profileId: Long, type: MediaType) -> Flow<SectionCustomizations>,
    private val countItems: (source: LibrarySourceKey, type: MediaType, favorites: Boolean, sealedIds: Set<Long>) -> Flow<Int>,
    private val observeFavoriteOrder: (profileId: Long) -> Flow<Any?> = { flowOf(Unit) },
    private val loadFavouriteLive: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> Pair<List<ChannelEntity>, List<ChannelEntity>>,
    private val loadFavouriteMovies: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<MovieEntity>,
    private val loadFavouriteSeries: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<SeriesEntity>,
    private val loadOnNow: suspend (profileId: Long, rawLive: List<ChannelEntity>, liveCust: SectionCustomizations, atMs: Long) -> Map<Long, GuideSlot>,
    private val loadHistoryLive: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<HistoryEntry>,
    private val loadHistoryMovies: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<HistoryEntry>,
    private val loadHistorySeries: suspend (source: LibrarySourceKey, visible: Map<MediaType, SectionCustomizations>) -> List<HistoryEntry>,
    private val onProfileChanged: () -> Unit = {},
    private val onScopeInvalidated: (LibraryScope) -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val stopTimeoutMs: Long = 5_000L,
) {
    private data class ScopeHeader(
        val source: LibrarySourceKey,
        val scope: LibraryScope,
    )

    private data class ScopedVisibility(
        val source: LibrarySourceKey,
        val visible: Map<MediaType, SectionCustomizations>,
        val scope: LibraryScope,
    )

    private data class ScopedCounts(
        val source: LibrarySourceKey,
        val scope: LibraryScope,
        val counts: TypeCounts,
        val liveTick: Long,
        val movieTick: Long,
        val seriesTick: Long,
    )

    private data class FavTrigger(
        val counts: ScopedCounts,
        val visible: Map<MediaType, SectionCustomizations>,
        val orderTick: Long,
        val guideTick: Int,
    )

    private val _activeProfileId = MutableStateFlow(-1L)
    val activeProfileId: StateFlow<Long> = _activeProfileId.asStateFlow()

    private val _activeScope = MutableStateFlow(LibraryScope())
    val activeScope: StateFlow<LibraryScope> = _activeScope.asStateFlow()

    private val onNowTick = MutableStateFlow(0)

    private val _favorites = MutableStateFlow(TypeCounts())
    val favorites: StateFlow<TypeCounts> = _favorites.asStateFlow()

    private val _history = MutableStateFlow(TypeCounts())
    val history: StateFlow<TypeCounts> = _history.asStateFlow()

    private val _favouriteLists = MutableStateFlow(FavouriteLists())
    val favouriteLists: StateFlow<FavouriteLists> = _favouriteLists.asStateFlow()

    private val _historyLists = MutableStateFlow(HistoryLists())
    val historyLists: StateFlow<HistoryLists> = _historyLists.asStateFlow()

    private val _playlistCount = MutableStateFlow(0)
    val playlistCount: StateFlow<Int> = _playlistCount.asStateFlow()

    // Stop immediately and drop replay when no leaf Library flow is active, avoiding chained 5 s tails.
    // Projecting to LibrarySourceKey ignores unrelated SourceEntity metadata writes such as lastSyncAt.
    private val sourceContext: SharedFlow<LibrarySourceKey> = activeSources
        .map { it.toLibrarySourceKey() }
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), replay = 1)

    // Never pair a profile id with another profile's source list; a mismatch immediately cancels downstream work.
    private val scopedSources: Flow<LibrarySourceKey?> = combine(_activeProfileId, sourceContext) { pid, src ->
        if (pid >= 0L && src.profileId == pid) src else null
    }.distinctUntilChanged()

    private val visibleFeed: SharedFlow<ScopedVisibility?> = scopedSources
        .flatMapLatest { src ->
            if (src == null) {
                flowOf<ScopedVisibility?>(null)
            } else {
                observeVisibleAll(src.profileId)
                    .map<Map<MediaType, SectionCustomizations>, ScopedVisibility?> { visible ->
                        ScopedVisibility(src, visible, scopeOf(src, visible))
                    }
                    // Emit null on every profile or ordered-source change so downstream queries cancel at once.
                    .onStart { emit(null) }
            }
        }
        .onEach { sv ->
            if (sv == null) {
                val cleared = LibraryScope(profileId = _activeProfileId.value, ready = false)
                _activeScope.value = cleared
                clearData()
                onScopeInvalidated(cleared)
            } else if (sv.source.profileId == _activeProfileId.value) {
                val prev = _activeScope.value
                _activeScope.value = sv.scope
                if (prev != sv.scope) {
                    clearMismatched(sv.scope)
                    onScopeInvalidated(sv.scope)
                }
            }
        }
        .onCompletion {
            val cleared = LibraryScope(profileId = _activeProfileId.value, ready = false)
            _activeScope.value = cleared
            onScopeInvalidated(cleared)
        }
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), replay = 1)

    // Emits only on access-scope transitions (profile, ordered section sources, or lock state); display renames
    // keep the same ScopeHeader so count queries do not restart and valid rows stay on screen during refresh.
    private val scopeFeed: SharedFlow<ScopeHeader?> = visibleFeed
        .map { sv -> sv?.let { ScopeHeader(it.source, it.scope) } }
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), replay = 1)

    // One shared count subscription per page type so the column badge and the page body share Room queries.
    private val favoriteCountsFeed: SharedFlow<ScopedCounts?> = countsFeed(favorites = true)
    private val historyCountsFeed: SharedFlow<ScopedCounts?> = countsFeed(favorites = false)

    init {
        scope.launch {
            var lastValidProfile = -1L
            activeProfileIds.distinctUntilChanged().collect { pid ->
                val prev = _activeProfileId.value
                _activeProfileId.value = pid
                if (pid != prev) {
                    val cleared = LibraryScope(profileId = pid, ready = false)
                    _activeScope.value = cleared
                    clearRetained()
                    onScopeInvalidated(cleared)
                    if (pid >= 0L && lastValidProfile >= 0L && pid != lastValidProfile) {
                        onProfileChanged()
                    }
                    if (pid >= 0L) lastValidProfile = pid
                }
            }
        }

        bindScoped(
            state = _activeScope,
            empty = LibraryScope(),
            upstream = scopeFeed.map { it?.scope ?: LibraryScope(profileId = _activeProfileId.value, ready = false) },
            onStop = { _activeScope.value = LibraryScope(profileId = _activeProfileId.value, ready = false) },
        )
        bindScoped(
            state = _playlistCount,
            empty = 0,
            upstream = scopedSources.map { it?.playlistCount ?: 0 },
        )
        bindScoped(
            state = _favorites,
            empty = TypeCounts(),
            upstream = favoriteCountsFeed.map { it?.counts ?: TypeCounts() },
            accept = { !it.scope.ready || it.scope == _activeScope.value },
        )
        bindScoped(
            state = _history,
            empty = TypeCounts(),
            upstream = historyCountsFeed.map { it?.counts ?: TypeCounts() },
            accept = { !it.scope.ready || it.scope == _activeScope.value },
        )
        bindScoped(
            state = _favouriteLists,
            empty = FavouriteLists(),
            upstream = scopeFeed.flatMapLatest { header ->
                if (header == null || !header.scope.ready) {
                    flowOf(FavouriteLists())
                } else {
                    flow {
                        val libScope = header.scope
                        val countsForScope = favoriteCountsFeed.mapNotNull { it?.takeIf { sc -> sc.scope == libScope } }
                        val visibleForScope = visibleFeed.mapNotNull { it?.takeIf { sv -> sv.scope == libScope }?.visible }
                        // Order is observed only while the Favorites page body is subscribed, never for the column badge.
                        val orderTicks = observeFavoriteOrder(libScope.profileId).countedAny()

                        var lastLiveTick = -1L
                        var lastMovieTick = -1L
                        var lastSeriesTick = -1L
                        var lastOrderTick = -1L
                        var lastVisible: Map<MediaType, SectionCustomizations>? = null
                        var lastGuideTick = -1
                        var rawLive: List<ChannelEntity> = emptyList()
                        var live: List<ChannelEntity> = emptyList()
                        var movies: List<MovieEntity> = emptyList()
                        var series: List<SeriesEntity> = emptyList()
                        var onNow: Map<Long, GuideSlot> = emptyMap()
                        var now = 0L
                        var hasEmitted = false
                        var lastGuideRaw: List<ChannelEntity>? = null
                        var lastGuideCust: SectionCustomizations? = null
                        var lastPublished: FavouriteLists? = null

                        combine(countsForScope, visibleForScope, orderTicks, onNowTick, ::FavTrigger)
                            .conflate()
                            .collect { (sc, vis, orderTick, guideTick) ->
                                val orderChanged = lastOrderTick >= 0L && orderTick != lastOrderTick
                                val liveVis = vis.getValue(MediaType.LIVE)
                                val movieVis = vis.getValue(MediaType.MOVIE)
                                val seriesVis = vis.getValue(MediaType.SERIES)

                                if (!hasEmitted || sc.liveTick != lastLiveTick || orderChanged || liveVis != lastVisible?.get(MediaType.LIVE)) {
                                    val loaded = loadFavouriteLive(sc.source, vis)
                                    if (!hasEmitted || loaded.first != rawLive || loaded.second != live) {
                                        rawLive = loaded.first
                                        live = loaded.second
                                    }
                                    lastLiveTick = sc.liveTick
                                }
                                if (!hasEmitted || sc.movieTick != lastMovieTick || orderChanged || movieVis != lastVisible?.get(MediaType.MOVIE)) {
                                    val loaded = loadFavouriteMovies(sc.source, vis)
                                    if (!hasEmitted || loaded != movies) movies = loaded
                                    lastMovieTick = sc.movieTick
                                }
                                if (!hasEmitted || sc.seriesTick != lastSeriesTick || orderChanged || seriesVis != lastVisible?.get(MediaType.SERIES)) {
                                    val loaded = loadFavouriteSeries(sc.source, vis)
                                    if (!hasEmitted || loaded != series) series = loaded
                                    lastSeriesTick = sc.seriesTick
                                }
                                lastOrderTick = orderTick
                                lastVisible = vis

                                if (rawLive.isEmpty()) {
                                    onNow = emptyMap()
                                    if (!hasEmitted) now = nowMs()
                                    lastGuideRaw = rawLive
                                    lastGuideCust = liveVis
                                    lastGuideTick = guideTick
                                } else if (!hasEmitted || guideTick != lastGuideTick || rawLive != lastGuideRaw || liveVis != lastGuideCust) {
                                    val at = nowMs()
                                    onNow = loadOnNow(libScope.profileId, rawLive, liveVis, at)
                                    now = at
                                    lastGuideRaw = rawLive
                                    lastGuideCust = liveVis
                                    lastGuideTick = guideTick
                                }

                                val next = FavouriteLists(
                                    live = live,
                                    onNow = onNow,
                                    movies = movies,
                                    series = series,
                                    now = now,
                                    scope = libScope,
                                )
                                hasEmitted = true
                                if (next != lastPublished) {
                                    lastPublished = next
                                    emit(next)
                                }
                            }
                    }.flowOn(ioDispatcher)
                }
            },
            accept = { !it.scope.ready || it.scope == _activeScope.value },
        )
        bindScoped(
            state = _historyLists,
            empty = HistoryLists(),
            upstream = scopeFeed.flatMapLatest { header ->
                if (header == null || !header.scope.ready) {
                    flowOf(HistoryLists())
                } else {
                    flow {
                        val libScope = header.scope
                        val countsForScope = historyCountsFeed.mapNotNull { it?.takeIf { sc -> sc.scope == libScope } }
                        val visibleForScope = visibleFeed.mapNotNull { it?.takeIf { sv -> sv.scope == libScope }?.visible }

                        var lastLiveTick = -1L
                        var lastMovieTick = -1L
                        var lastSeriesTick = -1L
                        var lastVisible: Map<MediaType, SectionCustomizations>? = null
                        var live: List<HistoryEntry> = emptyList()
                        var movies: List<HistoryEntry> = emptyList()
                        var series: List<HistoryEntry> = emptyList()
                        var hasEmitted = false
                        var lastPublished: HistoryLists? = null

                        combine(countsForScope, visibleForScope) { sc, vis -> sc to vis }
                            .conflate()
                            .collect { (sc, vis) ->
                                val liveVis = vis.getValue(MediaType.LIVE)
                                val movieVis = vis.getValue(MediaType.MOVIE)
                                val seriesVis = vis.getValue(MediaType.SERIES)

                                if (!hasEmitted || sc.liveTick != lastLiveTick || liveVis != lastVisible?.get(MediaType.LIVE)) {
                                    val loaded = loadHistoryLive(sc.source, vis)
                                    if (!hasEmitted || loaded != live) live = loaded
                                    lastLiveTick = sc.liveTick
                                }
                                if (!hasEmitted || sc.movieTick != lastMovieTick || movieVis != lastVisible?.get(MediaType.MOVIE)) {
                                    val loaded = loadHistoryMovies(sc.source, vis)
                                    if (!hasEmitted || loaded != movies) movies = loaded
                                    lastMovieTick = sc.movieTick
                                }
                                if (!hasEmitted || sc.seriesTick != lastSeriesTick || seriesVis != lastVisible?.get(MediaType.SERIES)) {
                                    val loaded = loadHistorySeries(sc.source, vis)
                                    if (!hasEmitted || loaded != series) series = loaded
                                    lastSeriesTick = sc.seriesTick
                                }
                                lastVisible = vis

                                val next = HistoryLists(live, movies, series, scope = libScope)
                                hasEmitted = true
                                if (next != lastPublished) {
                                    lastPublished = next
                                    emit(next)
                                }
                            }
                    }.flowOn(ioDispatcher)
                }
            },
            accept = { !it.scope.ready || it.scope == _activeScope.value },
        )
    }

    fun refreshOnNow() {
        onNowTick.value++
    }

    private fun clearData() {
        _favorites.value = TypeCounts()
        _history.value = TypeCounts()
        _favouriteLists.value = FavouriteLists()
        _historyLists.value = HistoryLists()
    }

    private fun clearRetained() {
        clearData()
        _playlistCount.value = 0
    }

    private fun clearMismatched(valid: LibraryScope) {
        if (!_favorites.value.matches(valid)) _favorites.value = TypeCounts()
        if (!_history.value.matches(valid)) _history.value = TypeCounts()
        if (!_favouriteLists.value.matches(valid)) _favouriteLists.value = FavouriteLists()
        if (!_historyLists.value.matches(valid)) _historyLists.value = HistoryLists()
    }

    private fun observeVisibleAll(profileId: Long): Flow<Map<MediaType, SectionCustomizations>> =
        combine(LIBRARY_TYPES.map { t -> observeVisibleSection(profileId, t).map { t to it } }) { it.toMap() }
            .distinctUntilChanged()
            .flowOn(ioDispatcher)

    private fun countsFeed(favorites: Boolean): SharedFlow<ScopedCounts?> = scopeFeed
        .flatMapLatest { header ->
            if (header == null || !header.scope.ready) {
                flowOf<ScopedCounts?>(null)
            } else {
                val src = header.source
                val sc = header.scope
                // Room's count flows re-emit on every write to favorites/watch_history and their catalog tables,
                // even when the total is unchanged. Per-type ticks let page loaders reload only the changed type.
                val live = countItems(src, MediaType.LIVE, favorites, sc.lockKey[0].second).countedInt()
                val movies = countItems(src, MediaType.MOVIE, favorites, sc.lockKey[1].second).countedInt()
                val series = countItems(src, MediaType.SERIES, favorites, sc.lockKey[2].second).countedInt()
                val combined: Flow<ScopedCounts?> = combine(live, movies, series) { l, m, sr ->
                    ScopedCounts(
                        source = src,
                        scope = sc,
                        counts = TypeCounts(l.first, m.first, sr.first, scope = sc),
                        liveTick = l.second,
                        movieTick = m.second,
                        seriesTick = sr.second,
                    )
                }
                combined.onStart { emit(null) }
            }
        }
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), replay = 1)

    private fun Flow<Int>.countedInt(): Flow<Pair<Int, Long>> = flow {
        var tick = 0L
        collect { value -> emit(value to ++tick) }
    }

    private fun Flow<Any?>.countedAny(): Flow<Long> = flow {
        var tick = 0L
        collect { emit(++tick) }
    }

    private fun <T> bindScoped(
        state: MutableStateFlow<T>,
        empty: T,
        upstream: Flow<T>,
        accept: (T) -> Boolean = { true },
        onStop: () -> Unit = { state.value = empty },
    ) {
        scope.launch {
            state.subscriptionCount
                .map { it > 0 }
                .distinctUntilChanged()
                .transformLatest { active ->
                    if (active) {
                        emit(true)
                    } else {
                        if (stopTimeoutMs > 0L) delay(stopTimeoutMs)
                        emit(false)
                    }
                }
                .distinctUntilChanged()
                .collectLatest { running ->
                    if (running) {
                        upstream.collect { value -> if (accept(value)) state.value = value }
                    } else {
                        onStop()
                    }
                }
        }
    }
}
