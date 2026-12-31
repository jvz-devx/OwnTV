@file:OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class) // debounce, flatMapLatest

package tv.own.owntv.features.epg

import tv.own.owntv.core.content.allItemIds
import tv.own.owntv.core.content.listChannels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.EpgDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.dao.resolveExistingProfileId
import tv.own.owntv.core.epg.EpgAutoMatcher
import tv.own.owntv.core.epg.GuideCandidate
import tv.own.owntv.core.epg.GuideCandidates
import tv.own.owntv.core.live.CatchupWindow
import tv.own.owntv.core.live.serialize
import tv.own.owntv.features.live.LiveCategoryMemory
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.core.parser.XtreamClient
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.network.ConnectivityObserver
import tv.own.owntv.core.repository.activeSourceIds
import tv.own.owntv.core.settings.SettingsRepository

sealed interface EpgMessage {
    data object CreateProfile : EpgMessage
    data object AddPlaylist : EpgMessage
    data class NoChannelsForQuery(val query: String) : EpgMessage
    data object MismatchedIds : EpgMessage
    data object NoFavourites : EpgMessage
    /** The open group has no channel with a guide, while other groups do. */
    data object EmptyGroup : EpgMessage
}

sealed interface EpgMatchSummary {
    data object MatchedNoProgrammes : EpgMatchSummary
    data object AddPlaylist : EpgMatchSummary
    data object NoData : EpgMatchSummary
    data class AutoMatched(val applied: Int, val review: Int) : EpgMatchSummary
    data object AllMatched : EpgMatchSummary
    data class NoMatch(val channelName: String) : EpgMatchSummary
}

data class EpgUiState(
    /** All channels with guide data in the window; each row loads its own programmes lazily. */
    val channels: List<ChannelEntity> = emptyList(),
    /** The group [channels] are of; null = all. Until a newly picked group is loaded this is the one before it. */
    val category: tv.own.owntv.core.live.LiveKey? = null,
    /** The search [channels] were found with. */
    val query: String = "",
    val windowStart: Long = 0,
    val windowEnd: Long = 0,
    val now: Long = 0,
    val loading: Boolean = true,
    val message: EpgMessage? = null,
    /** False when the user hasn't added any EPG source yet → the screen shows an "Add EPG" prompt. */
    val hasEpgSources: Boolean = true,
)

/**
 * Drives the EPG guide grid. Loads the active profile's EPG-capable channels and the programmes in a
 * rolling window from the DB — as many days forward as Settings' "Guide days to keep" stores —
 * and can re-download the bulk XMLTV guide via [EpgRepository].
 */
