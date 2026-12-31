@file:OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class) // debounce, flatMapLatest

package tv.own.owntv.features.epg

import tv.own.owntv.core.content.allItemIds
import tv.own.owntv.core.content.listChannels
import tv.own.owntv.core.content.providerOrder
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
import kotlinx.coroutines.withContext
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
import tv.own.owntv.features.profiles.keptForProfile
import tv.own.owntv.core.parser.XtreamClient
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.nameKeyOf
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.network.ConnectivityObserver
import tv.own.owntv.core.player.MemoryAlarm
import tv.own.owntv.core.player.MemoryPressure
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
        _state.value = EpgUiState()
        if (reading && onScreen.value) load()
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

    /** Recordings, reminders and favorites stay for a guide that opens again, but not past a profile switch. */
    private val keptHere = keptForProfile(settings.activeProfileId)

    /**
     * This profile's recordings, so a programme cell knows whether it is already spoken for.
     *
     * The whole list rather than a per-programme lookup: the guide draws hundreds of cells and a
     * query each would be hundreds of queries. There are never many recordings.
     */
    val recordingRows: StateFlow<List<tv.own.owntv.core.database.entity.RecordingEntity>> =
        settings.activeProfileId
            .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else recordings.observe(pid) }
            .stateIn(viewModelScope, keptHere, emptyList())

    /**
     * Recording identity and status only, distinct, so byte-count ticks while a recording runs do not
     * recompose the guide grid or the programme menu.
     */
    internal val recordingMarks: StateFlow<List<RecordingMark>> = recordingRows
        .map(::recordingMarksOf)
        .distinctUntilChanged()
        .stateIn(viewModelScope, keptHere, emptyList())

    /** Per-channel programme start times with a non-cancelled recording, kept steady across byte ticks. */
    val recordingsByChannel: StateFlow<Map<Long, Set<Long>>> = recordingMarks
        .map(::recordingStartsByChannel)
        .distinctUntilChanged()
        .stateIn(viewModelScope, keptHere, emptyMap())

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
    private val rowCache = object : LinkedHashMap<String, List<EpgProgrammeEntity>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<EpgProgrammeEntity>>?) =
            size > MAX_CACHED_ROWS
    }

    /** How often [rowCache] was emptied. What was being read before that can be the old guide, so it is not kept. */
    private var timesCleared = 0

    private fun cacheKey(channel: ChannelEntity, shift: Int) = "${channel.id}|$shift|${currentEpgMatch(channel) ?: channel.epgChannelId.orEmpty()}"

    private fun cachedRow(key: String): List<EpgProgrammeEntity>? = synchronized(rowCache) { rowCache[key] }

    private fun putRow(key: String, rows: List<EpgProgrammeEntity>) {
        synchronized(rowCache) { rowCache[key] = rows }
    }

    init {
        // The rows on screen have theirs, the others are read again when they come. By far the most of what the guide holds.
        viewModelScope.launch {
            MemoryAlarm.raised.collect { if (it == MemoryPressure.CRITICAL) synchronized(rowCache) { rowCache.clear() } }
        }
    }

    private fun clearRows() {
        timesCleared++
        synchronized(rowCache) { rowCache.clear() }
    }

    /** Reads one row of the grid, and keeps it. */
    private suspend fun readRow(key: String, channel: ChannelEntity): List<EpgProgrammeEntity> {
        val clearedBefore = timesCleared
        val s = _state.value
        // The read itself — window, shift and all — is core's; only what to keep is this screen's.
        val list = guideReader.row(channel, custom.value, epgOffset.value, s.windowStart, s.windowEnd)
        // An empty answer is not kept: while many rows load at once the provider fallback can still be
        // on its way, and a cached empty row stayed blank until something else re-read it.
        if (list.isNotEmpty() && clearedBefore == timesCleared) putRow(key, list)
        return list
    }

    /**
     * Reads the rows of [channels] from what is stored, for a guide that is about to open. No provider is asked, as the
     * user may not open it at all: a row that has to be completed by one is left to [readRow].
     */
    private suspend fun readStoredRows(channels: List<ChannelEntity>, windowStart: Long, windowEnd: Long) {
        val clearedBefore = timesCleared
        val keys = channels.associate { it.id to cacheKey(it, shiftFor(it)) }
        val rows = guideReader.slice(channels, custom.value, epgOffset.value, windowStart, windowEnd)
        if (clearedBefore != timesCleared) return
        val now = System.currentTimeMillis()
        for ((id, programmes) in rows) if (reachesNow(programmes, now)) putRow(keys.getValue(id), programmes)
    }

    private fun cachedRowCount(): Int = synchronized(rowCache) { rowCache.size }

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

    /** The load in flight, so the next one can cancel it instead of racing it. */
    private var loadJob: kotlinx.coroutines.Job? = null
    private val loadMutex = kotlinx.coroutines.sync.Mutex()

    private fun cancelLoad() {
        loadJob?.cancel()
        lists.drop()
    }

    private val listKeeper = GuideListKeeper(viewModelScope, KEEP_LIST_MS) { if (!onScreen.value) letGo() }

    /** Something changed off screen that the list does not show yet. */
    private var outdated = false

    @Volatile private var loadedSourceIds: List<Long> = emptyList()
    // The window the cached rows belong to. A sort / filter / category change keeps the same window,
    // so the rows stay valid and nothing is re-read.
    @Volatile private var cachedWindow: Pair<Long, Long>? = null
    /** What the stored guide looked like when the cached rows were read; anything else means they are read again. */
    private var lastStored = -1 // how many programmes
    private var lastNewest: Long? = null // the newest of them
    private var lastWrites = 0 // [guideWrites] then
    /** Goes up with everything a guide sync reports, its end included. A sync can change programmes without their number changing. */
    var guideWrites = 0
        private set
    /** The programmes are to be counted by the next load. That walks all of them, so another group, order or search does not. */
    private var countDue = true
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
        val key = cacheKey(channel, shiftFor(channel))
        cachedRow(key)?.let { return it }
        val list = readRow(key, channel)
        prefetchAround(channel, index, movingUp)
        return list
    }

    /**
     * Warm the rows around the one that was asked for ([rowsToReadAhead]), so flinging the grid does not draw blanks.
     *
     * One job at a time, and the newest wins: rows come into view one after another, so each request
     * cancels the previous run rather than adding to it. That is what keeps this a prefetch and not
     * a storm of queries: they are small indexed reads, one after the other.
     */
    private fun prefetchAround(channel: ChannelEntity, index: Int, movingUp: Boolean) {
        val next = rowsToReadAhead(_state.value.channels, channel.id, index, movingUp)
        if (next.isEmpty()) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            for (neighbour in next) {
                val key = cacheKey(neighbour, shiftFor(neighbour))
                if (cachedRow(key) == null) readRow(key, neighbour)
            }
        }
    }

    /** One channel's programmes from [dayStart] for a day, whole — synopsis and details — for the
     *  Program details page. Not cached: the page reads one day at a time, on demand. */
    suspend fun dayProgrammes(channel: ChannelEntity, dayStart: Long, dayEnd: Long = dayStart + DAY_MS): List<EpgProgrammeEntity> =
        guideReader.row(channel, custom.value, epgOffset.value, dayStart, dayEnd, withText = true)

    /** [dayProgrammes] for a page that may open next. Null when the provider would be asked: an open menu is no reason to. */
    suspend fun storedDay(channel: ChannelEntity, dayStart: Long, dayEnd: Long): List<EpgProgrammeEntity>? = try {
        // It is only asked when what is stored ends before now.
        val isStored = storedProgrammes(channel, maxOf(dayStart, System.currentTimeMillis()), dayEnd).isNotEmpty()
        if (isStored) dayProgrammes(channel, dayStart, dayEnd) else null
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null // The page reads it itself, and says so when that fails.
    }

    /** What the stored guide has of one channel between two moments, without the synopses. The provider is not asked. */
    suspend fun storedProgrammes(channel: ChannelEntity, from: Long, to: Long): List<EpgProgrammeEntity> =
        guideReader.slice(listOf(channel), custom.value, epgOffset.value, from, to)[channel.id].orEmpty()

    /** Whether [channel] has a guide of its own to ask the provider for. */
    fun hasGuideId(channel: ChannelEntity): Boolean = !(custom.value.epgMatchResolver.epgIdFor(channel) ?: channel.epgChannelId).isNullOrBlank()

    /** The whole programme — synopsis and details — for the programme block (the grid load drops both). */
    suspend fun programmeFull(programmeId: Long): EpgProgrammeEntity? =
        runCatching { epgDao.programmeById(programmeId) }.getOrNull()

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
            .onEach { if (onScreen.value) load() }
            .launchIn(viewModelScope)
        // Reload the guide when its own sort, or (for the LIVE_TV mode) the Live sort, changes.
        // drop(1): the screen triggers the initial load itself.
        settings.sortGuide
            .distinctUntilChanged()
            .drop(1)
            .onEach { readAnew() }
            .launchIn(viewModelScope)
        settings.guideShowEmpty
            .distinctUntilChanged()
            .drop(1)
            .onEach { readAnew() }
            .launchIn(viewModelScope)
        // Reload when the category filter changes (#8).
        _categoryFilter
            .drop(1)
            .distinctUntilChanged()
            .onEach { if (onScreen.value) load() }
            .launchIn(viewModelScope)
        // Reload the guide when the active-playlist filter (Settings "Default" / Browse picker) changes,
        // so the grid narrows to the chosen playlist's channels (or back to all). drop(1): initial load
        // is triggered by the screen.
        settings.defaultSourceId
            .distinctUntilChanged()
            .drop(1)
            .onEach { readAnew() }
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
            .onEach { countDue = true; load() }
            .launchIn(viewModelScope)
        epgActivity.active
            .onEach { outdated = true; guideWrites++ }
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
        if (onScreen.value) return load()
        outdated = true
        if (_state.value.channels.isEmpty()) _state.value = EpgUiState()
    }

    private fun matchesChanged() {
        countDue = true
        if (onScreen.value) load() else outdated = true
    }

    /** Another list from here on. Off screen the old one goes, or the guide would open on it for a moment. */
    private fun readAnew() {
        if (onScreen.value) load() else letGo()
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
        .stateIn(viewModelScope, keptHere, emptySet())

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
            .stateIn(viewModelScope, keptHere, emptyList())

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
    private fun load(ahead: GuideReadAhead? = null) {
        if (ahead != null) lists.startAhead(ahead) else lists.drop()
        outdated = false
        val previous = loadJob
        loadJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            loadMutex.withLock { runLoad(ahead) }
            ahead?.readAt = android.os.SystemClock.elapsedRealtime()
        }
    }

    /**
     * The user is about to open the guide: reads the list of [category] for it, unless a fresh read-ahead already
     * covers it. The category is only read here. It is placed when the guide opens, as the user can still go elsewhere.
     *
     * Then the rows of the first screen and as many below it, so that the guide does not open with empty ones. Those stop
     * with the caller, when the focus goes on. A list that is being read does not: the guide that opens now waits for it.
     */
    suspend fun readAhead(category: suspend () -> tv.own.owntv.core.live.LiveKey?) {
        if (onScreen.value) return
        listKeeper.startOver()
        val profile = followed
        val key = category().takeUnless { it == tv.own.owntv.core.live.LiveKey.All }
        if (onScreen.value || (profile != null && profile != followed)) return
        if (outdated || !isReadAhead(key)) {
            visit = null
            countDue = true
            load(GuideReadAhead(_query.value, key))
        }
        loadJob?.join()
        // None when the guide has opened meanwhile: its rows read themselves.
        val list = lists.ahead?.takeIf { it.category == key }?.list ?: return
        val missing = list.channels.take(2 * ROWS_AHEAD).filter { cachedProgrammes(it) == null }
        for (rows in missing.chunked(ROWS_AHEAD)) {
            if (!onScreen.value) readStoredRows(rows, list.windowStart, list.windowEnd)
        }
    }

    private fun isReadAhead(category: tv.own.owntv.core.live.LiveKey?): Boolean =
        !outdated && lists.ahead?.serves(category, _query.value, android.os.SystemClock.elapsedRealtime()) == true

    /**
     * The guide comes on screen: its list may take up the favourites that changed since. A list that was read for
     * this a moment ago, or still is, is that list: starting over would only make the user wait longer.
     */
    fun open() {
        onScreen.value = true
        val ready = isReadAhead(_categoryFilter.value)
        lists.open(_categoryFilter.value, _query.value)
        if (ready) return
        // The rows can be those of a list read ahead for the other guide, which began at another half hour.
        if (cachedWindow != _state.value.let { it.windowStart to it.windowEnd }) cachedWindow = null
        visit = null
        countDue = true
        load()
    }

    /** The guide left the screen, also when the player covers it. Its list stays, for when it comes back. */
    fun close() {
        onScreen.value = false
    }

    private var visit: GuideVisit? = null

    private suspend fun runLoad(ahead: GuideReadAhead?) = coroutineScope {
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
        // Beside the channels and not after them: the count walks every stored programme, and the list waits for it.
        val writes = guideWrites
        val guideThere = async {
            val newest = epgDao.newestProgrammeId()
            val same = !countDue && writes == lastWrites && newest == lastNewest && loadedSourceIds == ids
            newest to if (same) lastStored else epgDao.countForSources(ids)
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
        val favoriteIds = favoriteDao.observeFavoriteIds(pid, MediaType.LIVE).map { it.toSet() }.flowOn(Dispatchers.Default).first()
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

        var rawChannels = emptyList<ChannelEntity>()
        // The reading of long lists, the filter for hidden channels, renames, manual EPG matches and the sort run off
        // the main thread (#3/#5) so a 50k-channel playlist never freezes the UI building the guide list.
        val channels = withContext(Dispatchers.Default) {
            val memberIds: Set<Long>? = when (filter) {
                is tv.own.owntv.core.live.LiveKey.Custom -> if (filter.id in cust.sealedCategories) emptySet() else customCategoryDao.allItemIds(pid, MediaType.LIVE, filter.id, cust.foldersOf(filter.id))
                tv.own.owntv.core.live.LiveKey.Favorites -> visit.listed(favoriteIds)
                tv.own.owntv.core.live.LiveKey.History ->
                    historyDao.getForProfileType(pid, MediaType.LIVE).mapTo(HashSet()) { it.itemId }
                else -> null
            }
            val nameKey = nameKeyOf(q)
            rawChannels = guideChannelsOf(
                filter, memberIds, MAX_CHANNELS,
                all = {
                    if (showEmpty) channelDao.channelsForGuide(playlistIds, nameKey, MAX_CHANNELS)
                    else channelDao.channelsWithGuide(ids, nameKey, MAX_CHANNELS)
                },
                inFolder = { channelDao.guideChannelsInFolder(it, if (showEmpty) playlistIds else ids, nameKey, showEmpty, MAX_CHANNELS) },
                byIds = { channelDao.guideChannelsByIds(it, if (showEmpty) playlistIds else ids, nameKey, showEmpty) },
                firstOfGroup = {
                    when (filter) {
                        is tv.own.owntv.core.live.LiveKey.Folder -> channelDao.snapshotByCategoryManual(filter.id, pid, folderKey.orEmpty(), false, MAX_CHANNELS).map { it.id }
                        is tv.own.owntv.core.live.LiveKey.Custom -> customCategoryDao.listChannels(
                            pid, filter.id, playlistIds, cust.foldersOf(filter.id), SettingsRepository.SortMode.PLAYLIST, MAX_CHANNELS,
                        ).map { it.id }
                        tv.own.owntv.core.live.LiveKey.Catchup -> channelDao.snapshotCatchup(playlistIds, MAX_CHANNELS).map { it.id }
                        else -> memberIds.orEmpty().toList()
                    }
                },
            )
            // Provider and A–Z are Live TV's own lists: in a folder, a custom category or Favourites the guide
            // takes the order the Live TV queries give, moved channels in their place; elsewhere, All included,
            // the playlist's order or plain A–Z.
            val alphaSort = sortGuideMode == SettingsRepository.GuideSort.ALPHA
            val liveTvSort = alphaSort || sortGuideMode == SettingsRepository.GuideSort.PROVIDER || sortGuideMode == SettingsRepository.GuideSort.LIVE_TV
            val liveOrder: Map<Long, Int>? = if (!liveTvSort) null else when (filter) {
                is tv.own.owntv.core.live.LiveKey.Folder -> folderKey?.let { channelDao.snapshotByCategoryManual(filter.id, pid, it, alphaSort, MAX_CHANNELS) }
                is tv.own.owntv.core.live.LiveKey.Custom -> customCategoryDao.listChannels(
                    pid, filter.id, playlistIds, cust.foldersOf(filter.id),
                    if (alphaSort) SettingsRepository.SortMode.ALPHA else SettingsRepository.SortMode.PLAYLIST, MAX_CHANNELS,
                )
                tv.own.owntv.core.live.LiveKey.Favorites ->
                    channelDao.snapshotFavoritesManual(pid, tv.own.owntv.core.database.entity.ContentOrderEntity.FAV_CONTEXT, playlistIds, MAX_CHANNELS)
                else -> null
            }?.withIndex()?.associate { (i, ch) -> ch.id to i }
                ?.let { if (filter == tv.own.owntv.core.live.LiveKey.Favorites) visit.keepPlaces(it) else it }
            // One rule for the channels that carry a guide id and for those a match brings in.
            val shown = { ch: ChannelEntity -> tv.own.owntv.core.live.isChannelVisible(ch, cust, hiddenCatIds, filter) }
            val auto = rawChannels
                .filter(shown)
                .map { ch -> cust.itemNames[CustomizeKeys.channel(ch)]?.let { ch.copy(name = it) } ?: ch }
            val matched = applyEpgMatches(auto, cust, playlistIds, q, shown).let { list ->
                when (filter) {
                    null, tv.own.owntv.core.live.LiveKey.All -> list
                    tv.own.owntv.core.live.LiveKey.Catchup -> list.filter { it.catchup }
                    is tv.own.owntv.core.live.LiveKey.Folder -> list.filter { ch ->
                        ch.categoryId == filter.id && (folderKey == null || cust.movedFromOrigin[CustomizeKeys.channel(ch)] != folderKey)
                    }
                    else -> list.filter { it.id in memberIds.orEmpty() }
                }
            }
            // The Order menu: Provider (also the old stored LIVE_TV value), A–Z,
            // Favourites first. That one only floats those channels to the top.
            val byAlpha = byNameIgnoringCase(if (alphaSort) matched else emptyList())
            val byProvider = providerOrder(playlistIds)
            val byLiveTv = liveOrder?.let { order -> compareBy<ChannelEntity> { order[it.id] ?: Int.MAX_VALUE }.then(if (alphaSort) byAlpha else byProvider) }
            when (sortGuideMode) {
                SettingsRepository.GuideSort.ALPHA -> matched.sortedWith(byLiveTv ?: byAlpha)
                SettingsRepository.GuideSort.PROVIDER -> matched.sortedWith(byLiveTv ?: byProvider)
                SettingsRepository.GuideSort.FAVORITES -> matched.sortedWith(compareByDescending<ChannelEntity> { it.id in visit.favourites }.then(byProvider))
                // LIVE_TV, the old default, and CATCHUP, which is gone, are the provider's order too (Channel number was the same thing).
                SettingsRepository.GuideSort.LIVE_TV, SettingsRepository.GuideSort.CATCHUP -> matched.sortedWith(byLiveTv ?: byProvider)
            }
        }
        val (newest, stored) = guideThere.await()

        // Only when the window, the sources or the stored guide changed are the cached rows of no use any more: a
        // sort / filter / category change keeps the same window and reuses them.
        val guideChanged = stored != lastStored || newest != lastNewest || writes != lastWrites
        val windowChanged = cachedWindow != (windowStart to windowEnd) || loadedSourceIds != ids || guideChanged
        // Logged so a trace shows which of the conditions fired.
        val rebuildReason = when {
            !windowChanged -> "cache-reused"
            cachedWindow == null -> "first-load"
            cachedWindow != (windowStart to windowEnd) -> "window-moved"
            loadedSourceIds != ids -> "sources-changed"
            else -> "stored-count-changed"
        }
        loadedSourceIds = ids
        lastStored = stored
        lastNewest = newest
        lastWrites = writes
        countDue = false
        if (windowChanged) {
            // Dropping the cached rows is the whole of it. There is no preload any more: the rows
            // on screen re-read themselves through the indexed per-channel query, which costs one
            // small query each instead of materialising the window. That is also why this is now
            // safe to run repeatedly during a sync — it is a map clear, not a 349,077-row read.
            cachedWindow = windowStart to windowEnd
            clearRows()
            _cacheRevision.value++
        }

        val hasEpg = epgIds.isNotEmpty()
        // A guide that synced its channels but no programmes: none of its channel ids are the playlist's,
        // so the sync kept nothing. That is a mismatch Auto-match can fix (its candidates are these same
        // guide channels), not an empty guide; a first sync still running has nothing stored yet either,
        // and the sync pill already says so.
        val unmatchedGuide = stored == 0 && hasEpg && epgActivity.active.value.isEmpty() &&
            epgDao.guideChannelNames(1).isNotEmpty()
        val message = when {
            stored == 0 && !unmatchedGuide -> null // handled by the "No EPG added" prompt (hasEpgSources=false)
            channels.isEmpty() && q.isNotBlank() -> EpgMessage.NoChannelsForQuery(q)
            channels.isEmpty() && filter == tv.own.owntv.core.live.LiveKey.Favorites && favoriteIds.isEmpty() -> EpgMessage.NoFavourites
            // The group has nothing. Whether other groups do is only asked then, and [q] is blank here.
            channels.isEmpty() && filter != null &&
                (if (showEmpty) channelDao.channelsForGuide(playlistIds, q, 1) else channelDao.channelsWithGuide(ids, q, 1)).isNotEmpty() -> EpgMessage.EmptyGroup
            channels.isEmpty() -> EpgMessage.MismatchedIds
            else -> null
        }
        // Leave `now` at its default: the grid uses its own clock, and a changing timestamp would re-emit an unchanged list.
        lists.put(EpgUiState(
            channels = channels, category = filter, query = q, windowStart = windowStart, windowEnd = windowEnd,
            loading = false, message = message, hasEpgSources = hasEpg,
        ), ahead)

        tv.own.owntv.core.CorePerf.log {
            "guide_load channels=${channels.size} rawChannels=${rawChannels.size} " +
                "stored=$stored sources=${ids.size} " +
                "rebuilt=$windowChanged reason=$rebuildReason cachedRows=${cachedRowCount()} " +
                "totalMs=${android.os.SystemClock.elapsedRealtime() - loadStartedAt}"
        }
    }

    /** Apply per-channel manual EPG overrides to the auto-matched guide list. */
    private suspend fun applyEpgMatches(
        auto: List<ChannelEntity>,
        cust: tv.own.owntv.core.customize.SectionCustomizations,
        playlistIds: List<Long>,
        query: String,
        shown: (ChannelEntity) -> Boolean,
    ): List<ChannelEntity> {
        val matches = cust.epgMatches
        if (matches.isEmpty()) return auto
        val resolver = cust.epgMatchResolver
        val byKey = auto.associateBy { CustomizeKeys.channel(it) }
        // Override the epg id of channels already in the list. Through the resolver, so a match made
        // before the playlist was deleted and re-added still applies under the channel's new key.
        val overridden = auto.map { ch -> resolver.epgIdFor(ch)?.let { ch.copy(epgChannelId = it) } ?: ch }.toMutableList()
        // Add matched channels that didn't auto-appear. Resolve them with ONE bulk query (all channels keyed
        // by their customize key) instead of two DB lookups per match — the old per-match resolveChannel was a
        // query-storm that dominated guide load time once a lot of channels had been smart-matched.
        val missingKeys = matches.keys.filter { it !in cust.hiddenItems && it !in byKey }
        if (missingKeys.isNotEmpty()) {
            // Resolve only the matched channels (their key's tail is the remoteId/Xtream stream id) in one
            // query, instead of loading the entire channel table — that table-load was seconds on big lists.
            // In batches: SQLite rejects a statement with more than 999 bound parameters on older
            // Android, and someone who has matched a thousand channels by hand would otherwise crash
            // the app on every guide load. Still one query per batch, not the two per match this
            // replaced.
            //
            // Grouped by the key's TAIL rather than the whole key: the stored key carries the source id
            // the match was made under, which is not the one the channel has after a re-import. Only an
            // unambiguous tail is used — two playlists carrying one provider id must not pick one.
            val remoteIds = missingKeys.mapNotNull { CustomizeKeys.tailOf(it).takeIf { r -> r.isNotEmpty() } }.distinct()
            val resolved = remoteIds.chunked(QUERY_CHUNK)
                .flatMap { channelDao.findByRemoteIds(playlistIds, it) }
                .groupBy { it.remoteId ?: it.name }
            for (key in missingKeys) {
                val epgId = matches[key] ?: continue
                val ch = resolved[CustomizeKeys.tailOf(key)]?.singleOrNull() ?: continue
                if (!shown(ch)) continue
                if (CustomizeKeys.channel(ch) in byKey) continue // already in the list, already overridden
                val name = cust.itemNames[key] ?: ch.name
                if (query.isNotBlank() && !name.contains(query, ignoreCase = true)) continue
                overridden.add(ch.copy(epgChannelId = epgId, name = name))
            }
        }
        return overridden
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
        // How many guide rows to keep read. A screen shows ~8; this is generous enough that scrolling
        // back does not re-read, and small enough that the grid's memory does not grow with the catalogue.
        // Not capped by programmes as well: with a week of guide that left some 40 rows on a small box, and
        // scrolling back drew empty rows.
        private const val MAX_CACHED_ROWS = 240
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

/** Rows read in one go before the guide opens. A screen has nine, or ten without the video. */
private const val ROWS_AHEAD = 12

/** Whether a stored row is all there is to show. The provider is asked for the rest of one that ends before [now]. */
internal fun reachesNow(programmes: List<EpgProgrammeEntity>, now: Long): Boolean = programmes.any { it.stopMs >= now }

/** Rows read ahead of the one that came into view. Roughly a screen's worth on a television. */
private const val PREFETCH_AHEAD = 10

/** Rows read on the other side as well while going down: those above are nearly always there already. */
private const val PREFETCH_ABOVE = 2

/**
 * The channels to read after the one with [id], which was at [index] when its row was drawn: the rows it is going to
 * first. The [PREFETCH_AHEAD] below are always among them, because [movingUp] is a guess: the first row of a new list,
 * or a row that asks again, can look like a step up. The list can be another one by now, and only then it is searched.
 */
internal fun rowsToReadAhead(channels: List<ChannelEntity>, id: Long, index: Int, movingUp: Boolean): List<ChannelEntity> {
    val at = if (channels.getOrNull(index)?.id == id) index else channels.indexOfFirst { it.id == id }
    if (at < 0) return emptyList()
    val below = channels.subList(at + 1, (at + 1 + PREFETCH_AHEAD).coerceAtMost(channels.size))
    val above = channels.subList((at - if (movingUp) PREFETCH_AHEAD else PREFETCH_ABOVE).coerceAtLeast(0), at).asReversed()
    return if (movingUp) above + below else below + above
}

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
    profileId: Long?,
    channelId: Long,
    title: String,
): tv.own.owntv.core.database.entity.RecordingRuleEntity? {
    if (rules.isEmpty()) return null
    val key = tv.own.owntv.core.recording.RecordingRuleMatcher.fold(title)
    return rules.firstOrNull { it.profileId == profileId && it.channelId == channelId && it.titleKey == key }
}
