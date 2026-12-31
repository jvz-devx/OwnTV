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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import tv.own.owntv.core.backup.UserDataWriter
import tv.own.owntv.core.companion.CompanionServerState
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.ItemCategory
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
import tv.own.owntv.features.episodes.NewEpisodes
import tv.own.owntv.features.profiles.onProfileSwitch
import tv.own.owntv.features.settings.followAll

/** How many channels, films and shows a list of [profileId] holds, one number per type. No profile: not counted yet. */
data class TypeCounts(val live: Int = 0, val movies: Int = 0, val series: Int = 0, val profileId: Long = -1L) {
    val total: Int get() = live + movies + series
}

/** What the active profile may see now: its playlists, and per type its own names and the locks that are shut. */
data class LibraryView(val sources: ActiveProfileSources, val sections: Map<MediaType, SectionCustomizations>) {
    val profileId: Long get() = sources.profileId
    val sealed: Map<MediaType, Set<Long>> = sections.mapValues { it.value.sealedCategoryIds }

    /** A type whose locks are not known counts as shut. */
    fun holds(type: MediaType, categoryId: Long?): Boolean = sections[type]?.sealsItemIn(categoryId) ?: true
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
    /** Whose lists these are. No profile: not read yet. */
    val profileId: Long = -1L,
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
    val categoryId: Long?,
)

