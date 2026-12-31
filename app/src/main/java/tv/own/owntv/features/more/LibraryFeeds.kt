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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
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

internal val LIBRARY_TYPES = listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)

internal fun scopeOf(ctx: ActiveProfileSources, visible: Map<MediaType, SectionCustomizations>): LibraryScope =
    LibraryScope(
        profileId = ctx.profileId,
        sectionSources = LIBRARY_TYPES.map(ctx::sourceIdsFor),
        lockKey = LIBRARY_TYPES.map { type ->
            val section = visible[type]
            (section?.sealedCategories ?: emptySet()) to (section?.sealedCategoryIds ?: emptySet())
        },
        ready = ctx.profileId >= 0L && LIBRARY_TYPES.all { it in visible },
    )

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

internal data class LoadedFavourites(
    val scope: LibraryScope,
    /** Original channel rows before display renames, for guide matching on minute refreshes. */
    val rawLive: List<ChannelEntity>,
    val liveCust: SectionCustomizations,
    val live: List<ChannelEntity>,
    val movies: List<MovieEntity>,
    val series: List<SeriesEntity>,
)

/**
 * Profile-, source-, and lock-scoped flows for the Library's Favorites and History pages.
 *
 * Switching the active profile, playlist selection, or lock state cancels any in-flight reads immediately,
 * emits an empty state so old titles cannot linger, and stamps every published snapshot with the exact
 * [LibraryScope] it was filtered under. Leaving all collectors stops upstream queries after one shared
 * [stopTimeoutMs] grace period and clears retained values so a later profile or relocked session never sees
 * a warm replay.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class LibraryFeeds(
    private val scope: CoroutineScope,
    activeProfileIds: Flow<Long>,
    activeSources: Flow<ActiveProfileSources>,
    private val observeVisibleSection: (profileId: Long, type: MediaType) -> Flow<SectionCustomizations>,
    private val countItems: (ctx: ActiveProfileSources, type: MediaType, favorites: Boolean, sealedIds: Set<Long>) -> Flow<Int>,
    private val observeFavoriteOrder: (profileId: Long) -> Flow<Any?> = { flowOf(Unit) },
    private val loadFavourites: suspend (ctx: ActiveProfileSources, visible: Map<MediaType, SectionCustomizations>, libScope: LibraryScope) -> LoadedFavourites,
    private val loadOnNow: suspend (profileId: Long, rawLive: List<ChannelEntity>, liveCust: SectionCustomizations, atMs: Long) -> Map<Long, GuideSlot>,
    private val loadHistory: suspend (ctx: ActiveProfileSources, visible: Map<MediaType, SectionCustomizations>, libScope: LibraryScope) -> HistoryLists,
    private val onProfileChanged: () -> Unit = {},
    private val onScopeInvalidated: (LibraryScope) -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val stopTimeoutMs: Long = 5_000L,
) {
    private data class ScopedVisibility(
        val ctx: ActiveProfileSources,
        val visible: Map<MediaType, SectionCustomizations>,
        val scope: LibraryScope,
    )

    private data class ScopedCounts(
        val ctx: ActiveProfileSources,
        val visible: Map<MediaType, SectionCustomizations>,
        val counts: TypeCounts,
        val revision: Long,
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
    private val sourceContext: SharedFlow<ActiveProfileSources> = activeSources
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), replay = 1)

    // Never pair a profile id with another profile's source list; a mismatch immediately cancels downstream work.
    private val scopedSources: Flow<ActiveProfileSources?> = combine(_activeProfileId, sourceContext) { pid, ctx ->
        if (pid >= 0L && ctx.profileId == pid) ctx else null
    }.distinctUntilChanged()

    private val visibleFeed: SharedFlow<ScopedVisibility?> = scopedSources
        .flatMapLatest { ctx ->
            if (ctx == null) {
                flowOf<ScopedVisibility?>(null)
            } else {
                observeVisibleAll(ctx.profileId)
                    .map<Map<MediaType, SectionCustomizations>, ScopedVisibility?> { visible ->
                        ScopedVisibility(ctx, visible, scopeOf(ctx, visible))
                    }
                    // Emit null on every profile or source change so downstream queries cancel at once.
                    .onStart { emit(null) }
            }
        }
        .onEach { sv ->
            if (sv == null) {
                val cleared = LibraryScope(profileId = _activeProfileId.value, ready = false)
                _activeScope.value = cleared
                clearData()
                onScopeInvalidated(cleared)
            } else if (sv.ctx.profileId == _activeProfileId.value) {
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
            upstream = visibleFeed.map { it?.scope ?: LibraryScope(profileId = _activeProfileId.value, ready = false) },
            onStop = { _activeScope.value = LibraryScope(profileId = _activeProfileId.value, ready = false) },
        )
        bindScoped(
            state = _playlistCount,
            empty = 0,
            upstream = scopedSources.map { it?.sources?.size ?: 0 },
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
            upstream = favoriteCountsFeed
                .flatMapLatest { scoped ->
                    if (scoped == null) {
                        flowOf<LoadedFavourites?>(null)
                    } else {
                        flow<LoadedFavourites?> {
                            emit(loadFavourites(scoped.ctx, scoped.visible, scoped.counts.scope))
                        }.flowOn(ioDispatcher)
                    }
                }
                .distinctUntilChanged()
                .flatMapLatest { base ->
                    if (base == null) {
                        flowOf(FavouriteLists())
                    } else if (base.rawLive.isEmpty()) {
                        flowOf(
                            FavouriteLists(
                                live = base.live,
                                movies = base.movies,
                                series = base.series,
                                now = nowMs(),
                                scope = base.scope,
                            ),
                        )
                    } else {
                        onNowTick.mapLatest {
                            val now = nowMs()
                            FavouriteLists(
                                live = base.live,
                                onNow = loadOnNow(base.scope.profileId, base.rawLive, base.liveCust, now),
                                movies = base.movies,
                                series = base.series,
                                now = now,
                                scope = base.scope,
                            )
                        }.flowOn(ioDispatcher)
                    }
                },
            accept = { !it.scope.ready || it.scope == _activeScope.value },
        )
        bindScoped(
            state = _historyLists,
            empty = HistoryLists(),
            upstream = historyCountsFeed.flatMapLatest { scoped ->
                if (scoped == null) {
                    flowOf(HistoryLists())
                } else {
                    flow { emit(loadHistory(scoped.ctx, scoped.visible, scoped.counts.scope)) }
                        .flowOn(ioDispatcher)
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

    private fun countsFeed(favorites: Boolean): SharedFlow<ScopedCounts?> = visibleFeed
        .flatMapLatest { sv ->
            if (sv == null || !sv.scope.ready) {
                flowOf<ScopedCounts?>(null)
            } else {
                var rev = 0L
                val c = sv.ctx
                val v = sv.visible
                val live = countItems(c, MediaType.LIVE, favorites, v.getValue(MediaType.LIVE).sealedCategoryIds)
                val movies = countItems(c, MediaType.MOVIE, favorites, v.getValue(MediaType.MOVIE).sealedCategoryIds)
                val series = countItems(c, MediaType.SERIES, favorites, v.getValue(MediaType.SERIES).sealedCategoryIds)
                // Room's count flows re-emit on every write to favorites/watch_history and their catalog tables,
                // even when the total is unchanged. Including revision keeps same-count replacements and catalog
                // field updates from being suppressed, while Favorites also watches content_order for reorders.
                val combined: Flow<ScopedCounts?> = if (favorites) {
                    combine(live, movies, series, observeFavoriteOrder(c.profileId)) { l, m, s, _ ->
                        ScopedCounts(
                            ctx = c,
                            visible = v,
                            counts = TypeCounts(l, m, s, scope = sv.scope),
                            revision = ++rev,
                        )
                    }
                } else {
                    combine(live, movies, series) { l, m, s ->
                        ScopedCounts(
                            ctx = c,
                            visible = v,
                            counts = TypeCounts(l, m, s, scope = sv.scope),
                            revision = ++rev,
                        )
                    }
                }
                combined.onStart { emit(null) }
            }
        }
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L), replay = 1)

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
