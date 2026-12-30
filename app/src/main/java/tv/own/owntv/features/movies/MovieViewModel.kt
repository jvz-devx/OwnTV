@file:OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)

package tv.own.owntv.features.movies

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tv.own.owntv.core.content.AdultCategoryClassifier
import tv.own.owntv.core.content.allItemKeys
import tv.own.owntv.core.content.findMovies
import tv.own.owntv.core.content.listMovies
import tv.own.owntv.core.content.pageMovies
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.content.movieCountFlow
import tv.own.owntv.core.categorylock.clearWhenSealed
import tv.own.owntv.core.categorylock.lockAwareCountsByContexts
import tv.own.owntv.core.customize.seals
import tv.own.owntv.core.customize.CategoryMove
import tv.own.owntv.features.groups.ArrangedRail
import tv.own.owntv.features.groups.GroupPreferencesStore
import tv.own.owntv.features.groups.GroupRailEditor
import tv.own.owntv.features.groups.arrangedRail
import tv.own.owntv.features.groups.preferredLanding
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ContentOrderDao
import tv.own.owntv.core.database.dao.CustomCategoryDao
import tv.own.owntv.core.database.dao.FavoriteDao
import tv.own.owntv.core.database.dao.HistoryDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.ProgressDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.dao.resolveExistingProfileId
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.database.entity.ContentOrderEntity
import tv.own.owntv.core.database.entity.DownloadEntity
import tv.own.owntv.core.database.entity.FavoriteEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.PlaybackProgressEntity
import tv.own.owntv.core.database.entity.WatchHistoryEntity
import tv.own.owntv.core.launcher.LauncherIntegrationRepository
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.util.throttleLatest
import tv.own.owntv.features.customize.MoveTarget
import tv.own.owntv.core.customize.CategoryRestorePlan
import tv.own.owntv.core.customize.planCategoryRestore
import tv.own.owntv.core.customize.restoreCategoryToDefault
import tv.own.owntv.core.database.entity.nameKeyOf
import tv.own.owntv.features.live.ListRules
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.sources.FilmSources
import tv.own.owntv.features.sources.SourceChoice
import tv.own.owntv.features.sources.SourceMessage
import tv.own.owntv.features.sources.SourceReach
import tv.own.owntv.features.sources.SwitchReason
import tv.own.owntv.player.PlaybackFailure
import tv.own.owntv.features.live.visibleOffMain
import tv.own.owntv.features.vod.FavouriteTitles
import tv.own.owntv.features.vod.StandInPosters
import tv.own.owntv.features.vod.TitleMeta
import tv.own.owntv.features.vod.TmdbNamePrefill
import tv.own.owntv.features.vod.VodBrowseModel
import tv.own.owntv.features.vod.VodCard
import tv.own.owntv.features.vod.VodMoveState
import tv.own.owntv.features.vod.VodPlace
import tv.own.owntv.features.vod.VodProgress
import tv.own.owntv.features.vod.isVodItemVisible
import tv.own.owntv.features.vod.mergeRailCounts
import tv.own.owntv.core.download.DownloadManager
import tv.own.owntv.core.storage.StorageAccess
import tv.own.owntv.core.storage.MediaFolders
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.vod.lookUp
import tv.own.owntv.player.OwnTVPlayer
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.search.positionOf
import tv.own.owntv.core.live.parseLiveKey
import tv.own.owntv.core.live.serialize
import tv.own.owntv.core.settings.SourceOverrides
import tv.own.owntv.features.profiles.onProfileSwitch