class EpgViewModel(
    private val settings: SettingsRepository,
    private val channelDao: ChannelDao,
    private val epgDao: EpgDao,
    private val profileDao: ProfileDao,
    private val guideMatches: tv.own.owntv.core.epg.GuideMatches,
    private val epgSourceStore: tv.own.owntv.core.epg.EpgSourceStore,
    private val connectivity: ConnectivityObserver,
    private val customize: CustomizationStore,
    private val sourceDao: SourceDao,
    private val xtream: XtreamClient,
    private val favoriteDao: tv.own.owntv.core.database.dao.FavoriteDao,
    private val userDataWriter: tv.own.owntv.core.backup.UserDataWriter,
    private val categoryDao: tv.own.owntv.core.database.dao.CategoryDao,
    private val customCategoryDao: tv.own.owntv.core.database.dao.CustomCategoryDao,
    private val recordings: tv.own.owntv.core.recording.RecordingManager,
    /** The provider-guide half of a row, for channels whose stored guide stops short — the app-wide
     *  reader Live TV uses too, so both screens share one cache. */
    private val liveEpgReader: tv.own.owntv.core.live.LiveEpgReader,
    /** Which guide feeds are syncing right now: the grid waits for them instead of reloading per batch. */
    private val epgActivity: tv.own.owntv.core.sync.EpgActivityTracker,
    /** "Recently watched" in the category list reads the same history Live TV does. */
    private val historyDao: tv.own.owntv.core.database.dao.HistoryDao,
    private val reminderManager: tv.own.owntv.core.reminder.ReminderManager,
    private val archiveGuide: tv.own.owntv.core.epg.ArchiveGuideFiller,
) : ViewModel() {

    /** The profile that what is on screen was chosen and read for; null until it is known. */
    private var followed: Long? = null

    /**
     * This view model lives as long as the activity, so it outlives a switch to another profile. Nothing the profile
     * before chose or was shown stays then: not its group, its search or its channels, and no matches to review.
     */
    private fun follow(profileId: Long) {
        val before = followed
        followed = profileId
        if (before == null || before == profileId) return
        val reading = loadJob?.isActive == true
        cancelLoad()
        prefetchJob?.cancel()
        categoryMemory.placed()
        _categoryFilter.value = null
        _query.value = ""
        _categoryQuery.value = ""
        _review.value = emptyList()
        _matchSummary.value = null
        runApplied = emptyList()
        lastTunedChannelId = null
        focusPlayingOnLoad = false
        focusedChannel = null
        visit = null
        // The rows as well: a profile has its own guide matches and shifts.
        clearRows()
        cachedWindow = null
        lastStored = -1
        lastNewestId = null
        lastHasProgrammes = false
        writeTracker.reset()
        _state.value = EpgUiState()
        if (reading && onScreen.value) load(checkFullCount = true)
    }

    /** The categories' search text, held here so it survives the player (see LiveViewModel). */
    private val _categoryQuery = kotlinx.coroutines.flow.MutableStateFlow("")
    val categoryQuery: kotlinx.coroutines.flow.StateFlow<String> = _categoryQuery
    fun setCategoryQuery(query: String) { _categoryQuery.value = query }

    /** The one candidate set the picker and both auto-match paths read — see [GuideCandidates]. */
    private val guideCandidates = GuideCandidates(epgDao)

    /** The match scan itself — core's, so the television, the phone and the single-channel run agree. */
    private val autoMatcher = EpgAutoMatcher(channelDao, guideCandidates)

    // --- Recording, from the guide ---------------------------------------------------------------

    /**
     * This profile's recordings, so a programme cell knows whether it is already spoken for.
     *
     * The whole list rather than a per-programme lookup: the guide draws hundreds of cells and a
     * query each would be hundreds of queries. There are never many recordings.
     */
    val recordingRows: StateFlow<List<tv.own.owntv.core.database.entity.RecordingEntity>> =
        settings.activeProfileId
            .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else recordings.observe(pid) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Recording identity and status only, distinct, so byte-count ticks while a recording runs do not
     * recompose the guide grid or re-run the programme menu's series-rule query.
     */
    internal val recordingMarks: StateFlow<List<RecordingMark>> = recordingRows
        .map(::recordingMarksOf)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Per-channel programme start times with a non-cancelled recording, kept steady across byte ticks. */
    val recordingsByChannel: StateFlow<Map<Long, Set<Long>>> = recordingMarks
        .map(::recordingStartsByChannel)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * This profile's standing series rules, observed directly so byte ticks never touch them. After a while without
     * anyone looking these are still the last ones there were, also of the profile before: read them with [seriesRuleFor].
     */
    val recordingRules: StateFlow<List<tv.own.owntv.core.database.entity.RecordingRuleEntity>> =
        settings.activeProfileId
            .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else recordings.observeRules(pid) }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The recording of this profile already covering this programme, if there is one. */
    fun recordingFor(
        channel: ChannelEntity,
        programme: EpgProgrammeEntity,
    ): tv.own.owntv.core.database.entity.RecordingEntity? = recordingRows.value.firstOrNull {
        it.profileId == followed && it.channelId == channel.id && it.programmeStartMs == programme.startMs &&
            it.status != tv.own.owntv.core.model.RecordingStatus.CANCELLED
    }

    /**
     * Record this programme — scheduled if it is still to come, pulled from the archive if it has
     * already been on and the channel keeps one.
     *
     * A programme that has already finished and whose channel has no catch-up cannot be recorded at
     * all; [canRecord] is what stops the button being offered for it.
     */
    fun record(channel: ChannelEntity, programme: EpgProgrammeEntity) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            val source = sourceDao.getById(channel.sourceId) ?: return@launch
            val now = System.currentTimeMillis()
            if (programme.stopMs <= now) {
                recordings.recordFromArchive(
                    profileId = pid,
                    channel = channel,
                    programme = programme,
                    source = source,
                    timeZone = settings.resolveCatchupTimeZone(source),
                    xtream = xtream,
                )
                return@launch
            }
            val window = recordings.windowFor(programme.startMs, programme.stopMs)
            recordings.schedule(
                tv.own.owntv.core.database.entity.RecordingEntity(
                    profileId = pid,
                    sourceId = channel.sourceId,
                    channelId = channel.id,
                    channelName = channel.name,
                    channelIconUrl = channel.logoUrl,
                    epgChannelId = channel.epgChannelId,
                    streamUrl = channel.streamUrl,
                    httpHeaders = channel.httpHeaders,
                    title = programme.title,
                    description = programme.description,
                    programmeStartMs = programme.startMs,
                    programmeStopMs = programme.stopMs,
                    startMs = window.first,
                    stopMs = window.last,
                ),
            )
        }
    }

    /**
     * Whether Record can be offered for this programme at all: still to come, or already been on and
     * within a catch-up channel's archive.
     */
    fun canRecord(channel: ChannelEntity, programme: EpgProgrammeEntity, now: Long): Boolean =
        programme.stopMs > now || canCatchup(channel, programme, now)

    fun stopRecording(recording: tv.own.owntv.core.database.entity.RecordingEntity) =
        recordings.stop(recording)

    fun cancelRecording(recording: tv.own.owntv.core.database.entity.RecordingEntity) =
        recordings.cancel(recording)

    /** The standing "record every showing" rule of this profile among [rules] that covers this programme, or null. */
    fun seriesRuleFor(
        rules: List<tv.own.owntv.core.database.entity.RecordingRuleEntity>,
        channel: ChannelEntity,
        programme: EpgProgrammeEntity,
    ): tv.own.owntv.core.database.entity.RecordingRuleEntity? = seriesRuleIn(rules, followed, channel.id, programme.title)

    /** Record every future showing of this title on this channel. */
    fun recordSeries(channel: ChannelEntity, programme: EpgProgrammeEntity) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            recordings.addSeriesRule(pid, channel, programme.title)
        }
    }

    /** Stop the standing rule, and drop the showings it had queued but not yet recorded. */
    fun stopSeries(rule: tv.own.owntv.core.database.entity.RecordingRuleEntity) {
        viewModelScope.launch { if (rule.profileId == currentProfileId()) recordings.removeSeriesRule(rule) }
    }

    /** Every windowed guide read this screen makes. The caches around it stay here — what to keep
     *  depends on how the grid scrolls, which is the screen's business, not core's. */
    private val guideReader =
        tv.own.owntv.core.live.GuideReader(epgDao, epgSourceStore, sourceDao, liveEpgReader)

    // This profile's customizations — shared by the Guide picker, guide rows, and manual EPG match.
    // It must be initialized before guideCategories (Kotlin property initializers run top-to-bottom).
    // Read away from the main thread, here and below: the text of it holds every guide match, thousands after Auto-match.
    private val custom: StateFlow<SectionCustomizations> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(SectionCustomizations()) else customize.observe(pid, MediaType.LIVE).flowOn(Dispatchers.Default) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SectionCustomizations())

    /** Global guide shift in minutes; a per-channel override in [custom] wins over it. */
    private val epgOffset: StateFlow<Int> = settings.epgOffsetMinutes
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Guide category filter, from the same list as Live TV: null = All channels. */
    private val _categoryFilter = MutableStateFlow<tv.own.owntv.core.live.LiveKey?>(null)
    val categoryFilter: StateFlow<tv.own.owntv.core.live.LiveKey?> = _categoryFilter.asStateFlow()

    /**
     * The Guide's own remembered category, per profile — the same machinery Live TV uses, so the
     * section reopens on the list the user left. Only a pick is saved: a startup choice or the jump to
     * the playing channel's folder must not replace it. With "TV Guide follows Live TV" on, Live TV's
     * memory is the one that opens the Guide, and the pick is still written here so turning the switch
     * off lands where the Guide was left rather than on All.
     */
    private val categoryMemory = LiveCategoryMemory(viewModelScope) {
        settings.setLastGuideCategory(it.serialize())
    }

    /** A category picked in the Guide: shown and remembered. */
    fun selectCategoryFilter(key: tv.own.owntv.core.live.LiveKey?) {
        categoryMemory.picked(key ?: tv.own.owntv.core.live.LiveKey.All)
        placeCategoryFilter(key)
    }

    /** A category the app put on screen (a startup mode, the playing channel's folder): never saved. */
    fun placeCategoryFilter(key: tv.own.owntv.core.live.LiveKey?) {
        categoryMemory.placed()
        _categoryFilter.value = key.takeUnless { it == tv.own.owntv.core.live.LiveKey.All }
    }

    /**
     * The Guide's remembered category to put back, checked against the rail [rail] builds — the complete
     * list for this profile, not the placeholder one, or a folder that still exists would look gone.
     * Null when there was nothing to restore (or the rail did not arrive, in which case the Guide keeps
     * All rather than wait on its first load for ever). Not a pick, so nothing is saved.
     *
     * A category already on screen is never replaced: this view model outlives the screen, so a value
     * here is the user's own last choice on a later mount, and the read is repeated after the wait for
     * the rail because a pick can land while that is still running.
     *
     * With no remembered category [opening] chooses one from the list, or null for All.
     */
    private suspend fun ownCategory(
        rail: suspend () -> List<LiveRailItem>,
        opening: suspend (List<LiveRailItem>) -> tv.own.owntv.core.live.LiveKey?,
    ): tv.own.owntv.core.live.LiveKey? {
        if (_categoryFilter.value != null) return null
        val stored = settings.lastGuideCategory.first()
        val list = withTimeoutOrNull(GUIDE_RAIL_WAIT_MS) { rail() } ?: return null
        val chosen = LiveCategoryMemory.restoreKey(stored, list) ?: opening(list)
        return chosen.takeIf { _categoryFilter.value == null }
    }

    /**
     * The category the Guide opens on, placed before its first load: Live TV's while "TV Guide follows
     * Live TV" is on, otherwise the Guide's own remembered one. Decided here with a real read of the
     * setting — the screen's `guideFollowsLive` state starts at `false` and has not had DataStore's
     * answer yet on the first frame of a cold start, which would open the Guide on All exactly when the
     * remembered category matters most.
     *
     * [liveOpening], [rail] and [opening] are LiveViewModel's, which this view model does not hold. Returns true
     * when a category was placed, so a caller can fall back to the channel's own folder.
     */
    suspend fun placeOpeningCategory(
        liveOpening: suspend () -> tv.own.owntv.core.live.LiveKey?,
        rail: suspend () -> List<LiveRailItem>,
        opening: suspend (List<LiveRailItem>) -> tv.own.owntv.core.live.LiveKey?,
    ): Boolean {
        val key = openingCategory(liveOpening, rail, opening) ?: return false
        placeCategoryFilter(key)
        return true
    }

    /** The category [placeOpeningCategory] would place, or null when it would leave the one there is. */
    suspend fun openingCategory(
        liveOpening: suspend () -> tv.own.owntv.core.live.LiveKey?,
        rail: suspend () -> List<LiveRailItem>,
        opening: suspend (List<LiveRailItem>) -> tv.own.owntv.core.live.LiveKey?,
    ): tv.own.owntv.core.live.LiveKey? {
        // Before a category is placed for this profile, or following it later would take that away again.
        follow(settings.activeProfileId.first())
        return if (settings.guideFollowsLiveCategory.first()) liveOpening() else ownCategory(rail, opening)
    }

    /** The guide is on screen. Only then is its list read again when something changes; it reads it when it opens. */
    private val onScreen = MutableStateFlow(false)

    private val lists = GuideLists()
    private val _state = lists.shown
    val state: StateFlow<EpgUiState> = _state.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /**
     * The rows the grid has already read, newest-used first and **hard-capped**.
     *
     * This used to be an unbounded [java.util.concurrent.ConcurrentHashMap] pre-filled by one batch
     * query that read the entire guide window. On a real television that batch was 349,077
     * programmes in a single list, and the app died of an OutOfMemoryError inside it. Rows are now
     * read one channel at a time as they scroll into view, and the cache is an LRU: the grid keeps
     * what the user is actually looking at and forgets the rest, so memory is a function of the
     * screen rather than of the catalogue.
     *
     * Keyed by channel id, shift and guide id: two channels can share one guide channel, the same channel
     * at two offsets is two different rows, and so is a channel whose match was made, changed or cleared.
     */
    private val rowCache = GuideRowCache(MAX_CACHED_ROWS, MAX_CACHED_PROGRAMMES)

    /** Small LRU of full programme details (synopsis/facts) for nearby cells, cleared with [rowCache]. */
    private val fullProgrammeCache = object : LinkedHashMap<Long, EpgProgrammeEntity>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, EpgProgrammeEntity>?): Boolean =
            size > MAX_FULL_PROGRAMMES
    }

    /** Lower the programme ceiling on low-memory devices; trims cached off-screen rows at once. */
    fun setLowMemory(lowMemory: Boolean) {
        lowMemoryMode = lowMemory
        rowCache.setMaxProgrammes(if (lowMemory) LOW_MEM_CACHED_PROGRAMMES else MAX_CACHED_PROGRAMMES)
    }

    /** Channels currently visible in the grid: never evicted while on screen. */
    fun setVisibleChannels(channelIds: LongArray) {
        rowCache.setVisibleChannels(channelIds)
    }

    private fun cacheKey(channel: ChannelEntity, shift: Int) = "${channel.id}|$shift|${currentEpgMatch(channel) ?: channel.epgChannelId.orEmpty()}"

    private fun cachedRow(key: String): List<EpgProgrammeEntity>? = rowCache.get(key)

    private fun putRow(key: String, channelId: Long, rows: List<EpgProgrammeEntity>) {
        rowCache.put(key, channelId, rows)
    }

    private fun clearRows() {
        rowCache.clear()
        synchronized(fullProgrammeCache) { fullProgrammeCache.clear() }
    }

    private fun cachedRowCount(): Int = rowCache.rowCount()

    /**
     * Ask for the past days a catch-up [channel]'s guide feed lacks, from its provider's archive, for Watch back. Called
     * for a channel the user stays on; the queue, its pacing and the "once every few hours per channel" rule are core's
     * ([tv.own.owntv.core.epg.ArchiveGuideFiller]).
     */
    fun requestArchiveGuide(channel: ChannelEntity) = archiveGuide.request(channel, custom.value)

    /** The id of a channel whose past days just arrived from its provider's archive. */
    val archiveGuideAdded: kotlinx.coroutines.flow.SharedFlow<Long> get() = archiveGuide.added

    override fun onCleared() {
        // Rows of a guide nobody is looking at any more are not asked for.
        archiveGuide.forgetPending()
    }

    /** The row prefetch in flight. One at a time — see [prefetchAround]. */
    private var prefetchJob: kotlinx.coroutines.Job? = null
    @Volatile private var lastRequestedRow: Int = 0
    @Volatile private var lowMemoryMode: Boolean = false

    /** The load in flight, so the next one can cancel it instead of racing it. */
    private var loadJob: kotlinx.coroutines.Job? = null
    private val loadMutex = kotlinx.coroutines.sync.Mutex()

    private fun cancelLoad() {
        loadJob?.cancel()
        lists.drop()
    }

    private var aheadJob: kotlinx.coroutines.Job? = null

    private val listKeeper = GuideListKeeper(viewModelScope, KEEP_LIST_MS) { if (!onScreen.value) letGo() }

    /** Something changed off screen that the list does not show yet. */
    private var outdated = false

    @Volatile private var loadedSourceIds: List<Long> = emptyList()
    // The window the cached rows belong to. A sort / filter / category change keeps the same window,
    // so the rows stay valid and nothing is re-read.
    @Volatile private var cachedWindow: Pair<Long, Long>? = null
    @Volatile private var lastStored = -1 // stored programme count at the last full check (first load / sync)
    @Volatile private var lastNewestId: Long? = null // O(1) change mark for filter, sort and search loads
    @Volatile private var lastHasProgrammes = false
    private val writeTracker = GuideWriteTracker()
    // Bumped when cached rows are dropped, so visible rows know to ask again.
    private val _cacheRevision = MutableStateFlow(0)
    val cacheRevision: StateFlow<Int> = _cacheRevision.asStateFlow()

    /** Minutes this channel's guide is shifted by (per-channel override, else the global offset). */
    private fun shiftFor(channel: ChannelEntity): Int =
        tv.own.owntv.core.epg.EpgShift.minutesFor(custom.value, channel, epgOffset.value)

    /** Synchronous cache peek — lets a re-composed row render instantly without a loading flash. */
    fun cachedProgrammes(channel: ChannelEntity): List<EpgProgrammeEntity>? =
        cachedRow(cacheKey(channel, shiftFor(channel)))

    /**
     * One row's programmes, read as the row scrolls into view.
     *
     * This is now the **only** way the grid gets programmes. It is one indexed query per channel, so
     * eight visible rows cost eight small reads instead of one read of the whole database — which is
     * what the deleted batch did, and what ran the television out of memory. [index] is the row it is drawn in.
     */
    suspend fun programmesFor(channel: ChannelEntity, index: Int): List<EpgProgrammeEntity> {
        val movingUp = index < lastRequestedRow
        lastRequestedRow = index
        val s = _state.value
        val shift = shiftFor(channel)
        val key = cacheKey(channel, shift)
        cachedRow(key)?.let { return it }
        // The read itself — window, shift and all — is core's; only what to keep is this screen's.
        val list = guideReader.row(channel, custom.value, epgOffset.value, s.windowStart, s.windowEnd)
        // An empty answer is not kept: while many rows load at once the provider fallback can still be
        // on its way, and a cached empty row stayed blank until something else re-read it.
        if (list.isNotEmpty()) putRow(key, channel.id, list)
        prefetchAround(channel, index, movingUp)
        return list
    }

    /**
     * Warm nearby rows in the direction of travel (plus a small buffer behind) so flinging or
     * reversing the grid does not draw blanks. One job at a time; the newest wins.
     */
    private fun prefetchAround(channel: ChannelEntity, index: Int, movingUp: Boolean) {
        val ahead = if (lowMemoryMode) LOW_MEM_PREFETCH_AHEAD else PREFETCH_AHEAD
        val next = channelsInDirection(_state.value.channels, channel.id, index, movingUp, ahead, PREFETCH_BEHIND)
        if (next.isEmpty()) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            val s = _state.value
            for (neighbour in next) {
                val key = cacheKey(neighbour, shiftFor(neighbour))
                if (cachedRow(key) != null) continue
                guideReader.row(neighbour, custom.value, epgOffset.value, s.windowStart, s.windowEnd)
                    .takeIf { it.isNotEmpty() }?.let { putRow(key, neighbour.id, it) }
            }
        }
    }

    /** One channel's programmes from [dayStart] for a day, whole — synopsis and details — for the
     *  Program details page. Not cached: the page reads one day at a time, on demand. */
    suspend fun dayProgrammes(channel: ChannelEntity, dayStart: Long, dayEnd: Long = dayStart + DAY_MS): List<EpgProgrammeEntity> =
        guideReader.row(channel, custom.value, epgOffset.value, dayStart, dayEnd, withText = true)

    /** What the stored guide has of one channel between two moments, without the synopses. The provider is not asked. */
    suspend fun storedProgrammes(channel: ChannelEntity, from: Long, to: Long): List<EpgProgrammeEntity> =
        guideReader.slice(listOf(channel), custom.value, epgOffset.value, from, to)[channel.id].orEmpty()

    /** Whether [channel] has a guide of its own to ask the provider for. */
    fun hasGuideId(channel: ChannelEntity): Boolean = !(custom.value.epgMatchResolver.epgIdFor(channel) ?: channel.epgChannelId).isNullOrBlank()

    /** The whole programme — synopsis and details — for the programme block (the grid load drops both). */
    suspend fun programmeFull(programmeId: Long): EpgProgrammeEntity? {
        synchronized(fullProgrammeCache) { fullProgrammeCache[programmeId] }?.let { return it }
        val loaded = runCatching { epgDao.programmeById(programmeId) }.getOrNull() ?: return null
        synchronized(fullProgrammeCache) { fullProgrammeCache[programmeId] = loaded }
        return loaded
    }

    init {
        settings.activeProfileId
            .distinctUntilChanged()
            .onEach { follow(it) }
            .launchIn(viewModelScope)
        // Re-filter the grid as the user types (DB-level, so it searches ALL guide channels, not
        // just the visible rows). drop(1): the screen triggers the initial load itself.
        _query
            .drop(1)
            .debounce(300)
            .distinctUntilChanged()
            .onEach { if (onScreen.value) load(checkFullCount = false) }
            .launchIn(viewModelScope)
        // Reload the guide when its own sort, or (for the LIVE_TV mode) the Live sort, changes.
        // drop(1): the screen triggers the initial load itself.
        settings.sortGuide
            .distinctUntilChanged()
            .drop(1)
            .onEach { readAnew(checkFullCount = false) }
            .launchIn(viewModelScope)
        settings.guideShowEmpty
            .distinctUntilChanged()
            .drop(1)
            .onEach { readAnew(checkFullCount = false) }
            .launchIn(viewModelScope)
        // Reload when the category filter changes (#8).
        _categoryFilter
            .drop(1)
            .distinctUntilChanged()
            .onEach { if (onScreen.value) load(checkFullCount = false) }
            .launchIn(viewModelScope)
        // Reload the guide when the active-playlist filter (Settings "Default" / Browse picker) changes,
        // so the grid narrows to the chosen playlist's channels (or back to all). drop(1): initial load
        // is triggered by the screen.
        settings.defaultSourceId
            .distinctUntilChanged()
            .drop(1)
            .onEach { readAnew(checkFullCount = true) }
            .launchIn(viewModelScope)
        // Reload when the guide's own data changes underneath an open screen — a feed added,
        // re-synced or deleted. Leaving the Guide and coming back already picks it up (`load()` runs
        // on every mount and compares the stored count), but a background auto-refresh finishing
        // while the grid is on screen had no way to show itself. A big feed writes for minutes, one batch
        // every few seconds, and a reload is ≈2 s of database work: so it comes once, when the feed is read.
        guideDataChanges(
            onScreen = onScreen,
            feeds = epgSourceStore.sources.map { sources -> sources.map { it.id } },
            reading = epgActivity.active.map { it.isNotEmpty() },
            count = epgDao::countForSource,
            startMs = GUIDE_COUNT_START_MS,
            settleMs = GUIDE_DATA_SETTLE_MS,
        )
            .onEach { writeTracker.markWrite(); load(checkFullCount = true) }
            .launchIn(viewModelScope)
        epgActivity.active
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .onEach { busy ->
                val wasBusy = writeTracker.onSyncActive(busy)
                if (busy) {
                    outdated = true
                } else if (wasBusy) {
                    // A sync finished: even if total count and MAX(id) stayed equal (in-place title/description
                    // updates reuse programme IDs), drop cached rows and descriptions so visible rows refresh.
                    outdated = true
                    if (onScreen.value) {
                        clearRows()
                        _cacheRevision.value++
                    }
                }
            }
            .launchIn(viewModelScope)
        // A category lock closed or opened (the relock on leaving the app, a PIN entry). drop(1): the screen
        // triggers the initial load.
        settings.activeProfileId
            .flatMapLatest { pid ->
                if (pid < 0) flowOf(SectionCustomizations()) else customize.observeVisible(pid, MediaType.LIVE).flowOn(Dispatchers.Default)
            }
            .distinctUntilChanged { before, after -> before.sealedCategories == after.sealedCategories }
            .drop(1)
            .onEach { locksChanged(it) }
            .launchIn(viewModelScope)
    }

    /** The locked channels leave at once, and not when the list is read again: the guide opens on the list it has. */
    private fun locksChanged(cust: SectionCustomizations) {
        // A list that is being read, or was read ahead, can still have been read with the old locks.
        if (!onScreen.value) cancelLoad()
        _state.value = _state.value.withoutLocked(cust)
        if (onScreen.value) return load(checkFullCount = false)
        outdated = true
        if (_state.value.channels.isEmpty()) _state.value = EpgUiState()
    }

    private fun matchesChanged() {
        writeTracker.markWrite()
        if (onScreen.value) load(checkFullCount = true) else outdated = true
    }

    /** Another list from here on. Off screen the old one goes, or the guide would open on it for a moment. */
    private fun readAnew(checkFullCount: Boolean) {
        if (onScreen.value) load(checkFullCount = checkFullCount) else letGo()
    }

    /**
     * Up to 20,000 channels are too much to hold for a guide nobody goes back to: a while after the user went to
     * another part of the app they go. Not while the player covers the guide ([inGuide] stays true then): Back
     * opens it at once, and the player zaps through the same list. After a channel was watched from the guide the
     * player goes on holding that list for CH+ and CH-, until it zaps through another one.
     */
    fun keepList(inGuide: Boolean) = listKeeper.place(inGuide)

    private fun letGo() {
        cancelLoad()
        prefetchJob?.cancel()
        _state.value = EpgUiState()
        clearRows()
        cachedWindow = null
    }

    /** The Guide's current sort, for the header button. */
    val sortGuide: StateFlow<SettingsRepository.GuideSort> = settings.sortGuide
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.GuideSort.LIVE_TV)

    /** Order ▾ › Show › Channels without guide: list every channel, so a blank one can be matched from here. */
    val showEmpty: StateFlow<Boolean> = settings.guideShowEmpty
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setShowEmpty(show: Boolean) {
        viewModelScope.launch { settings.setGuideShowEmpty(show) }
    }

    /** Order ▾ › Show › Video preview: the focused channel plays in the pane; off shows its logo only. */
    val guidePreview: StateFlow<Boolean> = settings.guidePreview
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setGuidePreview(show: Boolean) {
        viewModelScope.launch { settings.setGuidePreview(show) }
    }

    /** "OK previews first" for the Guide: on, OK brings a channel into the preview; off, OK watches it. */
    val guidePreviewOnOk: StateFlow<Boolean> = settings.guidePreviewOnOk
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** The Order menu's choice; remembered, so the guide opens this way next time. */
    fun setGuideSort(sort: SettingsRepository.GuideSort) {
        viewModelScope.launch { settings.setSortGuide(sort) }
    }

    fun setQuery(q: String) {
        _query.value = q
    }

    /** The channel last tuned from the guide — the screen refocuses its row after fullscreen exits. */
    var lastTunedChannelId: Long? = null
        private set

    /** Set when the app itself put a channel on screen — the player closing, or a startup mode opening
     *  the Guide on a channel. The guide is not on screen while the player is, so the mark is kept here:
     *  the next focus restore goes to that channel, opens its own category if the list on screen does not
     *  hold it, and arms its preview. */
    var focusPlayingOnLoad: Boolean = false

    /** Record that this channel was tuned from the guide, so focus returns to its row on Back.
     *  Call this before delegating playback to liveVm, so lastTunedChannelId is set correctly. */
    fun noteChannelTuned(channel: ChannelEntity) {
        lastTunedChannelId = channel.id
    }

    /** The channel whose row has the cursor, for the remote's Favorite key. */
    var focusedChannel: ChannelEntity? = null

    // Two more live-start paths used to live here — a `play(channel)` that tuned a Guide channel
    // straight on mpv, and a `playCatchup(...)` that opened the archive itself. Both bypassed the
    // ExoPlayer-first ladder, the per-channel engine pin and the learned decode quirks, and `play()`
    // also recorded its own history row. They were unreachable (the shell always supplies the
    // callbacks), so EpgScreen now REQUIRES them and these copies are gone: LiveViewModel is the one
    // place a live channel or an archive programme starts, in the app or in another player.

    /** Which player takes a catch-up archive — shown in the Guide's programme menu. */
    val catchupPlayer: StateFlow<SettingsRepository.CatchupPlayer> = settings.catchupPlayer
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.CatchupPlayer.INTERNAL)

    /** True when a programme can be played from the archive: a catch-up channel, already started, and
     *  still inside the channel's archive window. The Guide gates its "Watch from start" button on this. */
    fun canCatchup(channel: ChannelEntity, programme: EpgProgrammeEntity, now: Long): Boolean =
        CatchupWindow.canReplay(channel, programme.startMs, now)

    /** Live channels this profile has favourited — so the Guide can show/toggle a channel's star. */
    val favoriteChannelIds: StateFlow<Set<Long>> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else favoriteDao.observeFavoriteIds(pid, MediaType.LIVE) }
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Add/remove a channel from Favourites directly from the Guide. The list does not change: see [GuideVisit]. */
    fun toggleFavoriteChannel(channel: ChannelEntity) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            if (favoriteChannelIds.value.contains(channel.id)) {
                userDataWriter.removeFavorite(pid, MediaType.LIVE, channel.id)
            } else {
                favoriteDao.add(tv.own.owntv.core.database.entity.FavoriteEntity(profileId = pid, mediaType = MediaType.LIVE, itemId = channel.id))
            }
        }
    }

    // --- Programme reminders ----------------------------------------------------------

    /** This profile's reminders: the bell in a cell, and "Reminder set" on the programme's button. */
    val reminderRows: StateFlow<List<tv.own.owntv.core.database.entity.ReminderEntity>> =
        settings.activeProfileId
            .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else reminderManager.observe(pid) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** How early a reminder comes (Settings › Sources & guide › Reminder time) — the menu's "5 min before". */
    val reminderLeadMinutes: StateFlow<Int> = settings.reminderLeadMinutes
        .stateIn(viewModelScope, SharingStarted.Eagerly, tv.own.owntv.core.reminder.ReminderSchedule.DEFAULT_LEAD_MINUTES)

    fun reminderFor(channel: ChannelEntity, programme: EpgProgrammeEntity): tv.own.owntv.core.database.entity.ReminderEntity? =
        reminderRows.value.firstOrNull { it.profileId == followed && it.channelId == channel.id && it.startMs == programme.startMs }

    /** Remind me — or, when this programme already has a reminder, take it away again. */
    fun toggleReminder(channel: ChannelEntity, programme: EpgProgrammeEntity) {
        viewModelScope.launch {
            reminderFor(channel, programme)?.let { reminderManager.dismiss(it.id); return@launch }
            val pid = currentProfileId() ?: return@launch
            reminderManager.add(
                pid, channel.id, channel.name, channel.epgChannelId, programme.title,
                programme.startMs, programme.stopMs, reminderLeadMinutes.value,
            )
        }
    }

    /** "Play catch-up in…" in the programme menu steps through Ask · OwnTV player · External player. */
    fun setCatchupPlayer(mode: SettingsRepository.CatchupPlayer) {
        viewModelScope.launch { settings.setCatchupPlayer(mode) }
    }

    /** The channel's current manual EPG match (or null if auto-matched). */
    fun currentEpgMatch(channel: ChannelEntity): String? = custom.value.epgMatchResolver.epgIdFor(channel)

    /** The channel's own guide shift in minutes, or null when it follows the global offset. */
    fun currentEpgShift(channel: ChannelEntity): Int? =
        tv.own.owntv.core.epg.EpgShift.overrideFor(custom.value, channel)

    /** The global guide shift — the per-channel dialog's "follow global" default. */
    fun globalEpgShift(): Int = epgOffset.value

    /** Shift this channel's guide by [minutes] (null → follow the global offset), then refresh. */
    fun setEpgShift(channel: ChannelEntity, minutes: Int?) {
        viewModelScope.launch {
            val pid = settings.activeProfileId.first()
            val key = CustomizeKeys.channel(channel)
            customize.setEpgShift(pid, MediaType.LIVE, key, minutes)
            // Rows re-read the shift from `custom` — wait for the DataStore edit to land there first,
            // or the refresh below can still render with the old offset.
            kotlinx.coroutines.withTimeoutOrNull(1_000) { custom.first { it.epgShifts[key]?.toIntOrNull() == minutes } }
            // Cached rows are keyed by shift, so the old offset's rows are simply stale. One cache now,
            // so this drops them all rather than only the shifted ones.
            clearRows()
            _cacheRevision.value++ // visible rows re-read with the new shift
        }
    }

    /** Set/clear a channel's manual EPG match (null clears → auto-match), then reload the guide. */
    fun setEpgMatch(channel: ChannelEntity, epgChannelId: String?) {
        viewModelScope.launch {
            val pid = settings.activeProfileId.first()
            if (!epgChannelId.isNullOrBlank()) {
                matchInBackground(pid, mapOf(CustomizeKeys.channel(channel) to epgChannelId))
            } else {
                customize.setEpgMatch(pid, MediaType.LIVE, CustomizeKeys.channel(channel), null)
                // The rows read the match from `custom`, so it has to be gone there before they are read again.
                withTimeoutOrNull(1_000) { custom.first { it.epgMatchResolver.epgIdFor(channel) == null } }
                matchesChanged()
            }
        }
    }

    /**
     * Save [matches] (channel key → guide id) in one write and fill their programmes — core's
     * [tv.own.owntv.core.epg.GuideMatches], which also queues a guide re-sync for what the cached guide
     * cannot give — then refresh the guide. In the BACKGROUND, so the match action/spinner returns at once.
     */
    private fun matchInBackground(profileId: Long, matches: Map<String, String>) {
        viewModelScope.launch {
            val ids = matches.values.map { it.trim().lowercase() }.filterTo(HashSet()) { it.isNotBlank() }
            if (ids.isEmpty()) return@launch
            val fetching = runCatching { guideMatches.match(profileId, matches) }.getOrDefault(false)
            matchesChanged()
            // Single-channel match (manual pick / review Accept / single auto-match): if the feed has no
            // current-or-upcoming programmes for it, its guide row will be empty even though the match
            // succeeded — say so, instead of leaving the user staring at a blank row (the provider simply
            // hasn't published a current schedule for that channel). Not while a re-sync is on its way.
            if (ids.size == 1 && !fetching) {
                val upcoming = runCatching { epgDao.countUpcomingForChannel(ids.first(), System.currentTimeMillis()) }.getOrDefault(1)
                if (upcoming == 0) {
                    _matchSummary.value = EpgMatchSummary.MatchedNoProgrammes
                }
            }
        }
    }


    // ---- Smart EPG matching: scan channels with no working guide and match them by name ----

    /** A proposed EPG match for a channel that didn't auto-resolve confidently enough to apply. */
    data class EpgMatchSuggestion(
        val channel: ChannelEntity,
        val epgChannelId: String,
        val epgName: String?,
        val score: Double,
    )

    private val _matching = MutableStateFlow(false)
    val matching: StateFlow<Boolean> = _matching.asStateFlow()

    /** Low-confidence suggestions awaiting the user's accept/skip (high-confidence ones auto-apply). */
    private val _review = MutableStateFlow<List<EpgMatchSuggestion>>(emptyList())
    val review: StateFlow<List<EpgMatchSuggestion>> = _review.asStateFlow()

    /**
     * The review window's "Include guide logos" tick. Starts ticked when some EPG source already has
     * "Use this guide's logos" on; while ticked, every match this run makes also turns that option on for
     * the EPG sources that carry a logo for it.
     */
    private val _includeGuideLogos = MutableStateFlow(false)
    val includeGuideLogos: StateFlow<Boolean> = _includeGuideLogos.asStateFlow()

    fun setIncludeGuideLogos(include: Boolean) {
        _includeGuideLogos.value = include
    }

    /** Guide ids the current run applied on its own, before the review window opened. */
    private var runApplied: List<String> = emptyList()

    private suspend fun includeLogosIfTicked(epgIds: List<String>) {
        if (_includeGuideLogos.value) tv.own.owntv.core.epg.EpgLogoStore.includeLogosFor(settings, epgDao, runApplied + epgIds)
    }

    private suspend fun openReview(suggestions: List<EpgMatchSuggestion>) {
        if (suggestions.isNotEmpty()) _includeGuideLogos.value = settings.epgUseLogos.first().isNotEmpty()
        _review.value = suggestions
    }

    /** One-line outcome of the last auto-match run, shown as a transient banner. */
    private val _matchSummary = MutableStateFlow<EpgMatchSummary?>(null)
    val matchSummary: StateFlow<EpgMatchSummary?> = _matchSummary.asStateFlow()

    /**
     * The outcome of a bulk run, once, as it finishes — for the shell to say when the Guide is not on
     * screen. A run outlives leaving the Guide, and its review waits in [review] for the Guide to come
     * back, but nothing said so: someone who pressed Auto-match and went to watch a channel never knew
     * there was a review waiting, or that the run had finished at all.
     */
    private val _matchFinished = MutableSharedFlow<EpgMatchSummary>(extraBufferCapacity = 1)
    val matchFinished: SharedFlow<EpgMatchSummary> = _matchFinished.asSharedFlow()

    private fun finishRun(summary: EpgMatchSummary) {
        _matchSummary.value = summary
        _matchFinished.tryEmit(summary)
    }

    /**
     * Scan every channel that has no working guide (no manual match and its tvg-id isn't in the EPG
     * feed), match it by name, auto-apply high-confidence hits and queue the rest for review.
     */
    fun autoMatchEpg() {
        if (_matching.value) return
        viewModelScope.launch {
            _matching.value = true
            try {
                val pid = settings.activeProfileId.first()
                // The playlist(s) the guide is showing (the top-right choice), not every playlist on the
                // profile: with a 400-channel playlist picked it scored a 55k lineup too.
                val playlistIds = if (pid < 0) emptyList() else activeSourceIds(settings, sourceDao, pid, MediaType.LIVE)
                if (playlistIds.isEmpty()) { _matchSummary.value = EpgMatchSummary.AddPlaylist; return@launch }
                val cust = customize.observe(pid, MediaType.LIVE).first()

                val outcome = autoMatcher.run(cust, playlistIds)
                if (!outcome.hadCandidates) { finishRun(EpgMatchSummary.NoData); return@launch }

                val applied = outcome.applied.size
                // Another profile came on screen while this ran: the sure matches are saved for the one that asked,
                // and there is nobody to review the rest.
                if (settings.activeProfileId.first() != pid) {
                    if (applied > 0) runCatching { guideMatches.match(pid, outcome.applied.toMap()) }
                    return@launch
                }
                runApplied = outcome.applied.map { it.second }
                openReview(outcome.review.map {
                    EpgMatchSuggestion(it.channel, it.epgChannelId, it.displayName, it.score)
                })
                finishRun(when {
                    applied == 0 && outcome.review.isEmpty() -> EpgMatchSummary.AllMatched
                    // Everything found pointed at a guide channel with nothing scheduled. Saying
                    // "matched" here would be a success message for a row that stays blank.
                    applied == 0 && outcome.withheldForNoProgrammes == outcome.review.size ->
                        EpgMatchSummary.MatchedNoProgrammes
                    else -> EpgMatchSummary.AutoMatched(applied, outcome.review.size)
                })
                // The confident hits, saved in one write and filled off the spinner.
                if (applied > 0) matchInBackground(pid, outcome.applied.toMap())
            } finally {
                _matching.value = false
            }
        }
    }

    /**
     * Auto-match a SINGLE channel by name (Guide long-press → "Auto-match"). Surfaces the best candidate
     * in the same review dialog (one entry, so no accept/skip-all) for the user to accept or skip, rather
     * than applying silently — or reports none found.
     */
    fun autoMatchOne(channel: ChannelEntity) {
        if (_matching.value) return
        viewModelScope.launch {
            _matching.value = true
            try {
                val best = autoMatcher.one(channel)
                if (best == null) {
                    _matchSummary.value = EpgMatchSummary.NoMatch(channel.name)
                } else {
                    // Show it in the review dialog (accept/skip) instead of applying silently. acceptSuggestion
                    // persists the match + fills the guide; dismissSuggestion just drops it.
                    runApplied = emptyList()
                    openReview(listOf(EpgMatchSuggestion(channel, best.epgChannelId, best.displayName, best.score)))
                    // Say so up front when the winner's guide channel is empty, instead of letting the
                    // user accept it and find a blank row.
                    if (!best.hasProgrammes) _matchSummary.value = EpgMatchSummary.MatchedNoProgrammes
                }
            } finally {
                _matching.value = false
            }
        }
    }

    /** Accept a reviewed suggestion → persist the match and drop it from the review list. */
    fun acceptSuggestion(s: EpgMatchSuggestion) {
        viewModelScope.launch {
            val pid = settings.activeProfileId.first()
            _review.value = _review.value.filterNot { it.channel.id == s.channel.id }
            includeLogosIfTicked(listOf(s.epgChannelId))
            matchInBackground(pid, mapOf(CustomizeKeys.channel(s.channel) to s.epgChannelId))
        }
    }

    /** Skip a suggestion without matching it (just remove it from the review list). */
    fun dismissSuggestion(s: EpgMatchSuggestion) {
        _review.value = _review.value.filterNot { it.channel.id == s.channel.id }
    }

    /** Accept every remaining suggestion at once, then clear the review list and reload the guide. */
    fun acceptAllSuggestions() {
        val all = _review.value
        if (all.isEmpty()) return
        viewModelScope.launch {
            val pid = settings.activeProfileId.first()
            _review.value = emptyList()
            includeLogosIfTicked(all.map { it.epgChannelId })
            matchInBackground(pid, all.associate { CustomizeKeys.channel(it.channel) to it.epgChannelId })
        }
    }

    /** The one-line outcome beside Auto-match EPG goes after a while. */
    fun clearSummary() {
        _matchSummary.value = null
    }

    /** Close the review list / clear the summary banner. */
    fun clearReview() {
        // Closing the window still honours the tick for the matches the run applied on its own.
        if (_review.value.isNotEmpty() && runApplied.isNotEmpty()) viewModelScope.launch { includeLogosIfTicked(emptyList()) }
        _review.value = emptyList()
        _matchSummary.value = null
    }

    // A guide-local `zap(delta)` used to live here, stepping the guide list and calling the deleted
    // `play()`. It was already unreachable: a Guide tune goes through LiveViewModel.watchFromGuide,
    // which sets the shell's zapSource to LIVE_TV, so CH+/CH- always used LiveViewModel.zap — the one
    // with the ExoPlayer ladder, the pending-tune anchor and the bounded rebuild.

    /**
     * Rebuild the grid's channel list.
     *
     * **Serialised, and the newest wins.** A guide sync writes in batches and each batch changes the
     * stored programme count, so this is called again and again while one is running. It used to start
     * a fresh coroutine every time with nothing to stop the previous one; on a real television
     * six of them were in flight at once, each holding its own copy of the window, and the app died of
     * an OutOfMemoryError. Cancelling the one in progress makes the answer the latest one rather than
     * a race between six stale ones, and the mutex closes the gap while a cancelled load unwinds.
     */
    private fun load(ahead: GuideReadAhead? = null, checkFullCount: Boolean = false) {
        if (ahead != null) lists.startAhead(ahead) else lists.drop()
        outdated = false
        val previous = loadJob
        loadJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            loadMutex.withLock { runLoad(ahead, checkFullCount) }
            ahead?.readAt = android.os.SystemClock.elapsedRealtime()
        }
    }

    /**
     * The user is about to open the guide: reads the list of [category] for it, unless it has that already. The
     * category is only read here. It is placed when the guide opens, as the user can still go elsewhere.
     */
    fun readAhead(category: suspend () -> tv.own.owntv.core.live.LiveKey?) {
        if (onScreen.value) return
        aheadJob?.cancel()
        aheadJob = viewModelScope.launch {
            val profile = followed
            val key = category().takeUnless { it == tv.own.owntv.core.live.LiveKey.All }
            if (onScreen.value || (profile != null && profile != followed)) return@launch
            if (!outdated && (lists.holds(key, _query.value) || isReadAhead(key))) return@launch
            visit = null
            load(GuideReadAhead(_query.value, key), checkFullCount = outdated || cachedWindow == null)
        }
        listKeeper.startOver()
    }

    private fun isReadAhead(category: tv.own.owntv.core.live.LiveKey?): Boolean =
        !outdated && lists.ahead?.serves(category, _query.value, android.os.SystemClock.elapsedRealtime()) == true

    /**
     * The guide comes on screen: its list may take up the favourites that changed since. A list that was read for
     * this a moment ago, or still is, is that list: starting over would only make the user wait longer.
     */
    fun open() {
        aheadJob?.cancel()
        onScreen.value = true
        val ready = isReadAhead(_categoryFilter.value)
        lists.open(_categoryFilter.value, _query.value)
        if (ready) return
        // The rows can be those of a list read ahead for the other guide, which began at another half hour.
        if (cachedWindow != _state.value.let { it.windowStart to it.windowEnd }) cachedWindow = null
        visit = null
        load(checkFullCount = true)
    }

    /** The guide left the screen, also when the player covers it. Its list stays, for when it comes back. */
    fun close() {
        onScreen.value = false
    }

    private var visit: GuideVisit? = null

    private suspend fun runLoad(ahead: GuideReadAhead?, checkFullCount: Boolean) = coroutineScope {
        val loadStartedAt = android.os.SystemClock.elapsedRealtime()
        // Show the spinner only on the FIRST load. The EpgViewModel is shared, so on re-entry the guide
        // is already populated — keep the existing list on screen and refresh it silently, so opening the
        // Guide menu is instant instead of flashing a spinner and re-rendering from scratch every time.
        if (_state.value.channels.isEmpty()) _state.value = _state.value.copy(loading = true, message = null)
        val pid = currentProfileId()
        if (pid == null) {
            lists.put(EpgUiState(
                loading = false,
                message = EpgMessage.CreateProfile,
                hasEpgSources = epgSourceStore.getAll().isNotEmpty(),
            ), ahead)
            return@coroutineScope
        }
        val playlistIds = activeSourceIds(settings, sourceDao, pid, MediaType.LIVE)
        val epgIds = epgSourceStore.getAll().map { it.id }
        // Channels come from the playlists; guide data is matched from BOTH the playlists' own EPG
        // (kept for compatibility) and the standalone EPG sources — by epgChannelId across all ids.
        val ids = playlistIds + epgIds

        if (playlistIds.isEmpty()) {
            lists.put(EpgUiState(loading = false, message = EpgMessage.AddPlaylist), ahead)
            return@coroutineScope
        }
        val writeToken = writeTracker.beginLoad(
            forceFullCount = checkFullCount,
            windowOrSourceReset = cachedWindow == null || loadedSourceIds != ids || lastStored < 0,
        )
        // Only walk every stored programme on first load, source change, or after a sync/prune/match.
        // Filter, sort and search loads use the O(1) newest programme id instead.
        val dataCheck = async {
            checkGuideDataStamp(
                needFullCount = writeToken.needFullCount,
                lastStored = lastStored,
                lastNewestId = lastNewestId,
                lastHasProgrammes = lastHasProgrammes,
                countForSources = { epgDao.countForSources(ids) },
                newestProgrammeId = { epgDao.newestProgrammeId() },
                hasProgrammes = { epgDao.hasProgrammes(ids) },
            )
        }

        val now = System.currentTimeMillis()
        val nowAligned = now - (now % HALF_HOUR_MS) // align to the half hour
        // Two recent hours, so the "now" marker has programmes on its left. What was on before that is Watch back's.
        val windowStart = nowAligned - GUIDE_VISIBLE_PAST_MS
        // How far the grid can scroll forward is the SAME value that decides how much is stored.
        // Storing a week and only letting the user reach tomorrow would be half a feature — and the
        // 48-hour horizon this replaced is the reason the guide appeared to "run dry" at all.
        val windowEnd = nowAligned + settings.guideDaysToKeep.first() * DAY_MS

        // Respect customizations: hidden channels stay out of the guide, renames show.
        val cust = customize.observeVisible(pid, MediaType.LIVE).flowOn(Dispatchers.Default).first()
        val q = _query.value.trim()
        val showEmpty = settings.guideShowEmpty.first()
        val favoriteIds = favoriteDao.observeFavoriteIds(pid, MediaType.LIVE).first().toSet()
        // "Catch-up first" was an order once; those channels have a page of their own now.
        val sortGuideMode = settings.sortGuide.first().let { if (it == SettingsRepository.GuideSort.CATCHUP) SettingsRepository.GuideSort.PROVIDER else it }
        // Hidden categories keep their channels out of the guide too (parity with Live TV), and a
        // filter pointing at a now-hidden category falls back to "All" instead of an empty grid.
        val isKidsProfile = profileDao.getById(pid)?.isKids == true
        val hiddenCatIds = if (cust.hiddenCategories.isEmpty() && !isKidsProfile) {
            emptySet()
        } else {
            tv.own.owntv.core.content.AdultCategoryClassifier.hiddenCategoryIds(
                categoryDao.observe(ids, MediaType.LIVE).first(),
                cust.hiddenCategories,
                isKidsProfile,
            )
        }
        val filter = if (ahead != null) ahead.category else _categoryFilter.value
        val visit = listOf(pid, playlistIds, filter, sortGuideMode).let { list ->
            this@EpgViewModel.visit?.takeIf { it.list == list } ?: GuideVisit(list, favoriteIds).also { this@EpgViewModel.visit = it }
        }
        // A provider folder keeps out the channels the user moved from it into a custom category.
        val folderKey = (filter as? tv.own.owntv.core.live.LiveKey.Folder)
            ?.let { categoryDao.getById(it.id) }?.let(CustomizeKeys::category)

        val queries = object : GuideChannelQueries {
            override suspend fun allForGuide(playlistIds: List<Long>, nameKey: String, limit: Int) =
                channelDao.channelsForGuide(playlistIds, nameKey, limit)
            override suspend fun allWithGuide(sourceIds: List<Long>, nameKey: String, limit: Int) =
                channelDao.channelsWithGuide(sourceIds, nameKey, limit)
            override suspend fun folder(categoryId: Long, folderKey: String, alpha: Boolean, limit: Int) =
                channelDao.snapshotByCategoryManual(categoryId, pid, folderKey, alpha, limit)
            override suspend fun custom(
                customId: String,
                playlistIds: List<Long>,
                folders: List<Long>,
                sort: SettingsRepository.SortMode,
                limit: Int,
            ) = customCategoryDao.listChannels(pid, customId, playlistIds, folders, sort, limit)
            override suspend fun customMemberIds(customId: String, folders: List<Long>): Set<Long> =
                customCategoryDao.allItemIds(pid, MediaType.LIVE, customId, folders)
            override suspend fun favorites(playlistIds: List<Long>, limit: Int) =
                channelDao.snapshotFavoritesManual(pid, tv.own.owntv.core.database.entity.ContentOrderEntity.FAV_CONTEXT, playlistIds, limit)
            override suspend fun historyIds(): Set<Long> =
                historyDao.getForProfileType(pid, MediaType.LIVE).mapTo(HashSet()) { it.itemId }
            override suspend fun catchup(playlistIds: List<Long>, limit: Int) =
                channelDao.snapshotCatchup(playlistIds, limit)
            override suspend fun channelsByIds(ids: List<Long>) =
                customCategoryDao.channelsByIds(ids)
            override suspend fun epgIdsWithProgrammes(epgIds: List<String>) =
                epgDao.epgIdsWithProgrammes(epgIds)
            override suspend fun hasOtherSourceProgrammes(): Boolean {
                val activeSet = ids.toHashSet()
                val otherSources = sourceDao.allSourceIds().filter { it !in activeSet }
                return otherSources.isNotEmpty() && epgDao.hasProgrammes(otherSources)
            }
            override suspend fun findByRemoteIds(playlistIds: List<Long>, remoteIds: List<String>) =
                channelDao.findByRemoteIds(playlistIds, remoteIds)
        }

        val result = readGuideChannels(
            queries = queries,
            playlistIds = playlistIds,
            sourceIds = ids,
            filter = filter,
            folderKey = folderKey,
            query = q,
            showEmpty = showEmpty,
            sortMode = sortGuideMode,
            cust = cust,
            hiddenCatIds = hiddenCatIds,
            favoriteIds = favoriteIds,
            visit = visit,
            maxChannels = MAX_CHANNELS,
            queryChunk = QUERY_CHUNK,
        )
        val channels = result.channels
        val stamp = dataCheck.await()
        val hasStored = if (channels.isNotEmpty() || stamp.fullCount != null || stamp.changed || !lastHasProgrammes) {
            stamp.hasProgrammes
        } else {
            epgDao.hasProgrammes(ids)
        }

        val writeGenChanged = writeTracker.finishLoad(writeToken, fullCountChecked = stamp.fullCount != null)
        // Only clear cached rows when the window, sources, stored data or write generation changed —
        // a sort / filter / category change keeps the same window and reuses cached rows.
        val windowChanged = cachedWindow != (windowStart to windowEnd) || loadedSourceIds != ids || stamp.changed || writeGenChanged
        val rebuildReason = when {
            !windowChanged -> "cache-reused"
            cachedWindow == null -> "first-load"
            cachedWindow != (windowStart to windowEnd) -> "window-moved"
            loadedSourceIds != ids -> "sources-changed"
            else -> "stored-count-changed"
        }
        loadedSourceIds = ids
        lastNewestId = stamp.newestId
        lastHasProgrammes = hasStored
        if (stamp.fullCount != null) {
            lastStored = stamp.fullCount
        } else if (stamp.changed) {
            lastStored = -1
        }
        if (windowChanged) {
            cachedWindow = windowStart to windowEnd
            clearRows()
            _cacheRevision.value++
        }

        val hasEpg = epgIds.isNotEmpty()
        // A guide that synced its channels but no programmes: none of its channel ids are the playlist's,
        // so the sync kept nothing. That is a mismatch Auto-match can fix (its candidates are these same
        // guide channels), not an empty guide; a first sync still running has nothing stored yet either,
        // and the sync pill already says so.
        val unmatchedGuide = !hasStored && hasEpg && epgActivity.active.value.isEmpty() &&
            epgDao.guideChannelNames(1).isNotEmpty()
        val message = when {
            !hasStored && !unmatchedGuide -> null // handled by the "No EPG added" prompt (hasEpgSources=false)
            channels.isEmpty() && q.isNotBlank() -> EpgMessage.NoChannelsForQuery(q)
            channels.isEmpty() && filter == tv.own.owntv.core.live.LiveKey.Favorites && favoriteIds.isEmpty() -> EpgMessage.NoFavourites
            channels.isEmpty() && filter != null && filter != tv.own.owntv.core.live.LiveKey.All -> {
                // Only when this group came out empty, test whether ANY channel of the same playlists has a guide.
                // q is blank here (handled by the branch above), so it passes the unfiltered key "".
                val hasAny = result.hasAnyInGuide ?: if (showEmpty) {
                    channelDao.channelsForGuide(playlistIds, q, 1).isNotEmpty()
                } else {
                    channelDao.channelsWithGuide(ids, q, 1).isNotEmpty()
                }
                if (hasAny) EpgMessage.EmptyGroup else EpgMessage.MismatchedIds
            }
            channels.isEmpty() -> EpgMessage.MismatchedIds
            else -> null
        }
        lists.put(EpgUiState(
            channels = channels, category = filter, query = q, windowStart = windowStart, windowEnd = windowEnd, now = now,
            loading = false, message = message, hasEpgSources = hasEpg,
        ), ahead)

        val rawChannels = result.rawChannels
        val stored = stamp.fullCount ?: -1
        tv.own.owntv.core.CorePerf.log {
            "guide_load channels=${channels.size} rawChannels=${rawChannels.size} " +
                "stored=$stored sources=${ids.size} " +
                "rebuilt=$windowChanged reason=$rebuildReason cachedRows=${cachedRowCount()} " +
                "totalMs=${android.os.SystemClock.elapsedRealtime() - loadStartedAt}"
        }
    }

    /** Guide channels for the manual "Match EPG" picker, ranked so ones resembling [channelName]
     *  come first. The candidate set is core's and is filtered by no source — see [GuideCandidates]. */
    suspend fun availableEpgChannels(channelName: String, query: String): List<GuideCandidate> {
        currentProfileId() ?: return emptyList()
        return guideCandidates.forPicker(channelName, query)
    }

    private suspend fun currentProfileId(): Long? {
        val preferred = settings.activeProfileId.first()
        return if (preferred >= 0) profileDao.resolveExistingProfileId(preferred) else null
    }

    companion object {
        // A sync writes the guide in batches, so every batch is reported. This must be longer than
        // the gap between two batch writes, or it coalesces nothing and the grid reloads per batch —
        // which is exactly what it used to do. Measured on a real television:
        // batches land 2.3-6.1 s apart, and 1,500 ms never once coalesced them. 10 s clears the
        // longest observed gap with room to spare; a background refresh showing up ten seconds after
        // it settles is not something anyone is waiting on.
        private const val GUIDE_DATA_SETTLE_MS = 10_000L
        // How long the channel list stays after the guide was left: a look at another page and back is instant.
        private const val KEEP_LIST_MS = 5L * 60 * 1000
        // The stored programmes are counted for changes this long after the guide opened, when its list is there.
        private const val GUIDE_COUNT_START_MS = 3_000L
        private const val HALF_HOUR_MS = 30L * 60 * 1000
        private const val GUIDE_VISIBLE_PAST_MS = 2L * 60 * 60 * 1000
        // How many guide rows and programmes to keep read. A screen shows ~8 rows; the row cap handles
        // sparse channels and the programme cap prevents 7-day catch-up channels from holding 100k+ rows.
        private const val MAX_CACHED_ROWS = 240
        private const val MAX_CACHED_PROGRAMMES = 25_000
        private const val LOW_MEM_CACHED_PROGRAMMES = 12_000
        private const val MAX_FULL_PROGRAMMES = 64
        // Rows read ahead in the direction of travel, plus a small buffer behind for quick reversals.
        private const val PREFETCH_AHEAD = 8
        private const val LOW_MEM_PREFETCH_AHEAD = 5
        private const val PREFETCH_BEHIND = 2
        private const val DAY_MS = 24L * 60 * 60 * 1000
        // Generous safety bound only (rows load lazily, so this is about the channel list itself).
        private const val MAX_CHANNELS = 20_000
        // How long the Guide may wait for the complete category rail when restoring its remembered
        // list. Past it the Guide opens on All rather than hold its first load, which on a large
        // playlist would look like a blank screen.
        private const val GUIDE_RAIL_WAIT_MS = 2_000L
        // Cap the candidate set the bulk matcher scans against (keeps the O(channels×candidates) scan bounded).
        // Bound values sent to a single `IN (...)`. SQLite's parameter ceiling is 999 on older
        // Android; core chunks its own bulk lookups at the same size.
        private const val QUERY_CHUNK = 500
    }
}

