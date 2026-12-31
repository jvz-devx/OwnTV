package tv.own.owntv.features.more

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tv.own.owntv.core.backup.UserDataWriter
import tv.own.owntv.core.companion.CompanionServerState
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.ChannelWithWatchedAt
import tv.own.owntv.core.database.dao.ContentOrderDao
import tv.own.owntv.core.database.dao.HistoryDao
import tv.own.owntv.core.database.dao.FavoriteDao
import tv.own.owntv.core.database.dao.LatestEpisode
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.ProgressDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.ContentOrderEntity
import tv.own.owntv.core.database.entity.EpisodeEntity
import tv.own.owntv.core.database.entity.FavoriteEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.PlaybackProgressEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.database.entity.WatchHistoryEntity
import tv.own.owntv.core.live.GuideReader
import tv.own.owntv.core.live.GuideSlot
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.local.LocalSyncManager
import tv.own.owntv.core.sync.local.PairedDevice
import tv.own.owntv.features.episodes.NewEpisodes

/** How many channels, films and shows a list holds, one number per type. */
data class TypeCounts(
    val live: Int = 0,
    val movies: Int = 0,
    val series: Int = 0,
    val scope: LibraryScope = LibraryScope(),
) {
    val total: Int get() = live + movies + series
    fun matches(current: LibraryScope): Boolean = current.ready && scope == current
}

/** Whether this device is reachable for Local sync, and who it is paired with. */
data class SyncSnapshot(val listening: Boolean = false, val devices: List<PairedDevice> = emptyList())

/** Library › Favorites: the starred items in the user's own order, with what is on each channel now. */
data class FavouriteLists(
    val live: List<ChannelEntity> = emptyList(),
    val onNow: Map<Long, GuideSlot> = emptyMap(),
    val movies: List<MovieEntity> = emptyList(),
    val series: List<SeriesEntity> = emptyList(),
    val now: Long = 0L,
    val scope: LibraryScope = LibraryScope(),
) {
    fun matches(current: LibraryScope): Boolean = current.ready && scope == current
}

/**
 * One Library › History row. [episode] is the show's last-watched episode; [positionMs] / [durationMs] its
 * (or the film's) saved progress, 0 when there is none.
 */
data class HistoryEntry(
    val type: MediaType,
    val id: Long,
    val title: String,
    val art: String?,
    val channel: ChannelEntity?,
    val year: Int?,
    val episode: EpisodeEntity?,
    val watchedAt: Long,
    val positionMs: Long,
    val durationMs: Long,
)

data class HistoryLists(
    val live: List<HistoryEntry> = emptyList(),
    val movies: List<HistoryEntry> = emptyList(),
    val series: List<HistoryEntry> = emptyList(),
    val scope: LibraryScope = LibraryScope(),
) {
    fun matches(current: LibraryScope): Boolean = current.ready && scope == current
}

/** A favourite being moved in Library › Favorites: the type's whole list, where the moving one is, and its access scope. */
data class FavouriteMove(
    val type: MediaType,
    val ids: List<Long>,
    val names: List<String>,
    val index: Int,
    val scope: LibraryScope = LibraryScope(),
) {
    fun matches(current: LibraryScope): Boolean = current.ready && scope == current
}

internal fun commitMoveIfValid(move: FavouriteMove?, currentScope: LibraryScope): FavouriteMove? =
    move?.takeIf { it.matches(currentScope) }

/**
 * The Library's data: the column's counts, and the Favorites and History pages.
 *
 * Deliberately its own view model and plain DAO reads, never a browse view model: on the TV
 * `koinViewModel()` scopes to the Activity, so borrowing `MoviesScreen`'s would share its pinned folder.
 * Writes go through the same [UserDataWriter] and order table the browse screens use.
 */
