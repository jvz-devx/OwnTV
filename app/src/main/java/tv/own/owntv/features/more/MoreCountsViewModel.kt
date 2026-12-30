package tv.own.owntv.features.more

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tv.own.owntv.core.backup.UserDataWriter
import tv.own.owntv.core.companion.CompanionServerState
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.sealsItemIn
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.ContentOrderDao
import tv.own.owntv.core.database.dao.HistoryDao
import tv.own.owntv.core.database.dao.FavoriteDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.ProgressDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.ContentOrderEntity
import tv.own.owntv.core.database.entity.EpisodeEntity
import tv.own.owntv.core.database.entity.FavoriteEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.live.GuideReader
import tv.own.owntv.core.live.GuideSlot
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.ActiveProfileSources
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.local.LocalSyncManager
import tv.own.owntv.core.sync.local.PairedDevice
import tv.own.owntv.core.categorylock.lockAwareCount
import tv.own.owntv.core.categorylock.sealedCategoryIds
import tv.own.owntv.features.episodes.NewEpisodes
import tv.own.owntv.features.profiles.onProfileSwitch

/** How many channels, films and shows a list holds, one number per type. */
data class TypeCounts(val live: Int = 0, val movies: Int = 0, val series: Int = 0) {
    val total: Int get() = live + movies + series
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
)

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
)

/** A favourite being moved in Library › Favorites: the type's whole list and where the moving one is. */
data class FavouriteMove(val type: MediaType, val ids: List<Long>, val names: List<String>, val index: Int)

/**
 * The Library's data: the column's counts, and the Favorites and History pages.
 *
 * Deliberately its own view model and plain DAO reads, never a browse view model: on the TV
 * `koinViewModel()` scopes to the Activity, so borrowing `MoviesScreen`'s would share its pinned folder.
 * Writes go through the same [UserDataWriter] and order table the browse screens use.
 */