/**
 * The [count] channels below the one with [id], which was at [index] when its row was drawn. The list can be another
 * one by now, and only then it is searched.
 */
internal fun channelsAfter(channels: List<ChannelEntity>, id: Long, index: Int, count: Int): List<ChannelEntity> {
    val at = if (channels.getOrNull(index)?.id == id) index else channels.indexOfFirst { it.id == id }
    if (at < 0) return emptyList()
    return channels.subList(at + 1, (at + 1 + count).coerceAtMost(channels.size))
}

/**
 * Neighbours of channel [id] around [index], leading with [ahead] rows in the direction of travel
 * ([movingUp]) followed by [behind] rows on the opposite side so quick scroll reversals hit cache.
 */
internal fun channelsInDirection(
    channels: List<ChannelEntity>,
    id: Long,
    index: Int,
    movingUp: Boolean,
    ahead: Int,
    behind: Int,
): List<ChannelEntity> {
    val at = if (channels.getOrNull(index)?.id == id) index else channels.indexOfFirst { it.id == id }
    if (at < 0) return emptyList()
    val out = ArrayList<ChannelEntity>(ahead + behind)
    if (movingUp) {
        val upStart = (at - ahead).coerceAtLeast(0)
        for (i in at - 1 downTo upStart) out.add(channels[i])
        val downEnd = (at + 1 + behind).coerceAtMost(channels.size)
        for (i in at + 1 until downEnd) out.add(channels[i])
    } else {
        val downEnd = (at + 1 + ahead).coerceAtMost(channels.size)
        for (i in at + 1 until downEnd) out.add(channels[i])
        val upStart = (at - behind).coerceAtLeast(0)
        for (i in at - 1 downTo upStart) out.add(channels[i])
    }
    return out
}

