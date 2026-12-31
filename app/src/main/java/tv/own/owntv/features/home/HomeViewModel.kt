package tv.own.owntv.features.home

import androidx.compose.runtime.Immutable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.own.owntv.core.content.AdultCategoryClassifier
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.dao.TrendingDao
import tv.own.owntv.core.database.dao.resolveExistingProfileId
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.ContentOrderEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.home.GuideSliceState
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.home.HomeFeed
import tv.own.owntv.core.home.HomeFeedReader
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.core.home.homeKey
import tv.own.owntv.core.launcher.LauncherContinuationItem
import tv.own.owntv.core.launcher.LauncherContinuationKind
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.model.HomeConfig
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.metadata.MetadataRepository
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.categorylock.sealedCategoryIds
import tv.own.owntv.core.categorylock.sealedCategoryKeys
import tv.own.owntv.core.sync.LibraryLoading
import tv.own.owntv.features.episodes.NewEpisodes
import tv.own.owntv.features.episodes.ShownNews
import tv.own.owntv.features.groups.GroupPreferencesStore
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.features.vod.lookUp
import tv.own.owntv.player.HeroPreviewEngine
import java.util.concurrent.ConcurrentHashMap

/**
 * The channels of one group, for "on now" under the favourites: [channels] in the order to show them, those with
 * a programme on now first, and [all] in the order of the group, to zap through.
 */
@Immutable
data class HomeGroupChannels(val group: LiveKey, val channels: List<ChannelEntity>, val all: List<ChannelEntity>) {
    /** Without the channels of the provider folders [sealed], which are behind a PIN again. */
    fun without(sealed: Set<Long>): HomeGroupChannels =
        if (all.none { it.categoryId in sealed }) this
        else HomeGroupChannels(group, channels.filterNot { it.categoryId in sealed }, all.filterNot { it.categoryId in sealed })
}

@Immutable
data class TrendingDetailsMetadata(
    val cache: MetadataCacheEntity?,
    val tmdbWins: Boolean,
)

@Immutable
data class HomeUiState(
    val trendingItems: List<TrendingHomeItem> = emptyList(),
    val tmdbRows: Map<HomeRow, List<TrendingHomeItem>> = emptyMap(),
    val heroItems: List<HeroItem> = emptyList(),
    val continueMovies: List<LauncherContinuationItem> = emptyList(),
    val continueSeries: List<LauncherContinuationItem> = emptyList(),
    val recentLive: List<ChannelEntity> = emptyList(),
    val favoriteLive: List<ChannelEntity> = emptyList(),
    val favoriteMovies: List<MovieEntity> = emptyList(),
    val favoriteSeries: List<SeriesEntity> = emptyList(),
    /** Series the user follows that have a new episode. For their own row, and for a label in the row of favorites. */
    val news: ShownNews? = null,
    val config: HomeConfig = HomeConfig(),
    val recentGuide: GuideSliceState = GuideSliceState(),
    val favoriteGuide: GuideSliceState = GuideSliceState(),
    /**
     * True until the first [HomeViewModel.loadHomeData] completes. Home's queries are profile-scoped and
     * already indexed, but on a cold boot their first reads come off slow eMMC (pages not yet in the OS
     * page cache) — that's the ~half-second gap between the shell painting and `home-data`. While that
     * runs Home shows its groups and an empty page rather than flashing the empty state (which looks wrong
     * for a user who does have history). Flips to false the moment real data publishes, and stays false
     * thereafter (refreshes don't blank it again).
     */
    val isLoading: Boolean = true,
)

enum class ContinueKind { LIVE, MOVIE, EPISODE }

/** What was watched last, for the remote shortcut that continues it. */
@Immutable
data class ContinueTarget(
    val kind: ContinueKind,
    val channelId: Long = -1L,
    val movieId: Long = -1L,
    val seriesId: Long = -1L,
    val episodeId: Long = -1L,
    val positionMs: Long = 0L,
)