@OptIn(ExperimentalCoroutinesApi::class)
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

    private val ctx: StateFlow<ActiveProfileSources> = activeProfileSources(settings, sourceDao)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveProfileSources(-1L, emptyList()))

    /** How many playlists the active profile shows. */
    val playlistCount: StateFlow<Int> = ctx.map { it.sources.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private data class ProfileCounts(val profileId: Long, val counts: TypeCounts)

    private data class LoadedFavourites(
        val profileId: Long,
        /** Original channel rows before display renames, for guide matching on minute refreshes. */
        val rawLive: List<ChannelEntity>,
        val live: List<ChannelEntity>,
        val movies: List<MovieEntity>,
        val series: List<SeriesEntity>,
    )

    // Nullable until the first real Room count for the active profile arrives, so the list flows do not load twice.
    private val favoriteCounts: StateFlow<ProfileCounts?> = counts(favorites = true)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val historyCounts: StateFlow<ProfileCounts?> = counts(favorites = false)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val favorites: StateFlow<TypeCounts> = favoriteCounts.map { it?.counts ?: TypeCounts() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TypeCounts())
    val history: StateFlow<TypeCounts> = historyCounts.map { it?.counts ?: TypeCounts() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TypeCounts())

    /** Bumped after a reorder, which changes no count, so the lists are read again. */
    private val reload = MutableStateFlow(0)

    /** Bumped every minute while Favorites is open; renews only what is on each channel now. */
    private val onNowTick = MutableStateFlow(0)

    /** Each type's browse view; items in a category a lock still keeps shut stay off both pages. */
    private val visible: Flow<Map<MediaType, SectionCustomizations>> = ctx.flatMapLatest { c ->
        if (c.profileId < 0) flowOf(emptyMap())
        else combine(LISTED.map { t -> customize.observeVisible(c.profileId, t).map { t to it } }) { it.toMap() }.flowOn(Dispatchers.Default)
    }

    /** Rebuilt whenever the favourite counts change, so starring or removing shows at once. */
    val favouriteLists: StateFlow<FavouriteLists> = combine(ctx, favoriteCounts, reload, visible) { c, counts, _, v ->
        when {
            c.profileId < 0 -> Triple(c, v, true)
            counts == null || counts.profileId != c.profileId -> null
            else -> Triple(c, v, false)
        }
    }
        .filterNotNull()
        .flatMapLatest { (c, v, empty) ->
            if (empty) flowOf(FavouriteLists())
            else flow { emit(loadFavouriteItems(c, Sealed(v))) }
                .flowOn(Dispatchers.Default)
                .flatMapLatest { base ->
                    if (base.rawLive.isEmpty()) {
                        flowOf(FavouriteLists(live = base.live, movies = base.movies, series = base.series, now = System.currentTimeMillis()))
                    } else {
                        onNowTick.mapLatest {
                            val now = System.currentTimeMillis()
                            FavouriteLists(
                                live = base.live,
                                onNow = loadOnNow(base.profileId, base.rawLive, now),
                                movies = base.movies,
                                series = base.series,
                                now = now,
                            )
                        }.flowOn(Dispatchers.Default)
                    }
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FavouriteLists())

    val historyLists: StateFlow<HistoryLists> = combine(ctx, historyCounts, visible) { c, counts, v ->
        when {
            c.profileId < 0 -> Triple(c, v, true)
            counts == null || counts.profileId != c.profileId -> null
            else -> Triple(c, v, false)
        }
    }
        .filterNotNull()
        .flatMapLatest { (c, v, empty) ->
            flow { emit(if (empty) HistoryLists() else loadHistory(c, Sealed(v))) }.flowOn(Dispatchers.Default)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryLists())

    private class Sealed(private val visible: Map<MediaType, SectionCustomizations>) {
        fun holds(type: MediaType, categoryId: Long?) = visible[type]?.sealsItemIn(categoryId) == true

        // The names the user gave in Customize, as the lists of Live TV, Movies and Series show them.
        fun named(ch: ChannelEntity) = visible[MediaType.LIVE]?.let { ch.copy(name = it.displayName(ch)) } ?: ch
        fun named(m: MovieEntity) = visible[MediaType.MOVIE]?.let { m.copy(name = it.displayName(m)) } ?: m
        fun named(s: SeriesEntity) = visible[MediaType.SERIES]?.let { s.copy(name = it.displayName(s)) } ?: s
    }

    private val _move = MutableStateFlow<FavouriteMove?>(null)
    val move: StateFlow<FavouriteMove?> = _move.asStateFlow()

    init {
        viewModelScope.onProfileSwitch(settings.activeProfileId) {
            place = LibraryPlace()
            _move.value = null
        }
    }

    private fun ids(c: ActiveProfileSources, type: MediaType) = c.sourceIdsFor(type).ifEmpty { listOf(-1L) }

    private suspend fun loadFavouriteItems(c: ActiveProfileSources, sealed: Sealed): LoadedFavourites {
        val key = ContentOrderEntity.FAV_CONTEXT
        val rawLive = channelDao.snapshotFavoritesManual(c.profileId, key, ids(c, MediaType.LIVE), LIST_LIMIT)
            .filterNot { sealed.holds(MediaType.LIVE, it.categoryId) }
        return LoadedFavourites(
            profileId = c.profileId,
            rawLive = rawLive,
            live = rawLive.map(sealed::named),
            movies = movieDao.snapshotFavoritesManual(c.profileId, key, ids(c, MediaType.MOVIE), LIST_LIMIT)
                .filterNot { sealed.holds(MediaType.MOVIE, it.categoryId) }.map(sealed::named),
            series = seriesDao.snapshotFavoritesManual(c.profileId, key, ids(c, MediaType.SERIES), LIST_LIMIT)
                .filterNot { sealed.holds(MediaType.SERIES, it.categoryId) }.map(sealed::named),
        )
    }

    private suspend fun loadOnNow(profileId: Long, rawLive: List<ChannelEntity>, atMs: Long): Map<Long, GuideSlot> =
        if (rawLive.isEmpty()) emptyMap() else guide.onNow(
            channels = rawLive,
            cust = customize.observe(profileId, MediaType.LIVE).first(),
            globalShiftMinutes = settings.epgOffsetMinutes.first(),
            atMs = atMs,
            // A real window: an empty one (now..now) finds no programme at all.
            lookAheadMs = 60 * 60_000L,
        )

    private suspend fun loadHistory(c: ActiveProfileSources, sealed: Sealed): HistoryLists {
        val pid = c.profileId
        if (pid < 0) return HistoryLists()
        fun watched(type: MediaType) = suspend { historyDao.getForProfileType(pid, type).associate { it.itemId to it.watchedAt } }
        val live = channelDao.recentlyWatchedWithTimestampFiltered(pid, ids(c, MediaType.LIVE), LIST_LIMIT).first()
            .filterNot { sealed.holds(MediaType.LIVE, it.channel.categoryId) }.map {
            HistoryEntry(MediaType.LIVE, it.channel.id, ProviderTags.parse(sealed.named(it.channel).name).name, null, it.channel, null, null, it.watchedAt, 0L, 0L)
        }
        val movieAt = watched(MediaType.MOVIE)()
        val movieProgress = progressDao.getForProfileType(pid, MediaType.MOVIE).associateBy { it.itemId }
        val movies = movieDao.recentlyWatchedSnapshot(pid, ids(c, MediaType.MOVIE), LIST_LIMIT)
            .filterNot { sealed.holds(MediaType.MOVIE, it.categoryId) }.map(sealed::named).map { m ->
            val p = movieProgress[m.id]
            HistoryEntry(
                MediaType.MOVIE, m.id, m.name, m.backdropUrl ?: m.posterUrl, null, m.year ?: m.parsedYear, null,
                movieAt[m.id] ?: 0L, p?.positionMs ?: 0L, p?.durationMs ?: 0L,
            )
        }
        val seriesAt = watched(MediaType.SERIES)()
        // One query gives each show's last watched episode with its saved progress, replacing up to 1,000 per-series reads.
        val lastBySeries = seriesDao.latestEpisodes(pid).associateBy { it.episode.seriesId }
        val series = seriesDao.recentlyWatchedSnapshot(pid, ids(c, MediaType.SERIES), LIST_LIMIT)
            .filterNot { sealed.holds(MediaType.SERIES, it.categoryId) }.map(sealed::named).map { s ->
            val latest = lastBySeries[s.id]
            HistoryEntry(
                MediaType.SERIES, s.id, s.name, s.backdropUrl ?: s.posterUrl, null, s.year ?: s.parsedYear, latest?.episode,
                seriesAt[s.id] ?: 0L, latest?.progress?.positionMs ?: 0L, latest?.progress?.durationMs ?: 0L,
            )
        }
        return HistoryLists(live, movies, series)
    }

    fun removeFavourite(type: MediaType, id: Long) {
        val pid = ctx.value.profileId.takeIf { it >= 0 } ?: return
        viewModelScope.launch { userDataWriter.removeFavorite(pid, type, id) }
    }

    /** Puts back a favourite that was just removed. Its place in the user's own order was never given up. */
    fun addFavourite(type: MediaType, id: Long) {
        val pid = ctx.value.profileId.takeIf { it >= 0 } ?: return
        viewModelScope.launch { favoriteDao.add(FavoriteEntity(profileId = pid, mediaType = type, itemId = id)) }
    }

    /** Renews what is on each favourite channel without reading the lists again. */
    fun refreshOnNow() { onNowTick.value++ }

    /** The same removal each browse screen's "Remove from History" does, per type. */
    fun removeHistory(entry: HistoryEntry) {
        val pid = ctx.value.profileId.takeIf { it >= 0 } ?: return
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
        val lists = favouriteLists.value
        val pairs = when (type) {
            MediaType.LIVE -> lists.live.map { it.id to ProviderTags.parse(it.name).name }
            MediaType.MOVIE -> lists.movies.map { it.id to it.name }
            else -> lists.series.map { it.id to it.name }
        }
        val index = pairs.indexOfFirst { it.first == id }.takeIf { it >= 0 } ?: return
        _move.value = FavouriteMove(type, pairs.map { it.first }, pairs.map { it.second }, index)
    }

    fun move(from: Int, to: Int) {
        val m = _move.value ?: return
        if (from !in m.ids.indices || to !in m.ids.indices || from == to) return
        fun <T> List<T>.moved() = toMutableList().apply { add(to, removeAt(from)) }
        _move.value = m.copy(ids = m.ids.moved(), names = m.names.moved(), index = to)
    }

    fun commitMove() {
        val m = _move.value ?: return
        _move.value = null
        val pid = ctx.value.profileId.takeIf { it >= 0 } ?: return
        val key = ContentOrderEntity.FAV_CONTEXT
        viewModelScope.launch {
            contentOrderDao.replaceContext(
                profileId = pid, type = m.type, contextKey = key,
                rows = m.ids.mapIndexed { i, id -> ContentOrderEntity(profileId = pid, mediaType = m.type, contextKey = key, itemId = id, position = i) },
            )
            reload.value++
        }
    }

    fun cancelMove() { _move.value = null }

    private fun counts(favorites: Boolean): Flow<ProfileCounts?> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) {
                flowOf(null)
            } else {
                // What a locked category holds leaves the counts too, so they agree with the lists.
                fun count(type: MediaType, all: (Long, List<Long>) -> Flow<Int>, excluding: (Long, List<Long>, List<Long>) -> Flow<Int>) =
                    lockAwareCount(customize.sealedCategoryIds(c.profileId, type), { all(c.profileId, ids(c, type)) }) { excluding(c.profileId, ids(c, type), it) }
                combine(
                    if (favorites) count(MediaType.LIVE, channelDao::countFavorites, channelDao::countFavoritesExcluding)
                    else count(MediaType.LIVE, channelDao::countHistory, channelDao::countHistoryExcluding),
                    if (favorites) count(MediaType.MOVIE, movieDao::countFavorites, movieDao::countFavoritesExcluding)
                    else count(MediaType.MOVIE, movieDao::countHistory, movieDao::countHistoryExcluding),
                    if (favorites) count(MediaType.SERIES, seriesDao::countFavorites, seriesDao::countFavoritesExcluding)
                    else count(MediaType.SERIES, seriesDao::countHistory, seriesDao::countHistoryExcluding),
                ) { live, movies, series -> ProfileCounts(c.profileId, TypeCounts(live, movies, series)) }
            }
        }

    private companion object {
        /** Enough for any real list, bounded so a runaway history cannot load the whole catalogue. */
        const val LIST_LIMIT = 500

        val LISTED = listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)
    }
}