class MoreCountsViewModel(
    private val channelDao: ChannelDao,
    private val movieDao: MovieDao,
    private val seriesDao: SeriesDao,
    private val historyDao: HistoryDao,
    private val progressDao: ProgressDao,
    private val contentOrderDao: ContentOrderDao,
    private val favoriteDao: FavoriteDao,
    private val userDataWriter: UserDataWriter,
    private val guide: GuideReader,
    private val customize: CustomizationStore,
    private val settings: SettingsRepository,
    sourceDao: SourceDao,
    localSync: LocalSyncManager,
    newEpisodes: NewEpisodes,
) : ViewModel() {

    /** How many new episodes a favourite series has. */
    val newEpisodes: StateFlow<Map<Long, Int>> = newEpisodes.counts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Where the user was. Here and not in the screen, because the player takes the screen away. */
    var place by mutableStateOf(LibraryPlace())
        private set

    /** Local sync, read-only: the page's own view model owns hosting (see LocalSyncScreen). */
    val sync: StateFlow<SyncSnapshot> = combine(localSync.hostState, localSync.pairedDevices) { host, devices ->
        SyncSnapshot(listening = host is CompanionServerState.Listening, devices = devices)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncSnapshot())

    /** The last successful backup, or `null` if none has been taken on this device. */
    val lastBackup: StateFlow<SettingsRepository.LastBackup?> = settings.lastBackup
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** When the app last checked GitHub for a new version, or null. */
    val lastUpdateCheckAt: StateFlow<Long?> = settings.lastUpdateCheckAt
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _move = MutableStateFlow<FavouriteMove?>(null)
    val move: StateFlow<FavouriteMove?> = _move.asStateFlow()

    private val feeds = LibraryFeeds(
        scope = viewModelScope,
        activeProfileIds = settings.activeProfileId,
        activeSources = activeProfileSources(settings, sourceDao),
        observeVisibleSection = customize::observeVisible,
        countItems = ::countItemsFor,
        // Room invalidates this query on any write to content_order, catching local and synced reorders across all types.
        observeFavoriteOrder = { pid -> contentOrderDao.observeContextKeys(pid, MediaType.LIVE) },
        loadFavouriteLive = ::loadFavouriteLive,
        loadFavouriteMovies = ::loadFavouriteMovies,
        loadFavouriteSeries = ::loadFavouriteSeries,
        loadOnNow = ::loadOnNow,
        loadHistoryLive = ::loadHistoryLive,
        loadHistoryMovies = ::loadHistoryMovies,
        loadHistorySeries = ::loadHistorySeries,
        onProfileChanged = {
            place = LibraryPlace()
            _move.value = null
        },
        onScopeInvalidated = { nextScope ->
            if (_move.value?.matches(nextScope) != true) _move.value = null
        },
    )

    /** Active profile and lock keys; UI screens ignore snapshots whose stamp does not match. */
    val activeScope: StateFlow<LibraryScope> = feeds.activeScope

    /** How many playlists the active profile shows. */
    val playlistCount: StateFlow<Int> = feeds.playlistCount

    val favorites: StateFlow<TypeCounts> = feeds.favorites
    val history: StateFlow<TypeCounts> = feeds.history
    val favouriteLists: StateFlow<FavouriteLists> = feeds.favouriteLists
    val historyLists: StateFlow<HistoryLists> = feeds.historyLists

    private fun ids(source: LibrarySourceKey, type: MediaType) = source.sourceIdsFor(type).ifEmpty { listOf(-1L) }

    private fun countItemsFor(source: LibrarySourceKey, type: MediaType, favorites: Boolean, sealedIds: Set<Long>): Flow<Int> {
        val sourceIds = ids(source, type)
        val excluded = if (sealedIds.isEmpty()) null else sealedIds.toList()
        return when (type) {
            MediaType.LIVE -> when {
                favorites && excluded == null -> channelDao.countFavorites(source.profileId, sourceIds)
                favorites -> channelDao.countFavoritesExcluding(source.profileId, sourceIds, excluded!!)
                excluded == null -> channelDao.countHistory(source.profileId, sourceIds)
                else -> channelDao.countHistoryExcluding(source.profileId, sourceIds, excluded)
            }
            MediaType.MOVIE -> when {
                favorites && excluded == null -> movieDao.countFavorites(source.profileId, sourceIds)
                favorites -> movieDao.countFavoritesExcluding(source.profileId, sourceIds, excluded!!)
                excluded == null -> movieDao.countHistory(source.profileId, sourceIds)
                else -> movieDao.countHistoryExcluding(source.profileId, sourceIds, excluded)
            }
            else -> when {
                favorites && excluded == null -> seriesDao.countFavorites(source.profileId, sourceIds)
                favorites -> seriesDao.countFavoritesExcluding(source.profileId, sourceIds, excluded!!)
                excluded == null -> seriesDao.countHistory(source.profileId, sourceIds)
                else -> seriesDao.countHistoryExcluding(source.profileId, sourceIds, excluded)
            }
        }
    }

    private suspend fun loadFavouriteLive(
        source: LibrarySourceKey,
        visible: Map<MediaType, SectionCustomizations>,
    ): Pair<List<ChannelEntity>, List<ChannelEntity>> {
        val sealed = LibrarySealed(visible)
        val raw = channelDao.snapshotFavoritesManual(source.profileId, ContentOrderEntity.FAV_CONTEXT, ids(source, MediaType.LIVE), LIST_LIMIT)
            .filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
        return raw to raw.map(sealed::named)
    }

    private suspend fun loadFavouriteMovies(
        source: LibrarySourceKey,
        visible: Map<MediaType, SectionCustomizations>,
    ): List<MovieEntity> {
        val sealed = LibrarySealed(visible)
        return movieDao.snapshotFavoritesManual(source.profileId, ContentOrderEntity.FAV_CONTEXT, ids(source, MediaType.MOVIE), LIST_LIMIT)
            .filterNot { sealed.holds(MediaType.MOVIE, it.categoryId) }
            .map(sealed::named)
    }

    private suspend fun loadFavouriteSeries(
        source: LibrarySourceKey,
        visible: Map<MediaType, SectionCustomizations>,
    ): List<SeriesEntity> {
        val sealed = LibrarySealed(visible)
        return seriesDao.snapshotFavoritesManual(source.profileId, ContentOrderEntity.FAV_CONTEXT, ids(source, MediaType.SERIES), LIST_LIMIT)
            .filterNot { sealed.holds(MediaType.SERIES, it.categoryId) }
            .map(sealed::named)
    }

    private suspend fun loadOnNow(
        profileId: Long,
        rawLive: List<ChannelEntity>,
        liveCust: SectionCustomizations,
        atMs: Long,
    ): Map<Long, GuideSlot> =
        if (rawLive.isEmpty()) emptyMap() else guide.onNow(
            channels = rawLive,
            cust = liveCust,
            globalShiftMinutes = settings.epgOffsetMinutes.first(),
            atMs = atMs,
            // A real window: an empty one (now..now) finds no programme at all.
            lookAheadMs = 60 * 60_000L,
        )

    private suspend fun loadHistoryLive(
        source: LibrarySourceKey,
        visible: Map<MediaType, SectionCustomizations>,
    ): List<HistoryEntry> = buildHistoryLiveEntries(
        visible = visible,
        loadLive = { channelDao.recentlyWatchedWithTimestampFiltered(source.profileId, ids(source, MediaType.LIVE), LIST_LIMIT).first() },
    )

    private suspend fun loadHistoryMovies(
        source: LibrarySourceKey,
        visible: Map<MediaType, SectionCustomizations>,
    ): List<HistoryEntry> = buildHistoryMovieEntries(
        visible = visible,
        loadMovies = { movieDao.recentlyWatchedSnapshot(source.profileId, ids(source, MediaType.MOVIE), LIST_LIMIT) },
        loadWatched = { historyDao.getForProfileType(source.profileId, MediaType.MOVIE) },
        loadMovieProgress = { progressDao.getForProfileType(source.profileId, MediaType.MOVIE) },
    )

    private suspend fun loadHistorySeries(
        source: LibrarySourceKey,
        visible: Map<MediaType, SectionCustomizations>,
    ): List<HistoryEntry> = buildHistorySeriesEntries(
        visible = visible,
        loadSeries = { seriesDao.recentlyWatchedSnapshot(source.profileId, ids(source, MediaType.SERIES), LIST_LIMIT) },
        loadWatched = { historyDao.getForProfileType(source.profileId, MediaType.SERIES) },
        loadLatestEpisodes = { seriesDao.latestEpisodes(source.profileId) },
    )

    fun removeFavourite(type: MediaType, id: Long) {
        val pid = feeds.activeProfileId.value.takeIf { it >= 0 } ?: return
        viewModelScope.launch { userDataWriter.removeFavorite(pid, type, id) }
    }

    /** Puts back a favourite that was just removed. Its place in the user's own order was never given up. */
    fun addFavourite(type: MediaType, id: Long) {
        val pid = feeds.activeProfileId.value.takeIf { it >= 0 } ?: return
        viewModelScope.launch { favoriteDao.add(FavoriteEntity(profileId = pid, mediaType = type, itemId = id)) }
    }

    /** Renews what is on each favourite channel without reading the lists again. */
    fun refreshOnNow() { feeds.refreshOnNow() }

    /** The same removal each browse screen's "Remove from History" does, per type. */
    fun removeHistory(entry: HistoryEntry) {
        val pid = feeds.activeProfileId.value.takeIf { it >= 0 } ?: return
        viewModelScope.launch {
            when (entry.type) {
                MediaType.SERIES -> userDataWriter.removeSeriesHistory(pid, entry.id)
                MediaType.MOVIE -> {
                    userDataWriter.removeHistory(pid, MediaType.MOVIE, entry.id)
                    userDataWriter.clearProgress(pid, MediaType.MOVIE, entry.id)
                }
                else -> userDataWriter.removeHistory(pid, entry.type, entry.id)
            }
        }
    }

    /** Move starts on the type's whole favourite list, in its current order. */
    fun startMove(type: MediaType, id: Long) {
        val currentScope = activeScope.value
        val lists = favouriteLists.value
        if (!lists.matches(currentScope)) return
        val pairs = when (type) {
            MediaType.LIVE -> lists.live.map { it.id to ProviderTags.parse(it.name).name }
            MediaType.MOVIE -> lists.movies.map { it.id to it.name }
            else -> lists.series.map { it.id to it.name }
        }
        val index = pairs.indexOfFirst { it.first == id }.takeIf { it >= 0 } ?: return
        _move.value = FavouriteMove(type, pairs.map { it.first }, pairs.map { it.second }, index, scope = currentScope)
    }

    fun move(from: Int, to: Int) {
        val m = _move.value ?: return
        if (!m.matches(activeScope.value)) {
            _move.value = null
            return
        }
        if (from !in m.ids.indices || to !in m.ids.indices || from == to) return
        fun <T> List<T>.moved() = toMutableList().apply { add(to, removeAt(from)) }
        _move.value = m.copy(ids = m.ids.moved(), names = m.names.moved(), index = to)
    }

    fun commitMove() {
        val m = _move.value
        _move.value = null
        val valid = commitMoveIfValid(m, activeScope.value) ?: return
        val pid = valid.scope.profileId.takeIf { it >= 0L } ?: return
        val key = ContentOrderEntity.FAV_CONTEXT
        viewModelScope.launch {
            if (!valid.matches(activeScope.value)) return@launch
            contentOrderDao.replaceContext(
                profileId = pid, type = valid.type, contextKey = key,
                rows = valid.ids.mapIndexed { i, id -> ContentOrderEntity(profileId = pid, mediaType = valid.type, contextKey = key, itemId = id, position = i) },
            )
        }
    }

    fun cancelMove() { _move.value = null }

    private companion object {
        /** Enough for any real list, bounded so a runaway history cannot load the whole catalogue. */
        const val LIST_LIMIT = 500
    }
}

