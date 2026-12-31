@file:OptIn(ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.downloads

import tv.own.owntv.core.storage.missingFiles
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import tv.own.owntv.core.content.AdultCategoryClassifier
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.ItemCategory
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.sealsItem
import tv.own.owntv.core.customize.sealsItemIn
import tv.own.owntv.core.database.dao.DownloadDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.entity.DownloadEntity
import tv.own.owntv.core.download.DownloadManager
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.util.throttleLatest
import tv.own.owntv.core.categorylock.PlayingFileCategory
import tv.own.owntv.core.categorylock.anyLockSealed
import tv.own.owntv.features.profiles.onProfileSwitch
import tv.own.owntv.player.OwnTVPlayer

/** Lists the active profile's downloads and plays completed ones from local storage. */
class DownloadsViewModel(
    /** Only to check whether finished files are still there. */
    appContext: android.content.Context,
    private val downloadDao: DownloadDao,
    private val movieDao: MovieDao,
    private val seriesDao: SeriesDao,
    private val categoryDao: tv.own.owntv.core.database.dao.CategoryDao,
    private val profileDao: tv.own.owntv.core.database.dao.ProfileDao,
    private val customize: CustomizationStore,
    private val settings: SettingsRepository,
    private val downloadManager: DownloadManager,
    val player: OwnTVPlayer,
    private val externalPlayerLauncher: tv.own.owntv.core.player.ExternalPlayerLauncher,
    private val subtitleController: tv.own.owntv.core.subtitles.SubtitleController,
    private val metadata: tv.own.owntv.core.metadata.MetadataRepository,
    tracker: tv.own.owntv.core.download.DownloadActivityTracker,
    private val playingFiles: PlayingFileCategory,
    /** Where a download resumes and which Jellyfin server it reports to: core's rule, as on the phone. */
    private val downloadPlayback: tv.own.owntv.core.download.DownloadPlayback,
) : ViewModel() {

    /** What playing does to a running download on a one-stream playlist (the Downloads screen's tool). */
    val downloadWatchChoice: StateFlow<SettingsRepository.DownloadWatchChoice> = settings.downloadWatchChoice
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsRepository.DownloadWatchChoice.ASK)

    fun setDownloadWatchChoice(choice: SettingsRepository.DownloadWatchChoice) {
        viewModelScope.launch { settings.setDownloadWatchChoice(choice) }
    }

    /** The one transfer running now, with its speed, for the focused row's "12.4 MB/s · 3 min left". */
    val active: StateFlow<tv.own.owntv.core.download.DownloadActivityTracker.ActiveDownload?> = tracker.active

    /**
     * Bumps whenever any catalogue table that download visibility or metadata depends on is written
     * (playlist sync, category rename, title move or removal). Uses zero-row indexed queries so Room
     * reports table invalidations without scanning rows.
     */
    private val catalogueRev: Flow<Long> = merge(
        movieDao.countAll(listOf(-1L)).map { Unit },
        seriesDao.countAll(listOf(-1L)).map { Unit },
        seriesDao.episodesBySeries(-1L).map { Unit },
        categoryDao.count(listOf(-1L), MediaType.MOVIE).map { Unit },
    ).runningFold(0L) { rev, _ -> rev + 1L }

    /**
     * The profile's downloads, minus rows whose movie/series the user has hidden — a hidden title
     * disappears everywhere, Downloads included. The file stays on disk and the row reappears on
     * unhide (Settings → Customize). A title in a locked category stays out the same way
     * until the PIN opens that category. Downloads whose source item no longer exists (deleted
     * playlist / re-sync id churn) are kept — they can't be resolved to a hide key — except while the
     * profile has a lock that is not open: which category held them is unknown, so they stay out too.
     *
     * Null until the first list is in, so that the screen can tell an empty list from one that is still coming.
     */
    val listed: StateFlow<List<DownloadEntity>?> = settings.activeProfileId
        .flatMapLatest { pid ->
            if (pid < 0) {
                flowOf(emptyList())
            } else {
                val visibilityCache = DownloadVisibilityCache()
                val rulesFlow = combine(
                    customize.observeVisible(pid, MediaType.MOVIE),
                    customize.observeVisible(pid, MediaType.SERIES),
                    profileDao.observeById(pid),
                    customize.anyLockSealed(pid),
                    catalogueRev,
                ) { custMovie, custSeries, profile, anySealed, catRev ->
                    DownloadVisibilityRules(
                        custMovie = custMovie,
                        custSeries = custSeries,
                        isKids = profile?.isKids == true,
                        anySealed = anySealed,
                        catalogueRev = catRev,
                    )
                }
                combine(downloadDao.observeForProfile(pid), rulesFlow) { list, rules ->
                    val noSeals = !rules.anySealed &&
                        rules.custMovie.sealedCategoryIds.isEmpty() &&
                        rules.custSeries.sealedCategoryIds.isEmpty()
                    val noRules = rules.custMovie.hiddenItems.isEmpty() &&
                        rules.custSeries.hiddenItems.isEmpty() &&
                        noSeals && !rules.isKids
                    visibilityCache.filter(list, rules, noRules) { d ->
                        isHidden(d, rules.custMovie, rules.custSeries, rules.isKids, rules.anySealed)
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Stable page rows for the Downloads screen: ignores volatile byte-count and timestamp writes on
     * running downloads so 500 ms Room progress flushes do not recompose the page or other tabs.
     */
    val pageRows: StateFlow<List<DownloadEntity>?> = listed
        .distinctUntilChanged(::sameDownloadPageRows)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Live Room byte progress for one running download, read only inside that row. */
    fun runningProgress(downloadId: Long): Flow<Pair<Long, Long>?> = listed
        .map { rows -> rows?.firstOrNull { it.id == downloadId }?.let { it.downloadedBytes to it.totalBytes } }
        .distinctUntilChanged()

    private val downloads = listed.map { it.orEmpty() }

    private suspend fun isHidden(
        d: DownloadEntity,
        custMovie: SectionCustomizations,
        custSeries: SectionCustomizations,
        isKidsProfile: Boolean,
        anySealed: Boolean,
    ): Boolean = when (d.mediaType) {
        MediaType.MOVIE -> movieDao.getById(d.itemId)?.let { movie ->
            CustomizeKeys.movie(movie) in custMovie.hiddenItems || custMovie.sealsItemIn(movie.categoryId) ||
                (isKidsProfile && AdultCategoryClassifier.isAdult(movie.categoryId?.let { categoryDao.getById(it)?.name }))
        } ?: (isKidsProfile || custMovie.sealsItem(ItemCategory.Unresolved, anySealed))
        MediaType.EPISODE -> seriesDao.getEpisodeById(d.itemId)
            ?.let { ep -> seriesDao.getSeriesById(ep.seriesId) }
            ?.let { series ->
                CustomizeKeys.series(series) in custSeries.hiddenItems || custSeries.sealsItemIn(series.categoryId) ||
                    (isKidsProfile && AdultCategoryClassifier.isAdult(series.categoryId?.let { categoryDao.getById(it)?.name }))
            } ?: (isKidsProfile || custSeries.sealsItem(ItemCategory.Unresolved, anySealed))
        else -> false
    }

    /**
     * What a row shows besides the stored title: the show's name for an episode, 16:9 art, and the
     * parts of "2026 · 1 h 38 min · 1080p" / "Season 1 · Episode 3". Looked up once per download —
     * the list re-emits on every progress tick — and absent for a title its playlist no longer has.
     */
    /** Paths of finished downloads whose file is gone (drive formatted, swapped or unplugged). */
    val missingFiles: StateFlow<Set<String>> = downloads
        .map { rows -> rows
            // A paused or failed one has a partial file that can go missing too (a formatted stick).
            .filter { it.status == tv.own.owntv.core.model.DownloadStatus.COMPLETED || (it.status in RESUMABLE && it.downloadedBytes > 0) }.map { it.filePath } }
        .distinctUntilChanged()
        .missingFiles(appContext)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val details: StateFlow<Map<Long, DownloadDetails>> = settings.activeProfileId
        .flatMapLatest { pid ->
            if (pid < 0) {
                flowOf(emptyMap())
            } else {
                val cache = DownloadDetailsCache()
                combine(
                    downloads
                        .map { rows -> rows.filter { it.profileId == pid } }
                        .distinctUntilChanged { a, b ->
                            a.size == b.size && a.indices.all { i ->
                                a[i].id == b[i].id && a[i].itemId == b[i].itemId && a[i].mediaType == b[i].mediaType
                            }
                        },
                    catalogueRev,
                ) { list, catRev -> list to catRev }
                    .mapLatest { (list, catRev) -> cache.resolve(list, catRev, ::lookUp) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private suspend fun lookUp(d: DownloadEntity): DownloadDetails? = when (d.mediaType) {
        MediaType.MOVIE -> movieDao.getById(d.itemId)?.let { m ->
            DownloadDetails(
                title = m.name, artUrl = m.backdropUrl ?: m.posterUrl, year = m.year ?: m.parsedYear, runtimeSecs = m.durationSecs,
                quality = tv.own.owntv.features.shell.components.cinematicQualityBadges(m.qualityRank, null).firstOrNull(),
            )
        }
        MediaType.EPISODE -> seriesDao.getEpisodeById(d.itemId)?.let { ep ->
            val show = seriesDao.getSeriesById(ep.seriesId)
            DownloadDetails(
                title = show?.name ?: d.title, artUrl = show?.backdropUrl ?: show?.posterUrl ?: d.posterUrl,
                runtimeSecs = ep.durationSecs, season = ep.seasonNumber, episode = ep.episodeNumber,
            )
        }
        else -> null
    }

    /**
     * Free and total space on the volume the downloads are written to.
     *
     * Keyed on the download **root** as well as on the list, and the root is the one that matters:
     * keyed on the list alone, changing the folder left the bar showing the old volume's numbers
     * until the app was restarted — and on a screen with no downloads yet, the list never changes at
     * all, so it never refreshed. Found on the television the first time the folder was pointed at a
     * USB stick.
     */
    val storage: StateFlow<tv.own.owntv.core.download.DownloadStorageInfo?> =
        settings.downloadRoot
            .distinctUntilChanged()
            .flatMapLatest {
                // Folder changes, additions, deletions and status changes read free space at once;
                // byte-only ticks on a running download sample at most every 5 s.
                listed.storageRefreshTriggers(STORAGE_REFRESH_MS).mapLatest { downloadManager.storageInfo() }
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Where downloads are written. This preference sits on the gear
     * beside this screen's title — it is the one thing on the screen it is about.
     */
    val downloadRoot: StateFlow<String> = settings.downloadRoot
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    fun setDownloadRoot(path: String) {
        viewModelScope.launch { _pickedFolder.value = downloadManager.setDeviceRoot(path) }
    }

    private val _pickedFolder = MutableStateFlow<tv.own.owntv.core.storage.PickedFolder?>(null)

    /** What became of the folder just picked, until the user has read it ([folderNoticeRead]). */
    val pickedFolder: StateFlow<tv.own.owntv.core.storage.PickedFolder?> = _pickedFolder.asStateFlow()

    fun folderNoticeRead() {
        _pickedFolder.value = null
    }

    private val _lastPlayedId = MutableStateFlow<Long?>(null)
    val lastPlayedId: StateFlow<Long?> = _lastPlayedId.asStateFlow()

    private val _tab = MutableStateFlow(DownloadsTab.RECORDINGS)

    /** The open tab. Kept here because the player takes the screen away. */
    val tab: StateFlow<DownloadsTab> = _tab.asStateFlow()
    fun openTab(tab: DownloadsTab) { _tab.value = tab }

    init {
        viewModelScope.onProfileSwitch(settings.activeProfileId) {
            _tab.value = DownloadsTab.RECORDINGS
            _lastPlayedId.value = null
        }
    }

    /** "External player" for downloadable content — the screen must NOT open the fullscreen in-app player
     *  when on (mounting it spins up an mpv instance even though play() branched to the external app).
     *  The list mixes movies and episodes, so this is true when EITHER section is set to play externally;
     *  [play] then re-checks the individual download's own section before branching. */
    val externalPlayerOn: StateFlow<Boolean> =
        kotlinx.coroutines.flow.combine(settings.externalPlayerMovies, settings.externalPlayerSeries) { m, s -> m || s }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Always play this download in an external player, regardless of the global toggle. */
    fun playExternal(download: DownloadEntity) {
        val path = download.filePath ?: return
        viewModelScope.launch {
            val pid = settings.activeProfileId.first()
            if (!isDownloadAllowed(download, pid)) return@launch
            _lastPlayedId.value = download.id
            externalPlayerLauncher.launch(path, download.title)
        }
    }

    /** Play a completed download from its local file. */
    fun play(download: DownloadEntity) {
        val path = download.filePath?.takeUnless { tv.own.owntv.core.download.isServerDownload(it) } ?: return
        _lastPlayedId.value = download.id
        viewModelScope.launch {
            // External player (global toggle): share the downloaded file with an external app via its
            // FileProvider URI. Otherwise play it in the built-in player.
            val pid = settings.activeProfileId.first()
            if (!isDownloadAllowed(download, pid)) return@launch
            val start = downloadPlayback.start(pid, download.mediaType, download.itemId)
            // A Jellyfin download plays here, where its watched state can be reported back to the server.
            if (start.jellyfinSourceId == null && settings.externalPlayerFor(download.mediaType).first()) {
                externalPlayerLauncher.launch(path, download.title)
                return@launch
            }
            playingFiles.started(path, categoryOf(download))
            player.play(path, title = download.title, isLive = false, startPositionMs = start.startPositionMs,
                jellyfinSourceId = start.jellyfinSourceId, jellyfinOfflineUri = start.jellyfinUri)
            setSubtitleContext(download, path)
        }
    }

    /**
     * Downloaded movies/episodes get the same external-subtitle experience as streams:
     * previously downloaded subs re-list offline, local files attach, and a new search —
     * when online — carries the optional moviehash enhancer via [localPath]. Best-effort: a download
     * whose source item was deleted just plays without a subtitle context, as before.
     */
    private suspend fun isDownloadAllowed(download: DownloadEntity, profileId: Long): Boolean = when (download.mediaType) {
        MediaType.MOVIE -> movieDao.getById(download.itemId)?.let {
            AdultCategoryClassifier.allows(profileId, it.categoryId, profileDao, categoryDao) && !customize.sealsCategory(profileId, it.categoryId)
        } ?: allowsUnresolved(profileId)
        MediaType.EPISODE -> seriesDao.getEpisodeById(download.itemId)
            ?.let { seriesDao.getSeriesById(it.seriesId) }
            ?.let { AdultCategoryClassifier.allows(profileId, it.categoryId, profileDao, categoryDao) && !customize.sealsCategory(profileId, it.categoryId) }
            ?: allowsUnresolved(profileId)
        else -> true
    }

    /** A download whose film or show is gone: not on a kids profile, nor while a lock is closed (its category is unknown). */
    private suspend fun allowsUnresolved(profileId: Long): Boolean =
        profileDao.getById(profileId)?.isKids == false && !customize.sealsItem(profileId, ItemCategory.Unresolved)

    /** The category of [download]'s film or show; null when its playlist no longer has it. */
    private suspend fun categoryOf(download: DownloadEntity): Long? = when (download.mediaType) {
        MediaType.MOVIE -> movieDao.getById(download.itemId)?.categoryId
        MediaType.EPISODE -> seriesDao.getEpisodeById(download.itemId)?.let { seriesDao.getSeriesById(it.seriesId) }?.categoryId
        else -> null
    }

    private suspend fun setSubtitleContext(download: DownloadEntity, localPath: String) {
        val pid = settings.activeProfileId.first()
        runCatching {
            when (download.mediaType) {
                MediaType.MOVIE -> movieDao.getById(download.itemId)?.let { movie ->
                    val tmdbId = runCatching { metadata.resolveMovie(movie)?.tmdbId?.toLong() }.getOrNull()
                    subtitleController.setMovie(pid, movie, tmdbId, localFilePath = localPath)
                } ?: subtitleController.clear()
                MediaType.EPISODE -> {
                    val ep = seriesDao.getEpisodeById(download.itemId)
                    val show = ep?.let { seriesDao.getSeriesById(it.seriesId) }
                    if (ep != null && show != null) {
                        val parentTmdbId = runCatching { metadata.resolveSeries(show)?.tmdbId?.toLong() }.getOrNull()
                        subtitleController.setEpisode(pid, show, ep, parentTmdbId, localFilePath = localPath)
                    } else subtitleController.clear()
                }
                else -> subtitleController.clear()
            }
        }
    }

    fun retry(download: DownloadEntity) = downloadManager.retry(download)
    fun pause(download: DownloadEntity) = downloadManager.pause(download)
    fun resume(download: DownloadEntity) = downloadManager.resume(download)
    fun delete(download: DownloadEntity) = downloadManager.delete(download)
}

/** See [DownloadsViewModel.details]. */
data class DownloadDetails(
    val title: String,
    val artUrl: String?,
    val year: Int? = null,
    val runtimeSecs: Int? = null,
    val quality: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
)

/** Stopped downloads that keep a partial file on the drive. */
private val RESUMABLE = setOf(tv.own.owntv.core.model.DownloadStatus.PAUSED, tv.own.owntv.core.model.DownloadStatus.FAILED)

/** Minimum gap between free-space reads while a download ticks on the same volume. */
private const val STORAGE_REFRESH_MS = 5_000L

internal data class DownloadItemKey(
    val id: Long,
    val mediaType: MediaType,
    val itemId: Long,
)

private data class DownloadVisibilityRules(
    val custMovie: SectionCustomizations,
    val custSeries: SectionCustomizations,
    val isKids: Boolean,
    val anySealed: Boolean,
    val catalogueRev: Long,
)

/**
 * Per-download visibility cache keyed by `(id, mediaType, itemId)` and cleared on any rule or
 * catalogue-table revision change. Deleted rows are pruned on every pass.
 */
internal class DownloadVisibilityCache {
    private var lastRulesKey: Any? = null
    private val hiddenByKey = HashMap<DownloadItemKey, Boolean>()

    internal fun cachedSize(): Int = hiddenByKey.size

    suspend fun filter(
        list: List<DownloadEntity>,
        rulesKey: Any,
        noRules: Boolean,
        checkHidden: suspend (DownloadEntity) -> Boolean,
    ): List<DownloadEntity> {
        if (noRules) {
            hiddenByKey.clear()
            lastRulesKey = null
            return list
        }
        if (lastRulesKey != rulesKey) {
            hiddenByKey.clear()
            lastRulesKey = rulesKey
        }
        val out = ArrayList<DownloadEntity>(list.size)
        val seen = HashSet<DownloadItemKey>(list.size * 2)
        for (d in list) {
            val key = DownloadItemKey(d.id, d.mediaType, d.itemId)
            seen.add(key)
            val hidden = hiddenByKey[key] ?: checkHidden(d).also { hiddenByKey[key] = it }
            if (!hidden) out.add(d)
        }
        if (hiddenByKey.size > seen.size) hiddenByKey.keys.retainAll(seen)
        return out
    }
}

/**
 * Scoped metadata cache for download rows. Keyed by `(id, mediaType, itemId)`, cleared on catalogue
 * revision changes so misses are re-read after a sync, and pruned to the current list.
 */
internal class DownloadDetailsCache {
    private var lastCatalogueRev: Long = -1L
    private val byKey = HashMap<DownloadItemKey, DownloadDetails?>()

    internal fun cachedSize(): Int = byKey.size

    suspend fun resolve(
        list: List<DownloadEntity>,
        catalogueRev: Long,
        lookUp: suspend (DownloadEntity) -> DownloadDetails?,
    ): Map<Long, DownloadDetails> {
        if (lastCatalogueRev != catalogueRev) {
            byKey.clear()
            lastCatalogueRev = catalogueRev
        }
        val out = LinkedHashMap<Long, DownloadDetails>(list.size * 2)
        val seen = HashSet<DownloadItemKey>(list.size * 2)
        for (d in list) {
            val key = DownloadItemKey(d.id, d.mediaType, d.itemId)
            seen.add(key)
            val found = if (byKey.containsKey(key)) byKey[key] else lookUp(d).also { byKey[key] = it }
            if (found != null) out[d.id] = found
        }
        if (byKey.size > seen.size) byKey.keys.retainAll(seen)
        return out
    }
}

/**
 * Equality for the Downloads page layout: ignores volatile `downloadedBytes` and `updatedAt` on
 * running rows (which read live bytes inside their own row composable).
 */
internal fun sameDownloadPageRows(a: List<DownloadEntity>?, b: List<DownloadEntity>?): Boolean {
    if (a === b) return true
    if (a == null || b == null || a.size != b.size) return false
    for (i in a.indices) {
        val x = a[i]
        val y = b[i]
        if (x === y) continue
        val same = if (x.status == tv.own.owntv.core.model.DownloadStatus.RUNNING &&
            y.status == tv.own.owntv.core.model.DownloadStatus.RUNNING
        ) {
            x.copy(downloadedBytes = 0L, updatedAt = 0L) == y.copy(downloadedBytes = 0L, updatedAt = 0L)
        } else {
            x.copy(updatedAt = 0L) == y.copy(updatedAt = 0L)
        }
        if (!same) return false
    }
    return true
}

/**
 * Emits immediately on initial load or any structural change (add, delete, status or file path),
 * and throttles repeated byte-only progress updates while a download is running to [throttleMs].
 */
internal fun StateFlow<List<DownloadEntity>?>.storageRefreshTriggers(throttleMs: Long): Flow<Unit> =
    map { rows -> rows.orEmpty().map { Triple(it.id, it.status, it.filePath) } }
        .distinctUntilChanged()
        .flatMapLatest { structure ->
            if (structure.none { it.second == tv.own.owntv.core.model.DownloadStatus.RUNNING }) {
                flowOf(Unit)
            } else {
                flow {
                    emit(Unit)
                    delay(throttleMs)
                    this@storageRefreshTriggers.drop(1).throttleLatest(throttleMs).collect { emit(Unit) }
                }
            }
        }