data class HistoryLists(
    val live: List<HistoryEntry> = emptyList(),
    val movies: List<HistoryEntry> = emptyList(),
    val series: List<HistoryEntry> = emptyList(),
    val profileId: Long = -1L,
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

    /**
     * The focus rests on this page in the menu: reads what its first picture needs, off the main thread. Cancelled when
     * the focus goes on, but what is being read then goes on for a few seconds more. See [followAll].
     */
    suspend fun readAhead() {
        val open = when (place.page) {
            LibraryPage.FAVORITES -> favouriteLists
            LibraryPage.HISTORY -> historyLists
            else -> emptyFlow()
        }
        followAll(favorites, history, sync, lastBackup, open)
    }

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

    /**
     * What the pages may show now, null until that is known. Always kept up to date, unlike the lists: those keep
     * their last value while nobody looks, and [visibleIn] then takes out what is not for this viewer any more.
     */
    val view: StateFlow<LibraryView?> = libraryView(settings.activeProfileId, ctx, customize::observeVisible)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val favorites: StateFlow<TypeCounts> = counts(favorites = true)
    val history: StateFlow<TypeCounts> = counts(favorites = false)

    /** Bumped after a reorder, which changes no count, so the lists are read again. */
    private val reload = MutableStateFlow(0)

    /** Rebuilt whenever the favourite counts change, so starring or removing shows at once. */
    val favouriteLists: StateFlow<FavouriteLists> = libraryLists(view, favorites, reload, ::loadFavourites)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FavouriteLists())

    val historyLists: StateFlow<HistoryLists> = libraryLists(view, history, flowOf(Unit), ::loadHistory)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryLists())

    // The names the user gave in Customize, as the lists of Live TV, Movies and Series show them.
    private fun LibraryView.renamed(type: MediaType) = sections[type]?.takeIf { it.itemNames.isNotEmpty() }
    private fun LibraryView.named(ch: ChannelEntity) = renamed(MediaType.LIVE)?.let { ch.copy(name = it.displayName(ch)) } ?: ch
    private fun LibraryView.named(m: MovieEntity) = renamed(MediaType.MOVIE)?.let { m.copy(name = it.displayName(m)) } ?: m
    private fun LibraryView.named(s: SeriesEntity) = renamed(MediaType.SERIES)?.let { s.copy(name = it.displayName(s)) } ?: s

    private val _move = MutableStateFlow<FavouriteMove?>(null)
    val move: StateFlow<FavouriteMove?> = _move.asStateFlow()

    init {
        viewModelScope.onProfileSwitch(settings.activeProfileId) {
            place = LibraryPlace()
            _move.value = null
        }
        // A Move names the whole list, so it ends when a lock shuts or another profile comes.
        viewModelScope.launch { view.map { it?.sealed }.distinctUntilChanged().collect { _move.value = null } }
    }

    private fun ids(v: LibraryView, type: MediaType) = v.sources.sourceIdsFor(type).ifEmpty { listOf(-1L) }

    private suspend fun loadFavourites(v: LibraryView): FavouriteLists {
        val key = ContentOrderEntity.FAV_CONTEXT
        val live = channelDao.snapshotFavoritesManual(v.profileId, key, ids(v, MediaType.LIVE), LIST_LIMIT)
            .filterNot { v.holds(MediaType.LIVE, it.categoryId) }
        val now = System.currentTimeMillis()
        val onNow = if (live.isEmpty()) emptyMap() else guide.onNow(
            channels = live,
            cust = customize.observe(v.profileId, MediaType.LIVE).first(),
            globalShiftMinutes = settings.epgOffsetMinutes.first(),
            atMs = now,
            // A real window: an empty one (now..now) finds no programme at all.
            lookAheadMs = 60 * 60_000L,
        )
        return FavouriteLists(
            live = live.map { v.named(it) },
            onNow = onNow,
            movies = movieDao.snapshotFavoritesManual(v.profileId, key, ids(v, MediaType.MOVIE), LIST_LIMIT)
                .filterNot { v.holds(MediaType.MOVIE, it.categoryId) }.map { v.named(it) },
            series = seriesDao.snapshotFavoritesManual(v.profileId, key, ids(v, MediaType.SERIES), LIST_LIMIT)
                .filterNot { v.holds(MediaType.SERIES, it.categoryId) }.map { v.named(it) },
            now = now,
            profileId = v.profileId,
        )
    }

    private suspend fun loadHistory(v: LibraryView): HistoryLists {
        val pid = v.profileId
        fun watched(type: MediaType) = suspend { historyDao.getForProfileType(pid, type).associate { it.itemId to it.watchedAt } }
        val live = channelDao.recentlyWatchedWithTimestampFiltered(pid, ids(v, MediaType.LIVE), LIST_LIMIT).first()
            .filterNot { v.holds(MediaType.LIVE, it.channel.categoryId) }.map {
            HistoryEntry(MediaType.LIVE, it.channel.id, ProviderTags.parse(v.named(it.channel).name).name, null, it.channel, null, null, it.watchedAt, 0L, 0L, it.channel.categoryId)
        }
        val movieAt = watched(MediaType.MOVIE)()
        val movieProgress = progressDao.getForProfileType(pid, MediaType.MOVIE).associateBy { it.itemId }
        val movies = movieDao.recentlyWatchedSnapshot(pid, ids(v, MediaType.MOVIE), LIST_LIMIT)
            .filterNot { v.holds(MediaType.MOVIE, it.categoryId) }.map { v.named(it) }.map { m ->
            val p = movieProgress[m.id]
            HistoryEntry(
                MediaType.MOVIE, m.id, m.name, m.backdropUrl ?: m.posterUrl, null, m.year ?: m.parsedYear, null,
                movieAt[m.id] ?: 0L, p?.positionMs ?: 0L, p?.durationMs ?: 0L, m.categoryId,
            )
        }
        val seriesAt = watched(MediaType.SERIES)()
        val shows = seriesDao.recentlyWatchedSnapshot(pid, ids(v, MediaType.SERIES), LIST_LIMIT)
            .filterNot { v.holds(MediaType.SERIES, it.categoryId) }
        // One query for the last episode of every show, not two for each of them.
        val latest = if (shows.isEmpty()) emptyMap() else seriesDao.latestEpisodes(pid).associateBy { it.episode.seriesId }
        val series = shows.map { v.named(it) }.map { s ->
            val last = latest[s.id]
            HistoryEntry(
                MediaType.SERIES, s.id, s.name, s.backdropUrl ?: s.posterUrl, null, s.year ?: s.parsedYear, last?.episode,
                seriesAt[s.id] ?: 0L, last?.progress?.positionMs ?: 0L, last?.progress?.durationMs ?: 0L, s.categoryId,
            )
        }
        return HistoryLists(live, movies, series, pid)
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

    /** Which of [keys], kept on the page after their heart was pressed, may not be shown any more. */
    internal suspend fun gone(keys: Set<FavouriteKey>): Set<FavouriteKey> {
        val now = view.value ?: return emptySet()
        return keys.goneFrom(now) { (type, id) ->
            when (type) {
                MediaType.LIVE -> channelDao.getById(id)?.let { ItemCategory.Found(it.categoryId) }
                MediaType.MOVIE -> movieDao.getById(id)?.let { ItemCategory.Found(it.categoryId) }
                else -> seriesDao.getSeriesById(id)?.let { ItemCategory.Found(it.categoryId) }
            } ?: ItemCategory.Unresolved
        }
    }

    /** Reads the lists again, for what is on each channel by now. */
    fun refreshOnNow() { reload.value++ }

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
        val lists = favouriteLists.value.visibleIn(view.value)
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

    private fun counts(favorites: Boolean): StateFlow<TypeCounts> = view
        .flatMapLatest { v ->
            if (v == null) {
                flowOf(TypeCounts())
            } else {
                // What a locked category holds leaves the counts too, so they agree with the lists.
                fun count(type: MediaType, all: (Long, List<Long>) -> Flow<Int>, excluding: (Long, List<Long>, List<Long>) -> Flow<Int>): Flow<Int> {
                    val shut = v.sealed[type].orEmpty().toList()
                    return if (shut.isEmpty()) all(v.profileId, ids(v, type)) else excluding(v.profileId, ids(v, type), shut)
                }
                combine(
                    if (favorites) count(MediaType.LIVE, channelDao::countFavorites, channelDao::countFavoritesExcluding)
                    else count(MediaType.LIVE, channelDao::countHistory, channelDao::countHistoryExcluding),
                    if (favorites) count(MediaType.MOVIE, movieDao::countFavorites, movieDao::countFavoritesExcluding)
                    else count(MediaType.MOVIE, movieDao::countHistory, movieDao::countHistoryExcluding),
                    if (favorites) count(MediaType.SERIES, seriesDao::countFavorites, seriesDao::countFavoritesExcluding)
                    else count(MediaType.SERIES, seriesDao::countHistory, seriesDao::countHistoryExcluding),
                ) { live, movies, series -> TypeCounts(live, movies, series, v.profileId) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TypeCounts())

    private companion object {
        /** Enough for any real list, bounded so a runaway history cannot load the whole catalogue. */
        const val LIST_LIMIT = 500
    }
}

private val LISTED = listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)

/** What the active profile may see. Null from the moment another profile is chosen until all of it is known for that one. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun libraryView(
    profileIds: Flow<Long>,
    sources: Flow<ActiveProfileSources>,
    visible: (Long, MediaType) -> Flow<SectionCustomizations>,
): Flow<LibraryView?> {
    val sections = profileIds.distinctUntilChanged().flatMapLatest { pid ->
        if (pid < 0) flowOf(pid to emptyMap())
        else combine(LISTED.map { t -> visible(pid, t).map { t to it } }) { pid to it.toMap() }
    }.flowOn(Dispatchers.Default)
    return combine(profileIds, sources, sections) { pid, c, (owner, byType) ->
        if (pid >= 0 && c.profileId == pid && owner == pid) LibraryView(c, byType) else null
    }
}

/** The lists of a page, read again when the [view], its [counts] or [reload] change. Waits for the counts of the same profile. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> libraryLists(view: Flow<LibraryView?>, counts: Flow<TypeCounts>, reload: Flow<*>, load: suspend (LibraryView) -> T): Flow<T> =
    combine(view, counts, reload) { v, c, _ -> v?.takeIf { it.profileId == c.profileId } }
        .transformLatest { v -> if (v != null) emit(load(v)) }
        .flowOn(Dispatchers.Default)

/** Nothing of another profile. */
internal fun TypeCounts.visibleIn(view: LibraryView?) = if (view != null && profileId == view.profileId) this else TypeCounts()

/** These lists as [view] may show them: nothing of another profile, and nothing from a category that was locked since. */
internal fun FavouriteLists.visibleIn(view: LibraryView?): FavouriteLists = when {
    view == null || profileId != view.profileId -> FavouriteLists()
    view.sealed.values.all { it.isEmpty() } -> this
    else -> copy(
        live = live.filterNot { view.holds(MediaType.LIVE, it.categoryId) },
        movies = movies.filterNot { view.holds(MediaType.MOVIE, it.categoryId) },
        series = series.filterNot { view.holds(MediaType.SERIES, it.categoryId) },
    )
}

internal fun HistoryLists.visibleIn(view: LibraryView?): HistoryLists = when {
    view == null || profileId != view.profileId -> HistoryLists()
    view.sealed.values.all { it.isEmpty() } -> this
    else -> copy(
        live = live.filterNot { view.holds(it.type, it.categoryId) },
        movies = movies.filterNot { view.holds(it.type, it.categoryId) },
        series = series.filterNot { view.holds(it.type, it.categoryId) },
    )
}