class HomeViewModel(
    private val feed: HomeFeedReader,
    private val movieDao: MovieDao,
    private val seriesDao: SeriesDao,
    private val channelDao: ChannelDao,
    private val categoryDao: CategoryDao,
    private val sourceDao: SourceDao,
    private val settings: SettingsRepository,
    private val profileDao: ProfileDao,
    private val heroPreviewEngine: HeroPreviewEngine,
    private val historyDao: tv.own.owntv.core.database.dao.HistoryDao,
    private val progressDao: tv.own.owntv.core.database.dao.ProgressDao,
    private val metadata: MetadataRepository,
    private val trendingDao: TrendingDao,
    private val favoriteDao: tv.own.owntv.core.database.dao.FavoriteDao,
    private val userDataWriter: tv.own.owntv.core.backup.UserDataWriter,
    private val customize: CustomizationStore,
    private val libraryLoading: LibraryLoading,
    private val suggestions: HomeSuggestions,
    private val groupPreferences: GroupPreferencesStore,
    private val newEpisodes: NewEpisodes,
) : ViewModel() {
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _heroBackdrops = MutableStateFlow<Map<String, String>>(emptyMap())
    /** The TMDB picture of each Keep watching title, by [HeroItem.homeKey]. Apart from [uiState]: they come one by one, and only their own tile has to be drawn again for it. */
    val heroBackdrops: StateFlow<Map<String, String>> = _heroBackdrops.asStateFlow()

    /**
     * Single entry point for "rebuild the Home rails". Every trigger goes through here rather than
     * calling loadHomeData directly, because there is more than one of them and on a cold start they
     * all fire at once: the trending-table observer below gets Room's immediate first emission, and the
     * shell runs its own refresh as soon as Home is the selected section. Measured on a TCL, that put
     * two full loads — ~15 dependent queries each — on the database concurrently at the single most
     * contended moment of launch, and the two completion stamps landed 6ms apart, so the second one was
     * pure duplicated work. The observers below therefore skip their first emission, the buffer keeps only
     * the newest request, and collectLatest stops a load that a newer request makes stale.
     */
    private val reloadRequests = MutableSharedFlow<Long?>(
        replay = 1, // the first request is emitted before the collector below is running — don't lose it
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        viewModelScope.launch {
            reloadRequests.collectLatest { known ->
                (known ?: currentProfileId())?.let { profileId ->
                    loadHomeData(profileId)
                }
            }
        }
        // Room invalidates this after the worker atomically replaces a snapshot, so Home updates even
        // when the user stays on the screen throughout a background post-sync refresh.
        //
        // drop(1) discards Room's *initial* emission, which carries no news: it fires the moment this
        // flow is collected, and loadHomeData reads the trending table itself anyway, so acting on it
        // only duplicated the load the shell already asks for when Home becomes the selected section.
        // On a cold start that duplicate was the single largest delay on the screen — the two triggers
        // arrived hundreds of milliseconds apart, so no amount of coalescing could merge them without
        // holding the first one back. Only genuine post-first invalidations reach here now.
        viewModelScope.launch {
            trendingDao.observeAllItems().drop(1).collect {
                reloadRequests.emit(null)
            }
        }
        // A lock closing or opening (the relock on leaving the app, a PIN entry) changes which titles
        // the rows may show. drop(1): the shell asks for the first load.
        viewModelScope.launch {
            customize.sealedCategoryKeys(settings.activeProfileId).flowOn(Dispatchers.Default).drop(1).collect { reloadRequests.emit(null) }
        }
        // Other languages chosen for the groups: the suggestions follow them. drop(1) per profile, as above.
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            settings.activeProfileId.flatMapLatest { pid ->
                if (pid < 0) flowOf() else groupPreferences.observe(pid).map { it.languages }.distinctUntilChanged().drop(1)
            }.flowOn(Dispatchers.Default).collect { reloadRequests.emit(null) }
        }
        // A film or show gaining or losing a resume point — one watched on another device and brought
        // over by a local sync above all — changes Continue Watching while Home may be on screen. Keyed
        // on which titles have one, not on positions: playback saves a position every few seconds. A
        // profile switch is not news here (the shell asks for that load), so only a change within one
        // profile reloads.
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            var lastProfile: Long? = null
            settings.activeProfileId
                .flatMapLatest { pid ->
                    if (pid < 0) flowOf(null)
                    else combine(
                        // Both queries return distinct sorted ids; distinctUntilChanged filters out 10-second position saves.
                        progressDao.observeMovieProgressIds(pid).distinctUntilChanged(),
                        progressDao.observeStartedSeriesIds(pid).distinctUntilChanged(),
                    ) { films, shows -> Triple(pid, films, shows) }
                        .flowOn(Dispatchers.Default)
                }
                .distinctUntilChanged()
                .collect { titles ->
                    val pid = titles?.first
                    if (pid != null && pid == lastProfile) reloadRequests.emit(pid)
                    lastProfile = pid
                }
        }
        // The rows are loaded with the news that is there. This is for what changes while Home stays open.
        viewModelScope.launch {
            newEpisodes.shown.collect { news ->
                _uiState.update { if (it.isLoading || news == null || it.news == null || it.news.profileId != news.profileId) it else it.copy(news = news) }
            }
        }
        // A favourite marked on Home itself belongs in the favourites row at once. The same rule: only a
        // change within one profile, since the shell asks for the load after a switch.
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            var lastProfile: Long? = null
            settings.activeProfileId
                .flatMapLatest { pid ->
                    if (pid < 0) flowOf(null)
                    else combine(listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES).map { favoriteDao.observeFavoriteIds(pid, it) }) { pid to it.toList() }
                }
                .distinctUntilChanged()
                .collect { favourites ->
                    val pid = favourites?.first
                    if (pid != null && pid == lastProfile) reloadRequests.emit(pid)
                    lastProfile = pid
                }
        }
    }

    // --- The single most-recent resumable item, for the remote shortcut "continue last watched". ---
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val continueTarget: StateFlow<ContinueTarget?> = settings.activeProfileId
        .flatMapLatest { pid ->
            if (pid < 0) flowOf(null)
            // Looked at again when a lock closes or opens, because a locked title is not continued.
            else combine(historyDao.observeMostRecent(pid), customize.sealedCategoryKeys(flowOf(pid)).flowOn(Dispatchers.Default)) { h, _ -> h }
                .mapLatest { h -> h?.let { resolveContinue(pid, it) } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun resolveContinue(
        pid: Long,
        h: tv.own.owntv.core.database.entity.WatchHistoryEntity,
    ): ContinueTarget? = when (h.mediaType) {
        MediaType.MOVIE -> movieDao.getById(h.itemId)?.let { m ->
            if (!AdultCategoryClassifier.allows(pid, m.categoryId, profileDao, categoryDao) || customize.sealsCategory(pid, m.categoryId)) return@let null
            val pos = progressDao.get(pid, MediaType.MOVIE, m.id)?.positionMs ?: 0L
            ContinueTarget(ContinueKind.MOVIE, movieId = m.id, positionMs = pos)
        }
        MediaType.EPISODE -> seriesDao.getEpisodeById(h.itemId)?.let { ep ->
            seriesDao.getSeriesById(ep.seriesId)?.let { s ->
                if (!AdultCategoryClassifier.allows(pid, s.categoryId, profileDao, categoryDao) || customize.sealsCategory(pid, s.categoryId)) return@let null
                val pos = progressDao.get(pid, MediaType.EPISODE, ep.id)?.positionMs ?: 0L
                ContinueTarget(ContinueKind.EPISODE, seriesId = ep.seriesId, episodeId = ep.id, positionMs = pos)
            }
        }
        MediaType.LIVE -> channelDao.getById(h.itemId)?.let { c ->
            if (!AdultCategoryClassifier.allows(pid, c.categoryId, profileDao, categoryDao) || customize.sealsCategory(pid, c.categoryId)) return@let null
            ContinueTarget(ContinueKind.LIVE, channelId = c.id)
        }
        else -> null
    }

    private val _previewEnabled = MutableStateFlow(true)
    private val resolvingHeroKeys = mutableSetOf<String>()

    /** What TMDB said of the titles of Home, by [StageItem.Title.about], for as long as the app runs. */
    private val metas = ConcurrentHashMap<String, MetadataCacheEntity>()
    /** Loaded stage logo URLs tied to [metas], cleared whenever [metas] is cleared so the cache stays bounded. */
    private val loadedLogos = ConcurrentHashMap<String, String>()
    @Volatile private var tmdbWins = false

    /** Where the D-pad was on Home, so it is there again after the player or another screen. */
    internal var spot: HomeSpot? = null

    /** Whether the stage may play what is on it now. */
    val previewsOn: StateFlow<Boolean> = combine(_previewEnabled, settings.heroPreviewEnabled) { enabled, setting -> enabled && setting }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setPreviewEnabled(enabled: Boolean) {
        _previewEnabled.value = enabled
    }

    private val _groupChannels = MutableStateFlow<HomeGroupChannels?>(null)
    val groupChannels: StateFlow<HomeGroupChannels?> = _groupChannels.asStateFlow()

    private class GroupReadAhead(val group: LiveKey?, val contextKey: String, val sealed: Set<Long>?, val readAt: Long)
    @Volatile private var groupAhead: GroupReadAhead? = null
    @Volatile private var groupEpoch = 0

    /** Drops a group read from the menu once Home is not on screen, so a later visit reads it again. */
    fun clearGroupReadAhead() { groupAhead = null }

    init {
        // The app closes the locks when it leaves the screen, and Home is not drawn then. So a locked channel goes
        // here and not when Home reads the group again, or it would be seen for a moment on coming back.
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            settings.activeProfileId
                .flatMapLatest { pid -> if (pid < 0) flowOf(emptySet()) else customize.sealedCategoryIds(pid, MediaType.LIVE).flowOn(Dispatchers.Default) }
                .collect { sealed ->
                    groupEpoch++
                    groupAhead = null
                    _groupChannels.value = _groupChannels.value?.without(sealed)
                }
        }
    }

    /** Reads [group] while the focus rests on Home in the menu, so opening Home does not run the same query at once. */
    suspend fun readAheadGroupChannels(
        group: LiveKey?,
        contextKey: String,
        sealed: Set<Long>?,
        own: suspend (LiveKey.Custom) -> List<ChannelEntity>,
        onNow: suspend (List<ChannelEntity>) -> Set<Long>,
    ) {
        val epoch = groupEpoch
        readGroupChannels(group, contextKey, own, onNow)
        if (groupEpoch == epoch) groupAhead = GroupReadAhead(group, contextKey, sealed, System.nanoTime())
    }

    /**
     * Reads the channels of [group] for Home, as Live TV lists them: in the user's order, without the hidden
     * ones and under the names the user gave them. [contextKey] is what that order is stored under. [own] reads a
     * category the user made. [onNow] says which channels have a programme on now. Null empties it.
     */
    suspend fun loadGroupChannels(
        group: LiveKey?,
        contextKey: String,
        own: suspend (LiveKey.Custom) -> List<ChannelEntity>,
        sealed: Set<Long>? = null,
        onNow: suspend (List<ChannelEntity>) -> Set<Long>,
    ) {
        val ahead = groupAhead
        groupAhead = null
        if (ahead != null && ahead.group == group && ahead.contextKey == contextKey && ahead.sealed == sealed &&
            System.nanoTime() - ahead.readAt < GROUP_AHEAD_NANOS
        ) return
        readGroupChannels(group, contextKey, own, onNow)
    }

    private suspend fun readGroupChannels(
        group: LiveKey?,
        contextKey: String,
        own: suspend (LiveKey.Custom) -> List<ChannelEntity>,
        onNow: suspend (List<ChannelEntity>) -> Set<Long>,
    ) {
        val pid = currentProfileId()
        val all = when {
            pid == null -> null
            group is LiveKey.Folder -> if (customize.sealsCategory(pid, group.id)) null else folderChannels(pid, group, contextKey)
            group is LiveKey.Custom -> own(group).take(GROUP_CHANNELS)
            else -> null
        }
        if (group == null || all == null) {
            _groupChannels.value = null
            return
        }
        val on = onNow(all)
        // A lock can close while the channels are read.
        val sealed = pid?.let { customize.sealedCategoryIds(it, MediaType.LIVE).first() }.orEmpty()
        _groupChannels.value = HomeGroupChannels(group, onNowFirst(all) { it.id in on }, all).without(sealed)
    }

    private suspend fun folderChannels(pid: Long, group: LiveKey.Folder, contextKey: String): List<ChannelEntity> = withContext(Dispatchers.IO) {
        val cust = customize.observeVisible(pid, MediaType.LIVE).first()
        val alpha = settings.sortLive.first() == SettingsRepository.SortMode.ALPHA
        channelDao.snapshotByCategoryManual(group.id, pid, contextKey, alpha, GROUP_CHANNELS)
            .filter { CustomizeKeys.channel(it) !in cust.hiddenItems }
            .map { it.copy(name = cust.displayName(it)) }
    }

    /** Titles stored so far while one of this profile's playlists still loads after setup; 0 once none does. */
    val libraryLoadingTitles: StateFlow<Int> = libraryLoading.titles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Favourite ids per type, for the hearts on the posters (the same favourites Movies and Series show). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun favoriteIds(type: MediaType): StateFlow<Set<Long>> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else favoriteDao.observeFavoriteIds(pid, type) }
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val favoriteMovieIds: StateFlow<Set<Long>> = favoriteIds(MediaType.MOVIE)
    val favoriteSeriesIds: StateFlow<Set<Long>> = favoriteIds(MediaType.SERIES)

    fun toggleTrendingFavorite(item: TrendingHomeItem) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            val (type, id, favs) = when (item) {
                is TrendingHomeItem.Movie -> Triple(MediaType.MOVIE, item.movie.id, favoriteMovieIds.value)
                is TrendingHomeItem.Series -> Triple(MediaType.SERIES, item.series.id, favoriteSeriesIds.value)
            }
            if (id in favs) {
                userDataWriter.removeFavorite(pid, type, id)
            } else {
                favoriteDao.add(tv.own.owntv.core.database.entity.FavoriteEntity(profileId = pid, mediaType = type, itemId = id))
            }
        }
    }

    /** Re-resolve the exact saved provider row immediately before an action in case a sync replaced it. */
    suspend fun revalidateTrendingItem(item: TrendingHomeItem): TrendingHomeItem? = withContext(Dispatchers.IO) {
        when (item) {
            is TrendingHomeItem.Movie -> movieDao.getById(item.movie.id)
                ?.takeIf { it.sourceId == item.snapshot.sourceId }
                ?.let { item.copy(movie = it) }
            is TrendingHomeItem.Series -> seriesDao.getSeriesById(item.series.id)
                ?.takeIf { it.sourceId == item.snapshot.sourceId }
                ?.let { item.copy(series = it) }
        }
    }

    /** Load the same full cached TMDB payload used by Movies/Series details, using Trending's exact id. */
    suspend fun resolveTrendingDetails(item: TrendingHomeItem): TrendingDetailsMetadata = withContext(Dispatchers.IO) {
        val config = settings.metadataConfig()
        val cache = when (item) {
            is TrendingHomeItem.Movie -> metadata.resolveKnownMovie(item.movie, item.snapshot.tmdbId)
            is TrendingHomeItem.Series -> metadata.resolveKnownSeries(item.series, item.snapshot.tmdbId)
        }
        TrendingDetailsMetadata(cache = cache, tmdbWins = config.mode.tmdbWins)
    }

    fun stopPreview() {
        heroPreviewEngine.stop()
    }

    /** What the stage can say of [title] at once. */
    internal fun knownInfo(title: StageItem.Title): VodTitleInfo? = title.info(metas[title.about], tmdbWins)

    /** Whether TMDB was asked about [title] already. */
    internal fun isKnown(title: StageItem.Title): Boolean = metas.containsKey(title.about)

    /** Records that [url] loaded for [about] while its metadata entry lives in [metas]. */
    internal fun markLogoLoaded(about: String, url: String) {
        if (metas.containsKey(about)) loadedLogos[about] = url
    }

    /** True when [url] was already loaded for [about]'s currently cached metadata entry. */
    internal fun hasLoadedLogo(about: String, url: String): Boolean = loadedLogos[about] == url

    /** The same with what TMDB knows of it. Null when the film or show is gone. */
    internal suspend fun findInfo(title: StageItem.Title): VodTitleInfo? {
        val whole = withContext(Dispatchers.IO) { runCatching { title.withEntity() }.getOrDefault(title) }
        val meta = metaOf(whole.about) {
            val movie = whole.movie
            val series = whole.series
            val id = whole.listed?.snapshot?.tmdbId
            when {
                movie != null -> if (id != null) metadata.resolveKnownMovie(movie, id) else metadata.lookUp(movie)
                series != null -> if (id != null) metadata.resolveKnownSeries(series, id) else metadata.lookUp(series)
                else -> null
            }
        }
        return whole.info(meta, tmdbWins)
    }

    /** A title to go on with only has the number of its film or episode. */
    private suspend fun StageItem.Title.withEntity(): StageItem.Title = when {
        movie != null || series != null || item == null -> this
        item.kind == LauncherContinuationKind.MOVIE -> copy(movie = movieDao.getById(item.sourceItemId))
        else -> copy(series = seriesDao.getEpisodeById(item.targetItemId)?.let { seriesDao.getSeriesById(it.seriesId) })
    }

    /** Asked again every time, because what was found is read from the database then and the user can have put it right. */
    private suspend fun metaOf(about: String, ask: suspend () -> MetadataCacheEntity?): MetadataCacheEntity? {
        val found = withContext(Dispatchers.IO) { runCatching { ask() } }
        if (found.isFailure) return metas[about]
        if (metas.size > MOST_METAS) {
            metas.clear()
            loadedLogos.clear()
        }
        return found.getOrNull().also {
            if (it == null) {
                metas.remove(about)
                loadedLogos.remove(about)
            } else {
                metas[about] = it
            }
        }
    }

    /**
     * Start the hero preview for [hero] with the SAME request identity the player would use: the
     * playlist's User-Agent plus the item's own headers. Without them a source that needs a custom UA or
     * a Referer had a home screen that 403'd on every preview while the item itself played fine.
     */
    suspend fun startPreview(hero: HeroItem) {
        val source = withContext(Dispatchers.IO) {
            runCatching { sourceDao.getById(hero.sourceId) }.getOrNull()
        }
        heroPreviewEngine.play(
            hero.streamUrl, hero.seekToMs, source?.userAgent,
            tv.own.owntv.core.settings.SourceOverrides.headersWithReferer(hero.httpHeaders, source),
        )
    }

    /**
     * [profileId] lets a caller that already holds a *validated* active profile skip the lookup this
     * would otherwise do — a settings read plus a database round-trip that measured ~99ms on a TCL,
     * spent while the rails are still blank. The shell qualifies: it only composes once the launch
     * gate has confirmed the active id against Room's profile list. Everyone else passes nothing and
     * gets the lookup.
     */
    fun refresh(profileId: Long? = null) {
        reloadRequests.tryEmit(profileId?.takeIf { it >= 0 })
    }

    /** What one request of Home read. */
    private class HomeRead(val rows: HomeUiState, val tmdbWins: Boolean)

    /**
     * Shows all of one request at once. The main thread is busy with the first pictures of the app then, so it is only
     * waited for here. A newer request stops this one also when everything is read already.
     */
    private suspend fun loadHomeData(profileId: Long) {
        val read = readHome(profileId)
        tmdbWins = read.tmdbWins
        // Taken here and not with the rows, so none that arrives meanwhile is missed. If it is not there yet, it follows.
        _uiState.value = read.rows.copy(news = newEpisodes.shown.value?.takeIf { it.profileId == profileId } ?: ShownNews(profileId))
        val heroItems = read.rows.heroItems
        _heroBackdrops.update { found -> found.filterKeys { key -> heroItems.any { it.homeKey == key } } }
        tv.own.owntv.core.util.Perf.stamp("home-data")
        // Keep watching shows every tile as a still, so each needs its artwork up front, not on focus.
        heroItems.forEach(::resolveBackdrop)
    }

    /**
     * The rails themselves are core's — the phone app builds the same feed from the same reader. What
     * is done here is what only a television does with it.
     */
    private suspend fun readHome(profileId: Long): HomeRead = withContext(Dispatchers.Default) {
        val data = feed.load(profileId)
        val suggestedAsync = async { suggestions.fitting(profileId, data.tmdbRows + (HomeRow.TRENDING to data.trendingItems)) }
        val favoriteLive = async { inFavoritesOrder(profileId, data.favoriteLive) }
        val heroItems = async { heroItemsOf(data) }
        val suggested = suggestedAsync.await()
        val rows = HomeUiState(
            trendingItems = suggested[HomeRow.TRENDING].orEmpty(),
            // As in core: a handful of titles is no row.
            tmdbRows = (suggested - HomeRow.TRENDING).filterValues { it.size >= TrendingDao.MIN_ELIGIBLE_ITEMS },
            heroItems = heroItems.await(),
            continueMovies = data.continueMovies,
            continueSeries = data.continueSeries,
            recentLive = data.recentLive,
            favoriteLive = favoriteLive.await(),
            favoriteMovies = data.favoriteMovies,
            favoriteSeries = data.favoriteSeries,
            config = data.config,
            // The screen uses its own minute clock, not the slice's timestamp; keeping that would emit on every refresh.
            recentGuide = data.recentGuide.copy(now = 0L),
            favoriteGuide = data.favoriteGuide.copy(now = 0L),
            isLoading = false,
        )
        HomeRead(rows, settings.metadataConfig().mode.tmdbWins)
    }

    /** What Keep watching shows. Core gives the last few things watched, so a film that the zapped channels left no
     *  place for is added again. */
    private suspend fun heroItemsOf(data: HomeFeed): List<HeroItem> {
        val shown = keepWatching(data.heroItems) { it is HeroItem.LiveHero }
        val free = data.heroItems.size - shown.size
        if (free == 0) return shown
        val have = shown.mapNotNullTo(HashSet()) { it.continuation?.stableKey }
        val movies = data.continueMovies.takeIf { data.config.heroIncludeMovies }.orEmpty()
        val series = data.continueSeries.takeIf { data.config.heroIncludeSeries }.orEmpty()
        val more = (movies + series).filter { it.stableKey !in have }.sortedByDescending { it.lastEngagementAt }.take(free)
        return (shown + withContext(Dispatchers.IO) { more.mapNotNull { heroOf(it) } }).sortedByDescending { it.lastEngagementAt }
    }

    /** [item] with its film or episode, under the name the user gave it. */
    private suspend fun heroOf(item: LauncherContinuationItem): HeroItem? = when (item.kind) {
        LauncherContinuationKind.MOVIE -> movieDao.getById(item.sourceItemId)?.let { HeroItem.MovieHero(it.copy(name = item.title), item) }
        LauncherContinuationKind.EPISODE -> seriesDao.getEpisodeById(item.targetItemId)?.let { episode ->
            seriesDao.getSeriesById(episode.seriesId)?.let { HeroItem.SeriesHero(it.copy(name = item.containerTitle ?: it.name), episode, item) }
        }
        LauncherContinuationKind.LIVE -> null
    }

    /** Core lists the favourite channels by name. Here they stand as in Live TV, the guide and the Library: in the
     *  user's own order, then newest first. Core reads the favourite films and series in that order already. */
    private suspend fun inFavoritesOrder(profileId: Long, channels: List<ChannelEntity>): List<ChannelEntity> {
        if (channels.size < 2) return channels
        val ids = withContext(Dispatchers.IO) {
            channelDao.snapshotFavoritesManual(profileId, ContentOrderEntity.FAV_CONTEXT, channels.map { it.sourceId }.distinct(), Int.MAX_VALUE).map { it.id }
        }
        return inOrderOf(channels, ids) { it.id }
    }

    private fun resolveBackdrop(item: HeroItem) {
        if (item is HeroItem.LiveHero) return
        val key = item.homeKey
        if (key in _heroBackdrops.value || !resolvingHeroKeys.add(key)) return

        viewModelScope.launch {
            try {
                // Off the cold-start path: the rails paint first, the stills fill in after.
                delay(250)
                if (_uiState.value.heroItems.none { it.homeKey == key }) return@launch
                val url = withContext(Dispatchers.IO) { backdropOf(item) } ?: return@launch
                _heroBackdrops.update { it + (key to url) }
            } finally {
                resolvingHeroKeys.remove(key)
            }
        }
    }

    /** The picture TMDB has for a film, or for a show and else for the episode. */
    private suspend fun backdropOf(item: HeroItem): String? = when (item) {
        is HeroItem.MovieHero -> MetadataImages.backdrop(metaOf(aboutMovie(item.movie.id)) { metadata.lookUp(item.movie) }?.backdropPath)
        is HeroItem.SeriesHero -> MetadataImages.backdrop(metaOf(aboutSeries(item.series.id)) { metadata.lookUp(item.series) }?.backdropPath)
            ?: metadata.resolveEpisode(item.series, item.episode)?.let { MetadataImages.backdrop(it.backdropPath ?: it.posterPath) }
        is HeroItem.LiveHero -> null
    }

    private suspend fun currentProfileId(): Long? {
        val preferred = settings.activeProfileId.first()
        return if (preferred >= 0) profileDao.resolveExistingProfileId(preferred) else null
    }

    private companion object {
        /** The channels read from a group: enough to zap through, few enough to look up in the guide at once. */
        const val GROUP_CHANNELS = 200
        const val GROUP_AHEAD_NANOS = 5_000_000_000L
        const val MOST_METAS = 300
    }
}