// Shared code calls it a title. Here the names say which kind it is.
@Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
class MovieViewModel(
    private val movieDao: MovieDao,
    /** Lets the browse screen tell core's drain which category to fill first. */
    private val catalogPriority: tv.own.owntv.core.sync.CatalogPriority,
    private val categoryDao: CategoryDao,
    private val favoriteDao: FavoriteDao,
    private val historyDao: HistoryDao,
    private val userDataWriter: tv.own.owntv.core.backup.UserDataWriter,
    private val progressDao: ProgressDao,
    private val profileDao: ProfileDao,
    private val sourceDao: SourceDao,
    private val settings: SettingsRepository,
    private val customize: CustomizationStore,
    /** Favourite groups and the languages that go first in the group list. */
    private val groupPreferences: GroupPreferencesStore,
    private val player: OwnTVPlayer,
    private val downloadManager: DownloadManager,
    private val launcherIntegrationRepository: LauncherIntegrationRepository,
    private val contentOrderDao: ContentOrderDao,
    private val customCategoryDao: CustomCategoryDao,
    private val metadata: tv.own.owntv.core.metadata.MetadataRepository,
    private val externalPlayerLauncher: tv.own.owntv.core.player.ExternalPlayerLauncher,
    private val streamUrlResolver: tv.own.owntv.core.stalker.StreamUrlResolver,
    private val subtitleController: tv.own.owntv.core.subtitles.SubtitleController,
    /** Leaving during the end credits saves the film as finished. */
    private val skip: tv.own.owntv.player.SkipSegmentController,
    /** A Jellyfin film's resume point and watched state, fetched fresh when the film is selected. */
    private val jellyfinProgress: tv.own.owntv.core.jellyfin.JellyfinProgress,
    /** The panel's own details for an Xtream film its list left without a plot. */
    private val providerDetails: tv.own.owntv.core.metadata.ProviderMovieDetails,
    /** The other versions of a film, for when it does not open. */
    private val filmSources: FilmSources,
) : ViewModel(), VodBrowseModel<MovieEntity> {

    /** The categories' search text, held here so it survives the player (see LiveViewModel). */
    private val _categoryQuery = kotlinx.coroutines.flow.MutableStateFlow("")
    override val categoryQuery: kotlinx.coroutines.flow.StateFlow<String> = _categoryQuery
    override fun setCategoryQuery(query: String) { _categoryQuery.value = query }

    private val _moveState = MutableStateFlow<VodMoveState<MovieEntity>?>(null)
    override val moveState: StateFlow<VodMoveState<MovieEntity>?> = _moveState.asStateFlow()

    /** Hide and reorder a category from the rail — the same editor Settings → Customize writes through. */
    private val categoryEditor = GroupRailEditor(groupPreferences, customize, categoryDao, profileDao, MediaType.MOVIE)

    private val _categoryMoveState = MutableStateFlow<CategoryMove?>(null)
    override val categoryMoveState: StateFlow<CategoryMove?> = _categoryMoveState.asStateFlow()

    private data class Ctx(
        val profileId: Long,
        val sourceIds: List<Long>,
        val sourceNames: Map<Long, String>,
    )
    // Observe the active profile's sources reactively so adding/removing a playlist refreshes Movies
    // immediately (was read once at startup, so a new playlist showed nothing until app restart).
    private val ctx: StateFlow<Ctx> = activeProfileSources(settings, sourceDao)
        .map { aps ->
            val ids = aps.movieSourceIds
            Ctx(aps.profileId, ids, aps.sources.filter { it.id in ids }.associate { it.id to it.name })
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, Ctx(-1L, emptyList(), emptyMap()))

    private data class GroupsSnapshot(
        val sourceIds: List<Long>,
        val categories: List<CategoryEntity>,
        val contextKeys: Map<Long, String>,
    )

    /** The groups of these playlists, shared by folderContextKeys, rulesRead and railBuild so Room runs one query. */
    private val groupsRead: StateFlow<GroupsSnapshot?> = ctx
        .map { if (it.profileId < 0) null else it.sourceIds }
        .distinctUntilChanged()
        .flatMapLatest { ids ->
            if (ids == null) flowOf(null)
            else categoryDao.observe(ids, MediaType.MOVIE).distinctUntilChanged().map { cats ->
                GroupsSnapshot(ids, cats, cats.associateBy({ it.id }, { CustomizeKeys.category(it) }))
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The groups of [sourceIds] from the shared query, never those of the playlists before a switch. */
    private fun observeGroups(sourceIds: List<Long>): Flow<List<CategoryEntity>> =
        groupsRead.mapNotNull { read -> read?.takeIf { it.sourceIds == sourceIds }?.categories }.distinctUntilChanged()

    private val folderContextKeys: StateFlow<Map<Long, String>> = groupsRead
        .map { it?.contextKeys ?: emptyMap() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Contexts that actually have manual-order rows: only those folders pay the
     *  unindexable content_order join-sort; everything else stays on the plain indexed query. */
    private val orderedContexts: StateFlow<Set<String>> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) flowOf(emptySet())
            else contentOrderDao.observeContextKeys(c.profileId, MediaType.MOVIE).map { it.toSet() }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** This profile's customizations for Movies with the [ctx] they were read for, null until read. Read once here for
     *  all of Movies, because reading them means going through the whole stored text. */
    private val customRead: StateFlow<Pair<Ctx, SectionCustomizations?>?> = ctx
        .flatMapLatest { c -> customize.visibleOffMain(c.profileId, MediaType.MOVIE).map { c to it } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The customizations of [c] itself, never those of the profile before a switch. */
    private fun customOf(c: Ctx): Flow<SectionCustomizations> = customRead.mapNotNull { read -> read?.takeIf { it.first == c }?.second }

    /** This profile's hide/rename/reorder customizations for Movies. */
    private val custom: StateFlow<SectionCustomizations> = customRead.mapNotNull { it?.second }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SectionCustomizations())
    private val sealedCategoryIds: Flow<Set<Long>> = custom.map { it.sealedCategoryIds }.distinctUntilChanged()

    /** The provider folders each custom category follows: a link added or opened changes its count. */
    private val linkedFolderIds: Flow<Map<String, List<Long>>> = custom.map { it.linkedFolderIds }.distinctUntilChanged()

    /** The user's custom combined categories with live member counts — the "Move to…" dialog's list. */
    override val moveTargets: StateFlow<List<MoveTarget>> = combine(ctx, custom) { c, cust -> c to cust }
        .flatMapLatest { (c, cust) ->
            if (c.profileId < 0 || cust.customCategories.isEmpty()) flowOf(emptyList())
            else customCategoryDao.lockAwareCountsByContexts(
                c.profileId, MediaType.MOVIE,
                cust.customCategories.map { it.id }, c.sourceIds.ifEmpty { listOf(-1L) }, cust.sealedCategoryIds, cust.linkedFolderIds,
            ).map { counts ->
                cust.customCategories.map { cc ->
                    MoveTarget(
                        id = cc.id,
                        displayName = cust.categoryNames[cc.id] ?: cc.name,
                        count = counts.firstOrNull { it.contextKey == cc.id }?.count ?: 0,
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The stable key of a provider folder ([null] when the folder vanished) — the Move dialog's origin. */
    override fun folderKey(id: Long): String? = folderContextKeys.value[id]

    /** Shows all of a provider folder in custom category [customId], now and as the provider changes it. */
    override fun linkFolder(folder: LiveKey.Folder, customId: String) {
        val key = folderKey(folder.id) ?: return
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customize.setFolderLinked(pid, MediaType.MOVIE, customId, key, linked = true)
        }
    }

    /** Creates a custom category — the Move dialog's "＋ New category…" flow. */
    override fun createCustomCategory(name: String) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customize.createCustomCategory(pid, MediaType.MOVIE, name)
        }
    }

    /**
     * Moves (or copies, [keepInOrigin]) one movie into a custom category. The item is
     * appended at the category's tail (maxPosition + 1). Without [keepInOrigin] the item leaves its
     * origin: a favorite row is deleted, a custom-category membership row is deleted, and a provider
     * folder is marked in movedFromOrigin — the pager chain then drops it from that folder while
     * keeping it in All / search / recent.
     */
    override fun moveToCategory(itemKey: String, itemId: Long, originKey: String, targetId: String, keepInOrigin: Boolean) {
        if (targetId == originKey) return
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customCategoryDao.appendItem(pid, MediaType.MOVIE, targetId, itemId)
            if (!keepInOrigin) {
                when {
                    originKey == ContentOrderEntity.FAV_CONTEXT -> userDataWriter.removeFavorite(pid, MediaType.MOVIE, itemId)
                    CustomizeKeys.isCustom(originKey) -> userDataWriter.removeCustomCategoryMember(pid, MediaType.MOVIE, originKey, itemId)
                    else -> customize.setItemMovedFromOrigin(pid, MediaType.MOVIE, itemKey, originKey, moved = true)
                }
            }
        }
    }

    private data class RulesSnapshot(val ctx: Ctx, val rules: ListRules?, val folderKeys: Map<Long, String>)

    /** The customizations, hidden group ids, and folder context keys from the same category snapshot. Null until read. */
    private val rulesRead: StateFlow<RulesSnapshot?> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) flowOf(RulesSnapshot(c, ListRules(SectionCustomizations(), emptySet()), emptyMap()))
            else flow {
                emit(RulesSnapshot(c, null, emptyMap()))
                emitAll(
                    combine(
                        groupsRead.mapNotNull { read -> read?.takeIf { it.sourceIds == c.sourceIds } }.distinctUntilChanged(),
                        customOf(c),
                        profileDao.observeById(c.profileId).map { it?.isKids == true }.distinctUntilChanged(),
                    ) { snap, cust, isKids ->
                        RulesSnapshot(
                            c,
                            ListRules(cust, AdultCategoryClassifier.hiddenCategoryIds(snap.categories, cust.hiddenCategories, isKids)),
                            snap.contextKeys,
                        )
                    }.flowOn(Dispatchers.Default),
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Category DB ids of this profile's hidden Movie categories — so hiding a category hides its
     * movies everywhere (All, search, Home rails), not just the rail folder (mirrors Live TV).
     */
    private val hiddenCategoryIds: Flow<Set<Long>> = rulesRead.mapNotNull { it?.rules?.hiddenCats }.distinctUntilChanged()

    /** List ordering for this section (Provider order vs A–Z), persisted in DataStore. */
    override val sortMode: StateFlow<SettingsRepository.SortMode> = settings.sortMovies
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.SortMode.ALPHA)

    override fun setSort(mode: SettingsRepository.SortMode) {
        viewModelScope.launch { settings.setSortMovies(mode) }
    }

    override val viewMode: StateFlow<SettingsRepository.VodViewMode> = settings.vodViewMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.VodViewMode.GRID)

    override fun toggleViewMode() {
        viewModelScope.launch {
            settings.setVodViewMode(
                if (viewMode.value == SettingsRepository.VodViewMode.GRID) SettingsRepository.VodViewMode.LIST
                else SettingsRepository.VodViewMode.GRID,
            )
        }
    }

    private val _selected = MutableStateFlow<LiveKey>(LiveKey.All)
    override val selectedKey: StateFlow<LiveKey> = _selected.asStateFlow()

    // A playlist switch can leave a category of the previous playlist selected. The rail no longer lists
    // it, so the heading fell back to the rail's first row while the titles kept coming from that old
    // category. Back to All whenever the selected folder is not on one of the playlists now shown.
    init {
        viewModelScope.launch {
            ctx.filter { it.profileId >= 0L }.map { it.sourceIds }.distinctUntilChanged().drop(1).collect { ids ->
                places.clear()
                // Not a title of a playlist that is no longer shown.
                if (_selectedMovie.value?.sourceId?.let { it !in ids } == true) _selectedMovie.value = null
                val key = _selected.value as? LiveKey.Folder ?: return@collect
                val sourceId = categoryDao.getById(key.id)?.sourceId
                if (sourceId == null || sourceId !in ids) _selected.value = LiveKey.All
            }
        }
    }

    // Bumped after a title leaves the history, so the pager reads it again: its query does not notice by itself
    // every time, and a title that is gone but still listed takes the focus with it when it goes.
    private val _listRefresh = MutableStateFlow(0)
    private fun refreshList() { _listRefresh.value++ }

    private val _search = MutableStateFlow("")
    override val searchQuery: StateFlow<String> = _search.asStateFlow()

    private val _selectedMovie = MutableStateFlow<MovieEntity?>(null)
    val selectedMovie: StateFlow<MovieEntity?> = _selectedMovie.asStateFlow()

    /**
     * On-demand TMDB enrichment for the focused movie (detail screens resolve lazily). Debounced
     * so scrolling fast doesn't fire a lookup per card; cached in Room so a second focus is instant. Null
     * when enrichment is off or no confident match — the UI then shows pure provider data.
     */
    /** Bumped by [refetchMeta] to force the focused movie's TMDB resolve to re-run after clearing its cache. */
    private val _metaRefreshTick = MutableStateFlow(0L)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    /** TMDB details already resolved this session, by title id: shown without the focus debounce. */
    private val resolvedMeta = java.util.concurrent.ConcurrentHashMap<Long, tv.own.owntv.core.database.entity.MetadataCacheEntity>()

    override val selectedMeta: StateFlow<TitleMeta?> = combine(_selectedMovie, _metaRefreshTick) { m, tick -> m to tick }
        .distinctUntilChanged { a, b -> a.first?.id == b.first?.id && a.second == b.second }
        // 700 ms, not 350: sustained D-pad scrolling was firing a lookup per card it passed over, which
        // made browsing the single biggest source of metadata traffic. At 700 ms a scroll produces one
        // lookup when the user actually settles on something.
        // A title resolved once this session shows at once; only an unseen one waits the focus debounce
        // (FOCUS_DEBOUNCE_MS: scrolling past cards must cost nothing), then reads the DB cache or TMDB.
        .transformLatest { (m, _) ->
            if (m == null) { emit(null); return@transformLatest }
            resolvedMeta[m.id]?.let { emit(TitleMeta(m.id, it)); return@transformLatest }
            delay(tv.own.owntv.core.metadata.MetadataRepository.FOCUS_DEBOUNCE_MS)
            // Some Xtream panels keep a film's plot out of their list; asked once the film has settled.
            providerDetails.complete(m).takeIf { it != m }?.let { _selectedMovie.compareAndSet(m, it) }
            jellyfinProgress.refreshTitle(MediaType.MOVIE, m.id)
            val cache = runCatching { metadata.lookUp(m) }.getOrNull()
            if (cache != null) {
                if (resolvedMeta.size > 500) resolvedMeta.clear()
                resolvedMeta[m.id] = cache
            }
            emit(TitleMeta(m.id, cache))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Poster fallback for grid/list tiles the provider gave no artwork for. Those show a placeholder
     * even once the detail pane has resolved and cached a TMDB poster for the same title — most
     * visibly under Date added, which puts a whole freshly-imported batch at the front.
     *
     * The screen reports the on-screen posterless items and gets back whatever the cache already
     * holds. What it does not hold is asked for by [standIns], one title at a time and only once the
     * list stands still, so scrolling costs no quota.
     */
    private val _posterProbe = MutableStateFlow<List<MovieEntity>>(emptyList())
    private val _cachedPosters = MutableStateFlow<Map<Long, String>>(emptyMap())
    override val cachedPosters: StateFlow<Map<Long, String>> = _cachedPosters.asStateFlow()

    override fun onPosterlessVisible(movies: List<MovieEntity>) {
        _posterProbe.value = movies
        standIns.visible(movies.filterNot { it.id in _cachedPosters.value })
    }

    private val standIns = StandInPosters<MovieEntity>(
        scope = viewModelScope,
        id = { it.id },
        stored = { runCatching { metadata.cachedMoviePosters(it) }.getOrDefault(emptyMap()) },
        lookUp = { runCatching { metadata.lookUp(it) }.getOrNull()?.let { found -> tv.own.owntv.core.metadata.MetadataImages.poster(found.posterPath) } },
        onFound = ::addPosters,
    )

    override fun onPosterFailed(title: MovieEntity) = standIns.failed(title)

    private fun addPosters(found: Map<Long, String>) {
        if (found.isEmpty()) return
        // Bounded: a session spent browsing a huge catalog would otherwise grow this forever.
        val base = if (_cachedPosters.value.size > 500) emptyMap() else _cachedPosters.value
        _cachedPosters.value = base + found
    }

    /** Source mode — the detail pane uses it to flip provider/TMDB field precedence. */
    override val metadataMode: StateFlow<tv.own.owntv.core.metadata.MetadataMode> = settings.metadataMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), tv.own.owntv.core.metadata.MetadataMode.PROVIDER_PLUS_TMDB)

    // Observable so the player HUD's favorite toggle can reflect/act on the movie being played.
    private val _playingMovie = MutableStateFlow<MovieEntity?>(null)
    val playingMovie: StateFlow<MovieEntity?> = _playingMovie.asStateFlow()

    private val _askedMovie = MutableStateFlow<MovieEntity?>(null)

    /** The film that was asked for last, from the press on. [playingMovie] is only it once the player has it. */
    val askedMovie: StateFlow<MovieEntity?> = _askedMovie.asStateFlow()

    private val _playingSourceId = MutableStateFlow<Long?>(null)

    /** The playlist [playingMovie] comes from now: another version of it can be from another one. */
    val playingSourceId: StateFlow<Long?> = _playingSourceId.asStateFlow()

    /**
     * What we handed the player, pinned at [play] time — the only thing a resume position may be
     * written against.
     *
     * Progress used to be matched by comparing the player's current URL against the movie's stored
     * `streamUrl`, and the profile was read at save time. Both were wrong: a Stalker playback URL is
     * minted per play and never equals the stored cmd, so those movies never saved a position at all;
     * and switching profile mid-film wrote the position into the *new* profile's Continue Watching.
     */
    // [stream] is what plays: another version of [movie] when that one did not open. All that is kept is for [movie].
    private data class PlayingRef(val movie: MovieEntity, val profileId: Long, val contentKey: String?, val stream: MovieEntity)

    private var playingRef: PlayingRef? = null
    private val resumeSaver = tv.own.owntv.core.player.ResumePositionSaver(progressDao)
    private val watchNextPace = tv.own.owntv.features.vod.WatchNextPace()

    init {
        viewModelScope.clearWhenSealed(_selectedMovie, sealedCategoryIds) { it.categoryId }
        viewModelScope.onProfileSwitch(settings.activeProfileId) {
            _selectedMovie.value = null
            _search.value = ""
            _categoryQuery.value = ""
            places.clear()
        }
        // Periodically persist resume position for the movie currently playing. This is the crash
        // backstop; the real saves happen on pause (below) and on leaving the player.
        viewModelScope.launch {
            while (isActive) {
                delay(10_000)
                saveProgressNow(passing = true)
            }
        }
        // Save on pause too — otherwise pausing and walking away loses up to 10s, and everything
        // since the last tick if the app is killed while paused.
        viewModelScope.launch {
            var wasPlaying = false
            player.isPlaying.collect { playing ->
                if (wasPlaying && !playing) saveProgressNow()
                wasPlaying = playing
            }
        }
        // Resolve the poster fallback for what is on screen. Debounced so a fast scroll issues one
        // query when it settles; keyed on the refresh tick too, so a "Refetch TMDB details" that
        // dropped an entry re-reads it instead of leaving the tile blank.
        viewModelScope.launch {
            combine(_posterProbe, _metaRefreshTick) { probe, _ -> probe }
                .debounce(250)
                .collectLatest { probe ->
                    val wanted = probe.filterNot { it.id in _cachedPosters.value }
                    if (wanted.isEmpty()) return@collectLatest
                    val found = runCatching { metadata.cachedMoviePosters(wanted) }.getOrDefault(emptyMap())
                    if (found.isNotEmpty()) addPosters(found)
                }
        }
    }

    private val railBuild: StateFlow<ArrangedRail?> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) flowOf(null)
            else combine(
                observeGroups(c.sourceIds),
                customOf(c),
                sortMode,
                profileDao.observeById(c.profileId),
                groupPreferences.observe(c.profileId),
            ) { cats, cust, sort, profile, groups ->
                // The categories follow the sort chip too (A–Z by shown name, custom categories
                // included); a category the user moved keeps its place in either sort. Custom categories
                // ride the SAME customization keys, so renames/hides/reorders apply to them too.
                val folders = cats.arrangedRail(
                    cust,
                    kids = profile?.isKids == true,
                    alphabetical = sort == SettingsRepository.SortMode.ALPHA,
                    type = MediaType.MOVIE,
                    prefs = groups,
                )
                val multiSourceNames = c.sourceNames.takeIf { it.size > 1 }.orEmpty()
                val categoriesById = cats.associateBy { it.id }
                val items = defaultRail + folders.map { (e, section) ->
                    LiveRailItem(
                        key = e.categoryId?.let { LiveKey.Folder(it) } ?: LiveKey.Custom(e.customId!!),
                        title = e.displayName, locked = e.locked, sealed = e.sealed, section = section,
                        providerName = e.categoryId
                            ?.let(categoriesById::get)
                            ?.sourceId
                            ?.let(multiSourceNames::get),
                        sourceId = e.categoryId?.let(categoriesById::get)?.sourceId,
                    )
                }
                ArrangedRail(c.profileId, c.sourceIds, groups.languages, items)
            }.flowOn(Dispatchers.Default) // sorts and names every group, and there can be thousands
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    override val railItems: StateFlow<List<LiveRailItem>> = railBuild
        .map { it?.items ?: defaultRail }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), defaultRail)

    /** The Favorites group: a title stays in it with an empty heart until the user leaves it. */
    private val favourites = FavouriteTitles<MovieEntity>({ it.id }, { it.name })

    override fun onOpened() = favourites.leave()

    private fun favouriteTitles(c: Ctx, query: String): Flow<PagingData<MovieEntity>> {
        val ids = c.sourceIds.ifEmpty { listOf(-1L) }
        val changes = combine(
            favoriteDao.observeFavoriteIds(c.profileId, MediaType.MOVIE),
            movieCountFlow(LiveKey.Favorites, c.profileId, c.sourceIds, emptySet(), movieDao, customCategoryDao, { emptyList() }, emptySet()),
        ) { favourites, listed -> favourites to listed }
        return favourites.titles(c, query, changes) {
            movieDao.snapshotFavoritesManual(c.profileId, ContentOrderEntity.FAV_CONTEXT, ids, Int.MAX_VALUE)
        }
    }

    override val titles: Flow<PagingData<MovieEntity>> = combine(
        _selected,
        ctx,
        // The wait is for typing. Opening the section or clearing a search starts the list at once.
        _search.map { it.trim() }.debounce { if (it.isEmpty()) 0L else 300L }.distinctUntilChanged(),
        sortMode,
        _listRefresh,
    ) { key, c, query, sort, _ -> Args(key, c, query, sort) }
        // After a switch the list waits for its own rules and folder keys from the same category snapshot.
        .combine(rulesRead) { args, read -> read?.takeIf { it.ctx == args.ctx && it.rules != null }?.let { args to it } }
        .filterNotNull()
        // Rebuild the pager when a folder gains/loses manual order: the fast-path plain
        // PagingSource doesn't observe content_order, so the switch must recreate it.
        .combine(orderedContexts) { p, _ -> p }
        .flatMapLatest { (args, snap) ->
            val cs = snap.rules!!
            val folderKeys = snap.folderKeys
            // Hidden items/categories are filtered on each fresh PagingData inside the pager chain —
            // a customization change re-creates the pager (same pattern as Live TV).
            val pages = if (args.key == LiveKey.Favorites) favouriteTitles(args.ctx, args.query)
            else Pager(PagingConfig(pageSize = 60, prefetchDistance = 30, initialLoadSize = 90, maxSize = 300)) {
                pagingSource(args.key, args.ctx, args.query, args.sort, cs.cust, folderKeys)
            }.flow
            pages.map { paging ->
                val cust = cs.cust
                val originFolder = (args.key as? LiveKey.Folder)?.let { folderKeys[it.id] }
                val needsFilter = cust.seals(args.key) || cust.hiddenItems.isNotEmpty() || cs.hiddenCats.isNotEmpty() ||
                    cust.sealedCategories.isNotEmpty() || (originFolder != null && cust.movedFromOrigin.isNotEmpty())
                val needsRename = cust.itemNames.isNotEmpty()
                var out = paging
                if (needsFilter) {
                    out = out.filter { m ->
                        isVodItemVisible(args.key, m.categoryId, { CustomizeKeys.movie(m) }, cust, cs.hiddenCats, folderKeys)
                    }
                }
                if (needsRename) {
                    // Bulk-renamed titles (Customize items screen) show here like Live TV does.
                    out = out.map { m -> cust.itemNames[CustomizeKeys.movie(m)]?.let { m.copy(name = it) } ?: m }
                }
                out
            }
        }
        .cachedIn(viewModelScope)

    private data class Args(val key: LiveKey, val ctx: Ctx, val query: String, val sort: SettingsRepository.SortMode)

    override val count: StateFlow<Int> = combine(_selected, ctx, hiddenCategoryIds, sealedCategoryIds, linkedFolderIds, ::countFlow)
        .flatMapLatest { it.throttleLatest() } // Cap live COUNT re-runs during bulk sync
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Folder counts depend only on active playlists, tagged with sourceIds so switches never mix generations. */
    private val folderCounts: Flow<Pair<List<Long>, Map<LiveKey, Int>>> = ctx
        .map { it.sourceIds }
        .distinctUntilChanged()
        .flatMapLatest { ids ->
            movieDao.observeCountsByCategory(ids.ifEmpty { listOf(-1L) })
                .throttleLatest()
                .map { rows -> ids to rows.associate { LiveKey.Folder(it.categoryId) as LiveKey to it.itemCount } }
        }

    /** Profile-scoped non-folder counts, paired with matching rules and rail keys so switches never mix contexts. */
    private val singleCounts: Flow<Pair<Ctx, Map<LiveKey, Int>>> = combine(
        rulesRead.mapNotNull { snap -> snap?.rules?.let { snap.ctx to it } }.distinctUntilChanged(),
        railBuild.map { rail ->
            if (rail == null) Triple(-1L, emptyList<Long>(), defaultRail.map { it.key })
            else Triple(rail.profileId, rail.sourceIds, rail.items.mapNotNull { it.key.takeIf { k -> k !is LiveKey.Folder } })
        }.distinctUntilChanged(),
    ) { (c, rules), (railProfile, railSources, keys) ->
        when {
            c.profileId < 0 -> Triple(c, rules, emptyList())
            railProfile != c.profileId || railSources != c.sourceIds -> null
            else -> Triple(c, rules, keys)
        }
    }
        .filterNotNull()
        .flatMapLatest { (c, rules, keys) ->
            if (keys.isEmpty()) flowOf(c to emptyMap())
            else combine(
                keys.map { key ->
                    countFlow(key, c, rules.hiddenCats, rules.cust.sealedCategoryIds, rules.cust.linkedFolderIds)
                        .map { key to it }
                },
            ) { pairs -> c to pairs.toMap() }.throttleLatest()
        }

    /** The count beside every category (Stage sheet / column): one grouped query for the folders. */
    override val railCounts: StateFlow<Map<LiveKey, Int>> = combine(
        ctx,
        folderCounts,
        singleCounts,
    ) { current, (folderSourceIds, folders), (singleCtx, singles) ->
        mergeRailCounts(
            currentProfileId = current.profileId,
            currentSourceIds = current.sourceIds,
            folderSourceIds = folderSourceIds,
            folders = folders,
            singleProfileId = singleCtx.profileId,
            singleSourceIds = singleCtx.sourceIds,
            singles = singles,
        )
    }
        .filterNotNull()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Which playlist a title or category comes from (GOLD / JR), only while more than one is shown. */
    override val playlistMarks: StateFlow<Map<Long, tv.own.owntv.ui.stage.PlaylistMark>> = activeProfileSources(settings, sourceDao)
        .map { aps ->
            if (aps.movieSourceIds.size < 2) emptyMap()
            else tv.own.owntv.ui.stage.PlaylistMark.forSources(aps.sources)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Whether "Remove from history" has anything to remove for [movie]. */
    override suspend fun isInHistory(movie: MovieEntity): Boolean {
        val pid = currentProfileId() ?: return false
        return historyDao.exists(pid, MediaType.MOVIE, movie.id)
    }

    override val favoriteIds: StateFlow<Set<Long>> = ctx
        .flatMapLatest { favoriteDao.observeFavoriteIds(it.profileId, MediaType.MOVIE) }
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Resume/watched progress for the visible movies, keyed by movie id — drives the ✓ tick and the
     *  in-progress bar on posters/list rows. Only started/finished movies have a row, so this is small. */
    val movieProgress: StateFlow<Map<Long, PlaybackProgressEntity>> = ctx
        .flatMapLatest { c -> if (c.profileId < 0) flowOf(emptyList()) else progressDao.observeMovieProgress(c.profileId) }
        .map { list -> list.associateBy { it.itemId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    override val titleProgress: StateFlow<Map<Long, VodProgress>> = movieProgress
        .map { rows ->
            rows.filterValues { it.durationMs > 0 }
                .mapValues { (_, p) -> VodProgress(p.positionMs.toFloat() / p.durationMs, finished = isMovieCompleted(p)) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    override fun select(key: LiveKey) = select(key, remember = true)

    /** The user picks [key] ([remember]); a jump to an item's own category passes false. */
    private fun select(key: LiveKey, remember: Boolean) {
        if (key != LiveKey.Favorites) favourites.leave()
        if (remember) categoryMemory.picked(key)
        _selected.value = key
        // Core's lazy-catalogue drain fills categories in the provider's order; tell it the user is
        // here so this one is served next. A no-op for every playlist that was not
        // lazily added, and for a category that is already complete.
        if (key is LiveKey.Folder) {
            viewModelScope.launch { runCatching { catalogPriority.requestFirst(key.id) } }
        } else {
            catalogPriority.clear()
        }
    }
    override fun setSearchQuery(query: String) { _search.value = query }
    override val places = HashMap<LiveKey, VodPlace>()
    override val selectedTitle: StateFlow<MovieEntity?> get() = selectedMovie
    override fun onTitleFocused(title: MovieEntity) { _selectedMovie.value = title }
    override fun customizeKey(title: MovieEntity): String = CustomizeKeys.movie(title)
    override fun idOf(movie: MovieEntity): Long = movie.id
    override fun hasPoster(movie: MovieEntity): Boolean = !movie.posterUrl.isNullOrBlank()
    override fun card(title: MovieEntity) = VodCard(
        id = title.id, name = title.name, sourceId = title.sourceId, categoryId = title.categoryId, posterUrl = title.posterUrl,
        year = title.year, rating = title.rating, runtimeSecs = title.durationSecs,
    )

    /** Search's "Go to movie": the titles scroll to [reveal] and focus it, then call [revealDone]. */
    private val _reveal = MutableStateFlow<tv.own.owntv.features.search.Reveal?>(null)
    override val reveal: StateFlow<tv.own.owntv.features.search.Reveal?> = _reveal.asStateFlow()

    /** Open [movie] where it lives: its own category, or All movies when that category is not in the
     *  rail or the movie is not in it. It becomes the selected title. */
    fun revealMovie(movie: MovieEntity) {
        _search.value = ""
        _selectedMovie.value = movie
        viewModelScope.launch {
            val c = ctx.first { it.profileId >= 0 }
            val sort = settings.sortMovies.first()
            val folder = movie.categoryId?.let { LiveKey.Folder(it) }
            val inRail = folder != null &&
                kotlinx.coroutines.withTimeoutOrNull(2_000) { railItems.first { list -> list.any { it.key == folder } } } != null
            for (key in listOfNotNull(folder.takeIf { inRail }, LiveKey.All)) {
                val position = pagingSource(key, c, "", sort).positionOf(movie.id, { it.id }) ?: continue
                select(key, remember = false) // the title was chosen, not the category
                _reveal.value = tv.own.owntv.features.search.Reveal(key, movie.id, position)
                return@launch
            }
        }
    }

    override fun revealDone() { _reveal.value = null }

    /**
     * Manual "Refetch TMDB details": clear this movie's cached match/details (incl. a 7-day
     * negative cache) and re-trigger [resolveMovie] for the focused movie via the meta-refresh tick.
     */
    override fun refetchMeta(movie: MovieEntity) {
        viewModelScope.launch {
            runCatching { metadata.clearMovie(movie) }
            resolvedMeta.remove(movie.id)
            _cachedPosters.value = _cachedPosters.value - movie.id
            standIns.forget(movie.id)
            _metaRefreshTick.value++
        }
    }

    override suspend fun tmdbNamePrefill(movie: MovieEntity): TmdbNamePrefill {
        metadata.movieOverride(movie)?.let { return TmdbNamePrefill(it.title, it.year, hasOverride = true) }
        val norm = tv.own.owntv.core.metadata.TitleNormalizer.normalize(movie.name)
        return TmdbNamePrefill(norm.query, movie.year ?: norm.year, hasOverride = false)
    }

    /** Save the hand-typed override and force a re-resolve under the new query. */
    override fun setTmdbName(movie: MovieEntity, name: String, year: Int?) {
        viewModelScope.launch {
            runCatching { metadata.setMovieOverride(movie, name, year) }
            resolvedMeta.remove(movie.id)
            _metaRefreshTick.value++
        }
    }

    /** Remove the override and re-resolve with the cleaned provider title. */
    override fun clearTmdbName(movie: MovieEntity) {
        viewModelScope.launch {
            runCatching { metadata.clearMovieOverride(movie) }
            resolvedMeta.remove(movie.id)
            _metaRefreshTick.value++
        }
    }

    /** The user's resume preference (Always / Ask / Never) — the screen drives the prompt. */
    val resumeMode: StateFlow<SettingsRepository.ResumeMode> = settings.resumeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsRepository.ResumeMode.ASK)

    /** Saved resume position for [movie] (0 when none) — used by the screen to decide the prompt. */
    suspend fun savedPositionMs(movie: MovieEntity): Long =
        currentProfileId()?.let { progressDao.get(it, MediaType.MOVIE, movie.id)?.positionMs ?: 0 } ?: 0

    /** Global "External player" toggle — screens must NOT open the fullscreen in-app player when on
     *  (mounting it spins up an mpv instance even though play() branched to the external app). */
    val externalPlayerOn: StateFlow<Boolean> = settings.externalPlayerMovies
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _openFailed = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** A film whose playable link could not be made (a Stalker portal that would not answer). */
    val openFailed: kotlinx.coroutines.flow.SharedFlow<Unit> = _openFailed

    /** Stalker movies resolve to a real URL at play time; anything else returns streamUrl as-is.
     *  Null = resolve failed (portal/auth error), and then [report] says so — the caller should not start playback. */
    private suspend fun resolvedUrlOrNull(movie: MovieEntity, report: Boolean = true): String? {
        if (tv.own.owntv.core.jellyfin.isJellyfinCatalogItem(movie.streamUrl)) return null
        val source = sourceDao.getById(movie.sourceId)
        if (!streamUrlResolver.needsResolve(source)) return movie.streamUrl
        return try {
            streamUrlResolver.resolve(source!!, movie.streamUrl, vod = true, movieId = movie.remoteId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "stalker resolve failed movieId=${movie.id}", e)
            if (report) _openFailed.tryEmit(Unit)
            null
        }
    }

    /** Long-press "Play with external player" — always external, regardless of the global toggle. */
    fun playExternal(movie: MovieEntity) {
        viewModelScope.launch {
            val pid = currentProfileId()
            if (pid != null && (!tv.own.owntv.core.content.AdultCategoryClassifier.allows(pid, movie.categoryId, profileDao, categoryDao) || customize.sealsCategory(pid, movie.categoryId))) return@launch
            Log.d(TAG, "playExternal movieId=${movie.id}")
            val url = resolvedUrlOrNull(movie) ?: return@launch
            val source = sourceDao.getById(movie.sourceId)
            externalPlayerLauncher.launch(
                url = url,
                title = movie.name,
                userAgent = source?.userAgent,
                httpHeaders = SourceOverrides.headersWithReferer(movie.httpHeaders, source),
                startPositionMs = savedPositionMs(movie),
            )
            if (pid != null && settings.savesHistory(pid, MediaType.MOVIE)) {
                runCatching {
                    historyDao.record(WatchHistoryEntity(profileId = pid, mediaType = MediaType.MOVIE, itemId = movie.id))
                }.onFailure { t -> Log.w(TAG, "external play history record failed movieId=${movie.id} profile=$pid", t) }
            }
        }
    }

    fun play(movie: MovieEntity, startPositionMs: Long = 0) {
        _askedMovie.value = movie
        viewModelScope.launch {
            val pid = currentProfileId()
            if (pid != null && (!tv.own.owntv.core.content.AdultCategoryClassifier.allows(pid, movie.categoryId, profileDao, categoryDao) || customize.sealsCategory(pid, movie.categoryId))) return@launch
            // External player (global toggle): hand the stream URL to an external app and skip the
            // in-app engine entirely. History is still recorded (recently-watched); resume position
            // and the playing-movie HUD/progress tick are intentionally not — the external app owns
            // playback and OwnTV can't observe it.
            // A protected item cannot go to an external player: no standard intent extra
            // carries a licence URL, so the other app would open it and fail on the first segment.
            // Play it here instead, where the licence request can actually be made.
            val jellyfin = tv.own.owntv.core.jellyfin.isJellyfinCatalogItem(movie.streamUrl)
            if (!jellyfin && settings.externalPlayerMovies.first() && movie.drmConfig == null) {
                Log.d(TAG, "play movieId=${movie.id} -> external player")
                val url = resolvedUrlOrNull(movie) ?: return@launch
                val source = sourceDao.getById(movie.sourceId)
                externalPlayerLauncher.launch(
                    url = url,
                    title = movie.name,
                    userAgent = source?.userAgent,
                    httpHeaders = SourceOverrides.headersWithReferer(movie.httpHeaders, source),
                    startPositionMs = startPositionMs, // the screen's Resume / Start over answer
                )
                if (pid != null && settings.savesHistory(pid, MediaType.MOVIE)) {
                    runCatching {
                        historyDao.record(WatchHistoryEntity(profileId = pid, mediaType = MediaType.MOVIE, itemId = movie.id))
                    }.onFailure { t -> Log.w(TAG, "external play history record failed movieId=${movie.id} profile=$pid", t) }
                }
                return@launch
            }
            openWithSources(movie, startPositionMs, pid)
        }
    }

    /**
     * Plays [movie]. When it does not open, another version of the same film in the same language takes its place, at
     * the same position ([FilmSources]). Each version gets one turn. When it is out of versions, and also when the film
     * stops later on, the error page offers the user the whole list. [pick] is the user's choice from that list: it goes
     * first, and those in [failed] get no second turn.
     */
    private fun openWithSources(movie: MovieEntity, startPositionMs: Long, pid: Long?, pick: MovieEntity? = null, failed: Set<Long> = emptySet()) {
        openingJob?.cancel()
        _filmChoice.value = null
        openingJob = viewModelScope.launch {
            val jellyfin = tv.own.owntv.core.jellyfin.isJellyfinCatalogItem(movie.streamUrl)
            val gate = filmSources.gate
            var stream = pick ?: movie
            val tried = (failed + movie.id + stream.id).toMutableSet()
            var plays = false
            var instead: FilmSources.Next? = null
            // What the player was given last. Once it holds something else, or nothing, the user has gone on.
            var given: Pair<String?, MovieEntity>? = null
            fun left() = given?.let { (key, film) -> !playerHolds(key, film) } == true
            _lookingForSource.value = gate.enabled.value && !jellyfin
            while (true) {
                // Stalker: mint the playable URL right before playback (create_link, type=vod). The stored
                // streamUrl stays the cmd — it's the item's identity (engine pins, downloads, history).
                val url = if (jellyfin) movie.streamUrl else resolvedUrlOrNull(stream, report = false)
                if (left()) break
                var reach = SourceReach.ANYWHERE
                if (url != null) {
                    val key = startStream(movie, stream, url, startPositionMs, pid)
                    if (given == null) recordWatched(movie, pid)
                    given = key to stream
                    val failure = openingFailure(key, stream)
                    if (failure == null) {
                        if (playerHolds(key, stream)) instead?.let { _sourceSwitched.tryEmit(SourceMessage(movie.name, SwitchReason.DID_NOT_OPEN, it.quality, it.from)) }
                        plays = true
                        break
                    }
                    reach = SourceChoice.reach(failure, player.errorInfo.value?.raw)
                }
                val next = if (jellyfin || !gate.enabled.value || reach == SourceReach.NOWHERE || !gate.online()) null
                else kotlinx.coroutines.withTimeoutOrNull(LOOK_MS) { filmSources.next(movie, stream.sourceId, tried, reach) }
                if (left()) break
                if (next == null) {
                    if (given == null) _openFailed.tryEmit(Unit)
                    break
                }
                tried += next.movie.id
                stream = next.movie
                instead = next
            }
            // The versions are read before the error shows, so the page opens with its button on it.
            if (!plays) offerChoice(FilmChoice(movie, stream.id, startPositionMs, tried), jellyfin, ::left)
            _lookingForSource.value = false
            while (plays && !left()) {
                val stopped = player.error.first { it != null }
                delay(SETTLE_MS)
                if (player.error.value != stopped || stopped == null) continue
                val at = player.position.value.takeIf { it > 0 } ?: maxOf(startPositionMs, savedPositionMs(movie))
                offerChoice(FilmChoice(movie, stream.id, at, tried), jellyfin, ::left)
                player.error.first { it == null }
                _filmChoice.value = null
            }
        }
    }

    /** A film that does not play and has other versions. [failed] had their turn, [playingId] was the last of them. */
    data class FilmChoice(val movie: MovieEntity, val playingId: Long, val positionMs: Long, val failed: Set<Long>)

    private val _filmChoice = MutableStateFlow<FilmChoice?>(null)

    /** Set while the error page has other versions of the film to offer. */
    val filmChoice: StateFlow<FilmChoice?> = _filmChoice.asStateFlow()

    // Also when this device cannot decode the version: a lighter one from the list may play.
    private suspend fun offerChoice(choice: FilmChoice, jellyfin: Boolean, left: () -> Boolean) {
        if (jellyfin || !filmSources.gate.online()) return
        val others = kotlinx.coroutines.withTimeoutOrNull(LOOK_MS) { filmSources.choices(choice.movie) }.orEmpty()
        if (others.isNotEmpty() && !left()) _filmChoice.value = choice
    }

    suspend fun filmVersions(choice: FilmChoice): List<tv.own.owntv.player.HudSource> = filmSources.choices(choice.movie)

    /** The user picked version [id] from the list on the error page. The film goes on where it was. */
    fun pickVersion(choice: FilmChoice, id: Long) {
        viewModelScope.launch {
            val version = filmSources.byId(id) ?: return@launch
            // Retry can have played it for a while since the list was offered.
            val at = player.position.value.takeIf { it > 0 && playingRef?.movie?.id == choice.movie.id } ?: choice.positionMs
            openWithSources(choice.movie, at, currentProfileId(), pick = version, failed = choice.failed)
        }
    }

    /** The player is closed: a version still being looked for must not start behind it. */
    fun stopOpening() {
        openingJob?.cancel()
        _filmChoice.value = null
        _lookingForSource.value = false
    }

    private var openingJob: Job? = null
    private val _lookingForSource = MutableStateFlow(false)

    /** The film does not play yet, and an error now can still be followed by another version of it. */
    val lookingForSource: StateFlow<Boolean> = _lookingForSource.asStateFlow()

    private val _sourceSwitched = kotlinx.coroutines.flow.MutableSharedFlow<SourceMessage>(extraBufferCapacity = 1)

    /** Another version of the film plays now; the shell says so. */
    val sourceSwitched: kotlinx.coroutines.flow.SharedFlow<SourceMessage> = _sourceSwitched

    private fun enginePin(stream: MovieEntity): String? = tv.own.owntv.core.player.enginePinKey(stream.sourceId, "MOVIE", stream.remoteId)

    private fun playerHolds(key: String?, stream: MovieEntity): Boolean =
        if (key != null) player.currentMediaContentKey == key else player.currentMediaUrl == stream.streamUrl

    /** Why the film does not open, once both engines had their turn; null when it plays, or the player moved on to something else. */
    private suspend fun openingFailure(key: String?, stream: MovieEntity): PlaybackFailure? {
        // Only mpv says that it started. ExoPlayer counts as started when it plays and has nothing left to load.
        val signs = combine(player.error, player.playbackStarted, player.isPlaying, player.exoActiveState, player.buffering) { error, started, playing, onExo, loading ->
            if (error != null) false else if (if (onExo) playing && !loading else started) true else null
        }
        while (true) {
            if (signs.first { it != null } == true) {
                // While one engine takes over from the other it can look like playing for a moment.
                val stopped = kotlinx.coroutines.withTimeoutOrNull(SETTLE_MS) { signs.first { it != true }; true } ?: false
                if (stopped) continue else return null
            }
            delay(SETTLE_MS)
            if (!playerHolds(key, stream)) return null
            player.error.value?.let { return it }
        }
    }

    /** Hands [stream] to the player as the film [movie]; returns the key the player knows it by. */
    private suspend fun startStream(movie: MovieEntity, stream: MovieEntity, playUrl: String, startPositionMs: Long, pid: Long?): String? {
        val source = sourceDao.getById(stream.sourceId)
        Log.d(TAG, "play movieId=${movie.id} stream=${stream.id} profile=$pid startPositionMs=$startPositionMs")
        val pinKey = enginePin(stream)
        player.play(
            playUrl,
            title = movie.name,
            year = movie.year?.toString(),
            isLive = false,
            startPositionMs = startPositionMs,
            userAgent = source?.userAgent,
            httpHeaders = SourceOverrides.headersWithReferer(stream.httpHeaders, source),
            vodEngineOverride = SourceOverrides.vodEngineOf(source),
            drmConfig = stream.drmConfig,
            manifestType = stream.manifestType,
            // Engine pins key on this, not on playUrl (a Stalker playUrl is minted per play).
            contentKey = pinKey,
            jellyfinSourceId = source?.id?.takeIf { tv.own.owntv.core.jellyfin.isJellyfinCatalogItem(stream.streamUrl) },
            // A Stalker create_link URL dies before a long film ends; give the player a way to
            // mint a fresh one instead of retrying the expired link. Null for M3U/Xtream, which also
            // clears any provider the previous item left on the player.
            reconnectProvider = if (streamUrlResolver.needsResolve(source)) {
                tv.own.owntv.core.stalker.ReconnectUrlProvider {
                    runCatching { streamUrlResolver.resolve(source!!, stream.streamUrl, vod = true, movieId = stream.remoteId) }
                        .onFailure { Log.w(TAG, "stalker VOD reconnect resolve failed movieId=${stream.id}", it) }
                        .getOrNull()
                }
            } else null,
        )
        _playingMovie.value = movie
        _playingSourceId.value = stream.sourceId
        playingRef = pid?.let { PlayingRef(movie, it, pinKey, stream) }
        // The film's TMDB details, looked up after playback has started: its title art for the
        // player bar, and its tmdbId as a stronger match for the subtitle search.
        viewModelScope.launch {
            val details = runCatching { metadata.lookUp(movie) }.getOrNull()
            player.setTitleLogo(pinKey, tv.own.owntv.core.metadata.MetadataImages.logo(details?.logoPath))
            if (pid != null) subtitleController.setMovie(pid, movie, details?.tmdbId?.toLong())
        }
        return pinKey
    }

    private fun recordWatched(movie: MovieEntity, pid: Long?) {
        if (pid == null) return
        viewModelScope.launch {
            if (!settings.savesHistory(pid, MediaType.MOVIE)) return@launch
            runCatching {
                historyDao.record(WatchHistoryEntity(profileId = pid, mediaType = MediaType.MOVIE, itemId = movie.id))
            }.onFailure { t ->
                Log.w(TAG, "play history record failed movieId=${movie.id} profile=$pid", t)
            }
        }
    }

    suspend fun playByIdAsync(movieId: Long, startPositionMs: Long = 0, onInternal: () -> Unit = {}): Boolean {
        val movie = movieDao.getById(movieId) ?: return false
        play(movie, startPositionMs)
        if (!settings.externalPlayerMovies.first() || movie.drmConfig != null ||
            tv.own.owntv.core.jellyfin.isJellyfinCatalogItem(movie.streamUrl)) onInternal()
        return true
    }

    /** Download states for the currently visible movies, keyed by movie id. */
    val downloadStates: StateFlow<Map<Long, DownloadEntity>> = ctx
        .flatMapLatest { c -> if (c.profileId < 0) flowOf(emptyList()) else downloadManager.observe(c.profileId) }
        .map { list -> list.filter { it.mediaType == MediaType.MOVIE }.associateBy { it.itemId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun download(movie: MovieEntity) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            if (!tv.own.owntv.core.content.AdultCategoryClassifier.allows(pid, movie.categoryId, profileDao, categoryDao) || customize.sealsCategory(pid, movie.categoryId)) return@launch
            downloadManager.enqueue(
                profileId = pid,
                mediaType = MediaType.MOVIE,
                itemId = movie.id,
                title = movie.name,
                posterUrl = movie.posterUrl,
                streamUrl = movie.streamUrl,
                relativeDir = MediaFolders.MOVIES,
                fileName = "${StorageAccess.sanitize(movie.name)}.${movie.containerExt ?: StorageAccess.extOf(movie.streamUrl)}",
            )
        }
    }

    /** Downloaded subtitles for this movie (long-press "Delete subtitles" popup). */
    suspend fun downloadedSubtitles(movie: MovieEntity): List<tv.own.owntv.core.database.dao.LinkedSubtitle> =
        subtitleController.downloadsForMovie(movie)

    fun deleteSubtitle(cacheId: Long) {
        viewModelScope.launch { subtitleController.deleteCached(cacheId) }
    }

    override fun toggleFavorite(movie: MovieEntity) {
        if (_selected.value == LiveKey.Favorites) favourites.onToggled(movie.id)
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            if (favoriteIds.value.contains(movie.id)) userDataWriter.removeFavorite(pid, MediaType.MOVIE, movie.id)
            else favoriteDao.add(FavoriteEntity(profileId = pid, mediaType = MediaType.MOVIE, itemId = movie.id))
        }
    }

    /** Hide a category by its rail key (undo via Settings → Customize). */
    override fun hideCategory(key: LiveKey) {
        viewModelScope.launch {
            categoryEditor.hide(currentProfileId() ?: return@launch, key)
        }
    }

    /** Makes a group a favourite or takes it out; [onDone] hears which, to say so. */
    override fun toggleFavouriteGroup(key: LiveKey, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            categoryEditor.toggleFavourite(currentProfileId() ?: return@launch, key)?.let(onDone)
        }
    }

    /** The content_order / movedFromOrigin context behind a rail key, or null for All / Favorites / History. */
    private fun categoryContextKey(key: LiveKey): String? = when (key) {
        is LiveKey.Folder -> folderContextKeys.value[key.id]
        is LiveKey.Custom -> key.id
        else -> null
    }

    /** What restoring [key]'s category to the playlist default would undo (empty when nothing). */
    override suspend fun categoryRestorePlan(key: LiveKey): CategoryRestorePlan {
        val contextKey = categoryContextKey(key) ?: return CategoryRestorePlan()
        val pid = currentProfileId() ?: return CategoryRestorePlan()
        return planCategoryRestore(customize, contentOrderDao, pid, MediaType.MOVIE, contextKey, customCategoryDao) {
            when (key) {
                is LiveKey.Folder -> movieDao.snapshotByCategoryManual(key.id, pid, contextKey, false, Int.MAX_VALUE)
                    .mapTo(HashSet()) { CustomizeKeys.movie(it) }
                else -> customCategoryDao.allItemKeys(pid, MediaType.MOVIE, contextKey, custom.value.foldersOf(contextKey))
            }
        }
    }

    /** Back to the playlist's order and contents (see [restoreCategoryToDefault]). */
    override fun restoreCategory(key: LiveKey) {
        val contextKey = categoryContextKey(key) ?: return
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            restoreCategoryToDefault(customize, contentOrderDao, pid, MediaType.MOVIE, contextKey, categoryRestorePlan(key))
        }
    }

    override fun enterCategoryMoveMode(key: LiveKey) {
        if (key !is LiveKey.Folder && key !is LiveKey.Custom) return
        viewModelScope.launch {
            val c = ctx.first { it.profileId >= 0 }
            _categoryMoveState.value = categoryEditor.beginMove(
                profileId = c.profileId,
                sourceIds = c.sourceIds,
                alphabetical = sortMode.value == SettingsRepository.SortMode.ALPHA,
                key = key,
            )
        }
    }

    override fun moveCategory(from: Int, to: Int) {
        val s = _categoryMoveState.value ?: return
        if (from !in s.rows.indices || to !in s.rows.indices || from == to) return
        val rows = s.rows.toMutableList().apply { add(to, removeAt(from)) }
        _categoryMoveState.value = s.copy(rows = rows, activeIndex = to, targetKey = rows[to].key, carried = s.carried + s.rows[from].key)
    }

    override fun commitCategoryMove() {
        val s = _categoryMoveState.value ?: return
        _categoryMoveState.value = null
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            categoryEditor.commitMove(pid, s)
        }
    }

    override fun cancelCategoryMove() {
        _categoryMoveState.value = null
    }

    /** ≥95% of duration watched = completed (mirrors SeriesViewModel.isEpisodeCompleted). */
    fun isMovieCompleted(p: PlaybackProgressEntity): Boolean =
        p.durationMs > 0 && p.positionMs >= (p.durationMs * 0.95f).toLong()

    /** Mark a movie as watched (shows ✓) without playing it — same synthetic 1ms/1ms sentinel trick used
     *  for episodes (satisfies the ≥95% completed rule while keeping Play restarting from ~0). */
    fun markMovieWatched(movie: MovieEntity) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            progressDao.save(
                PlaybackProgressEntity(profileId = pid, mediaType = MediaType.MOVIE, itemId = movie.id, positionMs = 1L, durationMs = 1L),
            )
        }
    }

    /** Mark a movie as unwatched — clears its resume position (removes the ✓ and any progress bar). */
    fun markMovieUnwatched(movie: MovieEntity) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            userDataWriter.clearProgress(pid, MediaType.MOVIE, movie.id)
        }
    }

    /**
     * True while the player still holds the movie [ref] was pinned for. Matches on the stable engine
     * pin key; rows with no `remoteId` have no such key and fall back to the stream URL, which for
     * those rows is exactly as stable as it always was (see `enginePinKey`).
     */
    private fun playerIsOn(ref: PlayingRef): Boolean =
        if (ref.contentKey != null) player.currentMediaContentKey == ref.contentKey
        else player.currentMediaUrl != null && player.currentMediaUrl == ref.stream.streamUrl

    /** The category of the film the player is on now, if it is one of ours. */
    fun playingCategoryId(): Long? = playingRef?.takeIf { !player.isLiveContent && playerIsOn(it) }?.let { ref ->
        // The version that plays can be in a group that was locked, while the film itself is not.
        ref.stream.categoryId?.takeIf { it in custom.value.sealedCategoryIds } ?: ref.movie.categoryId
    }

    /** Persist the resume position if the player is still on the movie we started. [passing] is the save every
     *  ten seconds while it plays on; the launcher does not need each of those. */
    fun saveProgressNow(passing: Boolean = false) {
        val ref = playingRef ?: return
        val m = ref.movie
        if (player.isLiveContent || !playerIsOn(ref)) return
        val dur = player.duration.value
        val pos = skip.savedPosition(player.position.value, dur)
        if (pos > 0 && dur > 0) {
            viewModelScope.launch {
                // The position belongs to the profile that started playback. If the user switched
                // profiles mid-film, drop it rather than writing it into the new profile's list.
                val pid = currentProfileId() ?: return@launch
                if (pid != ref.profileId) return@launch
                val moved = runCatching {
                    resumeSaver.save(
                        PlaybackProgressEntity(profileId = pid, mediaType = MediaType.MOVIE, itemId = m.id, positionMs = pos, durationMs = dur),
                    )
                }.onFailure { t ->
                    Log.w(TAG, "saveProgressNow progress save failed movieId=${m.id} profile=$pid", t)
                }.getOrDefault(true)
                if (!moved) return@launch // paused where it was last saved
                Log.d(TAG, "saveProgressNow movieId=${m.id} profile=$pid positionMs=$pos durationMs=$dur")
                watchNextPace.publish(pid, m.id, pos, dur, atOnce = !passing) {
                    launcherIntegrationRepository.publishMovieProgress(pid, m.id, pos, dur)
                }
            }
        }
    }

    private suspend fun currentProfileId(): Long? {
        val preferred = settings.activeProfileId.first()
        return if (preferred >= 0) profileDao.resolveExistingProfileId(preferred) else null
    }

    override fun enterMoveMode(movie: MovieEntity, key: LiveKey) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            val contextKey = when (key) {
                is LiveKey.Folder -> folderContextKeys.value[key.id] ?: return@launch
                is LiveKey.Custom -> key.id
                LiveKey.Favorites -> ContentOrderEntity.FAV_CONTEXT
                else -> return@launch
            }
            val alpha = sortMode.value == SettingsRepository.SortMode.ALPHA
            val items = when (key) {
                is LiveKey.Folder -> movieDao.snapshotByCategoryManual(key.id, pid, contextKey, alpha, 5000)
                is LiveKey.Custom -> customCategoryDao.listMovies(pid, key.id, ctx.value.sourceIds.ifEmpty { listOf(-1L) }, custom.value.foldersOf(key.id), sortMode.value, 5000)
                LiveKey.Favorites -> movieDao.snapshotFavoritesManual(pid, contextKey, ctx.value.sourceIds.ifEmpty { listOf(-1L) }, 5000)
                LiveKey.History, LiveKey.All -> return@launch
            }
            val idx = items.indexOfFirst { it.id == movie.id }
            if (idx < 0) return@launch
            _moveState.value = VodMoveState<MovieEntity>(items, idx, contextKey)
        }
    }

    /** Takes the item at [from] out and puts it back at [to]; the rest close up around it. */
    override fun move(from: Int, to: Int) {
        val s = _moveState.value ?: return
        if (from !in s.items.indices || to !in s.items.indices || from == to) return
        val list = s.items.toMutableList().apply { add(to, removeAt(from)) }
        _moveState.value = s.copy(items = list, activeIndex = to, carried = s.carried + s.items[from].id)
    }

    override fun commitMove() {
        val s = _moveState.value ?: return
        _moveState.value = null
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            contentOrderDao.saveMove(pid, MediaType.MOVIE, s.contextKey, s.items.map { it.id }, s.carried)
            favourites.refresh()
        }
    }

    override fun cancelMove() {
        _moveState.value = null
    }

    /** Hide the movie from all lists (undo via Settings → Customize → Hidden items). */
    override fun hide(movie: MovieEntity) {
        if (_selectedMovie.value?.id == movie.id) _selectedMovie.value = null
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customize.setItemHidden(pid, MediaType.MOVIE, CustomizeKeys.movie(movie), movie.name, true)
        }
    }

    override fun removeFromHistory(movieId: Long) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            userDataWriter.removeHistory(pid, MediaType.MOVIE, movieId)
            userDataWriter.clearProgress(pid, MediaType.MOVIE, movieId)
            refreshList() // the History category uses a manual PagingSource — force a rebuild
        }
    }

    private fun pagingSource(
        key: LiveKey,
        c: Ctx,
        query: String,
        sort: SettingsRepository.SortMode,
        cust: SectionCustomizations = custom.value,
        folderKeys: Map<Long, String> = folderContextKeys.value,
    ): PagingSource<Int, MovieEntity> {
        val ids = c.sourceIds.ifEmpty { listOf(-1L) }
        val playlist = sort == SettingsRepository.SortMode.PLAYLIST
        val rating = sort == SettingsRepository.SortMode.RATING
        val dateAdded = sort == SettingsRepository.SortMode.DATE_ADDED
        return if (query.isBlank()) when (key) {
            // Catch-up is a Live TV-only rail (channels have archives, movies don't), but the rail model
            // is shared across all three sections — so it degrades to All here rather than existing.
            LiveKey.All, LiveKey.Catchup -> when {
                rating -> movieDao.pagingAllRating(ids)
                playlist -> movieDao.pagingAllOriginal(ids)
                dateAdded -> movieDao.pagingAllDateAdded(ids)
                else -> movieDao.pagingAll(ids)
            }
            LiveKey.Favorites -> movieDao.pagingFavoritesManual(c.profileId, ContentOrderEntity.FAV_CONTEXT, ids)
            LiveKey.History -> movieDao.pagingHistory(c.profileId, ids)
            is LiveKey.Custom -> customCategoryDao.pageMovies(c.profileId, key.id, ids, cust.foldersOf(key.id), sort)
            is LiveKey.Folder -> {
                val ctxKey = folderKeys[key.id] ?: ""
                when {
                    rating -> movieDao.pagingByCategoryRating(key.id)
                    dateAdded -> movieDao.pagingByCategoryDateAdded(key.id)
                    // Fast path: no manual order in this folder → the plain indexed query has
                    // the identical order without the join-sort.
                    ctxKey !in orderedContexts.value -> if (playlist) movieDao.pagingByCategory(key.id) else movieDao.pagingByCategoryAlpha(key.id)
                    else -> movieDao.pagingByCategoryManual(key.id, c.profileId, ctxKey, alpha = !playlist)
                }
            }
        } else when (key) {
            LiveKey.All, LiveKey.Catchup ->
                if (dateAdded) movieDao.searchAllDateAdded(nameKeyOf(query), ids)
                else movieDao.searchAll(nameKeyOf(query), ids)
            LiveKey.Favorites -> movieDao.searchFavorites(nameKeyOf(query), c.profileId, ids)
            LiveKey.History -> movieDao.searchHistory(nameKeyOf(query), c.profileId, ids)
            is LiveKey.Custom -> customCategoryDao.findMovies(query, c.profileId, key.id, ids, cust.foldersOf(key.id))
            is LiveKey.Folder ->
                if (dateAdded) movieDao.searchInCategoryDateAdded(nameKeyOf(query), key.id)
                else movieDao.searchInCategory(nameKeyOf(query), key.id)
        }
    }

    private fun countFlow(key: LiveKey, c: Ctx, hiddenCats: Set<Long>, sealedCats: Set<Long>, linked: Map<String, List<Long>>): Flow<Int> =
        movieCountFlow(key, c.profileId, c.sourceIds, hiddenCats, movieDao, customCategoryDao, { linked[it].orEmpty() }, sealedCats)

    // "Remember last category — Movies" (Settings → Browsing & lists, on by default), each profile its own.
    // Only a category the user picks is saved; the restore runs at start and again after each profile or
    // playlist switch, as this view model outlives both, and when the languages change: with no category to
    // go back to it opens on one the user prefers. Declared LAST so railItems is already assigned.
    private val categoryMemory = tv.own.owntv.features.live.LiveCategoryMemory(viewModelScope) {
        settings.setLastMoviesCategory(it.serialize())
    }

    init {
        viewModelScope.launch {
            ctx.filter { it.profileId >= 0 }
                .flatMapLatest { c -> groupPreferences.observe(c.profileId).map { c to it.languages } }
                .distinctUntilChanged { (a, before), (b, after) ->
                    a.profileId == b.profileId && a.sourceIds == b.sourceIds && before == after
                }
                .collect { (c, languages) ->
                    categoryMemory.restore(
                        stored = { if (settings.rememberCategoryMovies.first()) settings.lastMoviesCategory.first() else null },
                        // A folder of the new profile's playlists may take a moment to reach the rail.
                        rail = {
                            val wanted = parseLiveKey(settings.lastMoviesCategory.first())
                            kotlinx.coroutines.withTimeoutOrNull(RESTORE_WAIT_MS) {
                                railBuild.filterNotNull().first { r ->
                                    r.profileId == c.profileId && r.sourceIds == c.sourceIds && r.languages == languages &&
                                        (wanted == null || r.items.any { it.key == wanted })
                                }.items
                            } ?: railItems.value
                        },
                        // Not the favourites: for titles those are a list to watch later, not the way in.
                        opening = { preferredLanding(it, hasFavourites = false) },
                        show = { key -> _selected.value = key },
                    )
                }
        }
    }

    private companion object {
        /** How long the restore waits for the remembered folder to reach a new rail. */
        const val RESTORE_WAIT_MS = 5_000L
        const val TAG = "OwnTVHome"

        /** An engine can show an error for a moment on its way to the other one. */
        const val SETTLE_MS = 2_000L

        /** Looking for another version takes a moment. An error is not held back longer than this. */
        const val LOOK_MS = 5_000L
        val defaultRail = listOf(
            LiveRailItem(LiveKey.Favorites, icon = OwnTVIcon.FAVORITE),
            LiveRailItem(LiveKey.History, icon = OwnTVIcon.HISTORY),
            LiveRailItem(LiveKey.All),
        )
    }
}
