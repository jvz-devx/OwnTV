package tv.own.owntv.features.shell

import tv.own.owntv.player.atPane
import tv.own.owntv.player.playLocalFiles
import tv.own.owntv.player.playJellyfinMusic
import tv.own.owntv.player.playJellyfinFiles

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import tv.own.owntv.core.epg.displayLogoUrl
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.koin.androidx.viewmodel.ext.android.getViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.launcher.LauncherDeepLink
import tv.own.owntv.core.launcher.LauncherIntegrationRepository
import tv.own.owntv.core.launcher.LauncherLaunch
import tv.own.owntv.features.update.UpdateDialog
import tv.own.owntv.features.downloads.DownloadsScreen
import tv.own.owntv.features.epg.EpgScreen
import tv.own.owntv.features.home.HomeScreen
import tv.own.owntv.features.home.HomeViewModel
import tv.own.owntv.features.live.LiveScreen
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.marksOf
import tv.own.owntv.features.look.LookChooser
import tv.own.owntv.features.look.LookChooserPage
import tv.own.owntv.features.look.LookExample
import tv.own.owntv.features.look.intro.LocalFocusHeld
import tv.own.owntv.features.look.intro.LocalIntroGoals
import tv.own.owntv.features.look.rememberLookExampleArt
import tv.own.owntv.features.movies.MoviesScreen
import tv.own.owntv.features.more.MoreCountsViewModel
import tv.own.owntv.features.movies.MovieViewModel
import tv.own.owntv.features.search.SearchScreen
import tv.own.owntv.features.search.SearchViewModel
import tv.own.owntv.features.search.VoiceWays
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.features.series.SeriesScreen
import tv.own.owntv.features.series.SeriesViewModel
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.core.settings.RemoteShortcutAction
import tv.own.owntv.core.settings.RemoteShortcutBindings
import tv.own.owntv.core.ui.findActivity
import tv.own.owntv.player.AudioBarRoom
import tv.own.owntv.player.MiniPlayer
import tv.own.owntv.player.MpvVideoSurface
import tv.own.owntv.player.OwnTVPlayer
import tv.own.owntv.player.PlayerHud
import tv.own.owntv.features.shell.components.AvatarPickerDialog
import tv.own.owntv.features.shell.components.ExitDialog
import tv.own.owntv.features.shell.components.IncompleteRestoreDialog
import tv.own.owntv.features.shell.components.SettingsScreen
import androidx.compose.ui.res.stringResource
import tv.own.owntv.player.alignment
import tv.own.owntv.player.OpeningArt
import tv.own.owntv.player.OpeningChannel
import tv.own.owntv.player.OpeningTitle
import tv.own.owntv.player.hasPicture
import tv.own.owntv.player.pictureSign
import tv.own.owntv.player.shownChannelName
import tv.own.owntv.player.shownTitle
import tv.own.owntv.features.vod.lookUp
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LocalLookScreen
import tv.own.owntv.ui.look.coversColumn
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.accentSeed
import tv.own.owntv.ui.look.LookPage
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.LookPreferences
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.components.LocalRemoteShortcuts
import tv.own.owntv.ui.components.RemoteShortcutEnvironment
import tv.own.owntv.ui.components.showFavourite
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.displayText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Number visibility for channel captions, including logo fallbacks shared by several pages. */
internal val LocalShowChannelNumbers = androidx.compose.runtime.compositionLocalOf { true }

/** Which layer currently holds focus (drives Back navigation). */
private enum class ShellLayer { SIDEBAR, CONTENT }

/** The remote's shortcuts that act on the one player, or on the channel it shows. */
private val PlayerShortcuts = setOf(
    RemoteShortcutAction.PLAY_PAUSE,
    RemoteShortcutAction.PREVIOUS_CHANNEL,
    RemoteShortcutAction.RETURN_TO_LIVE,
    RemoteShortcutAction.ENTER_MINI_PLAYER,
    RemoteShortcutAction.ENTER_AUDIO_MODE,
    RemoteShortcutAction.TOGGLE_FAVORITE,
    RemoteShortcutAction.RECORD_OR_DOWNLOAD,
)

/** Player presentation: hidden, fullscreen, docked mini-player, or audio-only now-playing bar. */
internal enum class PlayerMode { NONE, FULLSCREEN, MINI, AUDIO, AUDIO_HUD }

/**
 * The MD3 shell: a fixed navigation panel (Layer 1) plus the active destination. Settings is a
 * single-pane sectioned screen; browse sections keep the Folder Rail → Content → Preview layout.
 */