internal suspend fun buildHistoryLiveEntries(
    visible: Map<MediaType, SectionCustomizations>,
    loadLive: suspend () -> List<ChannelWithWatchedAt>,
): List<HistoryEntry> {
    val sealed = LibrarySealed(visible)
    return loadLive()
        .filterNot { sealed.holds(MediaType.LIVE, it.channel.categoryId) }
        .map {
            HistoryEntry(
                MediaType.LIVE, it.channel.id, ProviderTags.parse(sealed.named(it.channel).name).name,
                null, it.channel, null, null, it.watchedAt, 0L, 0L,
            )
        }
}

internal suspend fun buildHistoryMovieEntries(
    visible: Map<MediaType, SectionCustomizations>,
    loadMovies: suspend () -> List<MovieEntity>,
    loadWatched: suspend () -> List<WatchHistoryEntity>,
    loadMovieProgress: suspend () -> List<PlaybackProgressEntity>,
): List<HistoryEntry> {
    val sealed = LibrarySealed(visible)
    val visibleMovies = loadMovies()
        .filterNot { sealed.holds(MediaType.MOVIE, it.categoryId) }
        .map(sealed::named)
    if (visibleMovies.isEmpty()) return emptyList()
    val movieAt = loadWatched().associate { it.itemId to it.watchedAt }
    val movieProgress = loadMovieProgress().associateBy { it.itemId }
    return visibleMovies.map { m ->
        val p = movieProgress[m.id]
        HistoryEntry(
            MediaType.MOVIE, m.id, m.name, m.backdropUrl ?: m.posterUrl, null, m.year ?: m.parsedYear, null,
            movieAt[m.id] ?: 0L, p?.positionMs ?: 0L, p?.durationMs ?: 0L,
        )
    }
}

