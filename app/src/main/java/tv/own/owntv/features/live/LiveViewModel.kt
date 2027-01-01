@file:OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)

package tv.own.owntv.features.live

import tv.own.owntv.core.content.allItemIds
import tv.own.owntv.core.content.allItemKeys
import tv.own.owntv.core.content.listChannels
import tv.own.owntv.core.epg.displayLogoUrl
import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.paging.filter
import androidx.paging.map
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.features.customize.MoveTarget
import tv.own.owntv.core.customize.CategoryRestorePlan
import tv.own.owntv.core.customize.planCategoryRestore
import tv.own.owntv.core.customize.restoreCategoryToDefault
import tv.own.owntv.core.live.StreamGrant
import tv.own.owntv.core.recording.RecordingSchedule
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.sealsItemIn
import tv.own.owntv.core.categorylock.lockAwareCountsByContexts
import tv.own.owntv.core.categorylock.whileSealed
import tv.own.owntv.core.customize.CategoryMove
import tv.own.owntv.features.groups.GroupPreferencesStore
import tv.own.owntv.features.groups.GroupRailEditor
import tv.own.owntv.features.groups.arrangedRail
import tv.own.owntv.features.groups.keepGroupFoldsFor
import tv.own.owntv.features.groups.preferredLanding
import tv.own.owntv.features.profiles.keptForProfile
import tv.own.owntv.features.profiles.onProfileSwitch
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.ContentOrderDao
import tv.own.owntv.core.database.dao.CustomCategoryDao
import tv.own.owntv.core.database.dao.FavoriteDao
import tv.own.owntv.core.database.dao.HistoryDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.dao.resolveExistingProfileId
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.ContentOrderEntity
import tv.own.owntv.core.database.entity.FavoriteEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.database.entity.WatchHistoryEntity
import tv.own.owntv.core.launcher.LauncherIntegrationRepository
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.util.throttleLatest
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.core.parser.XtreamClient
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SourceOverrides
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.player.LiveExoWatchdog
import tv.own.owntv.player.LiveProgramme
import tv.own.owntv.player.OwnTVPlayer
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.core.live.LiveTimeshift
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.LiveBuiltIns
import tv.own.owntv.core.live.liveLandingKey
import tv.own.owntv.core.live.shownLiveBuiltIns
import tv.own.owntv.core.live.isChannelVisible
import tv.own.owntv.core.live.liveCountFlow
import tv.own.owntv.core.live.livePagingSource
import tv.own.owntv.core.live.serialize
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.live.LiveEpgReader
import tv.own.owntv.core.live.LiveArchiveUrls
import tv.own.owntv.core.live.CatchupContinue