@Composable
fun OwnTVShell(
    section: State<MainSection>,
    visibleSections: Set<MainSection>,
    onSelectSection: (MainSection) -> Unit,
    themeMode: ThemeMode,
    uiZoomPercent: Int,
    onSetZoom: (Int) -> Unit,
    fontCustomization: tv.own.owntv.core.theme.FontCustomization,
    onSetFontCustomization: (tv.own.owntv.core.theme.FontCustomization) -> Unit,
    avatarId: Int,
    onSetAvatar: (Int) -> Unit,
    modifier: Modifier = Modifier,
    // The active profile's own picture, and the two things that can be done to it. Blank = none.
    avatarPath: String = "",
    onSetCustomAvatar: (java.io.File) -> Unit = {},
    onClearCustomAvatar: () -> Unit = {},
    profileName: String,
    sourceSummary: String?,
    playlists: List<tv.own.owntv.core.database.entity.SourceEntity> = emptyList(),
    activePlaylistId: Long = -1L,
    onSelectPlaylist: (Long) -> Unit = {},
    weatherInfo: tv.own.owntv.core.weather.WeatherInfo? = null,
    weatherFahrenheit: Boolean = false,
    activeProfileId: Long?,
    pendingDeepLink: LauncherDeepLink?,
    onDeepLinkConsumed: () -> Unit,
    isOffline: Boolean = false,
    onExitApp: () -> Unit,
    onSwitchProfile: () -> Unit,
    // Called once the profile's start-up choice has been applied; the splash waits for it.
    onStartupSettled: () -> Unit = {},
    // Settings opens the introduction over all of this; it gives the focus back to its row.
    onOpenIntroduction: () -> Unit = {},
) {
    // Read it only in callbacks, in [OnSection] and in [Apart]: anywhere else the whole shell is composed again for
    // each item of the menu.
    val selectedSection by section
    val inSettings by remember(section) { derivedStateOf { section.value == MainSection.SETTINGS } }
    val noSourceLabel = stringResource(R.string.shell_no_source)
    tv.own.owntv.features.downloads.DownloadDestinationDialogs()
    val subtitleLoadFailed = stringResource(R.string.content_subtitle_load_failed)

    val scope = rememberCoroutineScope()
    val sidebarFocus = remember { FocusRequester() }
    val focusRail = {
        runCatching { sidebarFocus.requestFocus() }
        Unit
    }
    val contentFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val contentLtr = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Ltr
    val homeFirstRowFocus = remember { FocusRequester() }
    var focusedLayer by remember { mutableStateOf(ShellLayer.SIDEBAR) }
    var showExit by remember { mutableStateOf(false) }
    var showAvatarPicker by remember { mutableStateOf(false) }
    var showAvatarChooser by remember { mutableStateOf(false) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    // Held by the Activity-scoped ShellViewModel, so a recreation (a script-family language switch)
    // does not close a film that is playing.
    val shellVm = org.koin.androidx.compose.koinViewModel<ShellViewModel>()
    var playerMode by shellVm.playerMode
    // Deep-link: the Guide's "Add EPG" button switches to Settings and opens EPG Sources → add.
    var openEpgAdd by remember { mutableStateOf(false) }
    // Files' "Add Jellyfin server": Settings opens on Sources with the add form up.
    var openSourceAdd by remember { mutableStateOf(false) }
    // Setup's "Add a TV guide" lands on the same page once the shell is up.
    LaunchedEffect(Unit) {
        if (PendingShellRequest.addEpg) {
            PendingShellRequest.addEpg = false
            openEpgAdd = true
            onSelectSection(MainSection.SETTINGS)
        }
    }
    // One-shot: set when leaving the player so the returning browse screen re-focuses the item you played.
    // Under the introduction the focus is still elsewhere. It ends on the first item of the page and not on the menu.
    val focusHeld = LocalFocusHeld.current
    val opensUnderIntro = remember { focusHeld }
    val introGoals = LocalIntroGoals.current
    var restoreFocus by remember { mutableStateOf(opensUnderIntro) }
    // The page under the player that fills the screen is still there. Only when it opened the player itself, with OK on
    // what it shows: then no window of it is open, and going back to it is the same as opening it again.
    var pagesStay by remember { mutableStateOf(false) }
    val liveVideoPlace = remember { tv.own.owntv.player.LiveVideoPlace() }
    val pageFade = remember { PageFade() }
    val pageGoesMs = tv.own.owntv.ui.stage.pageMotionMs(PageFade.GOES_MS)
    val pageComesMs = tv.own.owntv.ui.stage.pageMotionMs(PageFade.COMES_MS)
    // Something was asked for and the player has no picture of it yet. Read only where that is drawn.
    val playerOpens = remember { mutableStateOf(false) }
    var pagesCurrent by remember { mutableStateOf(true) }
    val restoreNow by remember { derivedStateOf { restoreFocus && pagesCurrent } }
    var searchReturn by remember { mutableStateOf<MainSection?>(null) }
    var restoreTrendingSearchFocus by remember { mutableStateOf(false) }
    var trendingSearchActive by remember { mutableStateOf(false) }
    val player = koinInject<OwnTVPlayer>()
    val channelVersions = koinInject<tv.own.owntv.core.live.ChannelVersions>()
    // Docked mini-player size (% of screen width) + position, configurable in Settings and from the
    // mini-player's own controls. Read straight from settings so both entry points stay in sync.
    val settingsRepo = koinInject<tv.own.owntv.core.settings.SettingsRepository>()
    val remoteFiles = koinInject<tv.own.owntv.core.files.RemoteFiles>()
    val remoteShortcutsEnabled by settingsRepo.chNavEnabled.collectAsStateWithLifecycle(initialValue = true)
    val audioBackKeepsPlaying by settingsRepo.audioBackKeepsPlaying.collectAsStateWithLifecycle(initialValue = true)
    val clockColors by settingsRepo.clockColors.collectAsStateWithLifecycle(initialValue = tv.own.owntv.core.settings.ClockColors())
    val remoteShortcutBindings by settingsRepo.remoteShortcutBindings.collectAsStateWithLifecycle(
        initialValue = RemoteShortcutBindings.defaults,
    )
    val miniSizePct by settingsRepo.miniPlayerSizePct.collectAsStateWithLifecycle(initialValue = tv.own.owntv.core.player.MiniPlayerSize.DEFAULT)
    val miniPosName by settingsRepo.miniPlayerPosition.collectAsStateWithLifecycle(initialValue = tv.own.owntv.core.player.MiniPlayerPosition.DEFAULT.name)
    val miniPos = tv.own.owntv.core.player.MiniPlayerPosition.fromName(miniPosName)
    // Reaching the mini player: the mini window floats above the content panel, so D-pad focus
    // search has no spatial path into it from most screens. These are the three deliberate ways in:
    // the rail's Now Playing item, long-press Back, and the media keys.
    val miniEntryFocus = remember { FocusRequester() }
    val audioEntryFocus = remember { FocusRequester() }
    // The browse UI is one focus group with a restorer, so handing focus back to it after the mini
    // player returns to the exact control the user left rather than to the top of the screen.
    val shellContentFocus = remember { FocusRequester() }
    // Whether anything in the shell holds focus. Only read when a prompt closes, so not Compose state.
    val shellHasFocus = remember { booleanArrayOf(false) }
    // Where ▶ out of the Stage rail returns to: the content, exactly as it was left.
    val contentAreaFocus = remember { FocusRequester() }
    var homeEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    // The guide's entry hook: the TV Guide, or Live TV in Guide view (null while Live TV shows its list).
    var guideEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var watchbackEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var vodEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var filesLastPlayed by remember { mutableStateOf<String?>(null) }
    var searchEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    // Search opened from the rail leaves focus there, like every section; the remote's Search key,
    // Home's trending search and the way back from a "Go to" go straight into it.
    var searchTakesFocus by remember { mutableStateOf(true) }
    var moreEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var settingsEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var sportsEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    // Home's Live sports row opens a match page through the same request the player's Match button uses.
    val sportsMatchRequests = koinInject<tv.own.owntv.features.sports.SportsPlayback>()
    // More › Settings opens Settings at a group, or with its search open.
    var settingsStart by remember { mutableStateOf<tv.own.owntv.features.shell.components.SettingsStart?>(null) }
    // The page that chooses the background, opened from Settings and in its place; and where Settings was then.
    var openedLookChooser by remember { mutableStateOf<LookChooser?>(null) }
    var settingsPlace by remember { mutableStateOf<tv.own.owntv.features.shell.components.SettingsPlace?>(null) }
    val lookPreferences = koinInject<LookPreferences>()
    // Its drawings, from the moment its row in Settings has the focus until Settings is left.
    val lookArt = androidx.compose.runtime.key(inSettings) { rememberLookExampleArt() }
    val lookDensity = androidx.compose.ui.platform.LocalDensity.current
    // The playlist pill's place on screen, where the playlist menu redraws it above its scrim.
    var playlistPillBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var miniHasFocus by remember { mutableStateOf(false) }
    val subtitleController = koinInject<tv.own.owntv.core.subtitles.SubtitleController>()
    val subtitleContext by subtitleController.current.collectAsStateWithLifecycle()
    val subtitleFolder by settingsRepo.subtitleFolder.collectAsStateWithLifecycle(null)
    var showSubtitleSearch by remember { mutableStateOf(false) }
    // Local subtitle-file picker — the same TV-safe in-app browser local M3U import uses.
    var showLocalSubPicker by remember { mutableStateOf(false) }
    // "Find in folder": the folder's subtitle list, and the folder browser that chooses it (first use, or
    // "Change folder"). Two separate windows — a popup opened inside another loses the popup theme.
    var showFolderSubs by remember { mutableStateOf(false) }
    var showSubFolderPicker by remember { mutableStateOf(false) }
    val localSubToast = tv.own.owntv.ui.components.rememberInAppToast()
    // Metadata allowance: tell the user ONCE per app start that their daily share of the shared
    // metadata service is gone, rather than letting posters and plots quietly stop appearing. Lives in
    // the shell because it can happen on any screen, and the shell is the one toast that is always
    // composed. `remember` (not rememberSaveable) is the once-per-launch scope we want.
    val metadataBudget = koinInject<tv.own.owntv.core.metadata.MetadataBudget>()
    val budgetRefusedAt by metadataBudget.refusedAt.collectAsStateWithLifecycle()
    var budgetNoticeShown by remember { mutableStateOf(false) }
    val budgetNotice = androidx.compose.ui.res.stringResource(tv.own.owntv.R.string.settings_metadata_limit_reached)
    LaunchedEffect(budgetRefusedAt) {
        if (budgetRefusedAt > 0L && !budgetNoticeShown) {
            budgetNoticeShown = true
            localSubToast.show(budgetNotice)
        }
    }
    val mpvEngine = remember(player) { tv.own.owntv.player.MpvPlaybackEngine(player) }
    // Audio focus + MediaSession. This is the only place that knows which engine currently owns
    // the speaker, so it hands that engine over and takes it back when the player closes.
    val playbackSession = koinInject<tv.own.owntv.player.PlaybackSession>()
    val launcherIntegrationRepository = koinInject<LauncherIntegrationRepository>()
    val homeVm = org.koin.androidx.compose.koinViewModel<HomeViewModel>()
    // Home reads its rows while the rest of the shell is composed. The effect further down asks from then on, under the
    // same conditions. The shell is only composed once the profile is known and its PIN was given.
    val homeRequests = remember(homeVm) {
        HomeRequests { homeVm.refresh(it) }.also { requests ->
            val isHome = Snapshot.withoutReadObservation { section.value == MainSection.HOME && playerMode == PlayerMode.NONE }
            if (isHome && activeProfileId != null && activeProfileId >= 0) requests.early(activeProfileId, activePlaylistId)
        }
    }
    val movieVm = org.koin.androidx.compose.koinViewModel<MovieViewModel>()
    val seriesVm = org.koin.androidx.compose.koinViewModel<SeriesViewModel>()
    val searchVm = org.koin.androidx.compose.koinViewModel<SearchViewModel>()
    // Same activity-scoped instances the Live/Guide screens use — lets the fullscreen HUD zap channels
    // up/down (CH+/CH-). Guide tunes start through LiveViewModel too (they set zapSource = LIVE_TV), so
    // there is exactly ONE zap path: liveVm's. The Guide keeps its own EpgViewModel only for the grid.
    val liveVm = org.koin.androidx.compose.koinViewModel<LiveViewModel>()
    // "Previous" from the system media controls on a live channel goes back a channel, "Next" one down the list.
    DisposableEffect(playbackSession, liveVm) {
        playbackSession.livePrevious = { liveVm.previousChannel() }
        playbackSession.liveNext = { liveVm.zap(1) }
        onDispose {
            playbackSession.livePrevious = null
            playbackSession.liveNext = null
        }
    }
    val epgVm = org.koin.androidx.compose.koinViewModel<tv.own.owntv.features.epg.EpgViewModel>()
    val liveCanZap by liveVm.canZap.collectAsStateWithLifecycle()
    // Full-screen is running on the ExoPlayer engine (a promoted Live preview) rather than mpv.
    val liveOnExo by liveVm.liveOnExo.collectAsStateWithLifecycle()
    val previousLiveChannel by liveVm.previousChannelTarget.collectAsStateWithLifecycle()
    // A catch-up archive programme is playing (Guide "Watch from start" or the Live TV catch-up picker)
    // rather than the live stream — the HUD swaps live-only controls for the VOD ones.
    val catchupActive by liveVm.catchupActive.collectAsStateWithLifecycle()
    val vodExoActive by player.exoActiveState.collectAsStateWithLifecycle()
    // Auto frame rate: only ever applied to the FULL-SCREEN surface (never the mini-player or the
    // in-pane Live preview) — see FrameRateController.
    val autoFrameRateFilms by settingsRepo.autoFrameRateFilms.collectAsStateWithLifecycle(initialValue = false)
    val autoFrameRateLive by settingsRepo.autoFrameRateLive.collectAsStateWithLifecycle(initialValue = false)
    val afrMatchResolution by settingsRepo.afrMatchResolution.collectAsStateWithLifecycle(initialValue = false)
    val afrPauseSecs by settingsRepo.afrPauseSecs.collectAsStateWithLifecycle(initialValue = 0)
    // ...and the one-time suggestion to turn it on, for the 25-fps-on-60-Hz judder the direct render path
    // cannot fix by itself. `true` until the flag is read, so it can never flash on first frame.
    val afrPrompted by settingsRepo.autoFrameRatePrompted.collectAsStateWithLifecycle(initialValue = true)
    // Direct tune (type a channel number on the remote). Settings › Live TV › Channel numbers; default on.
    val directTuneEnabled by settingsRepo.directTune.collectAsStateWithLifecycle(initialValue = true)
    val playerRemoteOptions by settingsRepo.playerRemoteOptions.collectAsStateWithLifecycle(initialValue = tv.own.owntv.core.settings.PlayerRemoteOptions())
    // "Prefer EPG logos": start following the setting once, here rather than in Application.onCreate —
    // the store queries nothing at all while the toggle is off, so cold start stays free of EPG reads.
    val epgDaoForLogos = koinInject<tv.own.owntv.core.database.dao.EpgDao>()
    val customizeForLogos = koinInject<tv.own.owntv.core.customize.CustomizationStore>()
    val logoScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        // Off the main thread: with a feed's logos on, each write of a guide sync builds the whole map again.
        tv.own.owntv.core.epg.EpgLogoStore.start(logoScope + Dispatchers.Default, settingsRepo, epgDaoForLogos, customizeForLogos)
    }
    // Live rewind / timeshift: whether the live channel supports catch-up, and how far behind live we are.
    val canRewindLive by liveVm.canRewindLive.collectAsStateWithLifecycle()
    // The offset itself ticks once a second while an archive plays. Held as State and deliberately NOT
    // read here — reading it in the shell's own scope invalidated the whole shell body every second.
    // It is handed to the HUD as a lambda, so only the HUD reads the ticking value; the shell needs
    // just the on/off fact, which changes when the user enters or leaves the rewind and no oftener.
    val timeshiftOffsetState = liveVm.timeshiftOffsetSec.collectAsStateWithLifecycle()
    val watchingWallState = liveVm.watchingWallMs.collectAsStateWithLifecycle()
    val onLocalCopy by liveVm.onLocalCopy.collectAsStateWithLifecycle()
    val timeshifted by remember(liveVm) {
        liveVm.timeshiftOffsetSec.map { it != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(false)
    // Which section armed the current fullscreen stream — picks whose channel list CH+/CH- step through.
    var zapSource by shellVm.zapSource
    // The multi-day guide for the rewind timeline is read only while it can be shown (the same test
    // the HUD applies below); otherwise its query would re-run on every channel-list focus step.
    val wantTimeline = playerMode == PlayerMode.FULLSCREEN && zapSource == MainSection.LIVE_TV && !catchupActive && canRewindLive
    val timeline by remember(liveVm, wantTimeline) {
        if (wantTimeline) liveVm.timeline else flowOf(null)
    }.collectAsStateWithLifecycle(null)
    // In-player channel-list overlay (Left while controls hidden, live only).
    var showChannelList by remember { mutableStateOf(false) }
    // In-player watch-history list (Right while controls hidden, live only).
    var showHistoryList by remember { mutableStateOf(false) }
    // Multiview: the grid, while it is up, and which tile is waiting for a channel to be picked.
    val multiviewEnabled by settingsRepo.multiviewEnabled.collectAsStateWithLifecycle(false)
    val recordWatchingEnabled by settingsRepo.recordWhatImWatching.collectAsStateWithLifecycle(false)
    val liveLeftRightRewinds by settingsRepo.liveLeftRightRewinds.collectAsStateWithLifecycle(false)
    val multiviewTileCount by settingsRepo.multiviewTiles.collectAsStateWithLifecycle(
        tv.own.owntv.core.live.DEFAULT_MULTIVIEW_TILES,
    )
    val enginePool = koinInject<tv.own.owntv.player.LiveEnginePool>()
    val streamRegistry = koinInject<tv.own.owntv.core.live.OpenStreamRegistry>()
    var multiview by remember { mutableStateOf<tv.own.owntv.player.MultiviewGrid?>(null) }
    // Publish the active engine to the system (audio focus + MediaSession), and detach when the player
    // is closed — an inactive session must not keep answering the TV's transport keys or the Assistant.
    // During Multiview that is the tile with the sound; the preview engine it used to stay on is stopped.
    val multiviewAudibleEngine = multiview?.let { it.pool.peek(it.audible) }
    LaunchedEffect(liveOnExo, playerMode, multiviewAudibleEngine) {
        playbackSession.attach(
            when {
                multiview != null -> multiviewAudibleEngine
                playerMode == PlayerMode.NONE -> null
                liveOnExo -> liveVm.previewEngine
                else -> mpvEngine
            },
        )
    }
    // The pool outlives this composable (it is app-wide), the grid state does not. If the shell is torn
    // down with the grid up, release its engines and stream claims, or they play on as ghosts that
    // refuse later tiles and recordings.
    val currentMultiview by rememberUpdatedState(multiview)
    DisposableEffect(Unit) {
        onDispose { currentMultiview?.releaseAll() }
    }
    // Channels kept from the Live list (the second way into the grid). Pressing play on any channel is
    // what says "now": the grid opens with them already in it, and the selection is spent.
    val multiviewSelection by liveVm.multiviewSelection.collectAsStateWithLifecycle()
    val zapChannels by liveVm.zapChannels.collectAsStateWithLifecycle()
    val zapListTitle by liveVm.zapListTitle.collectAsStateWithLifecycle()
    val zapListKey by liveVm.zapListKey.collectAsStateWithLifecycle()
    // Favorites and History have no provider name to show — their labels are UI strings, so the overlay
    // used to head both of them "All channels".
    // Read unconditionally and chosen by a plain function: a composable call skipped on one side of `?:`
    // changed this screen's group structure, and the player below — video surface and HUD — was rebuilt
    // whenever the channel browser's heading switched between a built-in rail and a named category.
    val favoritesTitle = stringResource(R.string.content_category_favorites)
    val historyTitle = stringResource(R.string.content_category_recently_watched)
    val catchupTitle = stringResource(R.string.content_catchup)
    val allChannelsTitle = stringResource(R.string.content_category_all_channels)
    val anyChannelsTitle = stringResource(R.string.content_channel_overlay_title)
    // Null for a list without a name of its own, such as the channels showing one match. It is not all channels.
    fun builtInListTitle(key: LiveKey?): String? = when (key) {
        LiveKey.Favorites -> favoritesTitle
        LiveKey.History -> historyTitle
        LiveKey.Catchup -> catchupTitle
        LiveKey.All -> allChannelsTitle
        else -> null
    }
    val showCategoryBrowser by liveVm.showCategoryBrowser.collectAsStateWithLifecycle()
    val browserRailItems = liveVm.railItems.collectAsStateWithLifecycle().value.let { all -> remember(all) { all.filterNot { it.sealed } } }
    // By the name the group column shows it under, so the two agree also after a rename.
    val zapOverlayTitle = remember(browserRailItems, zapListKey) { browserRailItems.firstOrNull { it.key == zapListKey }?.title?.takeIf { it.isNotBlank() } }
        ?: zapListTitle ?: builtInListTitle(zapListKey)
    // The channel browser's right-hand list (◀◀ in the player) and its heading.
    val peekChannels by liveVm.peekChannels.collectAsStateWithLifecycle()
    val peekKey by liveVm.peekKey.collectAsStateWithLifecycle()
    val peekIsZapList = remember(peekChannels, zapChannels) { peekChannels == zapChannels }
    val peekTitle = remember(browserRailItems, peekKey) { browserRailItems.firstOrNull { it.key == peekKey }?.title?.takeIf { it.isNotBlank() } }
        ?: (if (peekIsZapList) zapOverlayTitle else builtInListTitle(peekKey)) ?: anyChannelsTitle
    // In Live TV this follows the row with the focus, so it changes with every step through the list. Read here
    // only what the shell itself draws, by way of the derived values below; read in the shell's own scope, it
    // would draw the whole shell again at each step. The player's own branch may read it: there it is a zap.
    val previewChannel by liveVm.previewChannel.collectAsStateWithLifecycle()
    val hasPreviewChannel by remember { derivedStateOf { previewChannel != null } }
    val previewSourceId by remember { derivedStateOf { previewChannel?.sourceId } }
    val previewLogo by remember { derivedStateOf { previewChannel?.displayLogoUrl } }
    val playerRecording by liveVm.playerRecording.collectAsStateWithLifecycle()
    val overlayProgrammes by liveVm.nowProgrammes.collectAsStateWithLifecycle()
    val overlayFavoriteIds by liveVm.favoriteIds.collectAsStateWithLifecycle()
    val overlayPlaylistMarks by liveVm.playlistMarks.collectAsStateWithLifecycle()
    // Favorite state for the player HUD's in-stream favorite toggle (live channel / movie / series).
    val liveFavoriteIds by liveVm.favoriteIds.collectAsStateWithLifecycle()
    val previewIsFavorite by remember { derivedStateOf { previewChannel?.let { it.id in liveFavoriteIds } ?: false } }
    val playingMovie by movieVm.playingMovie.collectAsStateWithLifecycle()
    val movieFavoriteIds by movieVm.favoriteIds.collectAsStateWithLifecycle()
    val playingSeries by seriesVm.playingSeries.collectAsStateWithLifecycle()
    val seriesFavoriteIds by seriesVm.favoriteIds.collectAsStateWithLifecycle()
    // Favorite toggle for whatever is playing: the live channel, the movie, or the series (episodes
    // favorite their parent series). Picked by the section that armed the stream. Hoisted here because
    // the audio capsule in the top bar carries the same control as the fullscreen HUD.
    val favToggle: (() -> Unit)? = when (zapSource) {
        MainSection.LIVE_TV -> if (hasPreviewChannel) { { previewChannel?.let(liveVm::toggleFavorite) } } else null
        MainSection.MOVIES -> playingMovie?.let { m -> { movieVm.toggleFavorite(m) } }
        MainSection.SERIES -> playingSeries?.let { s -> { seriesVm.toggleFavorite(s) } }
        else -> null
    }
    val favActive = when (zapSource) {
        MainSection.LIVE_TV -> playerMode != PlayerMode.NONE && previewIsFavorite
        MainSection.MOVIES -> playingMovie?.let { movieFavoriteIds.contains(it.id) } ?: false
        MainSection.SERIES -> playingSeries?.let { seriesFavoriteIds.contains(it.id) } ?: false
        else -> false
    }
    // Tell core which playlist is on screen, so its background catalogue drain steps aside while the
    // user is watching. Core cannot work this out alone: the player engines are handed
    // a URL and have no notion of a sourceId, and fullscreen playback deliberately never claims a
    // connection in OpenStreamRegistry — that register is the Multiview/recording budget. This screen
    // holds the row, so this is the only place the answer exists.
    val watchSession = koinInject<tv.own.owntv.core.live.WatchSession>()
    // Another version can play instead, from another playlist: that one's connection is in use then.
    val standInSourceId by remember(liveVm) { liveVm.sourceVisit.map { it?.standIn?.channel?.sourceId }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(null)
    val filmSourceId by movieVm.playingSourceId.collectAsStateWithLifecycle()
    val watchingSourceId = if (playerMode == PlayerMode.NONE) {
        null
    } else {
        when (zapSource) {
            MainSection.LIVE_TV -> standInSourceId ?: previewSourceId
            MainSection.MOVIES -> filmSourceId
            MainSection.SERIES -> playingSeries?.sourceId
            else -> null
        }
    }
    // DisposableEffect, not LaunchedEffect: zapping to another playlist has to close the old session
    // before opening the new one, and leaving the shell has to close the last one — a leaked session
    // would hold the drain off for good.
    DisposableEffect(watchingSourceId) {
        watchingSourceId?.let { watchSession.open(it) }
        onDispose { watchingSourceId?.let { watchSession.close(it) } }
    }
    // Current programme per channel for the in-player channel list overlay (small subtitle under each row).
    // Only resolved while the overlay is actually open. Keyed on the channel set so a zap-list change re-resolves.
    // Shares the Live list's resolved titles, so opening the overlay over a list already on screen
    // asks for nothing, and only genuinely new channels cost a query.
    // A list armed from the Guide can hold 20,000 channels, many times what is remembered. That one asks for the
    // rows near the screen instead.
    val longZapList = zapChannels.size > LiveViewModel.ZAP_LIST_LIMIT
    LaunchedEffect(showChannelList, zapChannels) {
        if (showChannelList && zapChannels.size > 1 && !longZapList) liveVm.keepNowPlaying(zapChannels)
    }
    // The groups open on that same list, until the group itself is read.
    val longPeekList = peekChannels.size > LiveViewModel.ZAP_LIST_LIMIT
    LaunchedEffect(showChannelList, showCategoryBrowser, peekChannels) {
        if (showChannelList && showCategoryBrowser && peekChannels.isNotEmpty() && !longPeekList) liveVm.keepNowPlaying(peekChannels)
    }
    // Recently-watched channels for the right-hand history overlay — re-read each time it opens (and
    // after a zap, since tuning writes a new history row) so the newest channel is always on top.
    val historyEmpty = stringResource(R.string.more_history_empty)
    val historyAfter = if (showHistoryList) previewChannel?.id else null
    val historyEntries by produceState(emptyList<tv.own.owntv.core.database.dao.ChannelWithWatchedAt>(), showHistoryList, historyAfter) {
        if (!showHistoryList) { value = emptyList(); return@produceState }
        value = runCatching { liveVm.historyChannels() }.getOrDefault(emptyList())
        // Nothing to list (a new profile, history switched off): say so and close, or the controls stay
        // inert under a list that is not drawn.
        if (value.isEmpty()) {
            showHistoryList = false
            localSubToast.show(historyEmpty)
        }
    }
    val historyChannels = remember(historyEntries) { historyEntries.map { it.channel } }
    val historyWatchedAt = remember(historyEntries) { historyEntries.associate { it.channel.id to it.watchedAt } }
    LaunchedEffect(historyChannels) { liveVm.keepNowPlaying(historyChannels) }
    // The single most-recent resumable item, surfaced as a shared top-bar "Continue" chip.
    val continueTarget by homeVm.continueTarget.collectAsStateWithLifecycle()

    // Per-profile startup action runs once when the authenticated shell first appears. With one unlocked
    // profile that is immediately; profile/PIN gates keep the shell out of composition until authorized.
    val resumeSettings = koinInject<tv.own.owntv.core.settings.SettingsRepository>()
    val startupChannelUnavailable = androidx.compose.ui.res.stringResource(tv.own.owntv.R.string.settings_startup_channel_unavailable)
    LaunchedEffect(Unit) {
        if (playerMode != PlayerMode.NONE) { onStartupSettled(); return@LaunchedEffect }
        val pid = resumeSettings.activeProfileId.first()
        when (val startupMode = resumeSettings.startupMode(pid).first()) {
            tv.own.owntv.core.settings.StartupMode.LAST_CHANNEL -> {
                val ch = liveVm.lastWatchedLiveChannel()
                if (ch != null && playerMode == PlayerMode.NONE) {
                    zapSource = MainSection.LIVE_TV
                    // There is no caller-owned browse rail here. Let LiveViewModel build the channel's
                    // provider context instead of permanently arming a one-item list that disables CH+/CH-.
                    liveVm.watchFullscreen(ch, emptyList())
                    playerOpens.value = true
                    if (liveVm.playsInApp(ch)) playerMode = PlayerMode.FULLSCREEN
                }
            }
            // The TV Guide or Live TV on the last channel's category, the channel focused and in the preview,
            // as TiviMate opens. Live TV's list scrolls to it (revealChannel); a guide focuses its row on load.
            // The category is shown for this run, not saved as the user's pick — but a list the user has
            // already chosen is kept when it holds the channel, so a restart no longer replaces Favorites
            // with the channel's provider folder.
            tv.own.owntv.core.settings.StartupMode.LAST_CHANNEL_GUIDE,
            tv.own.owntv.core.settings.StartupMode.LAST_CHANNEL_LIVE -> {
                val ch = liveVm.lastWatchedLiveChannel()?.takeIf { liveVm.isVisibleToActiveProfile(it) }
                val toGuide = startupMode == tv.own.owntv.core.settings.StartupMode.LAST_CHANNEL_GUIDE
                if (ch != null && playerMode == PlayerMode.NONE) {
                    if (!toGuide && resumeSettings.liveView.first() == tv.own.owntv.core.settings.SettingsRepository.LiveView.LIST) {
                        liveVm.revealChannel(ch, preferRemembered = true)
                    } else {
                        if (toGuide) {
                            // The Guide's own remembered list — Live TV's when it follows it — and the
                            // channel's folder only when there is nothing to restore.
                            val placed = epgVm.placeOpeningCategory({ liveVm.guideOpeningKey() }, { liveVm.completeRail() }, { null })
                            if (!placed) epgVm.placeCategoryFilter(liveVm.railKeyOf(ch))
                        } else {
                            liveVm.show(liveVm.startupKeyOf(ch))
                        }
                        epgVm.noteChannelTuned(ch)
                        liveVm.onChannelFocused(ch)
                        restoreFocus = true
                        // The list just placed may be a remembered one that does not hold this channel;
                        // the Guide then opens its own category and focuses it, exactly as on a return
                        // from the player.
                        if (toGuide) epgVm.focusPlayingOnLoad = true
                    }
                    onSelectSection(if (toGuide) MainSection.EPG else MainSection.LIVE_TV)
                }
            }
            // Open straight to Live TV on the Favorites folder, with focus landing inside the channel list
            // (restoreFocus drives LiveScreen to focus the first/last channel, not the nav panel). Favorites
            // is this startup's choice, not the user's pick: the remembered category stays as it was.
            tv.own.owntv.core.settings.StartupMode.FAVORITES -> {
                onSelectSection(MainSection.LIVE_TV)
                liveVm.show(tv.own.owntv.core.live.LiveKey.Favorites)
                restoreFocus = true
            }
            tv.own.owntv.core.settings.StartupMode.SPECIFIC_CHANNEL -> {
                val ref = resumeSettings.startupChannel(pid).first()
                var launch: LauncherLaunch? = null
                if (ref != null) {
                    if (!ref.remoteId.isNullOrBlank()) {
                        launch = launcherIntegrationRepository.resolveLaunch(
                            pid,
                            LauncherDeepLink.Live(sourceId = ref.sourceId, remoteId = ref.remoteId),
                        )
                    }
                    if (launch == null) {
                        launch = launcherIntegrationRepository.resolveLaunch(
                            pid,
                            LauncherDeepLink.Live(sourceId = ref.sourceId, name = ref.name),
                        )
                    }
                    if (launch == null && ref.itemId > 0L) {
                        launch = launcherIntegrationRepository.resolveLaunch(
                            pid,
                            LauncherDeepLink.Live(sourceId = ref.sourceId, itemId = ref.itemId),
                        )
                    }
                }
                val channel = (launch as? LauncherLaunch.Live)?.channel
                if (channel != null && liveVm.isVisibleToActiveProfile(channel) && playerMode == PlayerMode.NONE) {
                    zapSource = MainSection.LIVE_TV
                    liveVm.watchFullscreen(channel, emptyList())
                    playerOpens.value = true
                    playerMode = PlayerMode.FULLSCREEN
                } else {
                    onSelectSection(MainSection.HOME)
                    localSubToast.show(startupChannelUnavailable)
                }
            }
            tv.own.owntv.core.settings.StartupMode.HOME -> Unit
        }
        tv.own.owntv.core.util.Perf.stamp("startup-settled")
        onStartupSettled()
    }

    /** Puts the Multiview grid away, its streams with it. Nothing when none is open. */
    fun closeMultiview() {
        multiview?.releaseAll()
        multiview = null
    }

    // Opening content from a browse screen goes fullscreen — UNLESS the player is already docked as a
    // mini-player, in which case it stays docked and just swaps to the newly-selected stream (the VM
    // already started it), so picking a channel updates the PiP window in place (#6).
    // A group opened from Home or a channel from Search shows the list, also when Live TV is set to the guide. That
    // is for this visit: the setting stays what the user chose, and holds again once Live TV was left.
    var listThisVisit by remember { mutableStateOf(false) }
    // The page Watch back was opened from, for Back, with the channel. Null when it was chosen in the menu.
    var watchbackReturn by remember { mutableStateOf<Pair<MainSection, ChannelEntity?>?>(null) }
    /** Watch back over [page] is a look aside: that page is as it was when the user comes back. */
    fun isAside(now: MainSection, page: MainSection?) = now == MainSection.WATCH_BACK && page != null && watchbackReturn?.first == page
    OnSection(section) { if (it != MainSection.LIVE_TV && !isAside(it, MainSection.LIVE_TV)) listThisVisit = false }
    /** Live TV shows the guide, or would when it is opened. */
    fun liveInGuide(): Boolean = !listThisVisit && liveVm.liveView.value == tv.own.owntv.core.settings.SettingsRepository.LiveView.GUIDE

    // A page is read ahead when the focus rests on it in the menu, one press before it opens: its first visit is then
    // like the second. Not at every start, where most users pay for pages they do not open, and not while something
    // plays. The guide gains most: it reads every guide channel, up to 20,000.
    val menuItem = remember { mutableStateOf<MainSection?>(null) }
    // Where the pages get their view models from, so that these are the same ones.
    val activity = LocalContext.current.findActivity() as? ComponentActivity
    val latestProfileId by rememberUpdatedState(activeProfileId)
    val latestPlaylistId by rememberUpdatedState(activePlaylistId)
    LaunchedEffect(activity, epgVm, liveVm, homeVm, homeRequests) {
        snapshotFlow { menuItem.value.takeIf { playerMode == PlayerMode.NONE } }.collectLatest { item ->
            if (item == null) return@collectLatest
            kotlinx.coroutines.delay(READ_AHEAD_MS)
            // It is open already, and the focus only came back to the menu.
            if (item == section.value) return@collectLatest
            when (item) {
                MainSection.HOME -> latestProfileId?.takeIf { it >= 0 }?.let { pid ->
                    homeRequests.early(pid, latestPlaylistId)
                    val group = tv.own.owntv.features.home.homeGroup(liveVm.railItems.value)?.key
                    val sealed = liveVm.sealedFolders.value
                    if (group == null || sealed != null) {
                        val contextKey = (group as? LiveKey.Folder)?.let { liveVm.folderKey(it.id) }.orEmpty()
                        homeVm.readAheadGroupChannels(group, contextKey, sealed, own = liveVm::ownCategoryChannels) { liveVm.nowPlayingFor(it).keys }
                    }
                }
                MainSection.EPG, MainSection.LIVE_TV -> if (item == MainSection.EPG || liveInGuide()) {
                    tv.own.owntv.core.util.Perf.stamp("epg-preload")
                    epgVm.readAhead {
                        if (item == MainSection.LIVE_TV) liveVm.selectedKey.value
                        else epgVm.openingCategory({ liveVm.guideOpeningKey() }, { liveVm.completeRail() }, liveVm::openingKey) ?: epgVm.categoryFilter.value
                    }
                }
                MainSection.SEARCH -> {
                    activity?.let { VoiceWays.lookAhead(it.applicationContext) }
                    searchVm.readAhead()
                }
                MainSection.MOVIES -> movieVm.readAhead()
                MainSection.SERIES -> seriesVm.readAhead()
                // The view models of these two are made here, and no longer in the first frame of the page.
                MainSection.SETTINGS -> activity?.getViewModel<SettingsViewModel>()?.readAhead()
                MainSection.MORE -> activity?.run {
                    getViewModel<SettingsViewModel>()
                    getViewModel<MoreCountsViewModel>().readAhead()
                }
                else -> Unit
            }
        }
    }
    /** The channel that was just asked for is already in the pane, and goes on from there. */
    fun previewGoesOn() = liveVm.liveOnExo.value && liveVideoPlace.isWanted && liveVm.previewEngine.hasPicture
    val shellView = androidx.compose.ui.platform.LocalView.current
    val pageLayer = tv.own.owntv.ui.components.LocalPageLayer.current
    /** The page on screen makes way for the player: around the picture in its pane when that [goesOn], else under what was pressed. */
    fun leavePage(goesOn: Boolean) {
        if (pageGoesMs == 0 || playerMode != PlayerMode.NONE || multiview != null || openedLookChooser != null || pageLayer?.isOpen == true) return
        val pane = liveVideoPlace.rect.takeIf { liveVideoPlace.isWanted }
        if (goesOn) pageFade.leave(hole = pane) else pageFade.leave(hole = null, from = pressedPlace(shellView), pane = pane)
    }
    /** [leaves] is false when no page makes way: another one comes at the same time, or something lies over it that fades by itself. */
    fun openFullscreen(source: MainSection = selectedSection, fromPage: Boolean = false, leaves: Boolean = true) {
        val goesOn = source == MainSection.LIVE_TV && previewGoesOn()
        if (leaves) leavePage(goesOn)
        // A link or shortcut can open something while the grid is up, which draws over the player.
        closeMultiview()
        restoreFocus = false
        zapSource = source
        homeVm.stopPreview()
        // Only Live TV promotes a channel to the ExoPlayer engine. Movies/Series/Search/EPG/Downloads all
        // play on mpv — clear any stale live-on-ExoPlayer flag so the shell renders mpv, not the old channel.
        if (source != MainSection.LIVE_TV) liveVm.clearLiveOnExo()
        // Only Movies/Series/Downloads carry an external-subtitle item context (set by their play
        // paths). Anything else (Live/EPG/Search-channel) clears it so ADD SUBTITLES never shows stale.
        if (source != MainSection.MOVIES && source != MainSection.SERIES && source != MainSection.DOWNLOADS) {
            subtitleController.clear()
        }
        // A new stream is opening — make sure any Audio Mode video-off state is cleared, else mpv keeps
        // `vid=no` and the new item would play with no picture.
        player.exitAudioOnly(); runCatching { liveVm.previewEngine.exitAudioOnly() }
        pagesStay = fromPage && playerMode == PlayerMode.NONE
        // Anything but the channel in the pane has to open first.
        if (playerMode == PlayerMode.NONE) playerOpens.value = !goesOn
        if (playerMode != PlayerMode.MINI) playerMode = PlayerMode.FULLSCREEN
    }
    OnSection(section, multiview != null) {
        pagesStay = false
        pageFade.stop()
    }
    // Every way to a channel by its id. A channel that goes to an external player has no player to open here.
    // The key is the list of Live TV its neighbours come from, if they do.
    fun playChannel(id: Long, zap: List<ChannelEntity>, key: LiveKey?, fromPage: Boolean) {
        scope.launch { if (liveVm.ensurePlayingByIdAsync(id, zap, key)) openFullscreen(MainSection.LIVE_TV, fromPage) }
    }
    val playChannelById: (Long, List<ChannelEntity>, LiveKey?) -> Unit = { id, zap, key -> playChannel(id, zap, key, fromPage = false) }
    // "Watch from start", from the guide, Live TV or the player's Archive page alike: "Play catch-up in…"
    // decides, and only a programme played in the app opens the player.
    var askCatchupPlayer by remember { mutableStateOf<Pair<ChannelEntity, EpgProgrammeEntity>?>(null) }
    // Watch back stays under the player: Back returns to the program that was picked.
    val playCatchupInApp: (ChannelEntity, EpgProgrammeEntity) -> Unit = { ch, prog ->
        scope.launch {
            if (liveVm.playCatchupProgramme(ch, prog)) openFullscreen(MainSection.LIVE_TV, fromPage = selectedSection == MainSection.WATCH_BACK)
        }
    }
    val playCatchup: (ChannelEntity, EpgProgrammeEntity) -> Unit = { ch, prog ->
        scope.launch {
            when (liveVm.catchupPlayerFor(ch)) {
                tv.own.owntv.core.settings.SettingsRepository.CatchupPlayer.ASK -> askCatchupPlayer = ch to prog
                tv.own.owntv.core.settings.SettingsRepository.CatchupPlayer.INTERNAL -> playCatchupInApp(ch, prog)
                tv.own.owntv.core.settings.SettingsRepository.CatchupPlayer.EXTERNAL -> liveVm.playCatchupExternal(ch, prog)
                null -> Unit // something else was picked meanwhile
            }
        }
    }
    val watchback = org.koin.androidx.compose.koinViewModel<tv.own.owntv.features.watchback.WatchbackViewModel>().state
    val watchbackActions = tv.own.owntv.features.watchback.WatchbackActions(
        onPlay = playCatchup,
        // Always in the app: this goes on from piece to piece until now, which another player can't.
        onPlayFrom = { ch, startMs ->
            scope.launch {
                if (liveVm.playCatchupAt(ch, ((System.currentTimeMillis() - startMs) / 1000L).toInt())) openFullscreen(MainSection.LIVE_TV, fromPage = selectedSection == MainSection.WATCH_BACK)
            }
        },
        onWatchLive = { ch ->
            // Over the player the list that CH+ and CH- step through stays.
            if (playerMode == PlayerMode.FULLSCREEN) liveVm.tunePicked(ch)
            else {
                liveVm.watchFullscreen(ch, emptyList())
                if (liveVm.playsInApp(ch)) openFullscreen(MainSection.LIVE_TV, fromPage = selectedSection == MainSection.WATCH_BACK)
            }
        },
    )
    /** Watch back from another page, on what is on now, or on yesterday evening. */
    fun openWatchback(ch: ChannelEntity?, evening: Boolean = false) {
        ch?.let { watchback.open(it, evening = evening) }
        watchbackReturn = selectedSection to ch
        restoreFocus = true
        onSelectSection(MainSection.WATCH_BACK)
    }
    // Restore video output on both engines (no-op unless we were in Audio Mode). mpv `vid=auto` /
    // ExoPlayer surface is re-attached by the surface remount right after.
    val resumeVideo = {
        player.exitAudioOnly()
        runCatching { liveVm.previewEngine.exitAudioOnly() }
    }
    // The mini-player's own expand button always maximizes.
    val expandPlayer = {
        // Before the mode flips, so the HUD's first frame already shows the channel playing, not the
        // row last highlighted behind the mini player.
        liveVm.onPlayerMode(mini = false, open = true)
        restoreFocus = false
        if (zapSource == MainSection.FILES && player.currentMeta.value.kind == tv.own.owntv.player.MediaKind.AUDIO) {
            playerMode = PlayerMode.AUDIO_HUD
        } else {
            resumeVideo()
            playerMode = PlayerMode.FULLSCREEN
        }
    }
    // Every other mode change (the mini player opening, the player closing) reaches Live TV here.
    LaunchedEffect(playerMode) {
        liveVm.onPlayerMode(mini = playerMode == PlayerMode.MINI, open = playerMode != PlayerMode.NONE)
        if (playerMode != PlayerMode.FULLSCREEN) {
            pagesStay = false
            playerOpens.value = false
        }
    }
    LaunchedEffect(pageFade.turns, playerMode) {
        // Anything else than the way to the player or back from it is there at once, such as the mini player.
        if (pageFade.goes == (playerMode == PlayerMode.FULLSCREEN) && playerMode in fadingModes) pageFade.play(pageGoesMs, pageComesMs) else pageFade.stop()
    }
    // The view of a film that was closed, kept as a few pixels until mpv has stopped (see exitPlayer).
    var closingFilms by remember { mutableStateOf(0) }
    val exitPlayer = {
        // Flush the resume position BEFORE the stream is torn down — stop() drops the loaded item's
        // identity, after which neither view model can tell the position was theirs. Both calls are
        // no-ops unless the player is on that section's item.
        movieVm.saveProgressNow()
        seriesVm.saveEpisodeProgressNow()
        movieVm.stopOpening()
        resumeVideo() // restore mpv `vid=auto` before stop so the next played item isn't left video-less
        // Only a channel that filled the screen: a film or a song closed over the guide has no row there.
        val liveWasFull = playerMode == PlayerMode.FULLSCREEN && zapSource == MainSection.LIVE_TV
        // The channel goes on in the pane of the page, so that comes back over the video.
        val staysInPane = liveWasFull && pagesStay && liveOnExo && selectedSection == MainSection.LIVE_TV && liveVm.previewEngine.hasPicture
        if (playerMode == PlayerMode.FULLSCREEN && pageComesMs > 0) pageFade.comeBack(hole = liveVideoPlace.rect.takeIf { staysInPane })
        val closesFilm = (playerMode == PlayerMode.FULLSCREEN || playerMode == PlayerMode.MINI) && !liveOnExo && !player.isLiveContent
        playerMode = PlayerMode.NONE
        showChannelList = false
        showHistoryList = false
        liveVm.hideCategoryBrowser()
        liveVm.onFullscreenExited() // no longer full-screen on ExoPlayer → let the preview re-take the engine
        if (closesFilm) {
            // Taking the view away makes the screen wait until mpv has stopped, more than half a second for some
            // films. So the page comes first and the view goes when mpv is done. Not for a channel: the preview
            // may start it again at once, and must not do that next to a stream that is still open.
            closingFilms++
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                try { player.stopAndAwaitRelease(CLOSING_FILM_MS) } finally { closingFilms-- }
            }
        } else player.stop()
        subtitleController.clear() // leaving the player drops the subtitle search's item context
        if (selectedSection != MainSection.LIVE_TV) liveVm.clearLiveOnExo()
        // Closing back into a guide: it focuses the channel that was playing (zapped-to included).
        epgVm.focusPlayingOnLoad = liveWasFull && (selectedSection == MainSection.EPG ||
            (selectedSection == MainSection.LIVE_TV && liveInGuide()))
        restoreFocus = true
        if (selectedSection != MainSection.FILES) focusRail()
        Unit
    }
    SealedPlaybackEffect(shellVm, liveVm, movieVm, seriesVm, player, { currentMultiview }, exitPlayer)
    // A one-stream playlist that a download was using: core paused the download; this asks what next.
    tv.own.owntv.features.downloads.DownloadWatchPrompt(onClosePlayer = { if (playerMode != PlayerMode.NONE) exitPlayer() })
    /**
     * Turn the channel on screen into tile 1 of the grid, with [extra] filling the tiles after it.
     *
     * The fullscreen stream is stopped first, always: tile 1 opens an engine of its own, and a
     * playlist that allows two streams would otherwise be asked for three. The live tune goes with
     * it — a tune still opening, or a ladder that sees its engine stop, would start one behind the grid.
     */
    val openMultiview = { first: tv.own.owntv.core.database.entity.ChannelEntity?,
                          extra: List<tv.own.owntv.core.database.entity.ChannelEntity> ->
        liveVm.clearLiveOnExo()
        liveVm.previewEngine.stop()
        player.stop()
        lateinit var state: tv.own.owntv.player.MultiviewGrid
        state = tv.own.owntv.player.MultiviewGrid(
            pool = enginePool,
            registry = streamRegistry,
            maxTiles = multiviewTileCount,
            sourceOf = liveVm::sourceOf,
            tune = { engine, channel, muted ->
                // A channel this profile may not play leaves its tile empty, and gives its connection back.
                if (!liveVm.tuneTile(engine, channel, muted)) {
                    state.tiles.indexOfFirst { it.channel == channel }.takeIf { it >= 0 }?.let(state::clear)
                }
            },
        )
        var tile = 0
        first?.let { state.fill(tile++, it) }
        // Channels kept with "Add to Multiview" grow the grid as they are placed, up to the ceiling —
        // the user asked for these by name, so they are the one case that sizes the grid itself.
        extra.filter { it.id != first?.id }.forEach { channel ->
            if (tile >= state.tiles.size) state.addTile()
            if (tile < state.tiles.size) state.fill(tile++, channel)
        }
        liveVm.clearMultiviewSelection()
        state
    }
    // The sleep timer's "stop" on a television. Closing the player alone is not a stop here: a
    // live channel carries on in the preview pane, and a Multiview grid is not the player at all. So
    // all three go, in the order Multiview's own Back uses, and the preview last.
    val sleepTimer = koinInject<tv.own.owntv.player.SleepTimer>()
    val stopForSleep by rememberUpdatedState {
        closeMultiview()
        if (playerMode != PlayerMode.NONE) exitPlayer()
        liveVm.stopPreview()
    }
    DisposableEffect(sleepTimer) {
        sleepTimer.stopPlayback = { stopForSleep() }
        onDispose { sleepTimer.stopPlayback = null }
    }
    DisposableEffect(shellVm) {
        shellVm.leavePlayback = { stopForSleep() }
        onDispose { shellVm.leavePlayback = null }
    }
    // The kept selection is spent the moment a channel actually starts playing full screen: that
    // press is the "and now open it" the plan describes, and nothing else in the app claims it.
    val fullScreenChannelId = if (playerMode == PlayerMode.FULLSCREEN) previewChannel?.id else null
    LaunchedEffect(playerMode, fullScreenChannelId, multiviewSelection.size) {
        if (multiviewEnabled &&
            multiview == null &&
            multiviewSelection.isNotEmpty() &&
            playerMode == PlayerMode.FULLSCREEN &&
            zapSource == MainSection.LIVE_TV &&
            previewChannel != null
        ) {
            multiview = openMultiview(previewChannel, multiviewSelection)
        }
    }

    val dockPlayer = {
        resumeVideo()
        playerMode = PlayerMode.MINI
        restoreFocus = true
        focusRail()
        Unit
    }
    // Switch the current stream to audio-only and surface the now-playing bar in the top bar. Stop the
    // video decoder FIRST, then drop the video surface by leaving FULLSCREEN/MINI.
    val toAudioMode = {
        val fromLocalAudio = playerMode == PlayerMode.AUDIO_HUD && selectedSection == MainSection.FILES
        (if (liveOnExo) liveVm.previewEngine else mpvEngine).enterAudioOnly()
        playerMode = PlayerMode.AUDIO
        restoreFocus = true
        if (!fromLocalAudio) focusRail()
        Unit
    }

    val localMedia by player.currentMeta.collectAsStateWithLifecycle()
    LaunchedEffect(localMedia.localFile, zapSource) {
        if (localMedia.localFile == null || zapSource != MainSection.FILES || playerMode == PlayerMode.NONE) return@LaunchedEffect
        if (localMedia.kind == tv.own.owntv.player.MediaKind.AUDIO) {
            player.enterAudioOnly()
            if (playerMode != PlayerMode.AUDIO) playerMode = PlayerMode.AUDIO_HUD
        } else if (playerMode == PlayerMode.AUDIO || playerMode == PlayerMode.AUDIO_HUD) {
            expandPlayer()
        }
    }

    // Whichever engine is on the speaker right now — what the rail item pictures and what the media
    // keys act on while the window is docked.
    val dockedEngine = if (liveOnExo) liveVm.previewEngine else mpvEngine
    val dockedPlaying by dockedEngine.isPlaying.collectAsStateWithLifecycle()
    // Leaving the app while video plays can keep it going in a picture-in-picture window, which shows
    // the video alone. Coming back from the window always lands on full screen.
    val (inPip, pipSource) = tv.own.owntv.features.pip.rememberShellPictureInPicture(
        playerShown = playerMode == PlayerMode.FULLSCREEN || playerMode == PlayerMode.MINI,
        multiview = multiview != null,
        engine = dockedEngine,
        videoAspect = if (liveOnExo) liveVm.previewEngine.videoAspect else player.videoAspect,
        onReturnToApp = { if (playerMode == PlayerMode.MINI) expandPlayer() },
    )
    val nowPlayingRail = when (playerMode) {
        PlayerMode.MINI, PlayerMode.AUDIO -> tv.own.owntv.features.shell.components.NowPlayingRail(
            // Only a live channel has a logo to show; a movie or an episode falls back to the play mark.
            logoUrl = if (zapSource == MainSection.LIVE_TV) previewLogo else null,
            audioMode = playerMode == PlayerMode.AUDIO,
            playing = dockedPlaying,
        )
        else -> null
    }
    // Focus on a top-right pill is not focus in the menu.
    var clusterFocused by remember { mutableStateOf(false) }
    // The menu itself, not [focusedLayer]: a question over the page keeps the layer it was opened from.
    var menuFocused by remember { mutableStateOf(false) }
    val menuHints by rememberUpdatedState(listOf(
        stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
        HorizontalDirection.END.arrow(androidx.compose.ui.platform.LocalLayoutDirection.current) to stringResource(R.string.menu_key_page),
    ))
    val shownMenuHints = remember { derivedStateOf { menuHints.takeIf { menuFocused } } }
    // The playlist chip reflects the active filter: "All playlists" when none is chosen (id <= 0), the
    // chosen playlist's name otherwise. With a single playlist there's nothing to switch, so just its name.
    val playlistLabel = when {
        playlists.size <= 1 -> sourceSummary ?: noSourceLabel
        activePlaylistId <= 0L -> stringResource(R.string.content_all_playlists)
        else -> playlists.firstOrNull { it.id == activePlaylistId }?.name ?: (sourceSummary ?: noSourceLabel)
    }
    // OK on the rail item moves focus INTO the window (it is not a section and navigates nowhere).
    val enterNowPlaying = {
        when (playerMode) {
            PlayerMode.MINI -> runCatching { miniEntryFocus.requestFocus() }
            PlayerMode.AUDIO -> runCatching { audioEntryFocus.requestFocus() }
            else -> Unit
        }
        Unit
    }
    // Long-press Back toggles: into the window, and back out to the control you came from.
    val toggleNowPlayingFocus = {
        if (miniHasFocus) runCatching { shellContentFocus.requestFocus() } else enterNowPlaying()
        Unit
    }

    val continueLastWatched = {
        continueTarget?.let { target ->
            scope.launch {
                when (target.kind) {
                    tv.own.owntv.features.home.ContinueKind.LIVE ->
                        playChannelById(target.channelId, emptyList(), null)
                    tv.own.owntv.features.home.ContinueKind.MOVIE ->
                        movieVm.playByIdAsync(target.movieId, target.positionMs) { openFullscreen(MainSection.MOVIES) }
                    tv.own.owntv.features.home.ContinueKind.EPISODE ->
                        seriesVm.playFromHomeAsync(target.seriesId, target.episodeId, target.positionMs) { openFullscreen(MainSection.SERIES) }
                }
            }
        }
        Unit
    }
    // The Multiview grid draws over every page and stopped the player it grew out of, so there is nothing to dock.
    val leaveMultiview = {
        if (multiview != null) {
            closeMultiview()
            exitPlayer()
        }
    }
    val openShortcutSection: (MainSection) -> Unit = { section ->
        leaveMultiview()
        if (playerMode == PlayerMode.FULLSCREEN) dockPlayer()
        if (section == MainSection.SEARCH) {
            searchVm.setQuery("")
            trendingSearchActive = false
            restoreTrendingSearchFocus = false
            searchTakesFocus = true
        }
        onSelectSection(section)
        // A shortcut may be fired by a control inside the destination being replaced (most notably
        // Settings). Once that screen leaves composition its focused node disappears, so hand focus
        // to the persistent sidebar after the new destination has rendered. Search takes it itself.
        if (section != MainSection.SEARCH) scope.launch {
            withFrameNanos { }
            focusRail()
        }
    }
    // The remote's Favorite and Record keys act on what the user is looking at: the picture when the
    // player is full screen, else the row under the cursor (the Live list's preview follows it, and the
    // film and show lists keep theirs). Each says what it did, since a key press has no menu to show it.
    val context = androidx.compose.ui.platform.LocalContext.current
    val shortcutRes = androidx.compose.ui.platform.LocalResources.current
    fun shortcutSection() = if (playerMode == PlayerMode.FULLSCREEN) zapSource else selectedSection
    val shownTitles = rememberShownTitles()
    val favoriteByShortcut: () -> Unit = {
        val full = playerMode == PlayerMode.FULLSCREEN
        // The guide's own row, also when it is Live TV's view: the preview can be on another channel there.
        val inGuide = !full && (shortcutSection() == MainSection.EPG || liveInGuide())
        val target: Triple<String, Boolean, () -> Unit>? = when (shortcutSection()) {
            MainSection.LIVE_TV, MainSection.EPG -> (if (inGuide) epgVm.focusedChannel else previewChannel)?.let { ch -> Triple(shownChannelName(ch.name), ch.id in liveFavoriteIds) { liveVm.toggleFavorite(ch) } }
            MainSection.MOVIES -> (if (full) playingMovie else movieVm.selectedMovie.value)
                ?.let { m -> Triple(shownTitles.of(m.name), m.id in movieFavoriteIds) { movieVm.toggleFavorite(m) } }
            MainSection.SERIES -> (if (full) playingSeries else seriesVm.selectedSeries.value)
                ?.let { s -> Triple(shownTitles.of(s.name), s.id in seriesFavoriteIds) { seriesVm.toggleFavorite(s) } }
            else -> null
        }
        target?.let { (name, wasFavorite, toggle) ->
            toggle()
            localSubToast.showFavourite(shortcutRes, name, !wasFavorite)
        }
    }
    // OK held on a row of a channel list over the player.
    val favoriteInList: (tv.own.owntv.core.database.entity.ChannelEntity) -> Unit = { ch ->
        localSubToast.showFavourite(shortcutRes, shownChannelName(ch.name), ch.id !in liveFavoriteIds)
        liveVm.toggleFavorite(ch)
    }
    val recordOrDownloadByShortcut: () -> Unit = {
        val full = playerMode == PlayerMode.FULLSCREEN
        when (shortcutSection()) {
            MainSection.LIVE_TV -> previewChannel?.let { ch ->
                scope.launch {
                    val name = shownChannelName(ch.name)
                    when (val r = liveVm.toggleRecordingNow(ch)) {
                        tv.own.owntv.features.live.LiveViewModel.RecordToggle.Started ->
                            localSubToast.show(shortcutRes.getString(R.string.recording_pill_line, name))
                        tv.own.owntv.features.live.LiveViewModel.RecordToggle.Stopped ->
                            localSubToast.show(shortcutRes.getString(R.string.recording_stopped_named, name))
                        is tv.own.owntv.features.live.LiveViewModel.RecordToggle.Refused ->
                            localSubToast.show(r.grant.displayText(shortcutRes))
                        tv.own.owntv.features.live.LiveViewModel.RecordToggle.Failed -> Unit
                    }
                }
            }
            MainSection.MOVIES -> (if (full) playingMovie else movieVm.selectedMovie.value)?.let { m ->
                scope.launch {
                    if (!resumeSettings.activeDownloadsAllowed.first()) return@launch
                    movieVm.download(m)
                    localSubToast.show(shortcutRes.getString(R.string.sync_status_download, shownTitles.of(m.name)))
                }
            }
            // In the player, the episode on screen; in the list, the show — which asks first, saying how
            // many files that is, as its own Download all does.
            MainSection.SERIES -> scope.launch {
                if (!resumeSettings.activeDownloadsAllowed.first()) return@launch
                if (full) {
                    seriesVm.playingEpisode()?.let { ep ->
                        seriesVm.downloadEpisode(ep)
                        localSubToast.show(shortcutRes.getString(R.string.sync_status_download, shownTitles.of(ep.name.ifBlank { playingSeries?.name.orEmpty() })))
                    }
                } else {
                    seriesVm.selectedSeries.value?.let { seriesVm.askBulkDownload(it, null) }
                }
            }
            else -> Unit
        }
    }
    val dispatchRemoteShortcut: (RemoteShortcutAction) -> Unit = dispatch@{ action ->
        // These act on the one player, which is stopped while the grid is up. They would start it behind the tiles,
        // or act on the first tile whichever one has the focus.
        if (multiview != null && action in PlayerShortcuts) return@dispatch
        when (action) {
            RemoteShortcutAction.OPEN_HOME -> openShortcutSection(MainSection.HOME)
            RemoteShortcutAction.OPEN_LIVE_TV -> openShortcutSection(MainSection.LIVE_TV)
            RemoteShortcutAction.OPEN_MOVIES -> openShortcutSection(MainSection.MOVIES)
            RemoteShortcutAction.OPEN_SERIES -> openShortcutSection(MainSection.SERIES)
            RemoteShortcutAction.OPEN_DOWNLOADS -> openShortcutSection(MainSection.DOWNLOADS)
            RemoteShortcutAction.OPEN_GUIDE -> openShortcutSection(MainSection.EPG)
            RemoteShortcutAction.OPEN_SEARCH -> openShortcutSection(MainSection.SEARCH)
            RemoteShortcutAction.OPEN_SETTINGS -> openShortcutSection(MainSection.SETTINGS)
            RemoteShortcutAction.OPEN_PROFILE_SWITCHER -> {
                leaveMultiview()
                if (playerMode == PlayerMode.FULLSCREEN) dockPlayer()
                onSwitchProfile()
            }
            RemoteShortcutAction.OPEN_PLAYLIST_SWITCHER -> {
                leaveMultiview()
                if (playerMode == PlayerMode.FULLSCREEN) dockPlayer()
                if (playlists.size > 1) showPlaylistPicker = true
            }
            RemoteShortcutAction.CONTINUE_LAST_WATCHED -> {
                leaveMultiview()
                continueLastWatched()
            }
            RemoteShortcutAction.FOCUS_NOW_PLAYING -> enterNowPlaying()
            RemoteShortcutAction.EXPAND_NOW_PLAYING -> if (playerMode == PlayerMode.MINI || playerMode == PlayerMode.AUDIO) expandPlayer()
            RemoteShortcutAction.ENTER_MINI_PLAYER -> if (playerMode == PlayerMode.FULLSCREEN) dockPlayer()
            RemoteShortcutAction.ENTER_AUDIO_MODE -> if (playerMode == PlayerMode.FULLSCREEN || playerMode == PlayerMode.MINI) toAudioMode()
            RemoteShortcutAction.PLAY_PAUSE -> if (playerMode != PlayerMode.NONE) dockedEngine.togglePlayPause()
            RemoteShortcutAction.RETURN_TO_LIVE -> if (playerMode != PlayerMode.NONE && zapSource == MainSection.LIVE_TV && timeshifted) liveVm.goToLive()
            RemoteShortcutAction.PREVIOUS_CHANNEL -> if (playerMode != PlayerMode.NONE && zapSource == MainSection.LIVE_TV) liveVm.previousChannel()
            RemoteShortcutAction.TOGGLE_FAVORITE -> favoriteByShortcut()
            RemoteShortcutAction.RECORD_OR_DOWNLOAD -> recordOrDownloadByShortcut()
            RemoteShortcutAction.PAGE_TOWARD_FIRST,
            RemoteShortcutAction.PAGE_TOWARD_LAST,
            RemoteShortcutAction.JUMP_TO_FIRST,
            RemoteShortcutAction.JUMP_TO_LAST,
            RemoteShortcutAction.OPEN_SUBTITLE_CONTROLS,
            RemoteShortcutAction.OPEN_AUDIO_CONTROLS,
            RemoteShortcutAction.OPEN_ASPECT_CONTROLS,
            RemoteShortcutAction.TOGGLE_PLAYBACK_INFO,
            -> Unit
        }
    }
    val latestRemoteShortcutDispatch by rememberUpdatedState(dispatchRemoteShortcut)
    val remoteShortcutEnvironment = remember(remoteShortcutsEnabled, remoteShortcutBindings) {
        RemoteShortcutEnvironment(
            enabled = remoteShortcutsEnabled,
            bindings = remoteShortcutBindings,
            dispatch = { action -> latestRemoteShortcutDispatch(action) },
        )
    }

    LaunchedEffect(sidebarFocus) {
        tv.own.owntv.core.util.Perf.stamp("shell-composed")
        withFrameNanos { }
        if (!opensUnderIntro) focusRail()
    }
    val wasHeld = remember { booleanArrayOf(false) }
    LaunchedEffect(focusHeld) {
        if (focusHeld || !wasHeld[0]) {
            wasHeld[0] = focusHeld
            return@LaunchedEffect
        }
        wasHeld[0] = false
        // Back on the row that opened it, or on what the page takes the focus with; and else on the menu.
        if (!opensUnderIntro || selectedSection == MainSection.SETTINGS) runCatching { introGoals?.focus?.requestFocus() }
        kotlinx.coroutines.delay(FOCUS_AFTER_INTRO_MS)
        if (!shellHasFocus[0]) focusRail()
    }

    LaunchedEffect(pendingDeepLink, activeProfileId) {
        val deepLink = pendingDeepLink ?: return@LaunchedEffect
        val pid = activeProfileId ?: return@LaunchedEffect
        if (pid < 0) return@LaunchedEffect
        // The grid covers whatever a link opens, and the player it grew out of has nothing left to show.
        leaveMultiview()
        when (deepLink) {
            LauncherDeepLink.OpenLiveSection -> {
                onSelectSection(MainSection.LIVE_TV)
                onDeepLinkConsumed()
            }
            else -> when (val launch = launcherIntegrationRepository.resolveLaunch(pid, deepLink)) {
                is LauncherLaunch.Movie -> {
                    onSelectSection(MainSection.MOVIES)
                    movieVm.play(launch.movie, launch.startPositionMs)
                    openFullscreen(MainSection.MOVIES, leaves = false)
                    onDeepLinkConsumed()
                }
                is LauncherLaunch.Episode -> {
                    onSelectSection(MainSection.SERIES)
                    seriesVm.playEpisodeQueue(launch.show, launch.queue, launch.episode, launch.startPositionMs)
                    openFullscreen(MainSection.SERIES, leaves = false)
                    onDeepLinkConsumed()
                }
                is LauncherLaunch.Live -> {
                    onSelectSection(MainSection.LIVE_TV)
                    // A launcher tile has no browse rail, so arm the channel's provider context before
                    // opening the player. A bare ensurePlaying() leaves CH+/CH- with no list to step through.
                    liveVm.watchFullscreen(launch.channel, emptyList())
                    if (liveVm.playsInApp(launch.channel)) openFullscreen(MainSection.LIVE_TV, leaves = false)
                    onDeepLinkConsumed()
                }
                is LauncherLaunch.Series -> {
                    onSelectSection(MainSection.SERIES)
                    seriesVm.openSeries(launch.show)
                    onDeepLinkConsumed()
                }
                null -> {
                    onDeepLinkConsumed()
                }
            }
        }
    }

    // Stop a leftover live preview when you leave the Live section or the Guide, which previews through it
    // too (but never while fullscreen/mini plays).
    // The preview runs on the ExoPlayer live engine, not mpv: stopping only mpv here (as when the preview
    // was mpv) left it decoding and holding a provider connection after a shortcut or deep link out.
    OnSection(section, playerMode) { selectedSection ->
        if (selectedSection != MainSection.LIVE_TV && selectedSection != MainSection.EPG && playerMode == PlayerMode.NONE) liveVm.stopPreview()
        if (selectedSection != MainSection.HOME || playerMode != PlayerMode.NONE) homeVm.stopPreview()
    }

    OnSection(section, playerMode, activeProfileId, activePlaylistId) { selectedSection ->
        val isHome = selectedSection == MainSection.HOME && playerMode == PlayerMode.NONE
        if (!isHome) homeVm.clearGroupReadAhead()
        homeRequests.now(activeProfileId?.takeIf { isHome && it >= 0 }, activePlaylistId)
    }

    // The section a Search result opened ("Go to"), so the first Back there returns to Search. Leaving
    // that section any other way forgets it. The series page closes itself on Back (its own handler),
    // so for a series the return follows the show closing.
    fun returnToSearch() {
        searchReturn = null
        searchTakesFocus = true
        onSelectSection(MainSection.SEARCH)
    }
    OnSection(section) { selectedSection ->
        if (selectedSection != MainSection.SEARCH && selectedSection != searchReturn && !isAside(selectedSection, searchReturn)) searchReturn = null
    }
    OnSection(section) { selectedSection -> if (selectedSection != MainSection.WATCH_BACK) watchbackReturn = null }
    val openedSeries by seriesVm.openedSeries.collectAsStateWithLifecycle()
    // Also when the section opens: a show that is in a locked folder now can have closed before this saw it open.
    OnSection(section, openedSeries == null) { selectedSection ->
        if (selectedSection == MainSection.SERIES && searchReturn == MainSection.SERIES && seriesVm.openedSeries.value == null) returnToSearch()
    }

    BackHandler {
        when {
            // Back shrinks the music player to the top bar, or stops the music, as the user chose.
            playerMode == PlayerMode.AUDIO_HUD -> if (audioBackKeepsPlaying) toAudioMode() else exitPlayer()
            playerMode == PlayerMode.FULLSCREEN -> exitPlayer()
            showAvatarPicker -> showAvatarPicker = false
            showPlaylistPicker -> showPlaylistPicker = false
            showExit -> showExit = false
            // Reached from a Search result: Back returns to Search once, its query, tab and row kept.
            searchReturn == selectedSection && focusedLayer != ShellLayer.SIDEBAR -> returnToSearch()
            selectedSection == MainSection.WATCH_BACK && watchbackReturn != null && focusedLayer != ShellLayer.SIDEBAR -> {
                val (page, channel) = watchbackReturn!!
                // Another channel can have played meanwhile. The list goes back to the one it was left from.
                if (page == MainSection.LIVE_TV && channel != null && !liveInGuide()) liveVm.onChannelFocused(channel)
                restoreFocus = true
                onSelectSection(page)
            }
            focusedLayer == ShellLayer.SIDEBAR -> showExit = true
            else -> focusRail()
        }
    }

    // Leaving Settings any other way than Back (a shortcut, a deep link) closes the page over it as well.
    OnSection(section) { selectedSection ->
        if (selectedSection != MainSection.SETTINGS) {
            openedLookChooser = null
            settingsPlace = null
        }
    }
    val playerFillsScreen = playerMode == PlayerMode.FULLSCREEN || playerMode == PlayerMode.AUDIO_HUD
    val lookChooser = openedLookChooser.takeIf { inSettings && !playerFillsScreen }
    // On its way out a page is still there, also one that does not stay under the player.
    val pageGoes = pageFade.goes == true && playerMode == PlayerMode.FULLSCREEN && !inPip
    val pageReturns = pageFade.goes == false && playerMode == PlayerMode.NONE && !inPip
    // Over the video, which goes on in its pane.
    val pageComes = pageReturns && pageFade.hole != null

    // Nothing but the flat page under a video or the music player that fills the screen, and under the example of one.
    val previewLook = lookChooser?.takeIf { it.previewOnly }?.look
    val look = previewLook ?: LocalLook.current
    val baseColors = tv.own.owntv.ui.theme.OwnTVTheme.colors
    val followAccent = tv.own.owntv.ui.theme.LocalAutomaticAccent.current
    val previewColors = remember(previewLook, baseColors, followAccent) {
        if (followAccent) previewLook?.accentSeed()?.let {
            tv.own.owntv.ui.theme.ownTvColors(baseColors.isDark, tv.own.owntv.core.theme.AccentColor.TEAL, it)
        } else null
    }
    val previewPalette = remember(previewLook, previewColors, baseColors) {
        previewLook?.let { tv.own.owntv.ui.theme.appearancePalette(previewColors ?: baseColors, it) }
    }
    fun lookScreen(): LookScreen? = when {
        playerFillsScreen || pageComes -> null
        lookChooser != null -> lookChooser.example.screen.takeIf { it != LookScreen.PLAYER }
        else -> selectedSection.lookScreen
    }

    fun lookPage(): LookPage? = when {
        playerFillsScreen || pageComes -> null
        lookChooser != null -> lookChooser.example.takeIf { it.screen != LookScreen.PLAYER }?.let { ex ->
            LookPage(
                screen = ex.screen,
                id = 100 + ex.ordinal,
                place = ex.ordinal,
                originY = (200f + ex.ordinal * 110f).coerceIn(180f, 920f),
            )
        }
        else -> {
            val place = tv.own.owntv.features.shell.components.menuPlace(selectedSection)
            val isGuide = selectedSection == MainSection.EPG || (selectedSection == MainSection.LIVE_TV && liveInGuide())
            LookPage(
                screen = selectedSection.lookScreen,
                id = selectedSection.ordinal * 2 + if (isGuide) 1 else 0,
                place = place,
                originY = (180f + place * 76f).coerceIn(180f, 920f),
                isGuide = isGuide,
            )
        }
    }

    // Long-press Back (the second way in). Deliberately timed from the FIRST KeyDown rather than counted from
    // key repeats: several TVs re-fire KeyDown while a key is held, so a repeat-counting version fires
    // the long-press the instant Back is touched. Short Back is never consumed, so every existing Back
    // handler — HUD hide, search clear, dialog dismiss, direct-tune cancel — behaves exactly as before.
    val backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var backHoldJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var backLongFired by remember { mutableStateOf(false) }
    var shortcutKeyCode by remember { mutableIntStateOf(android.view.KeyEvent.KEYCODE_UNKNOWN) }
    var shortcutLongFired by remember { mutableStateOf(false) }
    var shortcutHoldJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val longPressBackArmed = playerMode == PlayerMode.MINI && lookChooser == null && !showExit && !showAvatarPicker && !showPlaylistPicker
    // Media keys (the third way in) act on the docked window wherever focus is — but only if nothing nearer
    // claimed them first, which is why this is a bubbling handler: a focused browse list still gets its
    // CH+/CH− paging, and the full-screen HUD still owns zapping.
    val dockedZap: ((Int) -> Unit)? = when {
        playerMode != PlayerMode.MINI -> null
        zapSource == MainSection.LIVE_TV && liveCanZap && (liveOnExo || player.isLiveContent) -> liveVm::zap
        else -> null
    }

    val pageTurns = tv.own.owntv.ui.stage.rememberPageTurns()
    CompositionLocalProvider(
        LocalLook provides look,
        tv.own.owntv.ui.theme.LocalOwnTVColors provides (previewColors ?: baseColors),
        tv.own.owntv.ui.theme.LocalStagePalette provides (previewPalette ?: tv.own.owntv.ui.theme.LocalStagePalette.current),
        tv.own.owntv.ui.stage.LocalPageTurns provides pageTurns,
        LocalRemoteShortcuts provides remoteShortcutEnvironment,
        LocalShowChannelNumbers provides directTuneEnabled,
        tv.own.owntv.features.shell.components.LocalClockWeather provides (weatherInfo to weatherFahrenheit),
        tv.own.owntv.ui.stage.LocalMenuHints provides shownMenuHints,
    ) {
    ShellPage(
        page = ::lookPage,
        modifier = modifier,
        keys = Modifier
            .onFocusChanged { shellHasFocus[0] = it.hasFocus }
            .onPreviewKeyEvent { e ->
                // Any key finds the page complete, except those that stay in the menu.
                val inMenu = menuFocused && (e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.DirectionCenter || e.key == Key.Enter)
                if (e.type == KeyEventType.KeyDown && !inMenu) pageTurns.finish()
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (longPressBackArmed && backHoldJob == null) {
                            backLongFired = false
                            backHoldJob = scope.launch {
                                kotlinx.coroutines.delay(600)
                                backLongFired = true
                                toggleNowPlayingFocus()
                            }
                        }
                        false
                    }
                    KeyEventType.KeyUp -> {
                        backHoldJob?.cancel()
                        backHoldJob = null
                        val fired = backLongFired
                        backLongFired = false
                        fired // consume ONLY when the long-press already acted, so Back isn't run twice
                    }
                    else -> false
                }
            }
            .onKeyEvent { e ->
                val shortcutKey = e.nativeKeyEvent.keyCode
                val shellBindings = remoteShortcutBindings.filter {
                    it.keyCode == shortcutKey &&
                        it.action != RemoteShortcutAction.PAGE_TOWARD_FIRST &&
                        it.action != RemoteShortcutAction.PAGE_TOWARD_LAST &&
                        it.action != RemoteShortcutAction.JUMP_TO_FIRST &&
                        it.action != RemoteShortcutAction.JUMP_TO_LAST
                }
                if (remoteShortcutsEnabled && shellBindings.isNotEmpty()) {
                    when (e.type) {
                        KeyEventType.KeyDown -> {
                            if (shortcutKeyCode != shortcutKey) {
                                shortcutHoldJob?.cancel()
                                shortcutKeyCode = shortcutKey
                                shortcutLongFired = false
                                shellBindings.firstOrNull { it.press == tv.own.owntv.core.settings.RemoteShortcutPress.LONG }
                                    ?.let { binding ->
                                        shortcutHoldJob = scope.launch {
                                            kotlinx.coroutines.delay(600)
                                            if (shortcutKeyCode == shortcutKey) {
                                                shortcutLongFired = true
                                                dispatchRemoteShortcut(binding.action)
                                            }
                                        }
                                    }
                            }
                            return@onKeyEvent true
                        }
                        KeyEventType.KeyUp -> if (shortcutKeyCode == shortcutKey) {
                            shortcutHoldJob?.cancel()
                            shortcutHoldJob = null
                            if (!shortcutLongFired) {
                                shellBindings.firstOrNull { it.press == tv.own.owntv.core.settings.RemoteShortcutPress.SHORT }
                                    ?.let { dispatchRemoteShortcut(it.action) }
                            }
                            shortcutKeyCode = android.view.KeyEvent.KEYCODE_UNKNOWN
                            shortcutLongFired = false
                            return@onKeyEvent true
                        }
                    }
                }
                // Back that bubbled all the way up here is a Back nothing nearer wanted as a key, so it
                // is ours to turn into a back-press. Compose would otherwise map it to
                // FocusDirection.Exit and spend it moving focus one level out of whatever focus target
                // holds it — silently, because the highlight usually does not visibly move. That
                // consumed the KeyDown before Activity.onKeyDown could startTracking(), so the KeyUp
                // was discarded as untracked and NO BackHandler ran: Back out of Settings looked dead
                // until a second press, by which time the exit had nowhere left to go. Running the
                // dispatcher here keeps the answer the same on the first press, everywhere.
                // Deeper key handlers (a text field's Back-to-close, the direct-tune cancel) still win,
                // because this is a bubbling handler and they have already declined by the time it runs.
                if (e.key == Key.Back) {
                    if (e.type == KeyEventType.KeyUp && !e.nativeKeyEvent.isCanceled) backDispatcher?.onBackPressed()
                    return@onKeyEvent backDispatcher != null
                }
                if (e.type != KeyEventType.KeyDown || playerMode != PlayerMode.MINI) return@onKeyEvent false
                when (e.key) {
                    Key.MediaPlayPause -> { dockedEngine.togglePlayPause(); true }
                    // PLAY and PAUSE say which one: a toggle turned a PLAY sent while already playing (a
                    // remote, or the system after the television comes back) into a pause.
                    Key.MediaPlay -> { if (!dockedEngine.playRequested) dockedEngine.togglePlayPause(); true }
                    Key.MediaPause -> { if (dockedEngine.playRequested) dockedEngine.togglePlayPause(); true }
                    Key.ChannelUp -> dockedZap?.let { it(tv.own.owntv.player.zapDirection(up = true, playerRemoteOptions)); true } ?: false
                    Key.ChannelDown -> dockedZap?.let { it(tv.own.owntv.player.zapDirection(up = false, playerRemoteOptions)); true } ?: false
                    else -> false
                }
            },
    ) {
      // In the place of the browse UI, menu included, so nothing under it can take the focus or draws for nothing.
      if (lookChooser != null) LookChooserPage(lookChooser, onClose = { openedLookChooser = null }, Modifier.focusRequester(shellContentFocus), lookArt)

      // Browse UI — hidden while the player is fullscreen (stays visible behind the docked mini-player).
      val pagesShown = !playerFillsScreen && lookChooser == null
      if (pagesShown || (playerFillsScreen && (pagesStay || pageGoes))) PagesUnderPlayer(isCovered = !pagesShown, pageFade, isFading = pageGoes || pageReturns, onMemoryShort = { pagesStay = false }, onCurrent = { pagesCurrent = it }) {
        Column(
            modifier = Modifier.fillMaxSize()
                // One group with a restorer: leaving for the mini player and coming back lands on the
                // exact control that was focused, without every screen having to remember its own.
                .focusRequester(shellContentFocus)
                .focusRestorer()
                .focusGroup(),
        ) {
          if (isOffline) OfflineBanner()
          val selectFromNav: (MainSection) -> Unit = { section ->
              if (trendingSearchActive || section == MainSection.SEARCH) {
                  searchVm.setQuery("")
                  trendingSearchActive = false
                  restoreTrendingSearchFocus = false
              }
              if (section == MainSection.SEARCH) searchTakesFocus = false
              if (selectedSection == MainSection.WATCH_BACK) { listThisVisit = false; searchReturn = null }
              watchbackReturn = null
              onSelectSection(section)
          }
          // Audio Mode: the now-playing bar — in the top bar left of the weather chip, or in the Stage
          // cluster in the Continue pill's place. Present only while PlayerMode.AUDIO.
          val audioBarContent: (@Composable () -> Unit)? = if (playerMode == PlayerMode.AUDIO) {
              {
                  val isLiveStream = liveOnExo || player.isLiveContent
                  val zapFn: ((Int) -> Unit)? = when {
                      !isLiveStream -> null
                      zapSource == MainSection.LIVE_TV && liveCanZap -> liveVm::zap
                      else -> null
                  }
                  val audioEngine = if (liveOnExo) liveVm.previewEngine else mpvEngine
                  val vodNav by audioEngine.nav.collectAsStateWithLifecycle()
                  tv.own.owntv.player.AudioNowPlayingBar(
                      player = audioEngine,
                      tagSource = player.takeIf { audioEngine === mpvEngine },
                      isLive = isLiveStream,
                      canPrev = if (isLiveStream) zapFn != null else vodNav.hasPrev,
                      canNext = if (isLiveStream) zapFn != null else vodNav.hasNext,
                      onPrev = { if (isLiveStream) zapFn?.invoke(-1) else mpvEngine.previous() },
                      onNext = { if (isLiveStream) zapFn?.invoke(1) else mpvEngine.next() },
                      onExpand = expandPlayer,
                      onClose = exitPlayer,
                      // Always reachable while Audio Mode is active (from the Search/Continue
                      // pills on the left or the playlist chip on the right) — not gated on the
                      // nav panel like the other chips, because its own D-pad trap keeps focus
                      // inside once entered and Back is the only way out.
                      focusable = true,
                      room = when (selectedSection) {
                          MainSection.HOME -> AudioBarRoom.FREE
                          MainSection.FILES -> AudioBarRoom.MUSIC
                          else -> AudioBarRoom.SMALL
                      },
                      entryFocusRequester = audioEntryFocus,
                      favorite = favActive,
                      onToggleFavorite = favToggle,
                  )
              }
          } else null
          Box(Modifier.weight(1f).fillMaxWidth()) {
          Row(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxSize()) { Apart {
                // Live TV's view (List / Guide), and how a guide — the TV Guide or Live TV's Guide view —
                // starts a channel: through LiveViewModel, the one live path.
                val liveView by liveVm.liveView.collectAsStateWithLifecycle()
                val liveAsGuide = liveView == tv.own.owntv.core.settings.SettingsRepository.LiveView.GUIDE && !listThisVisit
                val guidePlayChannel: (ChannelEntity, List<ChannelEntity>, tv.own.owntv.core.live.LiveKey) -> Unit = { ch, channels, key ->
                    restoreFocus = false
                    liveVm.watchFromGuide(ch, channels, key)
                    zapSource = MainSection.LIVE_TV
                    homeVm.stopPreview()
                    // Live TV set to play externally → the channel went to another app;
                    // don't mount the fullscreen player over it.
                    if (playerMode != PlayerMode.MINI && liveVm.playsInApp(ch)) {
                        val goesOn = previewGoesOn()
                        leavePage(goesOn)
                        playerOpens.value = playerMode == PlayerMode.NONE && !goesOn
                        playerMode = PlayerMode.FULLSCREEN
                    }
                }
                // The pages of the Library are one screen; Live TV as a list and as a guide are two.
                val menuPlace = tv.own.owntv.features.shell.components.menuPlace(selectedSection)
                val lookScreen = lookScreen()
                // Read when the preview of this page goes: true once the menu went to a page that has none (OnSection stops it).
                val previewEnds = remember(selectedSection) {
                    val page = selectedSection
                    {
                        val next = section.value
                        playerMode == PlayerMode.NONE && next != page && next != MainSection.LIVE_TV && next != MainSection.EPG
                    }
                }
                CompositionLocalProvider(LocalLookScreen provides lookScreen, tv.own.owntv.player.LocalPreviewEnds provides previewEnds, tv.own.owntv.player.LocalLiveVideoPlace provides liveVideoPlace) { tv.own.owntv.ui.stage.PagesBesideMenu(
                    page = menuPlace to (selectedSection == MainSection.LIVE_TV && liveAsGuide),
                    place = menuPlace,
                    columnInPicture = lookScreen?.let { look.pattern.coversColumn(it) } == true,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .then(
                            // The menu has its own fixed column; every screen starts beside it.
                            Modifier
                                .padding(
                                    start = tv.own.owntv.ui.stage.StageFrame.Nav,
                                )
                                // ◀ with nothing further left in the content goes back to the rail, however the
                                // content was entered. The D-pad search alone missed it whenever the open rail
                                // overlapped the content's left edge, which left Back as the only way out.
                                .onKeyEvent { e ->
                                    val back = if (contentLtr) Key.DirectionLeft else Key.DirectionRight
                                    if (e.key != back || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                                    if (!contentFocusManager.moveFocus(if (contentLtr) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right)) {
                                        focusRail()
                                    }
                                    true
                                }
                                .focusRequester(contentAreaFocus)
                                .focusRestorer()
                                .focusGroup(),
                        ),
                ) {
                    when {
                        // The Library: one call for its three sections, so its column and the focus in it stay while
                        // the page beside it changes from one section to another.
                        selectedSection == MainSection.MORE || selectedSection == MainSection.DOWNLOADS || selectedSection == MainSection.FILES -> tv.own.owntv.features.more.LibraryScreen(
                            section = selectedSection,
                            onSection = onSelectSection,
                            visibleSections = visibleSections,
                            // The same paths Home uses, so the engine ladder, resume and Continue all apply.
                            onPlayChannel = { id -> playChannelById(id, emptyList(), null) },
                            onPlayMovie = { id, pos -> scope.launch { movieVm.playByIdAsync(id, pos) { openFullscreen(MainSection.MOVIES) } } },
                            onPlayEpisode = { seriesId, epId, pos -> scope.launch { seriesVm.playFromHomeAsync(seriesId, epId, pos) { openFullscreen(MainSection.SERIES) } } },
                            onOpenSeries = { id -> seriesVm.openSeriesById(id); restoreFocus = true; onSelectSection(MainSection.SERIES) },
                            onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                            downloads = { hook ->
                                DownloadsScreen(
                                    onFullscreen = { openFullscreen() },
                                    onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                                    onOpenGuide = { onSelectSection(MainSection.EPG) },
                                    restoreFocus = restoreNow,
                                    onRestored = { restoreFocus = false },
                                    onEntryHook = hook,
                                    contentStart = tv.own.owntv.ui.stage.StageFrame.Main,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            },
                            files = { hook ->
                                tv.own.owntv.features.files.FilesScreen(
                                    contentStart = tv.own.owntv.ui.stage.StageFrame.Main,
                                    active = playerMode != PlayerMode.FULLSCREEN,
                                    restoreFocus = restoreNow,
                                    lastPlayedPath = filesLastPlayed,
                                    onRestored = { restoreFocus = false },
                                    onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                                    onEntryHook = hook,
                                    player = player,
                                    onMusicPlay = { source, tracks, selected, position ->
                                        openFullscreen(MainSection.FILES)
                                        liveVm.stopPreview()
                                        player.playJellyfinMusic(source, tracks, selected, position)
                                        playerMode = PlayerMode.AUDIO_HUD
                                    },
                                    onPlayJellyfin = { source, entries, file, position ->
                                        openFullscreen(MainSection.FILES)
                                        liveVm.stopPreview()
                                        player.playJellyfinFiles(source.id, entries, file, position)
                                        if (file.kind == tv.own.owntv.core.files.LocalFileKind.AUDIO) playerMode = PlayerMode.AUDIO_HUD
                                    },
                                    onPlayWebdav = { server, listing, entries, file, position, profile ->
                                        scope.launch {
                                            val headers = remoteFiles.webdavHeaders(server)
                                            openFullscreen(MainSection.FILES)
                                            liveVm.stopPreview()
                                            player.playLocalFiles(context, listing, entries, file, position, profile, headers) { subtitle ->
                                                remoteFiles.webdavSidecar(server, subtitle, java.io.File(context.cacheDir, "webdav_subtitles"))
                                            }
                                            if (file.kind == tv.own.owntv.core.files.LocalFileKind.AUDIO) {
                                                player.enterAudioOnly()
                                                playerMode = PlayerMode.AUDIO_HUD
                                            }
                                        }
                                    },
                                    onAddPlaylist = { openSourceAdd = true; onSelectSection(MainSection.SETTINGS) },
                                    onPlay = { listing, entries, file, position, profile ->
                                        filesLastPlayed = file.location
                                        openFullscreen(MainSection.FILES)
                                        liveVm.stopPreview()
                                        player.playLocalFiles(context, listing, entries, file, position, profile)
                                        if (file.kind == tv.own.owntv.core.files.LocalFileKind.AUDIO) {
                                            player.enterAudioOnly()
                                            playerMode = PlayerMode.AUDIO_HUD
                                        }
                                    },
                                )
                            },
                            onEntryHook = { moreEntry = it },
                            restoreFocus = restoreNow,
                            onRestored = { restoreFocus = false },
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { if (it.hasFocus) focusedLayer = ShellLayer.CONTENT }
                                .focusGroup(),
                        )

                        selectedSection == MainSection.SETTINGS -> tv.own.owntv.features.settings.lock.SettingsPinGate(onDismiss = { settingsStart = null; openEpgAdd = false; openSourceAdd = false; restoreFocus = true; onSelectSection(shellVm.sectionToLeaveLockedSettings()) }, comesBack = settingsPlace != null) { SettingsScreen(
                            look = tv.own.owntv.features.shell.components.SettingsLook(
                                themeMode, uiZoomPercent, onSetZoom, fontCustomization, onSetFontCustomization,
                                onNearBackground = { scope.launch { lookArt.prepare(LookExample.HOME, lookDensity) } },
                                onOpenIntroduction = onOpenIntroduction,
                            ) { place ->
                                settingsPlace = place
                                openedLookChooser = place.preview?.let { candidate ->
                                    LookChooser(candidate, onLook = {}).apply { preview() }
                                } ?: LookChooser(lookPreferences.choice.value, onLook = lookPreferences::set)
                            },
                            onBack = { focusRail() },
                            onEntryHook = { settingsEntry = it },
                            openEpgAdd = openEpgAdd,
                            onEpgAddConsumed = { openEpgAdd = false },
                            openSourceAdd = openSourceAdd,
                            onSourceAddConsumed = { openSourceAdd = false },
                            start = settingsStart,
                            onStartConsumed = { settingsStart = null },
                            place = settingsPlace,
                            onPlaceConsumed = { settingsPlace = null },
                            onOpenSportsTeam = { t ->
                                sportsMatchRequests.pendingTeam.value = t
                                onSelectSection(MainSection.SPORTS)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { if (it.hasFocus) focusedLayer = ShellLayer.CONTENT }
                                .focusGroup(),
                        ) }

                        selectedSection == MainSection.HOME -> HomeScreen(
                            vm = homeVm,
                            movieVm = movieVm,
                            seriesVm = seriesVm,
                            // Skip the fullscreen player when the global external-player toggle is on
                            // (mounting it spins up mpv even though playback went to the external app).
                            onPlayMovie = { id, pos -> scope.launch { movieVm.playByIdAsync(id, pos) { openFullscreen(MainSection.MOVIES, fromPage = true) } } },
                            onPlayEpisode = { seriesId, epId, pos -> scope.launch { seriesVm.playFromHomeAsync(seriesId, epId, pos) { openFullscreen(MainSection.SERIES, fromPage = true) } } },
                            onPlayChannel = { id, zap, key -> playChannel(id, zap, key, fromPage = true) },
                            onActivateTrending = { selected, onUnavailable ->
                                scope.launch {
                                    when (val current = homeVm.revalidateTrendingItem(selected)) {
                                        is TrendingHomeItem.Movie -> {
                                            val played = movieVm.playByIdAsync(current.movie.id) { openFullscreen(MainSection.MOVIES) }
                                            if (!played) onUnavailable()
                                        }
                                        is TrendingHomeItem.Series -> {
                                            seriesVm.openSeries(current.series)
                                            restoreFocus = true
                                            onSelectSection(MainSection.SERIES)
                                        }
                                        null -> onUnavailable()
                                    }
                                }
                            },
                            onOpenMovie = { movie ->
                                restoreFocus = false
                                movieVm.revealMovie(movie)
                                onSelectSection(MainSection.MOVIES)
                            },
                            onOpenSeries = { series, atNew ->
                                seriesVm.openSeries(series, atNew)
                                restoreFocus = true
                                onSelectSection(MainSection.SERIES)
                            },
                            onOpenTrendingSearch = { query ->
                                searchVm.setQuery(query)
                                trendingSearchActive = true
                                restoreTrendingSearchFocus = false
                                searchTakesFocus = true
                                onSelectSection(MainSection.SEARCH)
                            },
                            onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                            restoreFocus = restoreNow,
                            restoreTrendingSearchFocus = restoreTrendingSearchFocus,
                            onRestored = {
                                restoreFocus = false
                                restoreTrendingSearchFocus = false
                            },
                            previewEnabled = playerMode == PlayerMode.NONE,
                            firstRowFocusRequester = homeFirstRowFocus,
                            onEntryHook = { homeEntry = it },
                            onOpenMatch = { m ->
                                sportsMatchRequests.pendingMatch.value = m to null
                                onSelectSection(MainSection.SPORTS)
                            },
                            onOpenGroup = { key ->
                                listThisVisit = true
                                // A search left in the channels would show only what it finds in this group.
                                liveVm.setSearchQuery("")
                                liveVm.select(key)
                                restoreFocus = true
                                onSelectSection(MainSection.LIVE_TV)
                            },
                            onPlayCatchup = playCatchup,
                            modifier = Modifier.fillMaxSize(),
                        )

                        selectedSection == MainSection.SEARCH -> SearchScreen(
                            vm = searchVm,
                            liveVm = liveVm,
                            previewEnabled = playerMode == PlayerMode.NONE,
                            // OK on a result goes to it and Back comes back here once
                            // (searchReturn). The series page is the same SeriesViewModel the Series
                            // section shows; a channel or movie is revealed in its own category.
                            onOpenSeries = { series ->
                                seriesVm.openSeries(series)
                                searchReturn = MainSection.SERIES
                                onSelectSection(MainSection.SERIES)
                            },
                            onGoToChannel = { ch ->
                                restoreFocus = false
                                listThisVisit = true
                                liveVm.revealChannel(ch)
                                searchReturn = MainSection.LIVE_TV
                                onSelectSection(MainSection.LIVE_TV)
                            },
                            onGoToMovie = { movie ->
                                restoreFocus = false
                                movieVm.revealMovie(movie)
                                searchReturn = MainSection.MOVIES
                                onSelectSection(MainSection.MOVIES)
                            },
                            onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                            returnToHomeOnBack = trendingSearchActive,
                            onReturnToHome = {
                                trendingSearchActive = false
                                restoreTrendingSearchFocus = true
                                restoreFocus = false
                                onSelectSection(MainSection.HOME)
                            },
                            focusOnOpen = searchTakesFocus,
                            onEntryHook = { searchEntry = it },
                            modifier = Modifier.fillMaxSize(),
                        )

                        selectedSection == MainSection.LIVE_TV && liveAsGuide -> EpgScreen(
                            onPlayChannel = guidePlayChannel,
                            onPlayCatchup = playCatchup,
                            onWatchback = if (MainSection.WATCH_BACK in visibleSections) { ch -> openWatchback(ch, evening = true) } else null,
                            onAddEpg = { openEpgAdd = true; onSelectSection(MainSection.SETTINGS) },
                            previewEnabled = playerMode == PlayerMode.NONE,
                            liveMode = true,
                            onEntryHook = { guideEntry = it },
                            onListView = { liveVm.setLiveView(tv.own.owntv.core.settings.SettingsRepository.LiveView.LIST) },
                            restoreFocus = restoreNow,
                            onRestored = { restoreFocus = false },
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { if (it.hasFocus) focusedLayer = ShellLayer.CONTENT }
                                .focusGroup(),
                        )

                        selectedSection == MainSection.LIVE_TV -> LiveScreen(
                            // The programme page lies over this one, and fades by itself.
                            onFullscreen = { openFullscreen(leaves = false) },
                            onFullscreenFromList = { openFullscreen(fromPage = true) },
                            onPlayCatchup = playCatchup,
                            onWatchback = { ch -> openWatchback(ch) },
                            onOpenGuide = { listThisVisit = false; liveVm.setLiveView(tv.own.owntv.core.settings.SettingsRepository.LiveView.GUIDE) },
                            // Opened from a search result: Back goes there, not to the groups.
                            backToGroups = searchReturn != MainSection.LIVE_TV,
                            onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                            previewEnabled = playerMode == PlayerMode.NONE,
                            restoreFocus = restoreNow,
                            onRestored = { restoreFocus = false },
                            modifier = Modifier.fillMaxSize(),
                        )

                        selectedSection == MainSection.MOVIES -> MoviesScreen(
                            // The page of the film lies over this one, and fades by itself.
                            onFullscreen = { openFullscreen(fromPage = true, leaves = false) },
                            // As in Live TV: a film opened from Search goes back there.
                            backToGroups = searchReturn != MainSection.MOVIES,
                            onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                            restoreFocus = restoreNow,
                            onRestored = { restoreFocus = false },
                            onEntryHook = { vodEntry = it },
                            modifier = Modifier.fillMaxSize(),
                        )

                        selectedSection == MainSection.SERIES -> SeriesScreen(
                            onFullscreen = { openFullscreen(fromPage = true) },
                            onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                            restoreFocus = restoreNow,
                            onRestored = { restoreFocus = false },
                            onEntryHook = { vodEntry = it },
                            modifier = Modifier.fillMaxSize(),
                        )

                        selectedSection == MainSection.SPORTS -> tv.own.owntv.features.sports.SportsScreen(
                            onPlayChannel = { ch, zap -> playChannelById(ch.id, zap, null) },
                            onAddPlaylist = { onSelectSection(MainSection.SETTINGS) },
                            onChildFocused = { focusedLayer = ShellLayer.CONTENT },
                            onEntryHook = { sportsEntry = it },
                            active = playerMode == PlayerMode.NONE,
                            contentStart = tv.own.owntv.ui.stage.StageFrame.Start,
                            modifier = Modifier.fillMaxSize(),
                        )

                        selectedSection == MainSection.EPG -> EpgScreen(
                            onFullscreen = { openFullscreen() },
                            onPlayChannel = guidePlayChannel,
                            onPlayCatchup = playCatchup,
                            onWatchback = if (MainSection.WATCH_BACK in visibleSections) { ch -> openWatchback(ch, evening = true) } else null,
                            previewEnabled = playerMode == PlayerMode.NONE,
                            onEntryHook = { guideEntry = it },
                            onAddEpg = { openEpgAdd = true; onSelectSection(MainSection.SETTINGS) },
                            restoreFocus = restoreNow,
                            onRestored = { restoreFocus = false },
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { if (it.hasFocus) focusedLayer = ShellLayer.CONTENT }
                                .focusGroup(),
                        )

                        selectedSection == MainSection.WATCH_BACK -> tv.own.owntv.features.watchback.WatchbackPage(
                            state = watchback,
                            actions = watchbackActions,
                            restoreFocus = restoreNow,
                            onRestored = { restoreFocus = false },
                            onEntryHook = { watchbackEntry = it },
                            modifier = Modifier.onFocusChanged { if (it.hasFocus) focusedLayer = ShellLayer.CONTENT },
                        )

                    }
                } }
            } }
          }
            Apart { tv.own.owntv.features.shell.components.StageStatusCluster(
                audioBar = audioBarContent,
                playlistLabel = playlistLabel,
                // The other pages have their own tools on that line.
                playlistInteractive = playlists.size > 1 && selectedSection == MainSection.HOME,
                onPlaylistClick = { showPlaylistPicker = true },
                // Out of reach from deep in a list: from the rail or on Home only.
                pillsFocusable = { focusedLayer == ShellLayer.SIDEBAR || clusterFocused || selectedSection == MainSection.HOME },
                weatherInfo = weatherInfo,
                weatherFahrenheit = weatherFahrenheit,
                clockColors = clockColors,
                home = selectedSection == MainSection.HOME,
                playlistDownFocusRequester = homeFirstRowFocus.takeIf { selectedSection == MainSection.HOME },
                onPlaylistPillBounds = { playlistPillBounds = it },
                modifier = Modifier.align(Alignment.TopEnd).onFocusChanged { clusterFocused = it.hasFocus }.focusGroup(),
            ) }
            Apart { tv.own.owntv.features.shell.components.StageRail(
                selected = selectedSection,
                visibleSections = visibleSections,
                onSelect = selectFromNav,
                profileName = profileName.ifBlank { stringResource(R.string.common_own_tv_user) },
                onSwitchProfile = onSwitchProfile,
                onPickAvatar = { showAvatarPicker = true },
                onItemFocus = { section, focused ->
                    if (focused) menuItem.value = section else if (menuItem.value == section) menuItem.value = null
                },
                modifier = Modifier.onFocusChanged { menuFocused = it.hasFocus },
                avatarId = avatarId,
                avatarPath = avatarPath,
                selectedItemFocusRequester = sidebarFocus,
                contentFocusRequester = contentAreaFocus,
                enterContent = { when (selectedSection) {
                    MainSection.HOME -> homeEntry
                    MainSection.EPG, MainSection.LIVE_TV -> guideEntry
                    MainSection.WATCH_BACK -> watchbackEntry
                    MainSection.MOVIES, MainSection.SERIES -> vodEntry
                    MainSection.MORE, MainSection.DOWNLOADS, MainSection.FILES -> moreEntry
                    MainSection.SEARCH -> searchEntry
                    MainSection.SPORTS -> sportsEntry
                    MainSection.SETTINGS -> settingsEntry
                } },
                onFocused = { focusedLayer = ShellLayer.SIDEBAR },
                nowPlaying = nowPlayingRail,
                onNowPlaying = enterNowPlaying,
            ) }
          }
        }
      }

      // Unobtrusive background-sync pill (bottom end, beside the key hints): visible while any catalog sync runs —
      // backgrounded first import, remainder worker, auto refresh — but never over fullscreen video.
      if (playerMode != PlayerMode.FULLSCREEN && lookChooser == null) {
          tv.own.owntv.features.shell.components.SyncStatusPill(modifier = Modifier.align(Alignment.BottomEnd))
      }

      // Player surface — hoisted so it persists across fullscreen <-> mini (same call site = the
      // SurfaceView isn't recreated when docking/expanding, so playback never blips). NOT composed in
      // AUDIO mode: there's no video surface — audio plays and the top-bar now-playing bar drives it.
      // Multiview draws over everything, including the player it grew out of, and owns its own
      // engines. The player surface below is not composed while it is up: its stream was stopped when
      // the grid opened, so there is nothing behind the tiles to keep alive.
      multiview?.let { grid ->
          CompositionLocalProvider(LocalLookScreen provides lookScreen()) { tv.own.owntv.features.multiview.MultiviewScreen(
              state = grid,
              onFullscreen = { channel ->
                  closeMultiview()
                  liveVm.tunePicked(channel)
                  playerMode = PlayerMode.FULLSCREEN
              },
              // Leaving the grid leaves *playback*, by design.
              //
              // It used to promote the focused tile to full screen, which is what the plan asked for.
              // In use that is wrong twice over: a grid of four is put away by someone who has
              // finished watching, and being handed one of the four full screen means a stream is
              // still running and still costing a connection when the user believes they closed
              // everything. Back now lands on the Live TV list, with nothing playing.
              onExit = {
                  closeMultiview()
                  exitPlayer()
              },
              modifier = Modifier.fillMaxSize(),
          ) }
      }

      if (playerMode == PlayerMode.AUDIO_HUD) {
          tv.own.owntv.player.AudioPlayerHud(player = player, onMinimize = toAudioMode, onClose = exitPlayer)
      }
      val playerShown = playerMode == PlayerMode.FULLSCREEN || playerMode == PlayerMode.MINI
      // On the way back from the whole screen the pane asks for the video only after this. Until then the view waits.
      val wasOnExo = remember { booleanArrayOf(false) }
      var videoWaits by remember(playerShown) { mutableStateOf(!playerShown && wasOnExo[0]) }
      SideEffect { wasOnExo[0] = playerShown && liveOnExo }
      if (videoWaits) LaunchedEffect(Unit) { kotlinx.coroutines.delay(VIDEO_WAITS_MS); videoWaits = false }
      // The same question as for the previews that pages hold themselves: does the video stop because its page is left?
      val videoEnds = remember(section) { { playerMode == PlayerMode.NONE && section.value != MainSection.LIVE_TV && section.value != MainSection.EPG } }
      // A film that closes has this place first.
      val inPane = !playerShown && closingFilms == 0 && (liveVideoPlace.isWanted || (videoWaits && liveVideoPlace.rect != null))
      if (multiview == null && (playerShown || closingFilms > 0 || inPane || pageComes)) {
        val isFull = playerMode == PlayerMode.FULLSCREEN
        val playsOnExo = liveOnExo && playerShown
        // The video first and the controls a frame later: each is enough work for one frame.
        val controlsDue = rememberNextFrame(isFull && !inPip)
        // Another refresh rate makes the screen black for a moment. That waits until the page has gone or come.
        val rate = remember { booleanArrayOf(false) }
        if (!pageGoes && !pageComes) rate[0] = isFull && !inPip
        val matchesRate = rate[0]
        Box(
            modifier = (if (pageComes) {
                // In its full size, until the page over it is back.
                Modifier.zIndex(-1f).fillMaxSize().background(Color.Black)
            } else if (inPane) {
                // Under the page, which has a hole there.
                Modifier.zIndex(-1f).fillMaxSize().atPane(liveVideoPlace)
            } else if (!playerShown) {
                Modifier.align(Alignment.BottomEnd).size(CLOSING_FILM_DP.dp)
            } else if (isFull || inPip) {
                // The controls come under the page as well while that goes.
                Modifier.zIndex(if (pageGoes) -1f else 0f).fillMaxSize().background(Color.Black)
            } else {
                // Dynamic docked size/position: a screen-width fraction at the chosen corner/edge, so it
                // scales with the panel + UI zoom (never a fixed-size box).
                Modifier.align(miniPos.alignment).padding(24.dp)
                    .fillMaxWidth(tv.own.owntv.core.player.MiniPlayerSize.fraction(miniSizePct)).aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp)).background(Color.Black)
            }).then(pipSource),
        ) {
            // "Promote Preview": a Live channel playing on ExoPlayer renders the ExoPlayer surface — in BOTH
            // full-screen AND the docked mini-player (same call site = the surface persists across dock/
            // expand, so playback never blips). Everything else (mpv) renders mpv's surface.
            if (playsOnExo || inPane || pageComes) {
                CompositionLocalProvider(tv.own.owntv.player.LocalPreviewEnds provides videoEnds) { tv.own.owntv.player.ExoPreviewSurface(
                    engine = liveVm.previewEngine, modifier = Modifier.fillMaxSize(), place = liveVideoPlace,
                    keepAwake = playsOnExo, autoFrameRate = matchesRate && autoFrameRateLive,
                ) }
            } else {
                MpvVideoSurface(
                    player = player, modifier = Modifier.fillMaxSize(),
                    autoFrameRateFilms = matchesRate && autoFrameRateFilms,
                    autoFrameRateLive = matchesRate && autoFrameRateLive,
                    afrMatchResolution = afrMatchResolution, afrHoldSecs = afrPauseSecs,
                )
            }
            // The item has no video track of its own (a radio channel, a music-only "movie"). Playing it is
            // correct — but a black screen with sound reads as a broken player, so name what is happening.
            // Read from whichever engine is on screen; only ever composed when there is no video to lose.
            val audioOnlyMedia by if (liveOnExo) {
                liveVm.previewEngine.audioOnlyMedia.collectAsStateWithLifecycle()
            } else {
                player.audioOnlyMedia.collectAsStateWithLifecycle()
            }
            // A film whose picture could not be started looks the same to the engine. Then the error says it.
            val failed by (if (liveOnExo) liveVm.previewEngine.error else player.error).collectAsStateWithLifecycle()
            val loading by (if (liveOnExo) liveVm.previewEngine.buffering else player.buffering).collectAsStateWithLifecycle()
            if (audioOnlyMedia && failed == null && !loading && !inPip && playerShown) {
                tv.own.owntv.player.AudioOnlyBadge(modifier = Modifier.fillMaxSize(), compact = !isFull)
            }
            // Direct render mode: mpv can't draw subtitles on the decoder-owned surface — the app does.
            // Also drawn docked: the mini-player is a real watching mode for a subtitled film, and
            // dropping the only line of dialogue there made subtitles look broken. Scaled to the box.
            if (!liveOnExo && !inPip && playerShown) {
                tv.own.owntv.player.SubtitleOverlay(
                    player = player, modifier = Modifier.fillMaxSize(),
                    // Tied to the chosen mini size, but nudged up and floored: a strictly proportional
                    // line would be unreadable in the smallest box.
                    sizeScale = if (isFull) 1f else {
                        (tv.own.owntv.core.player.MiniPlayerSize.fraction(miniSizePct) * 1.5f).coerceIn(0.35f, 0.7f)
                    },
                )
            }
            // The switch for what is on screen: Live TV's for a channel, films and series' otherwise.
            val afrLive = liveOnExo || player.isLiveContent
            val autoFrameRate = if (afrLive) autoFrameRateLive else autoFrameRateFilms
            if (isFull && !inPip && !autoFrameRate && !afrPrompted) {
                // Frame rate of whichever engine is on screen. On the mpv side this is what the direct
                // path judders on; on Exo it now survives "Measured stream stats" being off.
                val activeFps by if (liveOnExo) {
                    liveVm.previewEngine.videoFps.collectAsStateWithLifecycle()
                } else {
                    player.videoFps.collectAsStateWithLifecycle()
                }
                tv.own.owntv.player.AutoFrameRatePrompt(
                    fps = activeFps,
                    afrEnabled = autoFrameRate,
                    alreadyPrompted = afrPrompted,
                    // Mark it answered on BOTH paths. Enabling only set the setting, so a user who later
                    // turned Auto frame rate back off was offered the "once ever" suggestion all over again.
                    onEnable = {
                        scope.launch {
                            if (afrLive) settingsRepo.setAutoFrameRateLive(true) else settingsRepo.setAutoFrameRateFilms(true)
                            settingsRepo.setAutoFrameRatePrompted()
                        }
                    },
                    onDismiss = { scope.launch { settingsRepo.setAutoFrameRatePrompted() } },
                )
            }
            if (isFull && !inPip) {
                val sign = remember(liveOnExo) { if (liveOnExo) liveVm.previewEngine.pictureSign() else player.pictureSign() }
                tv.own.owntv.player.OpeningPage(playerOpens, sign) {
                    WhatOpens(zapSource, { previewChannel }, liveVm, movieVm, { playingSeries }, player)
                }
            }
            if (controlsDue) {
                // Engine state still distinguishes the live edge from catch-up/archive playback for
                // controls such as direct number tuning. It must not gate the physical CH keys below.
                val isLiveStream = liveOnExo || player.isLiveContent
                // Dedicated CH+/CH- belong to a Live TV/catch-up player for its whole lifetime. Do not
                // derive this callback from the active engine or current list readiness: both legitimately
                // go through short false/empty windows during startup and ExoPlayer/mpv handoffs. Browse
                // panels keep their configurable paging because PlayerHud exists only in full-screen here.
                val zap: ((Int) -> Unit)? =
                    if (zapSource == MainSection.LIVE_TV) liveVm::zap else null
                // Live rewind controls apply to a Live-TV channel (live OR its timeshift archive).
                val isLiveChannel = zapSource == MainSection.LIVE_TV
                // ...but NOT to a catch-up archive programme. That's VOD-style playback of a past
                // programme, so it gets the VOD engine toggle (reloads the same archive URL at the same
                // position on the other engine) rather than Live TV's compatibility toggle, which would
                // re-tune the live stream and jump the user to the current programme.
                val isTunedLive = isLiveChannel && !catchupActive
                // Sports Hub: the extras exist only while the playing channel is one of the match's.
                val sportsPlayback = koinInject<tv.own.owntv.features.sports.SportsPlayback>()
                val sportsSession by sportsPlayback.session.collectAsStateWithLifecycle()
                val sportsConfig by settingsRepo.activeSportsConfig.collectAsStateWithLifecycle(tv.own.owntv.core.sports.SportsConfig())
                // Another version of the channel or film, when this one does not work.
                val sourceVisit by liveVm.sourceVisit.collectAsStateWithLifecycle()
                val lookingForSource by liveVm.lookingForSource.collectAsStateWithLifecycle()
                val lookingForFilm by movieVm.lookingForSource.collectAsStateWithLifecycle()
                val filmChoice by movieVm.filmChoice.collectAsStateWithLifecycle()
                val matchSession = sportsSession?.takeIf { s -> isTunedLive && s.options.any { it.channel.id == previewChannel?.id } }
                var showOtherChannels by remember { mutableStateOf(false) }
                var showWatchback by remember { mutableStateOf(false) }
                /** Watch back over the picture, on the program that plays when that is one of the past. */
                fun openOverPlayer(ch: ChannelEntity) {
                    watchback.open(ch, (liveVm.currentCatchupProgrammeStartMs() ?: liveVm.watchingWallMs.value)?.takeIf { ch.id == previewChannel?.id })
                    showWatchback = true
                }
                var goalToast by remember { mutableStateOf<tv.own.owntv.core.sports.MatchAlert?>(null) }
                LaunchedEffect(isTunedLive) { if (isTunedLive) sportsPlayback.goals().collect { goalToast = it } }
                LaunchedEffect(goalToast) { if (goalToast != null) { kotlinx.coroutines.delay(GOAL_TOAST_MS); goalToast = null } }
                // A goal elsewhere: play that match's best channel if Find channels already found one,
                // else open its match page, where they can be found.
                val switchToMatch: (tv.own.owntv.core.sports.model.Match) -> Unit = { m ->
                    goalToast = null
                    scope.launch {
                        val options = sportsPlayback.channelsFor(m)
                        val best = options.firstOrNull()
                        if (best == null) {
                            sportsPlayback.pendingMatch.value = m to previewChannel
                            exitPlayer()
                            onSelectSection(MainSection.SPORTS)
                        } else if (liveVm.ensurePlayingByIdAsync(best.channel.id, options.map { it.channel })) {
                            sportsPlayback.start(m, options)
                        }
                    }
                }
                PlayerHud(
                    player = if (liveOnExo) liveVm.previewEngine else mpvEngine, // HUD drives the active engine
                    onBack = exitPlayer,
                    onRetry = liveVm::retryPlayback,
                    onPip = dockPlayer, // PiP/dock works for live on either engine now
                    onAudioMode = toAudioMode,
                    // The channel-list overlay draws ABOVE the HUD; while it's open the HUD goes inert so
                    // its hide/error focus grabs can't yank D-pad focus off the overlay.
                    inert = showChannelList || showHistoryList || showCategoryBrowser || showSubtitleSearch || showLocalSubPicker || showFolderSubs || showSubFolderPicker || showOtherChannels || showWatchback,
                    onChannelUp = zap?.let { z -> { z(-1) } },
                    onChannelDown = zap?.let { z -> { z(1) } },
                    onOpenChannelList = if (isTunedLive && liveCanZap) { { showChannelList = true } } else null,
                    // Live channels only, and only once Multiview is switched on: the channel on screen
                    // becomes tile 1 and the grid takes over. Everything it needs is already tuned.
                    onMultiview = if (multiviewEnabled && isTunedLive && previewChannel != null) {
                        { multiview = openMultiview(previewChannel, emptyList()) }
                    } else {
                        null
                    },
                    // The button exists only once the setting is on, and only on a live
                    // channel: there is nothing to record off a film that is already a file.
                    // The engine does not come into it. Recording fetches the channel itself rather
                    // than copying the open stream, so it works the same whichever engine is playing.
                    onRecordThis = previewChannel
                        ?.takeIf { recordWatchingEnabled && isTunedLive }
                        ?.let { channel -> { liveVm.togglePlayerRecording(channel) } },
                    recordingThis = playerRecording != null,
                    onOpenHistoryList = if (isTunedLive) { { showHistoryList = true } } else null,
                    onRewindLive = if (isTunedLive && canRewindLive) liveVm::rewindLive else null,
                    onForwardLive = if (isTunedLive) liveVm::forwardLive else null,
                    goLive = if (isTunedLive) liveVm.hudGoLive else null,
                    onScrubLive = if (isTunedLive && canRewindLive) liveVm::scrubLive else null,
                    // Only collected where there is a timeline to draw them on.
                    liveProgrammes = if (isTunedLive && canRewindLive) timeline.marksOf(previewChannel) else emptyList(),
                    liveGaps = liveVm::timeshiftGaps,
                    // "Go back to…" is the provider archive's: a copy saved on this device rewinds with the
                    // bar and the buttons, and must not show a catch-up control on a channel without catch-up.
                    jumpBackOptions = if (isTunedLive && previewChannel?.catchup == true) liveVm::currentJumpOptions else null,
                    onJumpBack = if (isTunedLive && previewChannel?.catchup == true) liveVm::jumpBackTo else null,
                    onOpenArchive = previewChannel?.takeIf { isLiveChannel && it.catchup }?.let { ch -> { openOverPlayer(ch) } },
                    onPreviousChannel = if (isTunedLive && previousLiveChannel != null) liveVm::previousChannel else null,
                    jumpBackWindowSec = if (isTunedLive && previewChannel?.catchup == true) liveVm::currentCatchupWindowSec else null,
                    jumpBackProgrammeStart = if (isTunedLive && previewChannel?.catchup == true) liveVm::currentProgrammeStart else null,
                    // Non-null only while an archive is on screen, so movies, episodes and live TV get
                    // the single real clock and catch-up gets the pair.
                    watchingWallMs = { watchingWallState.value },
                    // "End of programme" only at the live edge: rewound, the programme on air is not the one being watched.
                    sleepProgrammeEndMs = if (isTunedLive && !timeshifted) { { liveVm.nowNext.value?.now?.stopMs } } else null,
                    liveLeftRightRewinds = liveLeftRightRewinds,
                    timeshiftOffsetSec = if (isTunedLive) { { timeshiftOffsetState.value } } else null,
                    onTuneToNumber = if (playerRemoteOptions.numberKeysTune && isTunedLive && isLiveStream && !timeshifted && previewChannel != null) liveVm::tuneByNumber else null,
                    directTuneContextKey = previewChannel?.id ?: 0L,
                    remoteOptions = playerRemoteOptions,
                    // Show the ACTUAL running engine (mpv when pinned OR auto-fallen-back), not just the pin —
                    // otherwise an auto-fallback to mpv still read "EXO". true = on mpv (pill shows MPV, teal).
                    compatMode = if (isTunedLive) !liveOnExo else null,
                    // Hidden while rewound into the archive (same `!timeshifted` rule direct
                    // tune follows above): switching engine restarts the channel at the live edge, which
                    // threw the user out of the rewind with the HUD still counting "behind live".
                    // Also hidden for a protected channel: only ExoPlayer can license it, so the
                    // toggle's other position is not a compatibility choice but a guaranteed failure.
                    // A copy saved on this device is the exception: the other engine re-opens the same copy
                    // at the same moment, so the rewind survives the switch.
                    onToggleCompatMode = if (isTunedLive && (!timeshifted || onLocalCopy) && previewChannel?.drmConfig == null) liveVm::toggleForceMpv else null,
                    // VOD engine toggle (movies/series only — live and catch-up channels keep their own
                    // engine handling above): flip the current item between mpv and ExoPlayer.
                    vodOnExo = if (!isLiveStream && !isTunedLive) vodExoActive else null,
                    onToggleVodEngine = if (!isLiveStream && !isTunedLive) player::toggleVodEngine else null,
                    // ADD SUBTITLES entry: movies/episodes only, and only when the play path set an
                    // item context. Opens the subtitle search overlay below.
                    onSearchSubtitles = if (!isLiveStream && !isLiveChannel && subtitleContext != null) {
                        { showSubtitleSearch = true }
                    } else null,
                    // Local subtitle file: same movie/episode gating, no account needed.
                    onSelectLocalSubtitle = if (!isLiveStream && !isLiveChannel && subtitleContext != null) {
                        { showLocalSubPicker = true }
                    } else null,
                    // Subtitles from the chosen folder: the folder browser first while none is chosen.
                    onFindSubtitleInFolder = if (!isLiveStream && !isLiveChannel && subtitleContext != null) {
                        { if (subtitleFolder == null) showSubFolderPicker = true else showFolderSubs = true }
                    } else null,
                    // In-stream favorite toggle for the current channel/movie/series.
                    favorite = favActive,
                    onToggleFavorite = favToggle,
                    // The zap banner's now/next. Collected inside the slot, so only the banner redraws.
                    zapGuide = if (isLiveChannel) {
                        {
                            val guide by liveVm.zapGuide.collectAsStateWithLifecycle()
                            tv.own.owntv.features.shell.components.ZapGuideLines(guide)
                        }
                    } else null,
                    zapChannel = if (isLiveChannel) {
                        previewChannel?.let { tv.own.owntv.player.DirectTuneChannelInfo(it.number, it.name, it.logoUrl) }
                    } else null,
                    matchLine = matchSession?.takeIf { sportsConfig.scoreInInfoBar }?.let { s ->
                        { tv.own.owntv.features.sports.MatchScoreLine(sportsPlayback, s.match, sportsConfig.spoilerFree) }
                    },
                    onOtherChannels = matchSession?.takeIf { it.options.size > 1 }?.let { { showOtherChannels = true } },
                    otherChannelsCount = (matchSession?.options?.size ?: 1) - 1,
                    onToastOk = goalToast?.let { a -> { switchToMatch(a.match) } },
                    // The other versions, read when the button is pressed. A channel picked there is an ordinary
                    // tune, the same as picking it in the channel list. A film has the button on its error page only.
                    sources = if (!isTunedLive) filmChoice?.let { film ->
                        tv.own.owntv.player.HudSources(
                            load = { movieVm.filmVersions(film) }, onPick = { movieVm.pickVersion(film, it) },
                            playingId = film.playingId, onErrorPage = true, inTools = false,
                        )
                    } else previewChannel?.let { ch ->
                        var versions = emptyList<tv.own.owntv.core.live.ChannelVersion>()
                        tv.own.owntv.player.HudSources(
                            load = {
                                versions = channelVersions.of(ch)
                                versions.map { tv.own.owntv.player.HudSource(it.channel.id, it.name, it.categoryName, it.playlistName, it.tags) }
                            },
                            onPick = { id -> versions.firstOrNull { it.channel.id == id }?.let { liveVm.pickSource(it.channel) } },
                            playingId = sourceVisit?.takeIf { it.chosen.id == ch.id }?.playing?.id ?: ch.id,
                            onErrorPage = sourceVisit?.offersSources == true,
                        )
                    },
                    holdError = if (isTunedLive) lookingForSource else lookingForFilm,
                    modifier = Modifier.fillMaxSize(),
                )
                goalToast?.let { a ->
                    tv.own.owntv.features.sports.GoalToast(a, Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(top = 45.mpx, end = 60.mpx))
                }
                if (showWatchback) tv.own.owntv.features.watchback.WatchbackOverPlayer(watchback, watchbackActions) { showWatchback = false }
                if (showOtherChannels) {
                    val s = matchSession
                    if (s == null) showOtherChannels = false
                    else tv.own.owntv.features.sports.OtherChannelsPanel(
                        session = s,
                        playingId = previewChannel?.id,
                        onSwitch = { session, i -> liveVm.tunePicked(session.options[i].channel); showOtherChannels = false },
                        onDismiss = { showOtherChannels = false },
                    )
                }
                // Subtitle search overlay (movies/episodes) — drawn above the HUD; the HUD is inert
                // while it's open so the D-pad stays on the overlay.
                if (showSubtitleSearch) {
                    tv.own.owntv.features.subtitles.SubtitleSearchScreen(
                        onDismiss = { showSubtitleSearch = false },
                    )
                }
                // Local subtitle-file picker — hosted in a Dialog window, so D-pad focus
                // can't fall through to the HUD behind; picking imports a managed UTF-8 copy and
                // attaches it live to whichever engine is playing.
                if (showLocalSubPicker) {
                    tv.own.owntv.ui.components.StorageBrowser(
                        title = stringResource(R.string.content_subtitle_select_file),
                        mode = tv.own.owntv.ui.components.BrowseMode.FILE,
                        fileExtensions = setOf("srt", "ass", "ssa", "vtt", "webvtt"),
                        onPick = { file ->
                            showLocalSubPicker = false
                            scope.launch {
                                runCatching { subtitleController.applyLocal(file) }
                                    .onFailure { e ->
                                        localSubToast.show(e.message ?: subtitleLoadFailed)
                                    }
                            }
                        },
                        onDismiss = { showLocalSubPicker = false },
                    )
                }
                if (showFolderSubs) {
                    tv.own.owntv.features.subtitles.FolderSubtitleScreen(
                        onChangeFolder = { showFolderSubs = false; showSubFolderPicker = true },
                        onFailed = { localSubToast.show(subtitleLoadFailed) },
                        onDismiss = { showFolderSubs = false },
                    )
                }
                if (showSubFolderPicker) {
                    tv.own.owntv.ui.components.StorageBrowser(
                        title = stringResource(R.string.player_subtitle_folder_choose),
                        mode = tv.own.owntv.ui.components.BrowseMode.FOLDER,
                        onPick = { dir ->
                            showSubFolderPicker = false
                            scope.launch {
                                settingsRepo.setSubtitleFolder(dir.absolutePath)
                                showFolderSubs = true
                            }
                        },
                        onDismiss = { showSubFolderPicker = false },
                    )
                }
                // Back on a channel whose saved copy was kept: continue from there, or stay live.
                val timeshiftResumeAt by liveVm.timeshiftResumeAt.collectAsStateWithLifecycle()
                if (isFull && timeshiftResumeAt != null) {
                    tv.own.owntv.ui.components.TimeshiftResumeDialog(
                        onResume = liveVm::resumeTimeshift,
                        onGoLive = liveVm::dismissTimeshiftResume,
                    )
                }
                val browsingChannels = showChannelList && isLiveChannel
                tv.own.owntv.player.PlayerPanel(browsingChannels && showCategoryBrowser) {
                    // Collected only while they are on screen: they are counted again on every change of the
                    // channels, which is a lot of work next to a film or a playlist being synced.
                    val browserRailCounts by liveVm.railCounts.collectAsStateWithLifecycle()
                    // Second Left — every Live TV category beside the chosen one's channels. Back
                    // closes both panes and the list with them.
                    tv.own.owntv.features.shell.components.ChannelBrowserOverlay(
                        railItems = browserRailItems,
                        railCounts = browserRailCounts,
                        shownKey = peekKey,
                        channels = peekChannels,
                        channelsTitle = peekTitle,
                        playingId = previewChannel?.id,
                        entryChannelId = liveVm::peekEntryChannel,
                        onPickCategory = liveVm::peekCategory,
                        onEnterCategory = liveVm::enterPeekCategory,
                        onFocusChannel = { liveVm.rememberPeekFocus(it.id) },
                        onWatch = { liveVm.watchFromPeek(it); showChannelList = false },
                        guide = tv.own.owntv.features.shell.components.ChannelListGuide(epgVm, onWatchback = { liveVm.hideCategoryBrowser(); showChannelList = false; openOverPlayer(it) }) { ch, p ->
                            liveVm.hideCategoryBrowser(); showChannelList = false; playCatchup(ch, p)
                        },
                        onDismiss = { liveVm.hideCategoryBrowser(); showChannelList = false },
                        nowProgrammes = overlayProgrammes,
                        onMinute = liveVm::refreshNowPlaying,
                        onNearRows = if (longPeekList) liveVm::ensureNowPlaying else null,
                        favoriteIds = overlayFavoriteIds,
                        onToggleFavorite = favoriteInList,
                        playlistMarks = overlayPlaylistMarks,
                        showNumbers = directTuneEnabled,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                tv.own.owntv.player.PlayerPanel(browsingChannels && !showCategoryBrowser && zapChannels.isNotEmpty()) {
                    // First Left — the channels of the current category. A browsed-to category may
                    // hold a single channel, so this renders for any non-empty list.
                    // Counted while the list is open, for the same reason as the groups above.
                    val listCounts by liveVm.railCounts.collectAsStateWithLifecycle()
                    val isWindow by liveVm.zapListIsWindow.collectAsStateWithLifecycle()
                    val isPart = isWindow || zapChannels.size >= LiveViewModel.ZAP_LIST_LIMIT
                    tv.own.owntv.features.shell.components.ChannelListOverlay(
                        channels = zapChannels,
                        currentId = previewChannel?.id,
                        nowProgrammes = overlayProgrammes,
                        onMinute = liveVm::refreshNowPlaying,
                        onNearRows = if (longZapList) liveVm::ensureNowPlaying else null,
                        favoriteIds = overlayFavoriteIds,
                        onToggleFavorite = favoriteInList,
                        playlistMarks = overlayPlaylistMarks,
                        title = zapOverlayTitle,
                        total = zapListKey?.let(listCounts::get)?.takeIf { isPart },
                        showNumbers = directTuneEnabled,
                        onSelect = { liveVm.ensurePlaying(it); showChannelList = false },
                        guide = tv.own.owntv.features.shell.components.ChannelListGuide(epgVm, onWatchback = { showChannelList = false; openOverPlayer(it) }) { ch, p -> showChannelList = false; playCatchup(ch, p) },
                        onDismiss = { showChannelList = false },
                        onOpenCategories = { liveVm.openChannelBrowser() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // Right — recently watched, to hop straight back to the previous channel.
                tv.own.owntv.player.PlayerPanel(showHistoryList && isLiveChannel && historyChannels.isNotEmpty()) {
                    tv.own.owntv.features.shell.components.ChannelListOverlay(
                        channels = historyChannels,
                        currentId = previewChannel?.id,
                        nowProgrammes = overlayProgrammes,
                        onMinute = liveVm::refreshNowPlaying,
                        favoriteIds = overlayFavoriteIds,
                        onToggleFavorite = favoriteInList,
                        playlistMarks = overlayPlaylistMarks,
                        watchedAt = historyWatchedAt,
                        title = stringResource(R.string.content_category_recently_watched),
                        showNumbers = directTuneEnabled,
                        alignEnd = true,
                        onSelect = { liveVm.tunePicked(it); showHistoryList = false },
                        guide = tv.own.owntv.features.shell.components.ChannelListGuide(epgVm, onWatchback = { showHistoryList = false; openOverPlayer(it) }) { ch, p -> showHistoryList = false; playCatchup(ch, p) },
                        onDismiss = { showHistoryList = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else if (playerShown && !isFull && !inPip) {
                MiniPlayer(
                    player = if (liveOnExo) liveVm.previewEngine else mpvEngine,
                    onExpand = expandPlayer,
                    onClose = exitPlayer,
                    onCycleSize = { scope.launch { settingsRepo.setMiniPlayerSizePct(tv.own.owntv.core.player.MiniPlayerSize.next(miniSizePct)) } },
                    onCyclePosition = { scope.launch { settingsRepo.setMiniPlayerPosition(miniPos.next().name) } },
                    onAudioMode = toAudioMode,
                    entryFocusRequester = miniEntryFocus,
                    onBack = { runCatching { shellContentFocus.requestFocus() } },
                    modifier = Modifier.fillMaxSize().onFocusChanged { miniHasFocus = it.hasFocus },
                )
            }
        }
      }

    // The Settings PIN before a long-press change, when the Settings lock asks for it.
    tv.own.owntv.features.settings.lock.MenuChangeGateHost()
    // "Check TheIntroDB" from any film, series or episode long-press menu.
    tv.own.owntv.features.settings.TheIntroDbCheckHost()
    if (showExit) {
        ExitDialog(onConfirm = onExitApp, onDismiss = { showExit = false })
    }
    if (showAvatarPicker) {
        AvatarPickerDialog(
                selectedId = avatarId,
                onSelect = onSetAvatar,
                customPath = avatarPath,
                onPickCustom = { showAvatarPicker = false; showAvatarChooser = true },
                onClearCustom = { onClearCustomAvatar(); showAvatarPicker = false },
                onDismiss = { showAvatarPicker = false },
        )
    }
    if (showAvatarChooser) {
        tv.own.owntv.features.profiles.ProfilePictureChooser(
                hasImage = avatarPath.isNotBlank(),
                onPicked = { file -> onSetCustomAvatar(file); showAvatarChooser = false },
                onClear = { onClearCustomAvatar(); showAvatarChooser = false },
                onDismiss = { showAvatarChooser = false },
            )
    }
    if (showPlaylistPicker) {
        tv.own.owntv.ui.components.OwnTVPopup(onDismissRequest = { showPlaylistPicker = false }, stageLayout = true) {
            tv.own.owntv.features.shell.components.StagePlaylistMenu(
                playlists = playlists,
                activeId = activePlaylistId,
                pillLabel = playlistLabel,
                pillBounds = playlistPillBounds,
                onSelect = onSelectPlaylist,
                onResync = { shellVm.resync(playlists.filter { it.id == activePlaylistId }.ifEmpty { playlists }) },
                onDismiss = { showPlaylistPicker = false },
            )
        }
    }

    // A Guide auto-match keeps running when the Guide is left, and its review waits there for the
    // Guide to come back — but finishing off the Guide said nothing at all. Say how it went, here
    // because this layer is on screen everywhere, the player included. Not on the Guide itself:
    // there the line beside the button, or the review window, already says it.
    Apart {
    val epgMatchToast = tv.own.owntv.ui.components.rememberInAppToast()
    val shellLiveView by liveVm.liveView.collectAsStateWithLifecycle()
    val inGuide = selectedSection == MainSection.EPG ||
        (selectedSection == MainSection.LIVE_TV && !listThisVisit && shellLiveView == tv.own.owntv.core.settings.SettingsRepository.LiveView.GUIDE)
    LaunchedEffect(inGuide) { epgVm.keepList(inGuide) }
    val guideOnScreen = playerMode != PlayerMode.FULLSCREEN && multiview == null && inGuide
    val currentGuideOnScreen by rememberUpdatedState(guideOnScreen)
    var finishedMatch by remember { mutableStateOf<tv.own.owntv.features.epg.EpgMatchSummary?>(null) }
    LaunchedEffect(epgVm) {
        epgVm.matchFinished.collect { if (!currentGuideOnScreen) finishedMatch = it }
    }
    finishedMatch?.let { summary ->
        val text = tv.own.owntv.features.epg.epgMatchSummaryText(summary)
        LaunchedEffect(summary) {
            epgMatchToast.show(text, durationMs = EPG_MATCH_TOAST_MS)
            finishedMatch = null
        }
    }
    tv.own.owntv.ui.components.InAppToast(epgMatchToast)
    }

    // The shell's own notices — subtitle loads, a refused recording, the remote's Favorite and Record
    // keys, a film or catch-up that could not be opened — on this layer, which is on screen everywhere,
    // the player included. Drawn inside the full-screen player, they were lost on every other screen.
    // A catch-up pick that could not be resolved. Raised from Live TV wherever an archive URL comes
    // back null — "Watch from start", "Go back to…" and the external hand-off.
    val catchupUnavailable = stringResource(R.string.content_epg_catchup_unavailable)
    LaunchedEffect(liveVm) {
        liveVm.catchupUnavailable.collect { localSubToast.show(catchupUnavailable) }
    }
    // A film whose playable link the portal would not give: said, not a silent no-op. The full-screen
    // player was opened before the link was asked for and was never handed the film, so it still shows
    // the previous film's title, length and error — and Retry would play that film. Close it.
    val filmOpenFailed = stringResource(R.string.player_external_could_not_open)
    LaunchedEffect(movieVm) {
        movieVm.openFailed.collect {
            if (playerMode == PlayerMode.FULLSCREEN) exitPlayer()
            localSubToast.show(filmOpenFailed)
        }
    }
    // The app went to another version of a channel or film by itself: say which one plays now.
    val sourceTexts = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(liveVm, movieVm, sourceTexts, shownTitles) {
        fun say(message: tv.own.owntv.features.sources.SourceMessage) =
            localSubToast.show(message.text(sourceTexts), tv.own.owntv.features.sources.SourceMessage.SHOWN_MS)
        launch { liveVm.sourceSwitched.collect(::say) }
        launch { movieVm.sourceSwitched.collect { say(it.copy(title = shownTitles.of(it.title))) } }
    }
    askCatchupPlayer?.let { (ch, prog) ->
        tv.own.owntv.features.epg.CatchupPlayerChooser(
            onInternal = { askCatchupPlayer = null; playCatchupInApp(ch, prog) },
            onExternal = { askCatchupPlayer = null; liveVm.playCatchupExternal(ch, prog) },
            onDismiss = { askCatchupPlayer = null },
        )
    }
    ReminderHost(
        activeProfileId = activeProfileId,
        inPip = inPip,
        onWatch = { channelId ->
            playChannelById(channelId, emptyList(), null)
        },
        say = localSubToast::show,
        // The screen behind kept its focus in most cases; when its control went away meanwhile, enter it again.
        onPromptClosed = {
            if (!shellHasFocus[0] && playerMode != PlayerMode.FULLSCREEN) runCatching { shellContentFocus.requestFocus() }
        },
    )
    tv.own.owntv.ui.components.InAppToast(localSubToast)

        // Interrupted restore: the marker outlives the process, so if it's still set at launch
        // the last restore didn't complete. Acknowledging clears it.
        val restoreSettings = koinInject<tv.own.owntv.core.settings.SettingsRepository>()
    // The marker as this launch found it, not live: every local auto-sync import sets and clears it too.
    val incompleteRestore by produceState<String?>(null) { value = restoreSettings.restoreMarkerAtLaunch() }
    var restoreNoticeDismissed by remember { mutableStateOf(false) }
    incompleteRestore?.takeIf { !restoreNoticeDismissed && !focusHeld }?.let { description ->
        val dismissRestoreNotice: () -> Unit = {
            restoreNoticeDismissed = true
            scope.launch { restoreSettings.dismissLaunchRestoreMarker() }
        }
        IncompleteRestoreDialog(
                description = description,
                onDismiss = dismissRestoreNotice,
            )
    }

    // Video over the whole screen leaves nothing to see of the moving picture. The pages are not there during the
    // player itself; behind Multiview and in the small window of another app they are.
    tv.own.owntv.ui.look.LookMotionOff(on = multiview != null || inPip)
    tv.own.owntv.ui.look.LookMotionQuestion(
        enabled = !playerFillsScreen && multiview == null && !inPip && lookChooser == null &&
            !showExit && incompleteRestore == null && !focusHeld,
    )

    // Once per profile, when its playlist is in: which languages go first in the group lists.
    tv.own.owntv.features.groups.GroupLanguagesQuestion(
        enabled = playerMode == PlayerMode.NONE && multiview == null && incompleteRestore == null && lookChooser == null && !focusHeld,
        // The question comes right after the start, with the focus in the menu. Asking the whole page for it
        // then put it on Search, the first item, instead of on the page that is open.
        onClosed = { if (focusedLayer == ShellLayer.SIDEBAR) focusRail() else runCatching { shellContentFocus.requestFocus() } },
    )

        // The update check shortly after launch, once per session: see UpdateCard. Not in Settings, whose own
        // "Check for updates" drives the same state, and not during playback.
        val updateManager = koinInject<tv.own.owntv.features.update.AppUpdater>()
        var showStartupToast by remember { mutableStateOf(false) }
        var showChangelog by remember { mutableStateOf(false) }
        val settingsRepo = koinInject<tv.own.owntv.core.settings.SettingsRepository>()
        val updateCheckOnStart by settingsRepo.updateCheckOnStart.collectAsStateWithLifecycle(initialValue = false)
        LaunchedEffect(updateCheckOnStart) {
            // Once per launch: a rebuilt shell must not bring the "latest version" card back.
            if (updateCheckOnStart && !showStartupToast && !shellVm.startupUpdateCheckDone) {
                kotlinx.coroutines.delay(5_000)
                shellVm.startupUpdateCheckDone = true
                showStartupToast = true
                updateManager.check()
            }
        }
        val closeUpdateCard: () -> Unit = {
            showChangelog = false
            showStartupToast = false
            updateManager.reset()
            // Back to the control the card took the focus from, once the card is gone.
            scope.launch {
                withFrameNanos { }
                runCatching { shellContentFocus.requestFocus() }
            }
        }
        if (showChangelog) {
            // Full "What's New" changelog (same dialog the manual Settings check uses), shown when
            // the startup card's "What's New" is pressed. No second check: the release is already loaded.
            UpdateDialog(onDismiss = closeUpdateCard, checkOnOpen = false)
        } else if (showStartupToast && !focusHeld && !inSettings && playerMode == PlayerMode.NONE) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                tv.own.owntv.features.shell.components.UpdateCard(
                    onDone = { showStartupToast = false; updateManager.reset() },
                    onLater = closeUpdateCard,
                    onViewChangelog = { showChangelog = true },
                )
            }
        }
    }
    }
}

/** What the page of the player that opens says: the channel, or the film or show with its picture. */
@Composable
private fun BoxScope.WhatOpens(
    source: MainSection?,
    channel: () -> ChannelEntity?,
    liveVm: LiveViewModel,
    movieVm: tv.own.owntv.features.movies.MovieViewModel,
    series: () -> tv.own.owntv.core.database.entity.SeriesEntity?,
    player: OwnTVPlayer,
) {
    if (source == MainSection.LIVE_TV) {
        val guide by liveVm.zapGuide.collectAsStateWithLifecycle()
        val isArchive by liveVm.catchupActive.collectAsStateWithLifecycle()
        channel()?.let { OpeningChannel(it, guide?.now?.title?.takeUnless { isArchive }) }
        return
    }
    val titles = rememberShownTitles()
    val meta by player.currentMeta.collectAsStateWithLifecycle()
    val asked by movieVm.askedMovie.collectAsStateWithLifecycle()
    val metadata = koinInject<tv.own.owntv.core.metadata.MetadataRepository>()
    val movie = asked.takeIf { source == MainSection.MOVIES }
    val show = series().takeIf { source == MainSection.SERIES }
    when {
        movie != null -> OpeningTitle(titles.headline(movie.name), null, movie.id) {
            tv.own.owntv.features.movies.movieTitleInfo(movie, metadata.lookUp(movie), false).let { OpeningArt(it.backdropUrl, it.logoUrl) }
        }
        // The player may still know the item before this one.
        show != null -> OpeningTitle(titles.headline(show.name), meta.title?.takeIf { meta.subtitle == show.name }?.let { titles.episode(it, show.name) }, show.id) {
            tv.own.owntv.features.series.seriesTitleInfo(show, metadata.lookUp(show), false).let { OpeningArt(it.backdropUrl, it.logoUrl) }
        }
        else -> OpeningTitle(meta.shownTitle(titles = titles).orEmpty(), null, about = null) { null }
    }
}

/** The page fades only between these two. */
private val fadingModes = setOf(PlayerMode.FULLSCREEN, PlayerMode.NONE)

/** What [content] reads composes only [content] again when it changes, and not all of the shell. */
@Composable
private fun Apart(content: @Composable () -> Unit) = content()

/** Runs [block] with the section that is open, again for each other one and when one of [keys] changes. */
@Composable
private fun OnSection(section: State<MainSection>, vararg keys: Any?, block: suspend (MainSection) -> Unit) {
    val now = section.value
    LaunchedEffect(now, *keys) { block(now) }
}

/**
 * The only page under all sections, with the picture of the look for [screen]: nothing between this and their content may
 * fill the screen again. Null is the flat page.
 */
@Composable
private fun ShellPage(page: () -> LookPage?, modifier: Modifier, keys: Modifier, content: @Composable BoxScope.() -> Unit) {
    val now = page()
    val resolved = now ?: LookPage(LookScreen.LISTS)
    Box(
        modifier.fillMaxSize().lookBackdrop(resolved.screen, if (now == null) LookChoice() else LocalLook.current, resolved).then(keys),
        content = content,
    )
}

/** A page that opens under the introduction has so long to take the focus. */
private const val FOCUS_AFTER_INTRO_MS = 1_000L

/** How long the focus rests on a page in the menu before that is read ahead. Passing by takes less. */
private const val READ_AHEAD_MS = 300L

/** A goal toast stays this long. */
private const val GOAL_TOAST_MS = 8_000L

/** The view of a film that is being closed: small enough not to be seen, and not empty, or it would lose its surface. */
private const val CLOSING_FILM_DP = 4
private const val CLOSING_FILM_MS = 5_000L

/** How long the live video waits, unseen, for the pane of the page that comes back from under the player. */
private const val VIDEO_WAITS_MS = 1_000L

/** Long enough to read "Auto-matched 12 channels. 40 channels need review." from the sofa. */
private const val EPG_MATCH_TOAST_MS = 6_000L

/** Which picture of the chosen look lies behind a section. */
private val MainSection.lookScreen: LookScreen
    get() = when (this) {
        MainSection.HOME -> LookScreen.HOME
        MainSection.LIVE_TV, MainSection.WATCH_BACK -> LookScreen.LIVE
        MainSection.SETTINGS -> LookScreen.SETTINGS
        else -> LookScreen.LISTS
    }