/** The [channels] whose own guide id is among those [stored] says have programmes. It is asked in parts, see [GUIDE_ID_CHUNK]. */
internal suspend fun channelsWithProgrammes(channels: List<ChannelEntity>, stored: suspend (List<String>) -> List<String>): List<ChannelEntity> {
    fun idOf(channel: ChannelEntity) = channel.epgChannelId?.trim()?.lowercase().orEmpty()
    val ids = channels.map(::idOf).filter { it.isNotEmpty() }.distinct()
    val known = ids.chunked(GUIDE_ID_CHUNK).flatMapTo(HashSet()) { stored(it) }
    return channels.filter { idOf(it) in known }
}

/** SQLite on older Android takes at most 999 bound values in one statement. */
private const val GUIDE_ID_CHUNK = 500

/** The fields of a recording that the guide grid and programme menu depend on (never bytes or timestamps). */
internal data class RecordingMark(
    val id: Long,
    val channelId: Long,
    val programmeStartMs: Long,
    val status: tv.own.owntv.core.model.RecordingStatus,
)

internal fun recordingMarksOf(rows: List<tv.own.owntv.core.database.entity.RecordingEntity>): List<RecordingMark> =
    rows.map { RecordingMark(it.id, it.channelId, it.programmeStartMs, it.status) }

internal fun recordingStartsByChannel(marks: List<RecordingMark>): Map<Long, Set<Long>> {
    if (marks.isEmpty()) return emptyMap()
    val map = HashMap<Long, MutableSet<Long>>()
    for (m in marks) {
        if (m.status != tv.own.owntv.core.model.RecordingStatus.CANCELLED) {
            map.getOrPut(m.channelId) { HashSet() }.add(m.programmeStartMs)
        }
    }
    return map
}

/**
 * The standing series rule of profile [profileId] for [channelId] and [title], by core's folded title key. The
 * profile is asked for because [rules] can still be those of the one before, and Stop series would end that one's.
 */
internal fun seriesRuleIn(
    rules: List<tv.own.owntv.core.database.entity.RecordingRuleEntity>,
    channelId: Long,
    title: String,
): tv.own.owntv.core.database.entity.RecordingRuleEntity? {
    if (rules.isEmpty()) return null
    val key = tv.own.owntv.core.recording.RecordingRuleMatcher.fold(title)
    return rules.firstOrNull { it.profileId == profileId && it.channelId == channelId && it.titleKey == key }
}
    profileId: Long?,