class LiveViewModel(
    private val appContext: Context,
    private val channelDao: ChannelDao,
    private val categoryDao: CategoryDao,
    private val favoriteDao: FavoriteDao,
    private val historyDao: HistoryDao,
    private val userDataWriter: tv.own.owntv.core.backup.UserDataWriter,
    private val profileDao: ProfileDao,
    private val sourceDao: SourceDao,
    private val settings: SettingsRepository,
    private val xtreamClient: XtreamClient,
    private val customize: CustomizationStore,
    /** Favourite groups and the languages that go first in the group list. */
    private val groupPreferences: GroupPreferencesStore,
    private val launcherIntegrationRepository: LauncherIntegrationRepository,
    private val epgDao: tv.own.owntv.core.database.dao.EpgDao,
    /** Shared with the Guide: one now/next cache, so an invalidation reaches both screens. */
    private val epgReader: LiveEpgReader,
    val player: OwnTVPlayer,
    val previewEngine: tv.own.owntv.player.LivePreviewEngine,
    private val forceMpvStore: tv.own.owntv.core.player.ForceMpvStore,
    private val contentOrderDao: ContentOrderDao,
    private val customCategoryDao: CustomCategoryDao,
    private val streamUrlResolver: tv.own.owntv.core.stalker.StreamUrlResolver,
    private val guideMatches: tv.own.owntv.core.epg.GuideMatches,
    private val externalPlayerLauncher: tv.own.owntv.core.player.ExternalPlayerLauncher,
    private val recordings: tv.own.owntv.core.recording.RecordingManager,
    /** Keeps the preview pane off a one-stream playlist while a download is using it. */
    private val downloadWatchGuard: tv.own.owntv.core.download.DownloadWatchGuard,
    /** Home and the screensaver reach the tuner through these, in the same call that frees the engines. */
    private val engines: tv.own.owntv.player.PlaybackEngines,
    /** The other versions of a channel, for when it does not work. */
    liveSources: tv.own.owntv.features.sources.LiveSources,
) : ViewModel() {

    // --- "Record what I'm watching" --------------------------------------------------------------

    /**
     * The row opened for the channel currently being recorded off the player's own stream, or null.
     *
     * Held here rather than derived from the table because this recording belongs to *this* playing
     * stream: it ends when the stream does, and nothing in the database says which stream that was.
     */
    private val _playerRecording =
        MutableStateFlow<tv.own.owntv.core.database.entity.RecordingEntity?>(null)

    val playerRecording: StateFlow<tv.own.owntv.core.database.entity.RecordingEntity?> = _playerRecording

    /**
     * Start or stop recording the channel on screen, from its start time of *now*.
     *
     * **This fetches the channel itself rather than copying the open stream, and that is deliberate.**
     * The original design tapped mpv's `stream-record`, which costs no second connection — but that
     * copies bytes as they pass through mpv's stream layer, and an HLS channel never puts them there:
     * FFmpeg's `hls` demuxer opens each segment on its own. mpv accepted the instruction
     * (`Set property: stream-record="…" -> 1`) and wrote nothing, every time, on every HLS channel —
     * which on a normal IPTV playlist is all of them. Proven on the television's own mpv log.
     *
     * So it goes through the same engine as a scheduled recording, and inherits its behaviour: it
     * costs one of the playlist's connections, it **keeps running** when the channel is changed or the
     * player is left, and the Recordings screen can stop it. The connection is why
     * [RecordingManager.canRecordOn] is asked first — a refusal is a sentence, not a failed recording.
     */
    fun togglePlayerRecording(channel: ChannelEntity) {
        viewModelScope.launch {
            val open = _playerRecording.value
            if (open != null) {
                recordings.stop(open)
                _playerRecording.value = null
                return@launch
            }
            val pid = currentProfileId() ?: return@launch
            // The version that plays is the one that works, under the name of the channel the user chose.
            _playerRecording.value = startRecordingNow(playingVersionOf(channel), pid, nowNext.value?.now)
        }
    }

    /**
     * Record this channel from now, whether or not it is the one on screen.
     *
     * The guide's Record needs a programme to record, so a channel the provider publishes no guide
     * for cannot be recorded from there at all — and those are exactly the channels a user is most
     * likely to want kept. This is the same recording by another door: long-press the channel in the
     * list. With a programme on screen it ends when that programme does; with none it runs for
     * [RecordingSchedule.NO_GUIDE_RUNTIME_MINUTES] and is stopped from Downloads → Live TV.
     */
    fun recordNow(channel: ChannelEntity) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            // The programme is only known for the channel the guide pane is showing; from the list
            // this is a channel like any other, so its own now-programme is looked up here.
            startRecordingNow(channel, pid, epgReader.nowNext(channel, custom.value, epgOffset.value, withPast = false)?.now)
        }
    }

    /** Channels with a recording running right now, so their menu offers Stop instead of Record. */
    val recordingChannelIds: StateFlow<Set<Long>> = recordings.observeRunning()
        .map { rows -> rows.mapTo(HashSet()) { it.channelId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** What the remote's Record shortcut did, so it can say so. */
    sealed interface RecordToggle {
        data object Started : RecordToggle
        data object Stopped : RecordToggle
        /** The playlist has no connection to spare; [grant] says what holds them. */
        data class Refused(val grant: StreamGrant.Refused) : RecordToggle
        data object Failed : RecordToggle
    }

    /**
     * The remote's Record shortcut: stop this channel's recording if one runs, else record it from now
     * as [recordNow] does — but answering what happened, because a key press has no menu to show it.
     */
    suspend fun toggleRecordingNow(channel: ChannelEntity): RecordToggle {
        val running = recordings.observeRunning().first().filter { it.channelId == channel.id }
        if (running.isNotEmpty()) {
            running.forEach { row ->
                recordings.stop(row)
                if (_playerRecording.value?.id == row.id) _playerRecording.value = null
            }
            return RecordToggle.Stopped
        }
        (recordings.canRecordOn(channel.sourceId) as? StreamGrant.Refused)?.let { return RecordToggle.Refused(it) }
        val pid = currentProfileId() ?: return RecordToggle.Failed
        val programme = epgReader.nowNext(channel, custom.value, epgOffset.value, withPast = false)?.now
        return if (startRecordingNow(channel, pid, programme) != null) RecordToggle.Started else RecordToggle.Failed
    }

    /** Stop the running recording(s) of this channel, keeping what was captured. */
    fun stopRecordingOn(channel: ChannelEntity) {
        viewModelScope.launch {
            recordings.observeRunning().first().filter { it.channelId == channel.id }.forEach { row ->
                recordings.stop(row)
                if (_playerRecording.value?.id == row.id) _playerRecording.value = null
            }
        }
    }

    /** What already claims this channel's playlist over the window — the clash the dialog warns about. */
    suspend fun recordingClashes(channel: ChannelEntity, startMs: Long, stopMs: Long): List<tv.own.owntv.core.database.entity.RecordingEntity> {
        val window = RecordingSchedule.manualWindow(startMs, stopMs, System.currentTimeMillis()) ?: return emptyList()
        return recordings.clashesWith(channel.sourceId, window.first, window.last)
    }

    /** Record [channel] between two picked times (#2); [onScheduled] gets the start once it is saved. */
    fun scheduleRecording(channel: ChannelEntity, startMs: Long, stopMs: Long, onScheduled: (Long) -> Unit) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            recordings.scheduleManual(pid, channel, startMs, stopMs)?.let { onScheduled(it.programmeStartMs) }
        }
    }

    private suspend fun startRecordingNow(
        channel: ChannelEntity,
        profileId: Long,
        programme: tv.own.owntv.core.parser.XtEpgEntry?,
    ): tv.own.owntv.core.database.entity.RecordingEntity? {
        // After a refused CH step the player still names a channel this profile may not play.
        if (viewerOf(channel) != profileId) return null
        if (recordings.canRecordOn(channel.sourceId) !is StreamGrant.Allowed) return null
        val startMs = System.currentTimeMillis()
        // Start now: the programme is already under way and a live edge cannot be rewound, so the
        // pre-roll has nothing to reach back to. The end is the programme's own, padding included.
        val stopMs = programme
            ?.let { recordings.windowFor(it.startMs, it.stopMs).last }
            ?.takeIf { it > startMs }
            ?: (startMs + RecordingSchedule.NO_GUIDE_RUNTIME_MINUTES * 60_000L)
        return recordings.schedule(
            tv.own.owntv.core.database.entity.RecordingEntity(
                profileId = profileId,
                sourceId = channel.sourceId,
                channelId = channel.id,
                channelName = channel.name,
                channelIconUrl = channel.logoUrl,
                epgChannelId = channel.epgChannelId,
                streamUrl = channel.streamUrl,
                httpHeaders = channel.httpHeaders,
                title = programme?.title ?: channel.name,
                description = programme?.description,
                programmeStartMs = programme?.startMs ?: startMs,
                programmeStopMs = programme?.stopMs ?: stopMs,
                startMs = startMs,
                stopMs = stopMs,
            ),
        )
    }


    data class ChannelMoveState(val items: List<ChannelEntity>, val activeIndex: Int, val contextKey: String, val carried: Set<Long> = emptySet())
    private val _moveState = MutableStateFlow<ChannelMoveState?>(null)
    val moveState: StateFlow<ChannelMoveState?> = _moveState.asStateFlow()

    /** Hide and reorder a category from the rail — the same editor Settings → Customize writes through. */
    private val categoryEditor = GroupRailEditor(groupPreferences, customize, categoryDao, profileDao, MediaType.LIVE)

    private val _categoryMoveState = MutableStateFlow<CategoryMove?>(null)
    val categoryMoveState: StateFlow<CategoryMove?> = _categoryMoveState.asStateFlow()

    val livePreviewEnabled: StateFlow<Boolean> = settings.livePreviewEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** "OK previews first" for Live TV: focus no longer plays the preview, OK does. */
    val livePreviewOnOk: StateFlow<Boolean> = settings.livePreviewOnOk
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** List ordering for this section (Playlist order vs A–Z), persisted in DataStore. */
    val sortMode: StateFlow<SettingsRepository.SortMode> = settings.sortLive
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.SortMode.PLAYLIST)

    fun toggleSort() {
        viewModelScope.launch {
            settings.setSortLive(
                if (sortMode.value == SettingsRepository.SortMode.PLAYLIST) SettingsRepository.SortMode.ALPHA
                else SettingsRepository.SortMode.PLAYLIST,
            )
        }
    }

    private val livePreviewAudio: StateFlow<Boolean> = settings.livePreviewAudio
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Settings → "Channel numbers": shows the provider number in the lists and the player, and enables
     *  typing one to tune. Off hides every number without touching the stored data. Eager so a playback
     *  path can read [StateFlow.value] synchronously when building its [tv.own.owntv.player.MediaMeta]. */
    val showChannelNumbers: StateFlow<Boolean> = settings.directTune
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** The "#123" the player shows under the channel name, in the top bar and on the channel card.
     *  Gating it here rather than at each call site means every playback path — Exo, mpv, Stalker —
     *  is covered by the one check, and a null simply omits the line as it did before numbers existed. */
    private fun channelNumberLabel(channel: ChannelEntity): String? =
        channel.number?.takeIf { showChannelNumbers.value }?.let { "#$it" }

    private data class Ctx(
        val profileId: Long,
        val sourceIds: List<Long>,
        val sourceNames: Map<Long, String>,
    )

    // Observe the active profile's sources REACTIVELY so adding/removing a playlist refreshes Live TV
    // immediately (it used to be read once at startup, so a new playlist showed nothing until restart).
    // Full sources by id — lets the synchronous play() paths tell a Stalker source (needs play-time
    // create_link resolution) from M3U/Xtream (final URL already stored) without a DB round-trip.
    private var sourceById: Map<Long, tv.own.owntv.core.database.entity.SourceEntity> = emptyMap()

    private val ctx: StateFlow<Ctx> = activeProfileSources(settings, sourceDao)
        .map { aps ->
            sourceById = aps.sources.associateBy { it.id }
            val liveIds = aps.liveSourceIds
            Ctx(
                aps.profileId,
                liveIds,
                aps.sources.filter { it.id in liveIds }.associate { it.id to it.name },
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, Ctx(-1L, emptyList(), emptyMap()))

    /** Groups and numbers stay for a page that opens again, but not past a profile switch. */
    private val keptHere = keptForProfile(ctx.map { it.profileId })

    /**
     * The Stage playlist mark per source; a playlist keeps its colour when the list is reordered.
     * Empty with one playlist, where there is nothing to tell apart.
     */
    val playlistMarks: StateFlow<Map<Long, tv.own.owntv.ui.stage.PlaylistMark>> = activeProfileSources(settings, sourceDao)
        .map { aps ->
            if (aps.liveSourceIds.size < 2) emptyMap()
            else tv.own.owntv.ui.stage.PlaylistMark.forSources(aps.sources)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * The groups of [ctx]'s playlists, read once and shared by folderContextKeys, rulesRead, railSnapshot
     * and watchbackChannels so Live TV does not run four identical Room queries on start or sync.
     */
    private val groupsRead: StateFlow<Pair<Ctx, List<tv.own.owntv.core.database.entity.CategoryEntity>>?> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) flowOf(c to emptyList())
            else categoryDao.observe(c.sourceIds, MediaType.LIVE)
                .distinctUntilChanged()
                .map { c to it }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The groups of [c] itself, never those of the playlists before a switch. */
    private fun groupsOf(c: Ctx): Flow<List<tv.own.owntv.core.database.entity.CategoryEntity>> =
        groupsRead.mapNotNull { read -> read?.takeIf { it.first == c }?.second }

    private val folderContextKeys: StateFlow<Map<Long, String>> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) flowOf(emptyMap())
            else groupsOf(c).map { cats ->
                cats.associateBy({ it.id }, { CustomizeKeys.category(it) })
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Contexts that actually have manual-order rows: only those folders pay the
     *  unindexable content_order join-sort; everything else stays on the plain indexed query. */
    private val orderedContexts: StateFlow<Set<String>> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) flowOf(emptySet())
            else contentOrderDao.observeContextKeys(c.profileId, MediaType.LIVE).map { it.toSet() }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val _selected = MutableStateFlow<LiveKey>(LiveKey.All)
    val selectedKey: StateFlow<LiveKey> = _selected.asStateFlow()

    /** Channels that lost their heart while Favorites is open: they stay until the user leaves that list. */
    private val keptFavorites = KeptFavorites()
    init { viewModelScope.launch { _selected.collect { if (it != LiveKey.Favorites) keptFavorites.clear() } } }

    /** The user comes to Live TV from another part of the app, so the visit to Favorites before that is over. */
    fun leaveFavorites() = keptFavorites.clear()

    // A playlist switch can leave a category of the previous playlist selected. The rail no longer lists
    // it, so the heading fell back to the rail's first row while the titles kept coming from that old
    // category. Back to All whenever the selected folder is not on one of the playlists now shown.
    init {
        viewModelScope.launch {
            ctx.filter { it.profileId >= 0L }.map { it.sourceIds }.distinctUntilChanged().drop(1).collect { ids ->
                val key = _selected.value as? LiveKey.Folder ?: return@collect
                val sourceId = categoryDao.getById(key.id)?.sourceId
                if (sourceId == null || sourceId !in ids) _selected.value = LiveKey.All
            }
        }
    }

    private val _search = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _search.asStateFlow()

    private val _previewChannel = MutableStateFlow<ChannelEntity?>(null)
    val previewChannel: StateFlow<ChannelEntity?> = _previewChannel.asStateFlow()

    /**
     * The channel the preview pane was last asked to play — by a preview or a full-screen tune, whose
     * stream the pane takes back on return. Usually [previewChannel]; with "OK previews first" on in
     * Live TV the highlight moves on while this stays, so the pane keeps playing what OK chose.
     */
    private val _paneChannel = MutableStateFlow<ChannelEntity?>(null)
    val paneChannel: StateFlow<ChannelEntity?> = _paneChannel.asStateFlow()

    /**
     * The channel the mini player is playing while the user browses Live TV or the Guide behind it.
     * Focus still moves [_previewChannel] (the info pane follows the highlighted row), so the playing
     * channel is kept here and put back when the player is expanded: the HUD's guide card, Record,
     * CH+/-, Multiview and catch-up all read [_previewChannel] and must act on what is playing, not on
     * the row last highlighted. Null when no browse moved away from it.
     */
    @Volatile private var miniPlaying: ChannelEntity? = null
    @Volatile private var miniOpen = false
    private var playerOpen = false

    /** The channel the player is on: during a mini-player browse, the one playing, not the one highlighted. */
    val playingChannel: ChannelEntity? get() = miniPlaying ?: _previewChannel.value

    /** The shell's player mode: [mini] while the mini player is up, [open] while any player is. */
    fun onPlayerMode(mini: Boolean, open: Boolean) {
        miniOpen = mini
        playerOpen = open
        if (mini) return
        val playing = miniPlaying ?: return
        miniPlaying = null
        if (open && _previewChannel.value?.id != playing.id) _previewChannel.value = playing
    }

    /** Focus moved [_previewChannel] to [channel]; keep what the mini player is playing first. */
    private fun browseTo(channel: ChannelEntity) {
        if (miniOpen && miniPlaying == null) _previewChannel.value?.takeIf { it.id != channel.id }?.let { miniPlaying = it }
        guideAtOnceFor = null
        _previewChannel.value = channel
    }

    /** [channel] is being tuned: it is what plays now, wherever the player is. */
    private fun tuned(channel: ChannelEntity) {
        miniPlaying = null
        _previewChannel.value = channel
        _paneChannel.value = channel
    }

    /** Every guide read this screen makes, and the now/next cache that used to live here — see
     *  [LiveEpgReader]. The shift it applies is passed in at each call, so this view model stays the
     *  single place that knows a customization changed. */

    /** The same candidate set the Guide's picker uses — filtered by no source. */
    private val guideCandidates = tv.own.owntv.core.epg.GuideCandidates(epgDao)

    /** Catch-up and live-rewind archive URL construction — see [LiveArchiveUrls]. */
    private val archiveUrls = LiveArchiveUrls(sourceDao, xtreamClient, streamUrlResolver, settings)

    /** Which player a catch-up programme goes to, and the hand-over to another app. */
    private val catchupPlayback = tv.own.owntv.core.live.CatchupPlayback(settings, sourceDao, archiveUrls, externalPlayerLauncher)

    /** Which of the things that were asked for goes on the screen. Every way to play something passes it. */
    private val picks = LivePicks {
        previewJob?.cancel()
        cancelPendingZap()
        externalJob?.cancel()
    }

    /** The hand-over to another app that is still looking up its address. */
    private var externalJob: Job? = null

    /** What the viewer picked last is still on its way, here or to another app, or a zap waits out its delay. Until then
     *  the archive on screen may end or stop, and nothing that follows on it by itself may take the place of that pick. */
    private val pickOnItsWay: Boolean get() = picks.isUnderWay || pendingZapTuneJob?.isActive == true || externalJob?.isActive == true

    private val nowPlaying = NowPlaying(MAX_NOW_PLAYING, onOtherGuide = epgReader::invalidate)

    /** Bumped when a channel's EPG mapping changes so [nowNext] reloads for the same focused channel. */
    private val epgRefresh = MutableStateFlow(0)

    // ---- Live rewind / timeshift -------------------------------------------------------------------
    // Watch a catch-up-capable live channel a few minutes behind the live edge (a missed goal, etc.) using
    // the provider's rolling archive (Xtream timeshift / M3U catchup), then jump back to live. The archive
    // is a VOD-style stream on mpv (isArchive, mid-GOP tolerant); "Go to live" returns to ExoPlayer.
    //
    // How far back the user is, when to reload and the counters that run while an archive plays all live
    // in [LiveTimeshift]. This view model keeps only what opening a stream needs.
    private val timeshift = LiveTimeshift(
        scope = viewModelScope,
        playback = object : LiveTimeshift.Playback {
            override val positionMs: Long get() = player.position.value
            override val hasError: Boolean get() = player.error.value != null
            override val hasActiveStream: Boolean get() = player.hasActiveStream
        },
        loadArchive = ::loadArchiveStream,
        onLiveEdge = { if (!pickOnItsWay) goToLive() },
        // A channel without catch-up rewinds into its own saved copy. Forwarded, because the
        // controller is built further down.
        local = object : LiveTimeshift.Local {
            override fun windowSec(ch: ChannelEntity): Int? = live.localRewind.windowSec(ch)
            override fun depthSec(): Int = live.localRewind.depthSec()
            override fun watchingWallMs(): Long? = live.localRewind.watchingWallMs()
            override fun liveEdgeWallMs(): Long? = live.localRewind.liveEdgeWallMs()
            override fun seek(wallMs: Long?) = live.localRewind.seek(wallMs)
        },
    )

    /** "Watching" clock: the wall-clock instant actually on screen. During archive playback the HUD
     *  clock alone is misleading — it reads 10:00 while the picture is yesterday at 13:00. Null
     *  whenever the picture IS the present (live edge, or a movie/episode). */
    val watchingWallMs: StateFlow<Long?> = timeshift.watchingWallMs


    /** The current minute, emitted on each minute boundary — programmes change on the minute. */
    private val minuteTick = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(System.currentTimeMillis() / 60_000L)
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    /** Now/next for the focused channel, fetched (debounced) — each answer with the id of the channel it
     *  was looked up for, so [zapGuide] can tell a stale one. [nowNext] is the answer alone. Re-read on
     *  each minute too, so the LIVE NOW / NEXT card and the zap banner follow the clock while focus
     *  stays on one channel; the reader answers from its cache until the programme on air has ended. */
    internal val keyedNowNext: StateFlow<Pair<Long?, EpgNowNext?>> =
        combine(_previewChannel, epgRefresh, minuteTick) { ch, tick, minute -> Triple(ch, tick, minute) }
        .debounce(REST_MS)
        .distinctUntilChanged { a, b ->
            a.first?.id == b.first?.id && a.first?.epgChannelId == b.first?.epgChannelId && a.second == b.second && a.third == b.third
        }
        .mapLatest { (ch, _, _) -> ch?.id to ch?.let { epgReader.nowNext(it, custom.value, epgOffset.value, withPast = false) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null to null)

    val nowNext: StateFlow<EpgNowNext?> = keyedNowNext.map { it.second }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The channel CH+/- just went to in the player, when that press opened it at once ([zapTuneDelayMs]), so never a
     *  later step of a held key. Never one reached in a list. */
    private var guideAtOnceFor: Long? = null

    /**
     * Now/next for the channel-change banner. Null until the answer is for the channel actually on
     * screen: [nowNext] is debounced, so for a moment after a zap it still holds the previous channel's
     * programme, and the banner would otherwise name the new channel over the old one's show. An isolated zap in
     * the player does not wait for that when the guide is stored here ([guideAtOnceFor]).
     */
    val zapGuide: StateFlow<EpgNowNext?> = zapGuideOf(keyedNowNext, _previewChannel, atOnce = { it.id == guideAtOnceFor }) { ch ->
        epgReader.storedNowNext(ch, custom.value, epgOffset.value)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * "PLAYING / THEN" — what was on air at the moment being replayed. Null unless an archive is on
     * screen, so the HUD simply omits the card the rest of the time.
     *
     * Keyed on the watched instant rounded to the minute, not the raw value: [watchingWallMs] ticks
     * every second, and the answer can only change when a programme boundary is crossed. Without that
     * rounding this would hit the guide database once a second for the whole of a replay.
     */
    val archiveNowNext: StateFlow<EpgNowNext?> = combine(
        _previewChannel,
        watchingWallMs.map { ms -> ms?.let { it / 60_000L } }.distinctUntilChanged(),
        epgRefresh,
    ) { ch, minute, _ -> Triple(ch, minute, Unit) }
        .mapLatest { (ch, minute, _) ->
            if (ch == null || minute == null) null
            else epgReader.nowNextAt(ch, minute * 60_000L, custom.value, epgOffset.value)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * The playing channel's guide entries, for the player's live timeline: they become the programme
     * boundary ticks drawn on the bar and the name the scrub bubble reads out. Keyed on the channel
     * alone — scrubbing must not re-query the guide, the whole two-hour window is already here.
     * Show them through [marksOf]: for a moment after a zap they are still those of the channel before.
     */
    val timeline: StateFlow<LiveTimeline?> = liveTimeline(viewModelScope, _previewChannel, epgRefresh, REST_MS) { ch ->
        catchupProgrammes(ch).map { p -> LiveProgramme(p.startMs, p.stopMs, p.title) }
    }

    /** This profile's customizations for Live TV with the [ctx] they were read for, null until read. Read once here for
     *  all of Live TV, because reading them means going through the whole stored text. */
    private val customRead: StateFlow<Pair<Ctx, SectionCustomizations?>?> = ctx
        .flatMapLatest { c -> customize.visibleOffMain(c.profileId, MediaType.LIVE).map { c to it } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The customizations of [c] itself, never those of the profile before a switch. */
    private fun customOf(c: Ctx): Flow<SectionCustomizations> = customRead.mapNotNull { read -> read?.takeIf { it.first == c }?.second }

    /** This profile's hide/rename/reorder customizations for Live TV. */
    private val custom: StateFlow<SectionCustomizations> = customRead.mapNotNull { it?.second }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SectionCustomizations())

    /** Global guide shift (minutes); a per-channel override in [custom] wins over it. Changing it
     *  drops the now/next cache so the details pane reflects the new offset straight away. */
    // The first value is the stored one, not a change.
    private val epgOffset: StateFlow<Int> = settings.epgOffsetMinutes
        .withIndex()
        .onEach { if (it.index > 0) { epgReader.clearCache(); epgRefresh.value++; nowPlaying.askAgain() } }
        .map { it.value }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** The user's custom combined categories with live member counts — the "Move to…" dialog's list. */
    val moveTargets: StateFlow<List<MoveTarget>> = combine(ctx, custom) { c, cust -> c to cust }
        .flatMapLatest { (c, cust) ->
            if (c.profileId < 0 || cust.customCategories.isEmpty()) flowOf(emptyList())
            else customCategoryDao.lockAwareCountsByContexts(
                c.profileId, MediaType.LIVE,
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
    fun folderKey(id: Long): String? = folderContextKeys.value[id]

    /** Shows all of a provider folder in custom category [customId], now and as the provider changes it. */
    fun linkFolder(folder: LiveKey.Folder, customId: String) {
        val key = folderKey(folder.id) ?: return
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customize.setFolderLinked(pid, MediaType.LIVE, customId, key, linked = true)
        }
    }

    /** Creates a custom category — the Move dialog's "＋ New category…" flow. */
    fun createCustomCategory(name: String) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customize.createCustomCategory(pid, MediaType.LIVE, name)
        }
    }

    /**
     * Moves (or copies, [keepInOrigin]) one channel into a custom category. The item is
     * appended at the category's tail (maxPosition + 1). Without [keepInOrigin] the item leaves its
     * origin: a favorite row is deleted, a custom-category membership row is deleted, and a provider
     * folder is marked in movedFromOrigin — the pager chain then drops it from that folder while
     * keeping it in All / search / recent.
     */
    fun moveToCategory(itemKey: String, itemId: Long, originKey: String, targetId: String, keepInOrigin: Boolean) {
        if (targetId == originKey) return
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customCategoryDao.appendItem(pid, MediaType.LIVE, targetId, itemId)
            if (!keepInOrigin) {
                when {
                    originKey == ContentOrderEntity.FAV_CONTEXT -> {
                        keptFavorites.forget(itemId)
                        userDataWriter.removeFavorite(pid, MediaType.LIVE, itemId)
                    }
                    CustomizeKeys.isCustom(originKey) -> userDataWriter.removeCustomCategoryMember(pid, MediaType.LIVE, originKey, itemId)
                    else -> customize.setItemMovedFromOrigin(pid, MediaType.LIVE, itemKey, originKey, moved = true)
                }
            }
        }
    }

    /** The customizations and the ids of the groups they hide, with the [ctx] they are for. Null until read. */
    private val rulesRead: StateFlow<Pair<Ctx, ListRules?>?> = ctx
        .flatMapLatest { c ->
            val rules = if (c.profileId < 0) flowOf(ListRules(SectionCustomizations(), emptySet()))
            else listRules(
                groupsOf(c), customOf(c),
                profileDao.observeById(c.profileId).map { it?.isKids == true }.distinctUntilChanged(),
            )
            rules.map { c to it }
        }
        // Eagerly, because the player and its lists read the value itself, also when no screen collects it.
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** [rulesRead] for the readers that take the rules in use now. The item lists wait while it is null. */
    private val custResolved: StateFlow<ListRules?> = rulesRead.map { it?.second }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Category DB ids of the profile's hidden categories. Hiding a category used to only drop its rail
     * folder — its channels still showed in "All Channels", search and recently-watched (so hiding the
     * adult groups left them all visible under ALL). Resolving the hidden category keys to ids here lets
     * those lists filter the channels out, so hiding a group hides its channels everywhere.
     */
    private val hiddenCategoryIds: StateFlow<Set<Long>> = custResolved.mapNotNull { it?.hiddenCats }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** The hidden folders no custom category follows. A channel of a followed one is still the user's to play,
     *  from that category or a search, so the player and its lists leave out only these. */
    private val unreachableCategoryIds: Set<Long> get() = hiddenCategoryIds.value - custom.value.shownLinkedFolderIds

    /** The locked provider folders not open this session: their channels leave every count. */
    private val sealedCategoryIds: Flow<Set<Long>> = custom.map { it.sealedCategoryIds }.distinctUntilChanged()

    /** The provider folders each custom category follows: a link added or opened changes its count. */
    private val linkedFolderIds: Flow<Map<String, List<Long>>> = custom.map { it.linkedFolderIds }.distinctUntilChanged()

    /** The locked provider folders not open this session, for a screen that reads channels again when a lock opens
     *  or closes. Taken from what [ownCategoryChannels] reads with, so that already knows of the change. Null until read. */
    val sealedFolders: StateFlow<Set<Long>?> = custResolved.map { it?.cust?.sealedCategoryIds }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A rail with the context and the built-in lists it was built for. */
    private data class RailBuild(
        val ctx: Ctx?,
        val builtIns: LiveBuiltIns,
        val items: List<LiveRailItem>,
        val languages: List<String> = emptyList(),
    )

    /**
     * The rail with the context it was built for, so the category restore can tell a rail complete for
     * this profile and these playlists from the one still on screen from before a switch. Built from that
     * profile's own category edits ([customOf]) rather than through [custom]: that one starts empty and
     * keeps the previous profile's edits for a moment after a switch, and a rail built from either
     * lacks the profile's custom categories and shows its hidden ones.
     */
    private val railSnapshot: StateFlow<RailBuild> = ctx
        .flatMapLatest { c ->
            if (c.profileId < 0) flowOf(RailBuild(null, LiveBuiltIns(), defaultRail))
            else combine(
                groupsOf(c),
                customOf(c),
                combine(
                    sortMode,
                    shownLiveBuiltIns(settings.liveBuiltIns, channelDao, c.sourceIds),
                    groupPreferences.observe(c.profileId),
                ) { s, b, g -> Triple(s, b, g) },
                profileDao.observeById(c.profileId),
            ) { cats, cust, (sort, builtIns, groups), profile ->
                // The categories follow the sort chip too (A–Z by shown name, custom categories
                // included); a category the user moved keeps its place in either sort. Custom categories
                // ride the SAME customization keys, so renames/hides/reorders apply to them too.
                val folders = cats.arrangedRail(
                    cust,
                    kids = profile?.isKids == true,
                    alphabetical = sort == SettingsRepository.SortMode.ALPHA,
                    type = MediaType.LIVE,
                    prefs = groups,
                )
                val multiSourceNames = c.sourceNames.takeIf { it.size > 1 }.orEmpty()
                val categoriesById = cats.associateBy { it.id }
                RailBuild(c, builtIns, builtInLists(builtIns) + folders.map { (e, section) ->
                    LiveRailItem(
                        key = e.categoryId?.let { LiveKey.Folder(it) } ?: LiveKey.Custom(e.customId!!),
                        title = e.displayName, locked = e.locked, sealed = e.sealed, section = section,
                        providerName = e.categoryId
                            ?.let(categoriesById::get)
                            ?.sourceId
                            ?.let(multiSourceNames::get),
                    )
                }, groups.languages)
            }.flowOn(Dispatchers.Default) // sorts and names every group, and there can be thousands
        }
        .stateIn(viewModelScope, keptHere, RailBuild(null, LiveBuiltIns(), defaultRail))

    val railItems: StateFlow<List<LiveRailItem>> = railSnapshot
        .map { it.items }
        .stateIn(viewModelScope, keptHere, defaultRail)

    /**
     * The channels that can go back, for the page Watch back; null until they are read. In the order and under the
     * names of [railItems]. Read once and kept for a moment, so coming back from the player shows the list at once.
     */
    internal val watchbackChannels: StateFlow<tv.own.owntv.features.watchback.WatchbackList?> = ctx
        .flatMapLatest<Ctx, tv.own.owntv.features.watchback.WatchbackList?> { c ->
            if (c.profileId < 0) flowOf(null)
            else combine(
                rulesRead.mapNotNull { read -> read?.takeIf { it.first == c }?.second },
                railSnapshot.filter { it.ctx == c },
                groupsOf(c),
                sortMode,
                // Not only when the answer changes: a sync can replace channels one for one.
                combine(favoriteIds, channelDao.hasCatchup(c.sourceIds.ifEmpty { listOf(-1L) }).throttleLatest(WATCHBACK_READ_MS)) { hearts, has -> hearts to has },
            ) { rules, rail, groups, sort, _ -> WatchbackRead(rules, rail.items, groups.associate { it.id to it.name }, sort == SettingsRepository.SortMode.ALPHA) }
                .mapLatest<WatchbackRead, tv.own.owntv.features.watchback.WatchbackList?> { readWatchback(c, it) }
                .flowOn(Dispatchers.Default)
                // Never the channels of the playlists or the profile before this one.
                .onStart { emit(null) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(60_000, replayExpirationMillis = 0), null)

    private class WatchbackRead(val rules: ListRules, val rail: List<LiveRailItem>, val groupNames: Map<Long, String>, val alphabetical: Boolean)

    private suspend fun readWatchback(c: Ctx, read: WatchbackRead): tv.own.owntv.features.watchback.WatchbackList {
        val sources = c.sourceIds.ifEmpty { listOf(-1L) }
        val cust = read.rules.cust
        return tv.own.owntv.features.watchback.watchbackList(
            // Each playlist by itself, so a large one never pushes out another.
            archive = sources.flatMap { channelDao.snapshotCatchup(listOf(it), WATCHBACK_LIMIT) },
            favorites = channelDao.snapshotFavoritesManual(c.profileId, ContentOrderEntity.FAV_CONTEXT, sources, ZAP_LIST_LIMIT),
            members = read.rail.mapNotNull { it.key as? LiveKey.Custom }
                .associate { it.id to customCategoryDao.allItemIds(c.profileId, MediaType.LIVE, it.id, cust.foldersOf(it.id)) },
            rail = read.rail, rules = read.rules, folderKeys = folderContextKeys.value, groupNames = read.groupNames, alphabetical = read.alphabetical,
        )
    }

    /**
     * The rail built for the profile and playlists in use, with the built-in lists it was built from;
     * null while the one still held is the placeholder or from before a switch. Read together, so a
     * selection is never checked against one playlist's rail and another playlist's built-in lists.
     */
    private val currentRail: Flow<Pair<LiveBuiltIns, List<LiveRailItem>>?> =
        combine(railSnapshot, ctx) { r, c -> (r.builtIns to r.items).takeIf { r.ctx == c } }

    private val channelPlaces = ChannelPlaces()
    /** The channel whose row had the focus last, and the list as it was built last. */
    private var focusedChannelId: Long? = null
    @Volatile
    private var builtFor: Args? = null

    val channels: Flow<PagingData<ChannelEntity>> = combine(
        _selected,
        ctx,
        // The wait is for typing. A search that is cleared is gone at once, or a group opened from elsewhere would
        // first show what the old search finds in it.
        _search.map { it.trim() }.debounce { if (it.isEmpty()) 0L else 300L }.distinctUntilChanged(),
        sortMode,
        rulesRead,
    ) { key, c, query, sort, read ->
        // After a switch the list waits for its own rules: with those of before, it could show what is hidden or locked.
        read?.takeIf { it.first == c }?.second?.let { Args(key, c, query, sort, it) }
    }
        .filterNotNull()
        // Rebuild the pager when a folder gains/loses manual order: the fast-path plain
        // PagingSource doesn't observe content_order, so the switch must recreate it.
        .combine(orderedContexts) { args, _ -> args }
        .flatMapLatest { args ->
            val (key, c, query, sort, cs) = args
            // The same list again, after a rename or a hidden channel: it starts around the row in focus. From the
            // top that row would be gone until its page is read, and the focus with it.
            if (builtFor?.sameListAs(args) != true) channelPlaces.clear()
            builtFor = args
            val start = focusedChannelId?.let(channelPlaces::of)?.let { (it - ROWS_BEFORE_FOCUS).coerceAtLeast(0) }
            // Customizations are applied to each fresh PagingData inside the pager chain — a PagingData
            // that the UI already collected must never be re-transformed (Paging forbids re-collection,
            // which is why hiding a channel used to crash). A customization change re-creates the pager.
            Pager(PagingConfig(pageSize = 80, prefetchDistance = 40, initialLoadSize = 120, maxSize = 400), initialKey = start) {
                val stored = pagingSource(key, c, query, sort, cs.cust)
                if (key == LiveKey.Favorites) keptFavorites.over(stored, query) else channelPlaces.over(stored)
            }.flow.map { paging ->
                val cust = cs.cust
                val hiddenCats = cs.hiddenCats
                val movedFrom = cust.movedFromOrigin
                if (cust.hiddenItems.isEmpty() && cust.itemNames.isEmpty() && hiddenCats.isEmpty() && movedFrom.isEmpty() && cust.sealedCategories.isEmpty()) paging
                else paging
                    .filter { ch ->
                        isChannelVisible(ch, cust, hiddenCats, key) &&
                            // Moved-out items leave ONLY their origin folder (they stay in All/search).
                            (movedFrom[CustomizeKeys.channel(ch)]?.let { origin ->
                                key !is LiveKey.Folder || origin != folderContextKeys.value[key.id]
                            } ?: true)
                    }
                    .map { ch -> cust.itemNames[CustomizeKeys.channel(ch)]?.let { ch.copy(name = it) } ?: ch }
            }
        }
        .cachedIn(viewModelScope)

    private data class Args(val key: LiveKey, val ctx: Ctx, val query: String, val sort: SettingsRepository.SortMode, val cs: ListRules) {
        fun sameListAs(other: Args) = key == other.key && query == other.query && sort == other.sort &&
            ctx.profileId == other.ctx.profileId && ctx.sourceIds == other.ctx.sourceIds
    }

    /** Hide the focused channel from all lists (undo via Settings → Customize → Hidden channels). */
    fun hideChannel(channel: ChannelEntity) {
        if (_previewChannel.value?.id == channel.id) stopPreview()
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customize.setItemHidden(pid, MediaType.LIVE, CustomizeKeys.channel(channel), channel.name, true)
        }
    }

    /** Rename the channel for this profile (blank restores the provider's name). */
    fun renameChannel(channel: ChannelEntity, newName: String?) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            customize.renameItem(pid, MediaType.LIVE, CustomizeKeys.channel(channel), newName)
        }
    }

    /** Manually map a channel to an EPG channel id (null clears the override → auto-match). */
    fun setEpgMatch(channel: ChannelEntity, epgChannelId: String?) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            // The matched id may have no stored programmes yet (bulk sync only keeps ids in use) — core
            // tops it up from the cached XMLTV, or queues a guide re-sync when that cannot. Then drop the
            // channel's stale now/next and re-fetch, so the details pane reflects the new match at once.
            if (!epgChannelId.isNullOrBlank()) {
                runCatching { guideMatches.match(pid, mapOf(CustomizeKeys.channel(channel) to epgChannelId)) }
            } else {
                customize.setEpgMatch(pid, MediaType.LIVE, CustomizeKeys.channel(channel), null)
            }
            epgReader.invalidate(channel.id)
            nowPlaying.askAgain()
            epgRefresh.value++
        }
    }

    /** Hide a category by its rail key (undo via Settings → Customize). */
    fun hideCategory(key: LiveKey) {
        viewModelScope.launch {
            categoryEditor.hide(currentProfileId() ?: return@launch, key)
        }
    }

    /** Makes a group a favourite or takes it out; [onDone] hears which, to say so. */
    fun toggleFavouriteGroup(key: LiveKey, onDone: (Boolean) -> Unit) {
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
    suspend fun categoryRestorePlan(key: LiveKey): CategoryRestorePlan {
        val contextKey = categoryContextKey(key) ?: return CategoryRestorePlan()
        val pid = currentProfileId() ?: return CategoryRestorePlan()
        return planCategoryRestore(customize, contentOrderDao, pid, MediaType.LIVE, contextKey, customCategoryDao) {
            when (key) {
                is LiveKey.Folder -> channelDao.snapshotByCategoryManual(key.id, pid, contextKey, false, Int.MAX_VALUE)
                    .mapTo(HashSet()) { CustomizeKeys.channel(it) }
                else -> customCategoryDao.allItemKeys(pid, MediaType.LIVE, contextKey, custom.value.foldersOf(contextKey))
            }
        }
    }

    /** Back to the playlist's order and contents (see [restoreCategoryToDefault]). */
    fun restoreCategory(key: LiveKey) {
        val contextKey = categoryContextKey(key) ?: return
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            restoreCategoryToDefault(customize, contentOrderDao, pid, MediaType.LIVE, contextKey, categoryRestorePlan(key))
        }
    }

    fun enterCategoryMoveMode(key: LiveKey) {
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

    fun moveCategory(from: Int, to: Int) {
        val s = _categoryMoveState.value ?: return
        if (from !in s.rows.indices || to !in s.rows.indices || from == to) return
        val rows = s.rows.toMutableList().apply { add(to, removeAt(from)) }
        _categoryMoveState.value = s.copy(rows = rows, activeIndex = to, targetKey = rows[to].key, carried = s.carried + s.rows[from].key)
    }

    fun commitCategoryMove() {
        val s = _categoryMoveState.value ?: return
        _categoryMoveState.value = null
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            categoryEditor.commitMove(pid, s)
        }
    }

    fun cancelCategoryMove() {
        _categoryMoveState.value = null
    }

    /** The current manual EPG id for a channel, or null if auto-matched. */
    fun currentEpgMatch(channel: ChannelEntity): String? = custom.value.epgMatchResolver.epgIdFor(channel)

    /** Shift this channel's guide by [minutes] (null → follow the global EPG offset). */
    fun setEpgShift(channel: ChannelEntity, minutes: Int?) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            val key = CustomizeKeys.channel(channel)
            customize.setEpgShift(pid, MediaType.LIVE, key, minutes)
            // The guide read takes the shift off `custom` — let the DataStore edit reach it before refreshing.
            kotlinx.coroutines.withTimeoutOrNull(1_000) { custom.first { it.epgShifts[key]?.toIntOrNull() == minutes } }
            epgReader.invalidate(channel.id) // the cached now/next was built on the old shift
            nowPlaying.askAgain() // a row may have asked between the edit and this, and got that one
            epgRefresh.value++
        }
    }

    /** The channel's own guide shift in minutes, or null when it follows the global offset. */
    fun currentEpgShift(channel: ChannelEntity): Int? =
        tv.own.owntv.core.epg.EpgShift.overrideFor(custom.value, channel)

    /** The global guide shift, shown as the per-channel dialog's "follow global" default. */
    fun globalEpgShift(): Int = epgOffset.value

    /** The playlist's name, for the channel menu's "category · playlist" line. */
    fun sourceNameOf(sourceId: Long): String? = sourceById[sourceId]?.name

    /** Distinct EPG channels for the "Match EPG" picker (across the profile's playlists + EPG feeds),
     *  ranked so guide channels resembling [channelName] come first instead of a plain A-Z list. */
    suspend fun availableEpgChannels(channelName: String, query: String): List<tv.own.owntv.core.epg.GuideCandidate> {
        if (currentProfileId() == null) return emptyList()
        return guideCandidates.forPicker(channelName, query)
    }

    /** List view or Guide view: what Live TV shows, and so what it opens in next time. */
    val liveView: StateFlow<SettingsRepository.LiveView> = settings.liveView
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.LiveView.LIST)

    fun setLiveView(view: SettingsRepository.LiveView) {
        viewModelScope.launch { settings.setLiveView(view) }
    }

    /**
     * The channel count beside every category in the sheet or column: each fixed entry and custom
     * category by the same query as the header's count, and every provider folder from one grouped
     * query. Only collected while the categories are on screen.
     */
    val railCounts: StateFlow<Map<LiveKey, Int>> = combine(ctx, hiddenCategoryIds, railItems, sealedCategoryIds, linkedFolderIds) { c, hidden, items, sealed, linked ->
            val single = items.filter { it.key !is LiveKey.Folder }.map { item ->
                countFlow(item.key, c, hidden, sealed, linked).map { mapOf(item.key to it) }
            }
            // A sealed folder shows no count: how many channels it holds is the lock's business.
            val folders = channelDao.observeCountsByCategory(c.sourceIds.ifEmpty { listOf(-1L) })
                .map { rows -> rows.filter { it.categoryId !in sealed }.associate { LiveKey.Folder(it.categoryId) as LiveKey to it.itemCount } }
            combine(single + folders) { parts -> buildMap { parts.forEach(::putAll) } }.throttleLatest()
        }
        .flatMapLatest { it }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, keptHere, emptyMap())

    val count: StateFlow<Int> = combine(_selected, ctx, hiddenCategoryIds, sealedCategoryIds, linkedFolderIds, ::countFlow)
        .flatMapLatest { it.throttleLatest() } // Cap live COUNT re-runs during bulk sync
        .stateIn(viewModelScope, keptHere, 0)

    val favoriteIds: StateFlow<Set<Long>> = ctx
        .flatMapLatest { favoriteDao.observeFavoriteIds(it.profileId, MediaType.LIVE) }
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val recentlyWatched: StateFlow<List<ChannelEntity>> = ctx
        .flatMapLatest { channelDao.recentlyWatched(it.profileId, 20) }
        .combine(custResolved.filterNotNull()) { list, cs ->
            list.filter {
                CustomizeKeys.channel(it) !in cs.cust.hiddenItems && !cs.cust.sealsItemIn(it.categoryId) &&
                    (it.categoryId == null || it.categoryId !in cs.hiddenCats)
            }
                .map { ch -> cs.cust.itemNames[CustomizeKeys.channel(ch)]?.let { ch.copy(name = it) } ?: ch }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Set while this view model is serving More -> Favourites or More -> History rather than the
     * browse section. Those screens are one folder each: the selection is theirs to fix, and it must
     * not be persisted as the remembered category.
     */
    private var lockedKey: LiveKey? = null

    /** What the browse section was showing before the pin, so [unlock] can put it back. */
    private var previousKey: LiveKey? = null

    fun lock(key: LiveKey) {
        if (lockedKey == null) previousKey = _selected.value
        lockedKey = key
        _selected.value = key
    }

    /**
     * Release the pin and put the browse section back where it was.
     *
     * **This is not optional bookkeeping.** On the television this view model is a single instance
     * shared between the browse section and the More screens, so a pin that outlived the screen that
     * took it froze the section's category rail — focusable, but every click a no-op. The screen that
     * locks therefore unlocks on dispose.
     */
    fun unlock() {
        val previous = previousKey ?: return
        lockedKey = null
        previousKey = null
        _selected.value = previous
    }

    /** The user picks [key]: it is shown and remembered (see [LiveCategoryMemory]). Ignored under a pin. */
    fun select(key: LiveKey) {
        if (lockedKey != null) return
        categoryMemory.picked(key)
        _selected.value = key
    }

    /**
     * Shows [key] for the app rather than the user — a startup choice, the playing channel's category:
     * not remembered, and it wins over a restore still waiting. Under a More-screen pin it becomes what
     * [unlock] goes back to.
     */
    fun show(key: LiveKey) {
        categoryMemory.placed()
        place(key)
    }

    private fun place(key: LiveKey) {
        if (lockedKey != null) previousKey = key else _selected.value = key
    }

    private val categoryMemory = LiveCategoryMemory(viewModelScope) { settings.setLastLiveCategory(it.serialize()) }

    /** The remembered category, or null while "Remember last category — Live TV" is off. */
    private suspend fun rememberedCategory(): String? =
        if (settings.rememberCategoryLive.first()) settings.lastLiveCategory.first() else null

    /**
     * The category the user last chose, checked against the rail built for [c] — null when it is
     * forgotten, gone, or the rail is still being built after [RAIL_WAIT_MS]. Callers fall back to the
     * channel's own folder then, which is what the app did before this was remembered at all.
     */
    private suspend fun rememberedKey(c: Ctx): LiveKey? {
        val stored = rememberedCategory() ?: return null
        val rail = kotlinx.coroutines.withTimeoutOrNull(RAIL_WAIT_MS) { completeRail(c) } ?: return null
        return LiveCategoryMemory.restoreKey(stored, rail)
    }

    /** The first category list built for [c]'s profile and playlists — not the one left from before a switch. */
    private suspend fun completeRail(c: Ctx): List<LiveRailItem> = railSnapshot.first {
        it.ctx?.profileId == c.profileId && it.ctx.sourceIds == c.sourceIds &&
            it.languages == groupPreferences.current(c.profileId).languages
    }.items

    /** Where Live TV opens with no category to go back to (see [preferredLanding]); null for All channels. */
    private suspend fun openingKey(c: Ctx, rail: List<LiveRailItem>): LiveKey? =
        preferredLanding(rail, channelDao.countFavorites(c.profileId, c.sourceIds.ifEmpty { listOf(-1L) }).first() > 0)

    /** The same for the TV Guide, which shows the same list. */
    suspend fun openingKey(rail: List<LiveRailItem>): LiveKey? = openingKey(ctx.first { it.profileId >= 0 }, rail)

    /**
     * [completeRail] for a caller outside this view model: the TV Guide's restored category is checked
     * against the rail built for the active profile and its playlists, never against the placeholder
     * rail the state flow starts on — there a folder that still exists would look gone and the Guide
     * would fall back to All on every open.
     */
    suspend fun completeRail(): List<LiveRailItem> = completeRail(ctx.first { it.profileId >= 0 })

    /** "TV Guide follows Live TV" on: whether the TV Guide shares this screen's remembered category. */
    val guideFollowsLive: StateFlow<Boolean> = settings.guideFollowsLiveCategory
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** The category the TV Guide opens on, or null to keep its own (see [LiveCategoryMemory.guideOpening]). */
    suspend fun guideOpeningKey(): LiveKey? {
        if (!settings.guideFollowsLiveCategory.first()) return null
        // No profile yet: the guide shows its own message, and must not wait here for one.
        val c = ctx.value.takeIf { it.profileId >= 0 } ?: return null
        val rail = completeRail(c)
        return LiveCategoryMemory.guideOpening(true, rememberedCategory(), rail, openingKey(c, rail) ?: LiveKey.All)
    }

    init {
        // Bring the remembered category back at startup and after each profile or playlist switch, as this
        // view model outlives them: each profile has its own. Gated by "Remember last category — Live TV"
        // (Settings → Browsing & lists), on by default. Again when the languages change: someone who was
        // only just asked for them, and picked no category yet, goes to the first group in theirs.
        viewModelScope.launch {
            ctx.filter { it.profileId >= 0 }
                .flatMapLatest { c -> groupPreferences.observe(c.profileId).map { c to it.languages } }
                .distinctUntilChanged { (a, before), (b, after) ->
                    a.profileId == b.profileId && a.sourceIds == b.sourceIds && before == after
                }
                .collect { (c, _) ->
                    categoryMemory.restore({ rememberedCategory() }, { completeRail(c) }, ::place) { openingKey(c, it) }
                }
        }
        // A hidden All / Catch-up — at a cold start, from a remembered key, after a playlist switch or
        // when switched off in Settings — is never left selected: it moves to fallbackKey.
        viewModelScope.launch {
            reconcileHiddenSelection(currentRail, _selected) { lockedKey != null }
        }
        // Another playlist or profile can leave the selection on a folder the new playlists do not have:
        // its channels stayed listed under a wrong name. Such a folder falls back to All channels, or with All hidden to the new list's first category.
        // A category of the user's own belongs to one profile, and only the new profile's list can say whether it has it.
        // The latest switch only: the list of a profile that is left again before it was built never comes.
        viewModelScope.launch {
            ctx.filter { it.profileId >= 0 }.distinctUntilChanged { a, b -> a.profileId == b.profileId && a.sourceIds == b.sourceIds }.drop(1).collectLatest { c ->
                suspend fun gone(key: LiveKey?) = when (key) {
                    is LiveKey.Folder -> categoryDao.getById(key.id)?.sourceId !in c.sourceIds
                    is LiveKey.Custom -> completeRail(c).none { it.key == key }
                    else -> false
                }
                if (gone(previousKey)) previousKey = LiveKey.All
                val stale = _selected.value
                if (lockedKey == null && gone(stale)) {
                    val next = fallbackAfterSwitch(railItems, defaultRail, stale)
                    // Don't overwrite a pick the user made while the new rail was loading.
                    if (lockedKey == null && _selected.value == stale) _selected.value = next
                }
            }
        }
        // Persist the last focused/interacted channel (debounced), and restore it once at startup so opening
        // Live TV lands focus back on it. Restore leaves the preview disarmed (no auto-preview on launch).
        // The restore is gated by the "Remember last item — Live TV" setting so users who want each category
        // to start at the top don't also get yanked to a saved channel on re-entry. The category restore
        // above is a separate toggle ("Remember last category — Live TV").
        viewModelScope.launch {
            // A browse behind the mini player is not a channel watched: the playing one stays saved.
            _previewChannel.drop(1).filterNotNull().map { it.id }.debounce(800).filter { miniPlaying == null }.distinctUntilChanged()
                .collect { settings.setLastLiveChannelId(it) }
        }
        // Again after a profile switch, each profile has its own: the previous profile's channel is
        // replaced (or cleared when this one has none), the preview disarmed as at launch. Left alone
        // while the mini player plays.
        viewModelScope.launch {
            var atLaunch = true
            ctx.filter { it.profileId >= 0 }.map { it.profileId }.distinctUntilChanged().collect { pid ->
                val first = atLaunch.also { atLaunch = false }
                if (!settings.rememberLastLive.first() || miniPlaying != null) return@collect
                if (first && _previewChannel.value != null) return@collect
                val saved = withContext(Dispatchers.IO) {
                    settings.lastLiveChannelId.first().takeIf { it > 0 }
                        ?.let { channelDao.getById(it) }
                        ?.takeIf { !customize.sealsCategory(pid, it.categoryId) }
                }
                if (first) {
                    if (saved != null && _previewChannel.value == null) _previewChannel.value = saved
                } else {
                    _previewArmed.value = false
                    _previewChannel.value = saved
                    _paneChannel.value = null // the previous profile's pick; its folder may be locked here
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        _search.value = query
    }

    fun onChannelFocused(channel: ChannelEntity) {
        _previewArmed.value = true // a real user focus — the in-pane preview may now play
        focusedChannelId = channel.id
        browseTo(channel)
    }

    /** Search's "Go to channel": the list scrolls to [reveal] and focuses it, then calls [revealDone]. */
    private val _reveal = MutableStateFlow<tv.own.owntv.features.search.Reveal?>(null)
    val reveal: StateFlow<tv.own.owntv.features.search.Reveal?> = _reveal.asStateFlow()

    /**
     * Open [channel] where it lives: its own category, or the landing list (All channels while it is
     * shown) when that category is not in the rail or the channel is not in it. It becomes the
     * preview, as if the user had walked there. With All hidden and the channel's own category hidden
     * too, no list holds it: the list stays where it is and only the preview changes. The category is
     * shown, not saved: it was the channel that was chosen ([show]).
     *
     * [preferRemembered] is for the app opening a channel by itself at launch: the list the user last
     * had Live TV on is tried first, so a restart does not replace Favorites with the channel's
     * provider folder. Search keeps its own rule — a result is revealed in its own category.
     */
    fun revealChannel(channel: ChannelEntity, preferRemembered: Boolean = false) {
        _search.value = ""
        _previewArmed.value = true
        browseTo(channel)
        viewModelScope.launch {
            val c = ctx.first { it.profileId >= 0 }
            val sort = settings.sortLive.first()
            val folder = channel.categoryId?.let { LiveKey.Folder(it) }
            val inRail = folder != null &&
                kotlinx.coroutines.withTimeoutOrNull(2_000) { railItems.first { list -> list.any { it.key == folder } } } != null
            // The remembered list is only a candidate: `positionOf` below decides, and a list that does
            // not hold the channel steps aside for its own folder.
            val remembered = if (preferRemembered) rememberedKey(c) else null
            val candidates = listOfNotNull(remembered, folder.takeIf { inRail }, fallbackKey(railItems.value)).distinct()
            for (key in candidates) {
                val position = pagingSource(key, c, "", sort).positionOfOrHint(channel.id, knownPlace(channel.id, key, c, sort), { it.id }) ?: continue
                show(key)
                _reveal.value = tv.own.owntv.features.search.Reveal(key, channel.id, position)
                return@launch
            }
        }
    }

    fun revealDone() { _reveal.value = null }

    /** The rail entry [channel] lives in: its own category, or the landing list when that category is
     *  not in the rail — never a hidden All, which would only be moved off again a moment later. */
    suspend fun railKeyOf(channel: ChannelEntity): LiveKey {
        val folder = channel.categoryId?.let { LiveKey.Folder(it) } ?: return fallbackKey(railItems.value)
        val inRail = kotlinx.coroutines.withTimeoutOrNull(2_000) { railItems.first { list -> list.any { it.key == folder } } } != null
        return if (inRail) folder else fallbackKey(railItems.value)
    }

    /**
     * The list a channel the app opened by itself belongs in: the category the user last chose when it
     * still holds the channel, otherwise the channel's own provider folder. Startup modes used this
     * path's absence to replace Favorites with the channel's folder on every launch, which looked like
     * the remembered category had been forgotten after a restart.
     *
     * All channels needs no check — every channel is in it — so a huge playlist is not scanned at boot.
     */
    suspend fun startupKeyOf(channel: ChannelEntity): LiveKey {
        val c = ctx.first { it.profileId >= 0 }
        val remembered = rememberedKey(c) ?: return railKeyOf(channel)
        if (remembered == LiveKey.All) return remembered
        val sort = settings.sortLive.first()
        return if (pagingSource(remembered, c, "", sort).positionOfOrHint(channel.id, knownPlace(channel.id, remembered, c, sort), { it.id }) != null) remembered
        else railKeyOf(channel)
    }

    // The in-pane preview only plays once the user has actually focused a channel — so restoring the last
    // focused channel on startup positions focus & the details pane WITHOUT auto-previewing on launch (#6).
    private val _previewArmed = MutableStateFlow(false)
    val previewArmed: StateFlow<Boolean> = _previewArmed.asStateFlow()


    /**
     * Live routing, the fallback ladder, the ExoPlayer ⇄ mpv handovers, the Stalker reconnect link and
     * the preview pane's engine — core's, the same code the phone runs. What stays here is the
     * television's own: which channel is on screen, the zap list, history, catch-up and the HUD state.
     */
    private val live = tv.own.owntv.player.LiveTuneController(
        scope = viewModelScope,
        engines = tv.own.owntv.player.EnginePair(previewEngine, player),
        host = tv.own.owntv.player.LiveTuneController.CoreHost(
            context = appContext,
            settings = settings,
            sourceDao = sourceDao,
            resolver = streamUrlResolver,
            forceMpvStore = forceMpvStore,
            label = ::channelNumberLabel,
            // The warm playlist map, so a preview on a focus step never waits on the database.
            sourceLookup = { id -> sourceById[id] },
            // A handover re-opens the channel at its live edge: the rewind is over.
            backToLiveEdge = { clearTimeshift() },
            downloadHolds = downloadWatchGuard::holdsOnlyStream,
        ),
    )

    /** Another version of the channel when this one does not work. */
    private val sourceSwitch = LiveSourceSwitch(
        scope = viewModelScope,
        live = live,
        exo = previewEngine,
        mpv = player,
        sources = liveSources,
        host = object : LiveSourceSwitch.Host {
            override val rewound: Boolean get() = _catchupActive.value || timeshift.isRewound
            override fun isOn(channel: ChannelEntity): Boolean = playingChannel?.id == channel.id
            override suspend fun mayWatch(channel: ChannelEntity): Boolean = isVisibleToActiveProfile(channel)
            override suspend fun sourceOf(channel: ChannelEntity): SourceEntity? = getSource(channel.sourceId)
        },
    )

    /** Another version plays now; the shell says so. */
    val sourceSwitched = sourceSwitch.switched

    /** The player waits with its error while another version is looked for. */
    val lookingForSource: StateFlow<Boolean> = sourceSwitch.looking

    /** The stay on the channel that is full screen: which version plays, and whether the error page offers the others. */
    val sourceVisit: StateFlow<LiveSourceSwitch.Visit?> = sourceSwitch.visit

    /** What plays for [channel]: the version that stands in for it, or [channel] itself. */
    private fun playingVersionOf(channel: ChannelEntity): ChannelEntity =
        sourceSwitch.visit.value?.takeIf { it.chosen.id == channel.id }?.standIn?.channel?.copy(name = channel.name) ?: channel

    /** The channel a rewind goes back in: the copy saved on this device is of the version that plays. */
    private fun rewindChannel(): ChannelEntity? =
        _previewChannel.value?.let { if (live.localTimeshift.value != null) playingVersionOf(it) else it }

    /** A rewind's piece of the archive is over: core opens the next one, or goes live close to now. */
    private val rewindEnded: () -> Boolean = { timeshift.onArchiveEnded() }

    init {
        engines.liveTuner = live
        player.onRewindEnded = rewindEnded
    }

    override fun onCleared() {
        if (engines.liveTuner === live) engines.liveTuner = null
        if (player.onRewindEnded === rewindEnded) player.onRewindEnded = null
    }

    /**
     * Retry on the player's error screen. A rewind opens the archive again from the instant it had reached,
     * a live channel is tuned again as a whole (both engines and the give-up alarm), and anything else —
     * a film, a catch-up programme — is the engine's own retry.
     */
    fun retryPlayback() {
        val visit = sourceSwitch.visit.value
        when {
            // Every version had its turn, so Retry starts again with the channel the user chose.
            visit?.standIn != null -> ensurePlaying(visit.chosen)
            liveOnExo.value -> if (!live.retry()) previewEngine.retry()
            player.currentMeta.value.rewindStartMs != null && timeshift.retry() -> Unit
            !live.retry() -> player.retry()
        }
    }

    // True while the in-pane preview is suppressed because the provider allows one stream at a time and
    // that stream is already in use (full-screen playback). The pane says so instead of sitting silently
    // dead — otherwise "no preview" looks like a broken channel.
    val previewBlockedSingleSession: StateFlow<Boolean> = live.previewBlockedSingleSession

    /** In-pane preview playback (no history) — triggered by the UI after the focus settles. */
    fun playPreview(channel: ChannelEntity) {
        // Recorded even when it cannot play (a hidden folder, a one-stream panel): a second OK on it
        // must still open full screen.
        _paneChannel.value = channel
        if (channel.categoryId != null && channel.categoryId in unreachableCategoryIds) return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            // Asked as for a tune: a sync can have moved it to a locked folder. What the pane played before stops then,
            // because it has the name of this channel now. Not what a player over the page is on.
            if (viewerOf(channel) == null) {
                if (!playerOpen) live.releaseForArchive()
                return@launch
            }
            // Core keeps the preview off a promoted full-screen stream, re-mutes on a re-focus instead of
            // reloading, mints a Stalker link, and holds back on a one-session panel while mpv plays.
            live.preview(channel, muted = !livePreviewAudio.value)
        }
    }

    /** The preview that still asks whether it may play. Whatever is picked, or stops the preview, goes before it. */
    private var previewJob: Job? = null

    // --- Multiview: channels kept from the browse screen ------------------------------------------
    // The plan's second entry point: pick two to four channels from the Live list, then press play and
    // the grid opens already filled. Held here rather than in the shell because the context menu that
    // fills it and the player that empties it are two different screens.
    private val _multiviewSelection = MutableStateFlow<List<ChannelEntity>>(emptyList())
    val multiviewSelection: StateFlow<List<ChannelEntity>> = _multiviewSelection.asStateFlow()

    /** Keep [channel] for the grid, up to [limit] tiles. Adding one twice does nothing. */
    fun addToMultiview(channel: ChannelEntity, limit: Int) {
        val current = _multiviewSelection.value
        if (current.any { it.id == channel.id } || current.size >= limit) return
        _multiviewSelection.value = current + channel
    }

    fun clearMultiviewSelection() {
        _multiviewSelection.value = emptyList()
    }

    /** The channels of [categoryIds], the folders sealed now, no longer wait for the grid. */
    private fun dropFromMultiview(categoryIds: Set<Long>) {
        _multiviewSelection.value = _multiviewSelection.value.filterNot { it.categoryId in categoryIds }
    }

    /** The playlist a channel came from, so a caller can ask what it allows (Multiview's tile budget). */
    fun sourceOf(channel: ChannelEntity): SourceEntity? = sourceById[channel.sourceId]

    /** The channel's own headers plus its playlist's Referer, unless the channel names one itself. */
    private fun headersFor(channel: ChannelEntity): String? =
        SourceOverrides.headersWithReferer(channel.httpHeaders, sourceById[channel.sourceId])

    /**
     * Tune [channel] into a Multiview tile's own engine.
     *
     * Deliberately routed through here rather than built in the grid: which URL a channel actually
     * plays is not a property of the channel row. It is the playlist's pre-buffer override, its live
     * latency, its User-Agent, the channel's own headers and DRM, and — for Stalker — a `cmd` that
     * has to be resolved to a link per play. All of that already lives here, and a second copy in the
     * grid would drift the first time one of them changed.
     *
     * False when this profile may not play it: a tile is asked for each time it starts, also when the app comes back.
     */
    suspend fun tuneTile(engine: tv.own.owntv.player.LivePreviewEngine, channel: ChannelEntity, muted: () -> Boolean): Boolean {
        if (viewerOf(channel) == null) return false
        live.playTile(engine, channel, muted)
        return true
    }

    // The ordered channel list the player zaps within (CH+/CH-, D-pad up/down) and shows in the
    // left-hand overlay. This is playback CONTEXT: the Favorites/History/All/folder/custom rail that
    // launched the channel, or a provider category explicitly selected in the in-player browser.
    // `channel.categoryId` remains metadata and is used only when a caller has no browse context.
    //
    // Which list is armed, where CH± lands and which background rebuild may publish all live in
    // [LiveZapList]. What stays here is the querying: the loaders below, because the hide/rename rules
    // they apply are shared with the browse lists and belong beside them.
    private val zapList = LiveZapList(
        scope = viewModelScope,
        playingChannelId = { playingChannel?.id },
        loadForChannel = ::channelsAroundChannel,
        loadWindowAround = ::buildZapList,
        // The name the user gave the group comes first, as in the group column.
        categoryName = { id -> categoryDao.getById(id)?.let { custom.value.categoryNames[CustomizeKeys.category(it)] ?: it.name } },
        sealedCategories = sealedCategoryIds,
    )
    val canZap: StateFlow<Boolean> = zapList.canZap
    val zapChannels: StateFlow<List<ChannelEntity>> = zapList.channels
    val zapListTitle: StateFlow<String?> = zapList.title
    val zapListKey: StateFlow<LiveKey?> = zapList.key
    val zapListIsWindow: StateFlow<Boolean> = zapList.isWindow

    // --- Category browser (second Left press shows all categories) ---
    /** The categories' search text. Here, not in the list, so it survives the player: the browse UI
     *  is removed while a channel plays full screen, and a search lost on return meant pressing Up
     *  through dozens of categories to reach the field again. */
    private val _categoryQuery = MutableStateFlow("")
    val categoryQuery: StateFlow<String> = _categoryQuery.asStateFlow()
    fun setCategoryQuery(query: String) { _categoryQuery.value = query }

    init {
        // What one profile searched for and folded open says nothing about the lists of the next one.
        viewModelScope.launch {
            ctx.map { it.profileId }.filter { it >= 0 }.distinctUntilChanged().withIndex().collect { (i, profileId) ->
                keepGroupFoldsFor(profileId)
                if (i == 0) return@collect
                _categoryQuery.value = ""
                _search.value = ""
            }
        }
    }

    private val _showCategoryBrowser = MutableStateFlow(false)
    val showCategoryBrowser: StateFlow<Boolean> = _showCategoryBrowser.asStateFlow()

    fun hideCategoryBrowser() {
        _showCategoryBrowser.value = false
        peek.close()
    }

    // --- Full-screen channel browser (◀◀: categories beside a category's channels) ---
    private val peek = LiveCategoryPeek(viewModelScope)
    val peekChannels: StateFlow<List<ChannelEntity>> = peek.channels
    val peekKey: StateFlow<LiveKey?> = peek.key

    init {
        viewModelScope.launch { sealedCategoryIds.collect { peek.dropCategories(it); dropFromMultiview(it) } }
    }

    /** ◀ from the in-player channel list: categories beside the list CH± zaps in, on its category. */
    fun openChannelBrowser() {
        peek.open(zapList.channels.value, zapList.key.value, playingChannel?.categoryId, ::channelsOf)
        _showCategoryBrowser.value = true
    }

    /** OK on a category in the channel browser: its channels on the right. Nothing tunes, CH± is untouched. */
    fun peekCategory(key: LiveKey) = peek.load(key) { channelsOf(key) }

    /** [peekCategory] for going into a group that may be open already: it is not read a second time then. */
    fun enterPeekCategory(key: LiveKey) { if (!peek.staysOn(key)) peekCategory(key) }

    private suspend fun channelsOf(key: LiveKey): List<ChannelEntity> = when (key) {
        is LiveKey.Folder -> {
            val top = channelsInCategory(key.id)
            if (playingChannel?.categoryId == key.id) withPlaying(top, key, folderKey = folderContextKeys.value[key.id] ?: "") else top
        }
        is LiveKey.Custom -> withPlaying(channelsInCustom(key), key)
        LiveKey.Favorites, LiveKey.History, LiveKey.Catchup, LiveKey.All -> channelsInRail(key)
    }

    /** Loaded query position of [channelId] only when [channelPlaces] holds the exact same unfiltered list. */
    private fun knownPlace(channelId: Long?, key: LiveKey, c: Ctx, sort: SettingsRepository.SortMode): Int? {
        if (channelId == null) return null
        val current = builtFor ?: return null
        if (current.key != key || current.query.isNotEmpty() || current.sort != sort ||
            current.ctx.profileId != c.profileId || current.ctx.sourceIds != c.sourceIds
        ) return null
        return channelPlaces.of(channelId)
    }

    /** [top] is the start of a group. In a group longer than a list can be, the channel that plays may come after it: then the part around that channel. */
    private suspend fun withPlaying(top: List<ChannelEntity>, key: LiveKey, folderKey: String? = null): List<ChannelEntity> {
        val playing = playingChannel?.id ?: return top
        if (top.isEmpty() || top.any { it.id == playing }) return top
        val c = ctx.value
        val sort = sortMode.value
        val hint = knownPlace(playing, key, c, sort)
        val around = withContext(Dispatchers.IO) {
            pagingSource(key, c, "", sort).windowAround(ZAP_LIST_LIMIT, hint) { it.id == playing }
        }.asListed(key, custom.value, hiddenCategoryIds.value, folderKey = folderKey)
        return around.takeIf { list -> list.any { it.id == playing } } ?: top
    }

    fun rememberPeekFocus(channelId: Long) = peek.rememberFocus(channelId)
    fun peekEntryChannel(): Long? = peek.entryChannel(playingChannel?.id)

    /** OK on a channel in the channel browser: CH± now steps through the list it was picked from, then it tunes. */
    fun watchFromPeek(channel: ChannelEntity) {
        val list = peek.channels.value
        // Until its group is read, the browser shows the CH± list or a part of it, and CH± keeps the list it has.
        if (peek.whole && list != zapList.channels.value) {
            val key = peek.key.value
            zapList.armFromBrowse(
                channels = list,
                title = railItems.value.firstOrNull { it.key == key }?.title,
                key = key,
                categoryId = (key as? LiveKey.Folder)?.id,
            )
        }
        hideCategoryBrowser()
        ensurePlaying(channel)
    }

    /** A built-in rail for the in-player category sheet, bounded like every zap list and with the hide /
     *  rename treatment the browsing lists get. The long ones are in the order of Live TV and around the channel
     *  that plays: from the top, a channel far down a large playlist was not in its own list. */
    private suspend fun channelsInRail(key: LiveKey): List<ChannelEntity> {
        val c = ctx.value
        if (c.profileId < 0) return emptyList()
        if (key == LiveKey.History) return historyChannels(ZAP_LIST_LIMIT).map { it.channel }
        val sources = c.sourceIds.ifEmpty { listOf(-1L) }
        val sort = sortMode.value
        val playing = playingChannel?.id
        val hint = knownPlace(playing, key, c, sort)
        val raw = withContext(Dispatchers.IO) {
            when (key) {
                LiveKey.Favorites -> channelDao.snapshotFavoritesManual(c.profileId, ContentOrderEntity.FAV_CONTEXT, sources, ZAP_LIST_LIMIT)
                else -> pagingSource(key, c, "", sort).windowAround(
                    ZAP_LIST_LIMIT,
                    hint = hint,
                    isCenter = playing?.let { id -> { ch: ChannelEntity -> ch.id == id } },
                )
            }
        }
        return raw.asListed(key, custom.value, hiddenCategoryIds.value)
    }

    /** The channels of a category the user made, for Home. It can ask before the user's edits are read, so this waits for them. */
    suspend fun ownCategoryChannels(key: LiveKey.Custom): List<ChannelEntity> {
        custResolved.filterNotNull().first()
        return channelsInCustom(key)
    }

    /** One custom category in its rail order, with the hide/rename treatment the Live list gives it. */
    private suspend fun channelsInCustom(key: LiveKey.Custom): List<ChannelEntity> {
        val c = ctx.value
        if (c.profileId < 0) return emptyList()
        val cs = custResolved.value ?: return emptyList()
        return withContext(Dispatchers.IO) {
            customCategoryDao.listChannels(c.profileId, key.id, c.sourceIds.ifEmpty { listOf(-1L) }, cs.cust.foldersOf(key.id), sortMode.value, ZAP_LIST_LIMIT)
        }
            .asListed(key, cs.cust, cs.hiddenCats)
    }

    /** One provider category, in its manual order and as Live TV lists it — the in-player category browser's pick. */
    private suspend fun channelsInCategory(categoryId: Long): List<ChannelEntity> {
        val ctxKey = folderContextKeys.value[categoryId] ?: ""
        val alpha = sortMode.value == SettingsRepository.SortMode.ALPHA
        val raw = withContext(Dispatchers.IO) {
            val pid = currentProfileId()?.takeIf { !customize.sealsCategory(it, categoryId) } ?: return@withContext emptyList()
            channelDao.snapshotByCategoryManual(categoryId, pid, ctxKey, alpha, ZAP_LIST_LIMIT)
        }
        return raw.asListed(LiveKey.Folder(categoryId), custom.value, hiddenCategoryIds.value, folderKey = ctxKey)
    }

    /** [channel]'s own provider category, with the same hide/rename treatment the browsing lists get,
     *  so the in-player overlay matches what the user sees everywhere else. */
    private suspend fun channelsAroundChannel(channel: ChannelEntity): List<ChannelEntity> {
        val catId = channel.categoryId
        val pid = currentProfileId()
        val raw = withContext(Dispatchers.IO) {
            if (catId != null && pid != null) {
                channelDao.snapshotByCategoryManual(catId, pid, folderContextKeys.value[catId] ?: "", sortMode.value == SettingsRepository.SortMode.ALPHA, ZAP_LIST_LIMIT)
            } else {
                // No category on this row (hand-made M3U entries) — fall back to All Channels.
                channelDao.snapshotAll(ctx.value.sourceIds.ifEmpty { listOf(-1L) }, ZAP_LIST_LIMIT)
            }
        }
        val cust = custom.value
        val hiddenCats = unreachableCategoryIds
        return raw
            .filter { CustomizeKeys.channel(it) !in cust.hiddenItems && (it.categoryId == null || it.categoryId !in hiddenCats) }
            .map { ch -> cust.itemNames[CustomizeKeys.channel(ch)]?.let { ch.copy(name = it) } ?: ch }
    }

    /** The profile's recently-watched channels and when each was watched, for the right-hand in-player
     *  history overlay. */
    suspend fun historyChannels(limit: Int = HISTORY_LIST_LIMIT): List<tv.own.owntv.core.database.dao.ChannelWithWatchedAt> {
        val pid = currentProfileId() ?: return emptyList()
        val cust = custom.value
        val hiddenCats = hiddenCategoryIds.value
        return channelDao.recentlyWatchedWithTimestamp(pid, limit).first()
            // Live TV's own rule for this list: what was watched stays in it when its folder is hidden, not when it is locked.
            .filter { (ch) -> isChannelVisible(ch, cust, hiddenCats, LiveKey.History) }
            .map { e -> cust.itemNames[CustomizeKeys.channel(e.channel)]?.let { e.copy(channel = e.channel.copy(name = it)) } ?: e }
    }

    /** True when full-screen is running on the **ExoPlayer** engine (a promoted preview) rather than mpv.
     *  The shell renders the ExoPlayer surface instead of mpv's when this is set. */
    val liveOnExo: StateFlow<Boolean> = live.liveOnExo

    // Apply the "Preview audio" toggle to a preview that is ALREADY playing — it used to take effect only
    // on the next tune, so turning it off left the current channel audible until focus moved. Never while
    // promoted to full-screen (_liveOnExo): that stream is meant to be heard.
    // Declared HERE, below _liveOnExo/previewEngine: viewModelScope is Main.immediate, so this collector
    // starts inline during construction and must not touch a property initialized further down the class.
    init {
        // What one profile asked for does not open for the next one, and the programmes in the rows are read again:
        // each profile has its own guide matches and shifts.
        viewModelScope.onProfileSwitch(ctx.map { it.profileId }) {
            picks.next()
            clearTimeshift()
            clearMultiviewSelection()
            zapList.forget()
            nowPlaying.clear()
            _playerRecording.value = null // it goes on, but Record in the player is not about it any more
        }
        // A match or shift is another one, changed here or in the Guide or by a switch of profile: `custom` has the new
        // one now, so the details and the rows can ask again.
        viewModelScope.launch {
            custom.map { it.epgMatches to it.epgShifts }.distinctUntilChanged().drop(1).collect {
                epgReader.clearCache()
                epgRefresh.value++
                nowPlaying.askAgain()
            }
        }
        // The previewed channel's category was just locked: its picture and its info pane go.
        viewModelScope.launch { _previewChannel.whileSealed(sealedCategoryIds) { it.categoryId }.collect { if (_previewChannel.value?.id == it.id) stopPreview() } }
        // The version that stands in is in a category that was just locked: back to the channel itself.
        viewModelScope.launch {
            sourceSwitch.visit.whileSealed(sealedCategoryIds) { it.standIn?.channel?.categoryId }.collect { ensurePlaying(it.chosen) }
        }
        viewModelScope.launch {
            livePreviewAudio.collect { on ->
                if (!liveOnExo.value && previewEngine.currentUrl != null) previewEngine.setMuted(!on)
            }
        }
        viewModelScope.launch { player.archiveEnded.collect { continueAfterCatchup() } }
        viewModelScope.launch { player.archiveStalled.collect { liveAfterStall() } }
        // On a 2 GB TV the preview pane decodes at most 720p — a second full-size
        // decoder re-tuning on every focus step is the heaviest background cost there. Lifted the moment
        // the channel goes full-screen, so the promoted stream switches up to its full variant.
        if (tv.own.owntv.core.player.PlayerBudget.of(appContext).lowSpec) {
            viewModelScope.launch {
                liveOnExo.collect { fullScreen -> previewEngine.setMaxVideoHeight(if (fullScreen) null else PREVIEW_MAX_HEIGHT) }
            }
        }
    }

    /** Called when anything OTHER than a promoted live channel takes over full-screen (a movie/episode,
     *  catch-up, an EPG/search channel — all play on mpv). Clears the ExoPlayer flag so the shell renders
     *  mpv's surface (not the leftover live channel) and stops the preview so it doesn't hold a connection. */
    /** Back out of full-screen to the Live screen: we're no longer full-screen on ExoPlayer, so the preview
     *  pane may re-take the engine (and re-apply the preview mute) on the next focus. Keeps the stream
     *  playing (no stop) — just clears the flag so [playPreview] works again. */
    fun onFullscreenExited() {
        picks.next()
        endCatchup()
        sourceSwitch.end()
        live.detach() // the stream stays; its watchers and the give-up alarm stand down
        // Leaving full-screen ends the rewind: the archive stream is torn down with the player, and the
        // 1 Hz "behind live" ticker would otherwise keep running against nothing for the rest of the session.
        clearTimeshift()
        // With the in-pane preview enabled, the preview pane re-takes the ExoPlayer engine on the next
        // focus and re-applies the preview mute — so we can leave it running here. But when live preview
        // is OFF, nothing ever re-takes it, and the engine would keep decoding the (unmuted) channel's
        // audio in the background after exit. Stop it so leaving fullscreen actually silences the stream.
        if (!livePreviewEnabled.value) live.stopExo()
    }

    fun clearLiveOnExo() {
        picks.next()
        clearTimeshift() // a rewind still loading would open over the film
        leaveLive()
    }

    /** The live channel makes room for something else on mpv. */
    private fun leaveLive() {
        endCatchup()
        sourceSwitch.end()
        // A live tune still in flight would otherwise start over whatever takes mpv now.
        live.cancelTune()
        live.releaseForArchive()
    }

    /** The most-recently-watched live channel for the active profile (for "resume last channel"). Waits
     *  for the profile to be known, then reads the newest watch-history row. Null if there is none. */
    suspend fun lastWatchedLiveChannel(): ChannelEntity? {
        val pid = ctx.first { it.profileId >= 0 }.profileId
        // At a cold start the lock store's first read costs as much as the history query (0.3–0.6 s each on
        // the TCL with a 55k-channel playlist), and the start-up choice holds the splash on this call: read
        // it alongside the query, so the seal check below finds it already loaded.
        return withContext(Dispatchers.IO) {
            kotlinx.coroutines.coroutineScope {
                launch { customize.observeHasLocks(pid).first() }
                channelDao.recentlyWatched(pid, 1).first().firstOrNull()
            }?.takeIf { !customize.sealsCategory(pid, it.categoryId) }
        }
    }

    /** Final startup/deep-entry visibility check, including profile source and Customize policy. */
    suspend fun isVisibleToActiveProfile(channel: ChannelEntity): Boolean {
        val current = ctx.first { it.profileId >= 0L }
        if (channel.sourceId !in current.sourceIds) return false
        return withContext(Dispatchers.IO) {
            val profile = profileDao.getById(current.profileId) ?: return@withContext false
            val category = channel.categoryId?.let { categoryDao.getById(it) }
            if (profile.isKids && tv.own.owntv.core.content.AdultCategoryClassifier.isAdult(category?.name)) return@withContext false
            if (customize.sealsCategory(current.profileId, channel.categoryId)) return@withContext false
            val customizations = customize.observeVisible(current.profileId, MediaType.LIVE).first()
            if (CustomizeKeys.channel(channel) in customizations.hiddenItems) return@withContext false
            if (category == null || CustomizeKeys.category(category) !in customizations.hiddenCategories) return@withContext true
            // Its folder is hidden, but a custom category the user kept it in still shows it (as the lists do).
            if (category.id in customizations.shownLinkedFolderIds) return@withContext true
            customCategoryDao.contextsOf(current.profileId, MediaType.LIVE, channel.id)
                .any { it !in customizations.hiddenCategories }
        }
    }

    /** Open a channel fullscreen, preserving the browse context it was launched from. The channel's
     *  provider category is metadata; it must not replace Favorites,
     *  History, All, a custom category, or the provider folder the user is actually browsing. */
    fun watchFullscreen(channel: ChannelEntity, list: List<ChannelEntity>) {
        // Opened with no browse list behind it — the catch-up programme dialog does exactly this. Without
        // a zap list, CH+/CH− and the channel-list button are dead for the rest of the session, so rebuild
        // the channel's own category the way the Guide/Search path does.
        if (list.none { it.id == channel.id }) {
            zapList.armFor(channel)
            ensurePlaying(channel)
            return
        }
        val key = _selected.value
        zapList.armFromBrowse(
            channels = list,
            title = railItems.value.firstOrNull { it.key == key }?.title,
            // Built-in rails (Favorites / History / All) carry no title — their labels are UI strings.
            // Hand the key out so the overlay can name them properly instead of "All channels".
            key = key,
            categoryId = (key as? LiveKey.Folder)?.id,
        )
        ensurePlaying(channel)
    }

    /**
     * Tune a channel picked outside the Live TV list — the Guide — keeping the list it was picked from
     * as the zap context, exactly as OK on a Live TV row does: CH+/CH− and the in-player channel list
     * step through what the user was looking at. [channels] is the Guide's own visible rows (its
     * category, sort and search included) and [key] the list they came from. This used to arm the
     * channel's provider folder instead, so opening a favourite from Favorites zapped through its
     * provider's category — the one navigation path in the app that dropped the browse list.
     *
     * Falls back to the channel's own category when the row is not in [channels] (a stale list, or a
     * caller with no browse list behind it) and when that list holds nothing to step through — the
     * Guide's rows are its category ∩ guide-matched channels ∩ search, so a thin guide could otherwise
     * arm a list of one and leave CH± and the channel-list button dead.
     *
     * History is written straight away, unlike [ensurePlaying]: this is a deliberate one-shot pick (you
     * chose a channel, or "Watch channel" in a programme dialog), not the zap-through-a-category flow
     * the history debounce exists to filter, and such a channel was not reliably landing in History.
     *
     * Every live entry point funnels through [playChannel], so Prefer HLS, the ExoPlayer→mpv ladder,
     * compatibility-mode pins, learned stream quirks, the per-playlist pre-buffer and the
     * external-player toggle apply however the channel was found.
     */
    fun watchFromGuide(channel: ChannelEntity, channels: List<ChannelEntity>, key: LiveKey?) {
        if (channels.size > 1 && channels.any { it.id == channel.id }) {
            zapList.armFromBrowse(
                channels = channels,
                title = railItems.value.firstOrNull { it.key == key }?.title,
                // Built-in rails (Favorites / History / All) carry no title — their labels are UI strings.
                key = key,
                categoryId = (key as? LiveKey.Folder)?.id,
            )
        } else {
            zapList.armFor(channel)
        }
        ensurePlaying(channel)
        recordLiveHistory(channel, immediate = true)
    }

    /** Zap to the neighbouring channel ([delta] = +1 down / -1 up) — see [LiveZapList.next] for how
     *  the target is chosen. [ensurePlaying], reached through [zapTo], cancels any pending rebuild. */
    fun zap(delta: Int) {
        zapList.next(delta)?.let { zapTo(it) }
    }

    /** When the last CH+/- press moved the channel (elapsedRealtime); null before the first. */
    private var lastZapPressMs: Long? = null

    /**
     * CH+/- step: show the channel at once, open the stream once the user stops moving.
     *
     * Holding the channel key steps roughly every 170 ms, and every step used to open a stream —
     * thirteen opens in 3.6 s on a real remote. Providers answer that as abuse: a one-session Xtream
     * panel locks the account for ~2 minutes (HTTP 458, every channel refused until it clears), and a
     * Stalker portal returns 429 for the duration of the burst. Neither is a playback problem, and no
     * fallback ladder can help, because the stream the user actually wants is refused too.
     *
     * So the *decision* stays instant — the channel changes on screen, history and the zap anchor move,
     * and the next press steps from here — while the network work waits [ZAP_TUNE_DELAY_MS] and is
     * cancelled by the next press. Ten channels passed at speed cost one stream open instead of ten.
     *
     * Deliberately NOT applied to deliberate picks ([ensurePlaying] from the channel list, Guide, Home
     * or a deep link): those are a single considered choice and must open immediately.
     *
     * An isolated press is one of those too: with no zap key for [ZAP_ISOLATED_PRESS_MS] it opens at once,
     * on single-connection panels as well (see [zapTuneDelayMs]). Only presses that follow it closely wait, so a held key or a burst still
     * costs at most two opens — the first step and the channel the user stops on.
     */
    private fun zapTo(channel: ChannelEntity) {
        picks.next()
        val now = android.os.SystemClock.elapsedRealtime()
        val delayMs = zapTuneDelayMs(lastZapPressMs, now)
        guideAtOnceFor = channel.id.takeIf { playerOpen && !miniOpen && delayMs == 0L }
        tuned(channel)
        clearTimeshift() // the channel before this one: its rewind may still be loading
        // Logged only: single-connection panels follow the same rule (see ZAP_ISOLATED_PRESS_MS).
        val singleConnection = sourceById[channel.sourceId]?.maxConnections == 1 ||
            tv.own.owntv.player.LiveStreamQuirks.isSingleSession(channel.streamUrl)
        tv.own.owntv.player.LiveDiagnosticsLog.event(
            "zap: tune wait ${delayMs}ms — ${zapWaitReason(lastZapPressMs, now, singleConnection)}",
        )
        lastZapPressMs = now
        // Diagnostics only: the tune this press causes claims it and times its first frame from here.
        tv.own.owntv.player.ZapTiming.shared.markPress(now)
        if (delayMs <= 0L) {
            openPicked(channel)
            return
        }
        pendingZapTuneJob = viewModelScope.launch {
            delay(delayMs)
            // Still the pick of the press itself: a number typed after it is newer, also while that is being looked up.
            openPicked(channel)
        }
    }

    private var pendingZapTuneJob: Job? = null

    /** A CH+/− step still waiting out its delay must not tune once the player closes or shows something
     *  else: its channel would play with no player on screen, holding a connection. */
    private fun cancelPendingZap() {
        pendingZapTuneJob?.cancel()
        pendingZapTuneJob = null
    }

    /**
     * Direct-tune: resolve a provider channel number to a channel and tune it.
     *
     * Two-stage lookup: the playing channel's source first, then other active Live sources only when
     * the current source has zero visible matches. Duplicate numbers are resolved via zap-context
     * tiebreaker. Hidden channels/categories are excluded.
     *
     * What happens after resolution — immediate playback, the guarded background rebuild of the
     * bounded window, and the CH+/- anchor that covers the gap — is [LiveZapList.directTune].
     */
    suspend fun tuneByNumber(number: Int): tv.own.owntv.player.DirectTuneResult {
        try {
            val currentChannel = playingChannel ?: return tv.own.owntv.player.DirectTuneResult.NotFound(number)
            val snapshotSourceIds = ctx.value.sourceIds
            val pick = picks.last
            // Snapshot the zap list at lookup START so the resolver's zap-context tiebreaker is
            // stable for the duration of the IO query. After the lookup completes and context
            // validity is verified we re-read zapList: a previous background rebuild may have
            // published during the IO window, and the new tune must use the freshest view of the
            // list for anchor selection and the "already present, skip rebuild" check. Using the
            // stale snapshot there would lose the fallback anchor or incorrectly skip rebuilding.
            val snapshotZapList = zapList.channels.value

            // DB queries on IO; playback on Main (ExoPlayer/mpv require main thread).
            val resolved = withContext(Dispatchers.IO) {
                // Resolve hidden categories for sources not in the active set (source may have been removed).
                val activeHiddenCats = unreachableCategoryIds.toMutableSet()
                if (currentChannel.sourceId !in snapshotSourceIds) {
                    val cats = categoryDao.observe(listOf(currentChannel.sourceId), MediaType.LIVE).first()
                    val cust = custom.value
                    if (cust.hiddenCategories.isNotEmpty()) {
                        cats.filter { CustomizeKeys.category(it) in cust.hiddenCategories }.forEach { activeHiddenCats += it.id }
                    }
                }
                val currentCustom = custom.value

                // Stage 1: query the currently playing source.
                val currentSourceCandidates = channelDao.findByNumber(
                    listOf(currentChannel.sourceId), number,
                ).filter { isChannelVisible(it, currentCustom, activeHiddenCats) }

                if (currentSourceCandidates.isNotEmpty()) {
                    val resolvedId = tv.own.owntv.player.resolveDirectTuneCandidate(
                        currentSourceCandidates.map { it.id },
                        snapshotZapList.map { it.id }.toSet(),
                    )
                    val r = resolvedId?.let { id -> currentSourceCandidates.first { it.id == id } }
                        ?: return@withContext ChannelNumberLookupResult.Ambiguous(currentSourceCandidates.size)
                    val customName = currentCustom.itemNames[CustomizeKeys.channel(r)]
                    return@withContext ChannelNumberLookupResult.Found(customName?.let { r.copy(name = it) } ?: r)
                }

                // Stage 2: fallback to other active Live sources.
                val fallbackSourceIds = snapshotSourceIds.filter { it != currentChannel.sourceId }
                if (fallbackSourceIds.isEmpty()) return@withContext ChannelNumberLookupResult.NotFound

                val fallbackCandidates = channelDao.findByNumber(fallbackSourceIds, number)
                    .filter { isChannelVisible(it, currentCustom, activeHiddenCats) }
                if (fallbackCandidates.isEmpty()) return@withContext ChannelNumberLookupResult.NotFound

                val r = tv.own.owntv.player.resolveDirectTuneCandidate(
                    fallbackCandidates.map { it.id },
                    snapshotZapList.map { it.id }.toSet(),
                )?.let { id -> fallbackCandidates.first { it.id == id } }
                    ?: return@withContext ChannelNumberLookupResult.Ambiguous(fallbackCandidates.size)
                val customName = currentCustom.itemNames[CustomizeKeys.channel(r)]
                ChannelNumberLookupResult.Found(customName?.let { r.copy(name = it) } ?: r)
            }

            // Dispatch the lookup outcome.
            val tuned = when (val lookup = resolved) {
                is ChannelNumberLookupResult.Found -> lookup.channel
                is ChannelNumberLookupResult.Ambiguous ->
                    return tv.own.owntv.player.DirectTuneResult.Ambiguous(number, lookup.matchCount)
                ChannelNumberLookupResult.NotFound ->
                    return tv.own.owntv.player.DirectTuneResult.NotFound(number)
            }

            // Verify context hasn't changed during lookup. If the playing channel or active source
            // set moved, the resolved channel is stale — return Cancelled and do nothing.
            if (pick != picks.last || _previewChannel.value?.id != currentChannel.id ||
                ctx.value.sourceIds != snapshotSourceIds
            ) return tv.own.owntv.player.DirectTuneResult.Cancelled

            // If the tuned channel is already playing, skip playback + rebuild to avoid a stream
            // restart. Still return Found so the HUD shows normal success feedback.
            if (tuned.id == currentChannel.id) {
                return tv.own.owntv.player.DirectTuneResult.Found(
                    tv.own.owntv.player.DirectTuneChannelInfo(
                        tuned.number, tuned.name, tuned.logoUrl, restarted = false,
                    ),
                )
            }

            // Playback starts IMMEDIATELY — the rebuild that follows it is the zap list's business.
            picks.next()
            zapList.directTune(currentChannel.id, tuned) { channel ->
                live.launch { playChannel(channel) }.also(picks::opens).join()
            }

            return tv.own.owntv.player.DirectTuneResult.Found(
                tv.own.owntv.player.DirectTuneChannelInfo(
                    tuned.number, tuned.name, tuned.logoUrl, restarted = true,
                ),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "tuneByNumber($number) failed", e)
            return tv.own.owntv.player.DirectTuneResult.Failed(number)
        }
    }

    /** Leaf outcome of the IO database lookup inside [tuneByNumber]. */
    private sealed interface ChannelNumberLookupResult {
        data class Found(val channel: ChannelEntity) : ChannelNumberLookupResult
        data class Ambiguous(val matchCount: Int) : ChannelNumberLookupResult
        data object NotFound : ChannelNumberLookupResult
    }

    /** The bounded provider-order window around a channel, so CH+/- and the channel-list overlay work
     *  after a numeric tune jumped outside the original list (half before, half after), with
     *  hidden-channel/category filtering and custom names applied. Pure builder: it mutates nothing,
     *  so [LiveZapList] can discard a stale or cancelled result. */
    private suspend fun buildZapList(channel: ChannelEntity): List<ChannelEntity> = withContext(Dispatchers.IO) {
        val cust = custom.value
        val hiddenCats = unreachableCategoryIds
        val half = ZAP_WINDOW_HALF
        val afterRaw: List<ChannelEntity>
        val beforeRaw: List<ChannelEntity>
        val categoryId = channel.categoryId
        if (categoryId != null) {
            afterRaw = channelDao.channelsAfterCategory(categoryId, channel.sortOrder, channel.id, half)
            beforeRaw = channelDao.channelsBeforeCategory(categoryId, channel.sortOrder, channel.id, half)
        } else {
            afterRaw = channelDao.channelsAfterSource(channel.sourceId, channel.sortOrder, channel.id, half)
            beforeRaw = channelDao.channelsBeforeSource(channel.sourceId, channel.sortOrder, channel.id, half)
        }
        // beforeRaw is in reverse order; combine: before(reversed) + tuned + after
        val raw = beforeRaw.asReversed() + channel + afterRaw
        raw
            .filter { isChannelVisible(it, cust, hiddenCats) }
            .map { ch -> cust.itemNames[CustomizeKeys.channel(ch)]?.let { ch.copy(name = it) } ?: ch }
    }

    /** "External player" is on for Live TV — the screen must NOT open the fullscreen in-app player
     *  (mounting it spins up an engine even though the channel went to the external app). */
    val externalPlayerOn: StateFlow<Boolean> = settings.externalPlayerLive
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Whether [channel] plays in the app itself. A protected channel does whatever the setting says: no standard
     *  intent extra carries a licence URL, so the external player would open it and fail immediately. */
    fun playsInApp(channel: ChannelEntity): Boolean = !externalPlayerOn.value || channel.drmConfig != null

    /** Hand [channel] to an external app (VLC, MX Player). Used by the Live TV long-press menu, and by
     *  [playChannel] when Live TV's external-player default is on. Stalker channels store a portal
     *  cmd rather than a URL, so it's resolved first — an external app can't mint one. */
    fun playExternal(channel: ChannelEntity) {
        picks.next()
        handToExternal(channel)
    }

    private fun handToExternal(channel: ChannelEntity) {
        externalJob = viewModelScope.launch {
            val viewer = viewerOf(channel) ?: return@launch
            val source = withContext(Dispatchers.IO) { sourceDao.getById(channel.sourceId) }
            val url = if (streamUrlResolver.needsResolve(source)) {
                withContext(Dispatchers.IO) {
                    runCatching { streamUrlResolver.resolve(source!!, channel.streamUrl) }
                        .onFailure { Log.w(TAG, "stalker resolve failed channelId=${channel.id}", it) }
                        .getOrNull()
                } ?: return@launch
            } else {
                channel.streamUrl
            }
            // Asked again: a portal can take seconds, and the category may have been locked meanwhile.
            if (viewerOf(channel) != viewer) return@launch
            externalPlayerLauncher.launch(
                url = url,
                title = channel.name,
                userAgent = source?.userAgent,
                httpHeaders = SourceOverrides.headersWithReferer(channel.httpHeaders, source),
            )
            recordLiveHistory(channel, immediate = true)
        }
    }

    /** Go full-screen on [channel]. Cancels any pending direct-tune zap rebuild first, so normal
     *  navigation always wins over an in-flight rebuild. ExoPlayer is the **primary** live engine
     *  (instant for HLS, and it plays the channels mpv struggles to open): promote the running
     *  preview if it's already this channel, else (re)start ExoPlayer on it. We fall back to the
     *  full **mpv** player ONLY if ExoPlayer **errors** (a stream it can't open) — never just
     *  because it's still loading (clicking OK before the preview is ready used to drop to mpv and
     *  stick on a black screen for HLS). */
    fun ensurePlaying(channel: ChannelEntity) {
        // A deliberate pick, not a CH+/- step: an unclaimed zap press must not be timed against it.
        tv.own.owntv.player.ZapTiming.shared.clear()
        // It supersedes a CH+/- step still waiting out its delay — otherwise the deferred
        // tune would land half a second later and drag the user off the channel they just chose.
        picks.next()
        openPicked(channel)
    }

    /** [ensurePlaying] for a channel picked outside the zap list (the last channel, History, a Multiview
     *  tile, another version): CH+/− still has a list to step through afterwards. */
    fun tunePicked(channel: ChannelEntity) {
        zapList.keepOrArmFor(channel)
        ensurePlaying(channel)
    }

    /** [tunePicked] from the Sources list: when this version fails too, the ones that failed before it get no second turn. */
    fun pickSource(channel: ChannelEntity) {
        pickedSource = channel.id
        tunePicked(channel)
    }

    private var pickedSource: Long? = null

    /** Opens the channel of the last pick: a deliberate one, or a CH+/- step, whose tune is timed from its press. */
    private fun openPicked(channel: ChannelEntity) {
        zapList.cancelPendingRebuild()
        // Before the full-screen player is first drawn: a channel ExoPlayer is already previewing opens on
        // ExoPlayer's surface straight away, instead of on mpv's until the tune below gets there.
        live.expectPromotion(channel)
        // The controller's one tune job: a quicker second pick cancels the first wherever it has
        // got to, so two picks can no longer finish in the wrong order.
        picks.opens(live.launch { playChannel(channel) })
    }

    private suspend fun getSource(sourceId: Long): tv.own.owntv.core.database.entity.SourceEntity? =
        sourceById[sourceId] ?: sourceDao.getById(sourceId)

    /** The profile in use when it may play [channel], else null (see [mayPlay]). One trip away from the main thread:
     *  every zap waits for it. */
    private suspend fun viewerOf(channel: ChannelEntity): Long? = withContext(Dispatchers.IO) {
        val preferred = settings.activeProfileId.first()
        if (preferred < 0L) return@withContext null
        val profile = profileDao.getById(preferred) ?: profileDao.getAllOnce().firstOrNull() ?: return@withContext null
        profile.id.takeIf {
            mayPlay(
                profile, channel, { hasPlaylist(profile.id, it) }, channelDao::getById,
                { categoryDao.getById(it)?.name }, { customize.sealsItem(profile.id, it) },
            )
        }
    }

    /** Whether the profile has this playlist. The ones on screen are known, so an ordinary zap reads nothing for it; only
     *  one that is left out of the lists now is looked up. */
    private suspend fun hasPlaylist(profileId: Long, sourceId: Long): Boolean {
        val shown = ctx.value
        return (shown.profileId == profileId && sourceId in shown.sourceIds) || sourceId in sourceDao.sourceIdsForProfile(profileId)
    }

    /** Internal playback: the canonical ExoPlayer / mpv / Stalker / history side-effects for a
     *  channel. Direct-tune's background rebuild path calls this without cancelling the rebuild
     *  so the in-flight rebuild it owns isn't killed by its own play. */
    private suspend fun playChannel(channel: ChannelEntity) {
        if (viewerOf(channel) == null) return
        // Live TV set to play externally: hand the channel over instead of tuning an in-app engine.
        // History is still recorded, so the channel shows up in History/Recently watched either way.
        if (!playsInApp(channel)) { handToExternal(channel); return }
        tuned(channel)
        clearTimeshift() // normal live = not timeshifted
        _catchupActive.value = false // tuning live ends any archive playback the HUD was showing
        sourceSwitch.begin(channel, fromSources = pickedSource == channel.id)
        pickedSource = null
        // Core routes it (DRM, the pin, a learned panel refusal, the playlist, the setting), arms the
        // ladder and starts the engine — the same code the phone runs.
        live.start(channel, getSource(channel.sourceId))
        recordLiveHistory(channel)
    }

    /** HUD "compatibility mode" toggle: flip the current channel's engine and pin the choice. */
    fun toggleForceMpv() {
        // A catch-up archive is loaded, not the live stream: re-tuning here would replace the programme
        // the user is watching with the channel's CURRENT one. The HUD hides the toggle then too.
        if (_catchupActive.value) return
        // Same while rewound into the live archive: swapping engines re-opens the channel at the edge.
        // Not for a copy saved on this device: the other engine continues it at the same moment.
        if (timeshift.isRewound && live.localTimeshift.value == null) return
        sourceSwitch.engineChosenByHand()
        live.toggleEngine()
    }

    /**
     * Tune the channel watched before this one (the remote's "last channel" key). Re-read by id, so
     * a channel removed by a sync is skipped, and only from a playlist this profile has active;
     * [playChannel] applies the adult filter. It is a deliberate pick, so it opens at once.
     */
    /** [previousChannel]'s target when it belongs to this profile's active playlists — the HUD button
     *  shows only while this is non-null. */
    val previousChannelTarget: StateFlow<ChannelEntity?> = combine(live.previousChannel, ctx, sourceSwitch.visit) { p, c, _ ->
        sourceSwitch.previousOf(p)?.takeIf { it.sourceId in c.sourceIds }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun previousChannel() {
        val previous = sourceSwitch.previousOf(live.previousChannel.value) ?: return
        viewModelScope.launch {
            val channel = picks.lookUp { channelDao.getById(previous.id) } ?: return@launch
            if (channel.sourceId !in ctx.value.sourceIds) return@launch
            tunePicked(custom.value.itemNames[CustomizeKeys.channel(channel)]?.let { channel.copy(name = it) } ?: channel)
        }
    }

    /** Open a channel from a caller-owned rail (for example Home favorites), preserving that rail as the
     *  playback browse/zap context instead of replacing it with provider-category metadata. True when the app
     *  plays it, so the caller opens the player: not for a channel in a locked or kids-blocked category or one
     *  that is gone, not when something else was picked meanwhile, and not for an external player. [key] is the list
     *  of Live TV that [zapChannels] come from, or null when they are none, such as the channels showing one match. */
    suspend fun ensurePlayingByIdAsync(channelId: Long, zapChannels: List<ChannelEntity> = emptyList(), key: LiveKey? = null): Boolean {
        val channel = picks.lookUp {
            withContext(Dispatchers.IO) { channelDao.getById(channelId)?.takeIf { viewerOf(it) != null } }
        } ?: return false
        if (zapChannels.isEmpty()) {
            // A single Home "continue watching" tile has no browse rail of its own.
            zapList.armFor(channel)
        } else {
            // No category: Home holds only the first channels of a group, so a channel picked from that group
            // later still loads all of it.
            zapList.armFromBrowse(zapChannels, title = railItems.value.firstOrNull { it.key == key }?.title, key = key, categoryId = null)
        }
        ensurePlaying(channel)
        return playsInApp(channel)
    }

    private var historyJob: Job? = null

    /**
     * Record [channel] in the profile's watch history.
     *
     * Normally deferred by [HISTORY_DEBOUNCE_MS] and cancelled by the next tune, so zapping through a
     * category doesn't fill History with channels the user only passed over. [immediate] skips that
     * wait for entry points where the tune is unambiguously deliberate and no zapping follows — the
     * Guide's "Watch channel", and handing a channel to an external player (where the user leaves the
     * app immediately and the delayed write would have nothing to protect against anyway).
     */
    private fun recordLiveHistory(channel: ChannelEntity, immediate: Boolean = false) {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            if (!immediate) delay(HISTORY_DEBOUNCE_MS)
            val pid = currentProfileId() ?: return@launch
            // Save watch history off for this profile: no History row and no launcher refresh,
            // so the channel shows up neither in History nor in the recent-channels rows.
            if (!settings.savesHistory(pid, MediaType.LIVE)) return@launch
            Log.d(TAG, "ensurePlaying history profile=$pid channelId=${channel.id}")
            runCatching {
                historyDao.record(WatchHistoryEntity(profileId = pid, mediaType = MediaType.LIVE, itemId = channel.id))
            }.onFailure { t ->
                Log.w(TAG, "ensurePlaying history record failed channelId=${channel.id} profile=$pid", t)
            }
            runCatching { launcherIntegrationRepository.refreshRecentLive(pid) }
        }
    }

    // ---- Catch-up from Live TV: pick a recent programme to replay from the archive (#proposal) ----

    /** Recent (already-aired) programmes for a catch-up channel, newest first — drives the player's live
     *  timeline. Bounded to the EPG we retain (≈ 2 days) and the channel's archive window. Without descriptions. */
    suspend fun catchupProgrammes(ch: ChannelEntity): List<tv.own.owntv.core.database.entity.EpgProgrammeEntity> =
        epgReader.catchupProgrammes(ch, custom.value, epgOffset.value, ctx.value.sourceIds, withText = false)

    /** True while a catch-up **archive programme** is what's on screen, rather than the live stream.
     *  The HUD keys off this: an archive is VOD-style playback, so it must offer the mpv/ExoPlayer VOD
     *  engine toggle (which reloads the SAME archive URL at the same position) instead of Live TV's
     *  compatibility toggle — the latter re-tunes the live stream and drops you onto the current
     *  programme, which is exactly the bug this flag exists to prevent. Live rewind/timeshift is NOT
     *  catch-up: that one is still the live channel and keeps the live controls. */
    private val _catchupActive = MutableStateFlow(false)
    val catchupActive: StateFlow<Boolean> = _catchupActive.asStateFlow()

    /** The archive programme is no longer what the player shows: its flag would otherwise offer the old
     *  channel's Archive over the next film. */
    private fun endCatchup() {
        _catchupActive.value = false
        playingCatchupProgramme = null
    }

    /** Which player takes [ch]'s archive ("Play catch-up in…"); ASK means the shell puts the question. The programme was
     *  picked now, so null when something else was picked while the setting was read. */
    suspend fun catchupPlayerFor(ch: ChannelEntity): SettingsRepository.CatchupPlayer? = picks.lookUp { catchupPlayback.playerFor(ch) }

    /**
     * No archive URL could be built for what the user just picked.
     *
     * Every one of these paths used to `return@launch` in silence, so pressing "Watch from start" or
     * "Go back to…" on a provider that cannot serve the archive did *nothing at all* — no picture, no
     * message, nothing to tell the difference between a broken app and a provider without a recording.
     * The shell says it, on whatever screen the programme was picked.
     */
    private val _catchupUnavailable = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val catchupUnavailable: SharedFlow<Unit> = _catchupUnavailable.asSharedFlow()

    /** Hand an archive programme to an external app (VLC, MX Player). No HUD, resume or engine toggle
     *  once it leaves, but external players cope with mid-GOP archive segments some providers serve. */
    fun playCatchupExternal(ch: ChannelEntity, programme: tv.own.owntv.core.database.entity.EpgProgrammeEntity) {
        picks.next()
        externalJob = viewModelScope.launch {
            val viewer = viewerOf(ch) ?: return@launch
            Log.i(ENGINE_TAG, "catch-up external '${ch.name}' prog='${programme.title}'")
            val url = archiveUrls.forProgramme(ch, programme) ?: run {
                _catchupUnavailable.tryEmit(Unit)
                return@launch
            }
            val source = withContext(Dispatchers.IO) { sourceDao.getById(ch.sourceId) }
            if (viewerOf(ch) != viewer) return@launch // as in [handToExternal]
            val opened = externalPlayerLauncher.launch(
                url = url,
                title = ch.name,
                subtitle = programme.title,
                userAgent = source?.userAgent,
                httpHeaders = SourceOverrides.headersWithReferer(ch.httpHeaders, source),
            )
            if (opened) recordLiveHistory(ch, immediate = true)
        }
    }

    /** The archive programme on screen, for [continueAfterCatchup] to find the one after it. Null
     *  whenever the picture is not a fixed catch-up programme. */
    private var playingCatchupProgramme: tv.own.owntv.core.database.entity.EpgProgrammeEntity? = null

    /** Start of the archive programme on screen, so Watch back can open on it; null while live. */
    fun currentCatchupProgrammeStartMs(): Long? = if (_catchupActive.value) playingCatchupProgramme?.startMs else null

    /** Replay a past programme from the channel's archive (seekable, like the Guide's "Watch from start"). True once it
     *  is being opened, so the caller opens the player: not when this profile may not play it, nor when something else
     *  was picked meanwhile. */
    suspend fun playCatchupProgramme(ch: ChannelEntity, programme: tv.own.owntv.core.database.entity.EpgProgrammeEntity): Boolean {
        val viewer = picks.lookUp { viewerOf(ch) } ?: return false
        // The controller's one tune job: a live tune still resolving is cancelled rather than starting
        // over the programme a moment later.
        picks.opens(live.launch {
            val url = archiveUrls.forProgramme(ch, programme) ?: run {
                _catchupUnavailable.tryEmit(Unit)
                return@launch
            }
            val sourceUa = withContext(Dispatchers.IO) { sourceDao.getById(ch.sourceId)?.userAgent }
            if (viewerOf(ch) != viewer) return@launch // as in [handToExternal]
            // The archive URL shape decides whether ExoPlayer can take it at all (progressive .ts vs
            // .m3u8 vs an extension-less panel endpoint), so log it redacted — it's the first thing
            // needed when the HUD's engine toggle can't get a catch-up programme playing.
            Log.i(ENGINE_TAG, "catch-up '${ch.name}' prog='${programme.title}' -> ${tv.own.owntv.core.network.HttpClient.redactUrl(url)}")
            zapList.keepOrArmFor(ch)         // "Go live" lands on a channel CH+/− can step from
            tuned(ch)
            clearTimeshift()                 // a fixed programme replaces any live rewind in progress
            _catchupActive.value = true      // HUD: VOD engine toggle, not the live compatibility toggle
            playingCatchupProgramme = programme // …and the anchor auto-play continues from
            sourceSwitch.end()
            releaseForArchive() // catch-up is a VOD-style archive on mpv, not the live ExoPlayer channel
            // isLive=false → seekable archive; isArchive → mid-GOP tolerant (hardware first, software rescue).
            // Keyed on the channel's archive, not the time-specific URL; a Stalker archive gets a
            // fresh create_link on Retry.
            player.play(
                url, title = ch.name, subtitle = programme.title, logoUrl = ch.displayLogoUrl, isLive = false, isArchive = true,
                userAgent = sourceUa, httpHeaders = headersFor(ch), contentKey = tv.own.owntv.core.player.catchupPinKey(ch),
                reconnectProvider = archiveUrls.reconnectFor(ch, programme),
                programmeLengthMs = (programme.stopMs - programme.startMs).takeIf { it > 0 },
            )
            // The picture is this programme's own airtime, not the present — drive the "watching" clock
            // from its start, exactly as the rewind path does from the archive's start. The offset stays
            // null: a fixed programme is not the live rewind, so the HUD keeps its VOD chrome.
            timeshift.followArchiveFrom(programme.startMs)
            // Watching a programme from a channel's archive is watching that channel — the external
            // catch-up path above has always recorded it, and this one silently did not, so the channel
            // never reached History or Recently watched when catch-up played in-app.
            recordLiveHistory(ch, immediate = true)
        })
        return true
    }

    /**
     * A catch-up programme played to its end and auto-play is on ("Auto-play next" in Settings, the
     * same switch that carries a series from one episode to the next). Continue down the guide instead
     * of leaving the black screen a finished archive used to leave.
     *
     * The player raises [OwnTVPlayer.archiveEnded] because it cannot know what "next" is — that lives
     * in the guide. [CatchupContinue] decides between the next programme, the live stream and stopping;
     * everything here is the lookup.
     *
     * Guarded on [_catchupActive] rather than on the remembered programme: that flag is the app's one
     * answer to "is a fixed archive programme on screen", and it is already cleared by every path that
     * puts something else there — tuning live, a rewind, leaving full-screen.
     */
    private fun continueAfterCatchup() {
        if (!_catchupActive.value || pickOnItsWay) return
        val ch = _previewChannel.value ?: return
        val ended = playingCatchupProgramme ?: return
        val pick = picks.last
        viewModelScope.launch {
            val next = epgReader.programmeAfter(ch, ended.stopMs, custom.value, epgOffset.value, ctx.value.sourceIds)
            if (pick != picks.last || pickOnItsWay) return@launch // the viewer chose something else, or left
            when (CatchupContinue.decide(next?.startMs, next?.stopMs, System.currentTimeMillis())) {
                is CatchupContinue.Next.Programme -> next?.let { playCatchupProgramme(ch, it) }
                CatchupContinue.Next.Live -> {
                    // Caught up with the present: the next programme IS what is on air, so tune it.
                    _catchupActive.value = false
                    ensurePlaying(ch)
                }
                CatchupContinue.Next.Stop -> Unit // no guide beyond here — stop, as before
            }
        }
    }

    /**
     * The archive on screen stopped arriving ([OwnTVPlayer.archiveStalled]). A replay of a programme
     * still on air, or a rewind close to now, goes live instead of freezing; anything else stays with
     * the player's own recovery. The rule is core's [CatchupContinue.liveAfterStall].
     */
    private fun liveAfterStall() {
        if (pickOnItsWay) return
        val programmeStop = if (_catchupActive.value) playingCatchupProgramme?.stopMs else null
        val rewound = timeshift.offsetSec.value != null
        if (programmeStop == null && !rewound) return
        val watching = if (rewound) timeshift.watchingWallMs.value else null
        if (!CatchupContinue.liveAfterStall(programmeStop, watching, System.currentTimeMillis())) return
        _catchupActive.value = false // as [continueAfterCatchup]: the channel is tuned live, not replayed
        goToLive()
    }

    // ---- Live rewind / timeshift: the view model's half ---------------------------------------------
    // The state machine is [LiveTimeshift] (declared near the top, beside the other extracted helpers).
    // What is left here is what only this view model can do: turn an offset into an archive URL and put
    // it on screen, and the HUD-facing wrappers that add the channel currently being previewed.

    /** How far behind live the picture is. Null at the live edge. */
    val timeshiftOffsetSec: StateFlow<Int?> = timeshift.offsetSec

    /** True when the channel on screen records an archive, or is saved on this device — the HUD
     *  then offers "Rewind" on live. */
    val canRewindLive: StateFlow<Boolean> =
        combine(_previewChannel, live.localTimeshift) { ch, copy -> ch?.catchup == true || (ch != null && copy != null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The user came back to a channel whose copy was kept: where they were, for "Resume from
     *  buffer / Go live". Null when there is nothing to offer. */
    val timeshiftResumeAt: StateFlow<Long?> = live.localTimeshift.map { it?.resumeAtWallMs }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun resumeTimeshift() {
        val at = timeshiftResumeAt.value ?: return
        live.dismissResumeOffer()
        live.seekTimeshift(at)
    }

    fun dismissTimeshiftResume() = live.dismissResumeOffer()

    /** The wall-clock holes in the saved copy on screen, for the rewind bar. */
    fun timeshiftGaps(): List<LongRange> = live.localGaps()

    /** The channel on screen plays from its saved copy. */
    val onLocalCopy: StateFlow<Boolean> = live.localTimeshift.map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Settings → Live rewind step (default 30 s), read live so a change applies without a restart. */
    private val rewindStepSec: StateFlow<Int> = settings.liveRewindStepSec
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            tv.own.owntv.core.settings.SeekSteps.DEFAULT_LIVE_REWIND_STEP_SEC,
        )

    /** One press of the archive rewind/forward buttons. */
    fun rewindLive() = scrubLive(rewindStepSec.value)
    fun forwardLive() = scrubLive(-rewindStepSec.value)

    // ---- "Go back to…" — aim at a point in the archive instead of nudging toward it ----------------
    // The rewind button moves 30 s a press, so three hours back is a held key and a crawling counter.
    // These jump straight there. Same archive machinery, just a bigger offset, so nothing about how a
    // stream is opened changes.

    /** Offsets offered for [ch], nearest first. Empty when the channel has no archive. */
    fun catchupJumpOptions(ch: ChannelEntity): List<Int> = timeshift.jumpOptions(ch)

    /** Offsets for the channel on screen — the player HUD's "Go back to…" list. */
    fun currentJumpOptions(): List<Int> = rewindChannel()?.let { catchupJumpOptions(it) } ?: emptyList()

    /** Archive depth of [ch] / of the channel on screen, in seconds — the bound the exact-time picker
     *  clamps its day and HH:MM wheels to. */
    fun catchupWindowOf(ch: ChannelEntity): Int = if (!timeshift.canRewind(ch)) 0 else timeshift.windowSec(ch)
    fun currentCatchupWindowSec(): Int = rewindChannel()?.let { catchupWindowOf(it) } ?: 0

    /** The start of the programme on air on the channel on screen, when the archive still reaches it —
     *  the first row of the player's "Go back to…" list. Looked up as the list opens rather than taken
     *  from [nowNext], which is debounced and can still hold the previous channel's programme for a
     *  moment after a zap; core bounds the wait, so the list never hangs on a network guide. */
    suspend fun currentProgrammeStart(): tv.own.owntv.core.live.CatchupProgrammeStart? {
        val ch = _previewChannel.value ?: return null
        return tv.own.owntv.core.live.CatchupProgrammeStart.lookUp(epgReader, ch, custom.value, epgOffset.value, catchupWindowOf(ch))
    }

    /** Jump the channel already on screen to [offsetSec] behind live. */
    fun jumpBackTo(offsetSec: Int) {
        val ch = rewindChannel() ?: return
        if (!timeshift.canRewind(ch)) return
        rewinds(ch)
        _catchupActive.value = false // a live rewind, not a fixed programme: the HUD keeps its live chrome
        timeshift.beginAt(ch, offsetSec)
    }

    /** Open [ch] straight into its archive at [offsetSec] behind live, from the browse list — the
     *  channel is not playing yet, so this also arms CH+/CH− and records the watch, exactly as tuning
     *  it live would. Without that the channel-list overlay and zapping stay dead for the session. False when this profile
     *  may not play it. */
    suspend fun playCatchupAt(ch: ChannelEntity, offsetSec: Int): Boolean {
        if (!ch.catchup) return false
        picks.lookUp { viewerOf(ch) } ?: return false
        rewinds(ch)
        zapList.keepOrArmFor(ch)
        tuned(ch)
        _catchupActive.value = false
        timeshift.beginAt(ch, offsetSec)
        recordLiveHistory(ch, immediate = true)
        return true
    }

    /** Move [deltaSec] further back (+) or toward live (−) into the archive (also drives the timeline
     *  scrubber). */
    fun scrubLive(deltaSec: Int) {
        val ch = rewindChannel() ?: return
        rewinds(ch)
        timeshift.scrub(ch, deltaSec)
    }

    /** The viewer asks for a point in [ch]'s archive: what was picked before that no longer opens. A copy saved on this
     *  device is part of the channel that plays, so there is nothing to stop. */
    private fun rewinds(ch: ChannelEntity) {
        if (!ch.catchup) return
        picks.next()
        live.cancelTune()
    }

    /** Drop every trace of a live rewind. Anything that puts the channel back on a real-time stream has
     *  to call this — see [LiveTimeshift.clear]. */
    private fun clearTimeshift() { timeshift.clear() }

    /** Jump back to the real-time live edge (back on the fast ExoPlayer engine). */
    fun goToLive() {
        val onOwnCopy = live.localTimeshift.value != null && sourceSwitch.visit.value?.standIn != null
        clearTimeshift()
        // A version that stands in goes to its own live edge. Opening the channel again would bring back the one that failed.
        if (onOwnCopy) live.goToLive() else _previewChannel.value?.let { ensurePlaying(it) }
    }

    /** The player's "behind live" state and its button; one object, so the HUD keeps its measured state. */
    val hudGoLive = tv.own.owntv.player.HudGoLive(live.behindLiveMs, leaveRewind = ::goToLive, jump = live::goToLive)

    /**
     * Turn one point in [ch]'s archive into a playing stream — the "URL out" half of [LiveTimeshift],
     * and the only part of a rewind that needs this view model's collaborators.
     *
     * Returns the instant the archive really starts at (on the minute for Xtream), or null when no
     * archive URL can be built, or when the user reached the live edge while it was being resolved. A null hands
     * the picture back to live, so what was picked after this rewind goes first (see [LivePicks.awaitOpening]).
     */
    private suspend fun loadArchiveStream(ch: ChannelEntity, startMs: Long, offsetSec: Int): Long? {
        val found = withContext(Dispatchers.IO) {
            val source = sourceDao.getById(ch.sourceId) ?: return@withContext null
            val tz = settings.resolveCatchupTimeZone(source)
            archiveUrls.forTimeshift(ch, source, startMs, offsetSec, tz)?.let { it to source.userAgent }
        }
        // Judged after the wait, which can take seconds. What was picked while judging goes first as well.
        picks.awaitOpening()
        val allowed = viewerOf(ch) != null
        picks.awaitOpening()
        val (archive, sourceUa) = found ?: run {
            // The rewind hands back to the live edge from here (see LiveTimeshift.scheduleLoad), which
            // on its own looks exactly like the button doing nothing. Say why.
            _catchupUnavailable.tryEmit(Unit)
            return null
        }
        if (timeshift.offsetSec.value == null) return null // user jumped back to live meanwhile
        if (!allowed) return null
        // Keep the rewind instant semantic. The player HUD formats it with the current
        // localized context, so an in-session locale switch updates an already-visible subtitle.
        tuned(ch)
        leaveLive() // archive plays as a VOD-style mpv stream, not the live ExoPlayer channel
        player.play(
            url = archive.url,
            title = ch.name,
            logoUrl = ch.displayLogoUrl,
            isArchive = true,
            userAgent = sourceUa,
            httpHeaders = headersFor(ch),
            rewindStartMs = archive.startMs,
            contentKey = tv.own.owntv.core.player.catchupPinKey(ch),
            reconnectProvider = archive.reconnect,
        )
        return archive.startMs
    }

    fun toggleFavorite(channel: ChannelEntity) {
        if (_selected.value == LiveKey.Favorites) keptFavorites.touch(channel.id)
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            if (favoriteIds.value.contains(channel.id)) {
                userDataWriter.removeFavorite(pid, MediaType.LIVE, channel.id)
            } else {
                favoriteDao.add(FavoriteEntity(profileId = pid, mediaType = MediaType.LIVE, itemId = channel.id))
            }
        }
    }

    /** The picture in the page stops. A channel on its way to another app still opens there: Search comes here with each
     *  step off a channel, and nothing of the page is needed for it. */
    fun stopPreview() {
        previewJob?.cancel()
        cancelPendingZap()
        clearTimeshift()
        sourceSwitch.end()
        live.stop() // both engines, every watcher and the give-up alarm, and the reconnect link
        _previewChannel.value = null
        _paneChannel.value = null
    }

    /**
     * The programme currently airing on each of [channels] (channel id → title), looked up in ONE batch
     * against the stored bulk guide — same query the Home "On Now" rail uses. This powers the small
     * "current programme" subtitle under each channel row in the Live list and the in-player channel
     * overlay. Only the stored guide is consulted (no per-channel short-EPG API calls): a channel with no
     * guide simply has no entry here, and the row shows no second line. Returns only channels that
     * actually have something airing right now.
     */
    suspend fun nowPlayingFor(channels: List<ChannelEntity>): Map<Long, tv.own.owntv.core.parser.XtEpgEntry> =
        epgReader.nowProgrammesFor(channels, custom.value, epgOffset.value)

    /** Channel id → the programme airing now, for the second line, the time left and the progress of a row. */
    val nowProgrammes: StateFlow<Map<Long, tv.own.owntv.core.parser.XtEpgEntry>> get() = nowPlaying.programmes

    /** Changes when the guide of the rows moved: a list on screen then calls [ensureNowPlaying] again. */
    val nowProgrammesRound: StateFlow<Int> get() = nowPlaying.round

    /** [ensureNowPlaying] for as long as [loaded] is on screen: now, and again each time the guide moves or the profile
     *  changes. Does not return; the effect that calls it ends it. */
    suspend fun keepNowPlaying(loaded: List<ChannelEntity>) {
        nowPlaying.round.collect { ensureNowPlaying(loaded) }
    }

    /**
     * Fill in "now playing" for [loaded], querying **only what is missing**.
     *
     * The Live screen used to key a producer on the whole paging snapshot, so every appended page
     * re-asked for every channel already on screen, and a 60-second timer then repeated that for the
     * full set. Scrolled deep into a large category that is a dozen chunked queries a minute to learn
     * almost nothing new. The phone has always done it this way; this is the television adopting it.
     */
    fun ensureNowPlaying(loaded: List<ChannelEntity>) {
        if (loaded.isEmpty()) return
        // Away from the main thread: this comes with each page while the list scrolls.
        viewModelScope.launch(Dispatchers.Default) {
            val (round, missing) = nowPlaying.claimMissing(loaded, System.currentTimeMillis())
            if (missing.isEmpty()) return@launch
            try {
                readNowPlaying(missing, round, claimed = true)
            } finally {
                nowPlaying.release(missing, round)
            }
        }
    }

    // The ones with no guide are remembered too — otherwise they are re-queried on every single append,
    // which is most of the cost this removes.
    private suspend fun readNowPlaying(channels: List<ChannelEntity>, round: Int, claimed: Boolean) =
        nowPlaying.answered(channels, runCatching { nowPlayingFor(channels) }.getOrDefault(emptyMap()), round, claimed)

    /**
     * Re-read [loaded] because the programmes have turned over.
     *
     * Called on the **minute boundary** by the screen, not 60 seconds after it opened: a programme
     * changes on the minute, so a timer started from mount shows rows changing up to 59 seconds late
     * and at different instants from one another.
     *
     * Each call runs on its own: the Live list and an overlay over it tick on the same minute, and
     * a shared job let the second call cancel the first, so only one of the two lists turned over.
     * The lookups read the database only, so two of them at once cost little.
     */
    fun refreshNowPlaying(loaded: List<ChannelEntity>) {
        if (loaded.isEmpty()) return
        viewModelScope.launch(Dispatchers.Default) { readNowPlaying(loaded, nowPlaying.round.value, claimed = false) }
    }

    private suspend fun currentProfileId(): Long? {
        val preferred = settings.activeProfileId.first()
        return if (preferred >= 0) profileDao.resolveExistingProfileId(preferred) else null
    }

    private fun pagingSource(key: LiveKey, c: Ctx, query: String, sort: SettingsRepository.SortMode, cust: SectionCustomizations = custom.value): PagingSource<Int, ChannelEntity> =
        livePagingSource(
            key = key,
            profileId = c.profileId,
            sourceIds = c.sourceIds,
            query = query,
            sort = sort,
            channelDao = channelDao,
            customCategoryDao = customCategoryDao,
            contextKey = { folderContextKeys.value[it] },
            hasManualOrder = { it in orderedContexts.value },
            linkedFolders = cust::foldersOf,
        )

    fun enterMoveMode(channel: ChannelEntity, key: LiveKey) {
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
                is LiveKey.Folder -> channelDao.snapshotByCategoryManual(key.id, pid, contextKey, alpha, 5000)
                is LiveKey.Custom -> customCategoryDao.listChannels(pid, key.id, ctx.value.sourceIds.ifEmpty { listOf(-1L) }, custom.value.foldersOf(key.id), sortMode.value, 5000)
                LiveKey.Favorites -> channelDao.snapshotFavoritesManual(pid, contextKey, ctx.value.sourceIds.ifEmpty { listOf(-1L) }, 5000)
                // Catch-up joins History/All as a computed view: it has no stored order to move within.
                LiveKey.History, LiveKey.All, LiveKey.Catchup -> return@launch
            }
            val idx = items.indexOfFirst { it.id == channel.id }
            if (idx < 0) return@launch
            _moveState.value = ChannelMoveState(items, idx, contextKey)
        }
    }

    /** Takes the item being moved out and puts it back at [target]; the rest close up around it. */
    /** Takes the item at [from] out and puts it back at [to]; the rest close up around it. */
    fun move(from: Int, to: Int) {
        val s = _moveState.value ?: return
        if (from !in s.items.indices || to !in s.items.indices || from == to) return
        val list = s.items.toMutableList().apply { add(to, removeAt(from)) }
        _moveState.value = s.copy(items = list, activeIndex = to, carried = s.carried + s.items[from].id)
    }

    fun commitMove() {
        val s = _moveState.value ?: return
        _moveState.value = null
        // The kept channels hold on to the order from before the move.
        keptFavorites.clear()
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            contentOrderDao.saveMove(pid, MediaType.LIVE, s.contextKey, s.items.map { it.id }, s.carried)
        }
    }

    fun cancelMove() {
        _moveState.value = null
    }

    /** Whether [channel] can be taken out of [key] by itself: not when the category follows its whole folder. */
    fun canRemoveFromCategory(channel: ChannelEntity, key: LiveKey.Custom): Boolean = !custom.value.follows(key, channel.categoryId)

    /** Take [channel] out of the custom category [key] only. If it had been moved out of its provider
     *  folder into here, it goes back there — the same as deleting the whole category does. */
    fun removeFromCustomCategory(channel: ChannelEntity, key: LiveKey.Custom) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            userDataWriter.removeCustomCategoryMember(pid, MediaType.LIVE, key.id, channel.id)
            val itemKey = CustomizeKeys.channel(channel)
            custom.value.movedFromOrigin[itemKey]?.let { origin ->
                customize.setItemMovedFromOrigin(pid, MediaType.LIVE, itemKey, origin, moved = false)
            }
        }
    }

    fun removeFromHistory(channelId: Long) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            userDataWriter.removeHistory(pid, MediaType.LIVE, channelId)
        }
    }

    private fun countFlow(key: LiveKey, c: Ctx, hiddenCats: Set<Long>, sealedCats: Set<Long>, linked: Map<String, List<Long>>): Flow<Int> =
        liveCountFlow(key, c.profileId, c.sourceIds, hiddenCats, channelDao, customCategoryDao, { linked[it].orEmpty() }, sealedCats)

    internal companion object {
        const val ENGINE_TAG = "LiveEngine"

        /** How long a channel must stay tuned before it counts as watched — see [recordLiveHistory]. */
        const val HISTORY_DEBOUNCE_MS = 5_000L
        /** The preview pane's video ceiling on a 2 GB TV. */
        const val PREVIEW_MAX_HEIGHT = 720
        const val TAG = "OwnTVHome"
        // In-player channel lists: one category is normally far smaller, but cap the uncategorized
        // → All Channels fallback so a huge playlist can't be pulled into memory on every tune.
        const val ZAP_LIST_LIMIT = 2_000

        // The CH+/- timing constants (ZAP_TUNE_DELAY_MS, ZAP_ISOLATED_PRESS_MS) live in ZapTuneDelay.kt.
        const val HISTORY_LIST_LIMIT = 30
        /** How long a remembered category may wait for the complete rail before the channel's own
         *  folder is used instead — a startup must not hold the list on a slow, large playlist. */
        private const val RAIL_WAIT_MS = 2_000L
        /** Half of what a list reads first, so the row in focus is in the middle of it. */
        private const val ROWS_BEFORE_FOCUS = 60
        val defaultRail = listOf(
            LiveRailItem(LiveKey.Favorites, icon = OwnTVIcon.FAVORITE),
            LiveRailItem(LiveKey.History, icon = OwnTVIcon.HISTORY),
            LiveRailItem(LiveKey.All),
        )

        /** [defaultRail] without All when the user hid it ([builtIns]). What can go back has a page of its own. */
        fun builtInLists(builtIns: LiveBuiltIns = LiveBuiltIns()): List<LiveRailItem> =
            if (builtIns.showAll) defaultRail else defaultRail.filter { builtIns.shows(it.key) }

        /** Channels of one playlist that can go back. More than any has; only a playlist that is broken reaches it. */
        const val WATCHBACK_LIMIT = 30_000
        const val WATCHBACK_READ_MS = 2_000L

        /** Where Live TV lands when nothing else is chosen — core's rule, shared with the phone. */
        fun fallbackKey(rail: List<LiveRailItem>): LiveKey = liveLandingKey(rail, { it.key }, { it.sealed })
        const val ZAP_WINDOW_HALF = 50 // channels loaded on each side of the tuned channel for CH+/-
        /**
         * How long a channel that HAS played may stay stalled before it goes to mpv — see
         * [LiveExoWatchdog].
         *
         * DERIVED from the engine's own death verdict rather than chosen independently. The two numbers
         * had drifted badly apart: this was a flat 30s while the engine calls a stalled feed dead at 12s
         * and reconnects at 13.5s, so the handoff sat through two of the engine's own reconnect attempts
         * — fifteen seconds of frozen picture spent waiting for a recovery that had already been tried
         * and failed.
         *
         * The grace on top is one reconnect's worth: the engine's first retry gets a fair chance to
         * actually open before the channel is offered to the other player. Sitting through a SECOND one
         * is what this no longer does.
         */

        /** How long mpv gets to produce a picture before the channel moves to the next rung of the
         *  ladder — see [watchMpvOutcome]. Looser than ExoPlayer's: mpv runs its own open watchdog
         *  (10s) plus a retry and a format alternate underneath this one, and cutting in before that
         *  finishes would throw away attempts that often succeed. */
        const val MPV_OPEN_TIMEOUT_MS = 35_000L

        /** Resolved "now playing" titles kept at once. Big enough for a large category plus the
         *  overlays that share the map, small enough that it cannot grow with the catalogue. */
        const val MAX_NOW_PLAYING = 2_000

        /** How long the focus rests on a channel before its programmes are read, as on a group before it opens. */
        const val REST_MS = 250L
    }
}