internal suspend fun buildHistorySeriesEntries(
    visible: Map<MediaType, SectionCustomizations>,
    loadSeries: suspend () -> List<SeriesEntity>,
    loadWatched: suspend () -> List<WatchHistoryEntity>,
    loadLatestEpisodes: suspend () -> List<LatestEpisode>,
): List<HistoryEntry> {
    val sealed = LibrarySealed(visible)
    val visibleSeries = loadSeries()
        .filterNot { sealed.holds(MediaType.SERIES, it.categoryId) }
        .map(sealed::named)
    if (visibleSeries.isEmpty()) return emptyList()
    val seriesAt = loadWatched().associate { it.itemId to it.watchedAt }
    // One query gives each show's last watched episode with its saved progress, replacing up to 1,000 per-series reads.
    val lastBySeries = loadLatestEpisodes().associateBy { it.episode.seriesId }
    return visibleSeries.map { s ->
        val latest = lastBySeries[s.id]
        HistoryEntry(
            MediaType.SERIES, s.id, s.name, s.backdropUrl ?: s.posterUrl, null, s.year ?: s.parsedYear, latest?.episode,
            seriesAt[s.id] ?: 0L, latest?.progress?.positionMs ?: 0L, latest?.progress?.durationMs ?: 0L,
        )
    }
}

/**
 * Reads bounded visible movies and series before fetching whole-profile timestamps, movie progress, or
 * ranked latest-episode rows, skipping those auxiliary queries whenever no visible items survive.
 */
internal suspend fun buildHistoryLists(
    profileId: Long,
    libScope: LibraryScope,
    visible: Map<MediaType, SectionCustomizations>,
    loadLive: suspend () -> List<ChannelWithWatchedAt>,
    loadMovies: suspend () -> List<MovieEntity>,
    loadSeries: suspend () -> List<SeriesEntity>,
    loadWatched: suspend (MediaType) -> List<WatchHistoryEntity>,
    loadMovieProgress: suspend () -> List<PlaybackProgressEntity>,
    loadLatestEpisodes: suspend () -> List<LatestEpisode>,
): HistoryLists {
    if (profileId < 0L) return HistoryLists()
    return HistoryLists(
        live = buildHistoryLiveEntries(visible, loadLive),
        movies = buildHistoryMovieEntries(visible, loadMovies, { loadWatched(MediaType.MOVIE) }, loadMovieProgress),
        series = buildHistorySeriesEntries(visible, loadSeries, { loadWatched(MediaType.SERIES) }, loadLatestEpisodes),
        scope = libScope,
    )
}
