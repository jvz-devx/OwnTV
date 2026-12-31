package tv.own.owntv.features.epg

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.categorylock.CategoryLockPrompts
import tv.own.owntv.features.categorylock.CategoryLockViewModel
import tv.own.owntv.features.groups.GroupColumn
import tv.own.owntv.features.groups.GroupColumnState
import tv.own.owntv.features.groups.groupColumnHints
import tv.own.owntv.features.groups.groupColumnPaging
import tv.own.owntv.features.groups.rememberGroupColumnState
import tv.own.owntv.features.live.EpgMatchDialog
import tv.own.owntv.features.live.EpgOffsetDialog
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.OkAction
import tv.own.owntv.features.live.channelCount
import tv.own.owntv.features.live.displayLabel
import tv.own.owntv.features.live.liveEpgShiftLabel
import tv.own.owntv.features.live.okAction
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.shell.components.RailCategoryMenu
import tv.own.owntv.player.shownChannelName
import tv.own.owntv.ui.components.InAppToast
import tv.own.owntv.ui.components.MoveOrderOverlay
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.rememberFavouriteToast
import tv.own.owntv.ui.components.rememberInAppToast
import tv.own.owntv.ui.format.providerName
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.look.clearOfRibs
import tv.own.owntv.ui.stage.LocalPageColumn
import tv.own.owntv.ui.stage.RowsAreComing
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.rememberPageArrived
import tv.own.owntv.ui.stage.shownColor
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

@Composable
private fun epgMessageText(message: EpgMessage): String = when (message) {
    EpgMessage.CreateProfile -> stringResource(R.string.content_epg_create_profile)
    EpgMessage.AddPlaylist -> stringResource(R.string.content_epg_add_playlist)
    is EpgMessage.NoChannelsForQuery -> stringResource(R.string.content_epg_no_channels_query, message.query)
    EpgMessage.MismatchedIds -> stringResource(R.string.content_epg_mismatched_ids)
    EpgMessage.NoFavourites -> stringResource(R.string.guide_no_favorites)
    EpgMessage.EmptyGroup -> stringResource(R.string.guide_empty_group)
}

/** The one line an auto-match outcome reads as, on the guide's hint line and in the shell's toast elsewhere. */
@Composable
internal fun epgMatchSummaryText(summary: EpgMatchSummary): String = when (summary) {
    EpgMatchSummary.MatchedNoProgrammes -> stringResource(R.string.content_epg_matched_no_programmes)
    EpgMatchSummary.AddPlaylist -> stringResource(R.string.content_epg_add_playlist_first)
    EpgMatchSummary.NoData -> stringResource(R.string.content_epg_no_match_data)
    EpgMatchSummary.AllMatched -> stringResource(R.string.content_epg_all_matched)
    is EpgMatchSummary.NoMatch -> stringResource(R.string.content_epg_no_match, shownChannelName(summary.channelName))
    is EpgMatchSummary.AutoMatched -> if (summary.review > 0) {
        stringResource(
            R.string.content_epg_auto_matched,
            pluralStringResource(R.plurals.content_epg_auto_matched_applied, summary.applied, summary.applied),
            pluralStringResource(R.plurals.content_epg_auto_matched_review, summary.review, summary.review),
        )
    } else {
        pluralStringResource(R.plurals.content_epg_auto_matched_no_review, summary.applied, summary.applied)
    }
}

/**
 * The TV guide: a header with the tools, a band about what is under the cursor, a time line and the channels with
 * their programmes. One programme has the focus. Up and Down go to another channel at the same time, Left and
 * Right through the programmes, and Left from the first one opens the groups as a panel over the left side.
 * OK watches the channel, or what has been on from the archive. Holding OK or Menu opens the programme's menu.
 *
 * With [liveMode] this is Live TV's Guide view: the category is Live TV's own, the title says
 * Live TV, and List view goes back to the channel list.
 */
@Composable
fun EpgScreen(
    modifier: Modifier = Modifier,
    onFullscreen: () -> Unit = {},
    onAddEpg: () -> Unit = {},
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
    /** Required: every live tune in the app goes through the one shared path in LiveViewModel, so a
     *  channel gets the same Prefer HLS handling, ExoPlayer→mpv ladder, per-channel engine pin and
     *  external-player routing however the user reached it. */
    onPlayChannel: (channel: ChannelEntity, channels: List<ChannelEntity>, key: LiveKey) -> Unit,
    /** "Watch from start" on a catch-up programme. Required for the same reason: the shell
     *  follows "Play catch-up in…" the same way wherever the programme was picked. */
    onPlayCatchup: (channel: ChannelEntity, programme: EpgProgrammeEntity) -> Unit,
    /** Watch back on the channel under the cursor. The guide shows now and later; what was on has its own page. Null without channels that can go back. */
    onWatchback: ((ChannelEntity?) -> Unit)? = null,
    /** False while the full-screen or mini player owns the video surface. */
    previewEnabled: Boolean = true,
    liveMode: Boolean = false,
    onListView: () -> Unit = {},
    /** How ▶ from the rail enters the guide: at the grid row focus was on (the rail's entry hook, as Home's). */
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
) {
    val vm: EpgViewModel = koinViewModel()
    val context = LocalContext.current
    remember(vm, context) {
        vm.setLowMemory(tv.own.owntv.core.player.PlayerBudget.of(context).lowSpec)
        true
    }
    // Live TV's view model: its preview player (no second decoder), its category list and playlist marks.
    val liveVm: LiveViewModel = koinViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val liveNow by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            // On the minute: the clock shows no smaller step, and that is when programmes begin and end.
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            value = System.currentTimeMillis()
        }
    }
    val query by vm.query.collectAsStateWithLifecycle()
    val matching by vm.matching.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()
    val matchSummary by vm.matchSummary.collectAsStateWithLifecycle()
    val sortGuide by vm.sortGuide.collectAsStateWithLifecycle()
    val categoryFilter by vm.categoryFilter.collectAsStateWithLifecycle()
    val recordingsByChannel by vm.recordingsByChannel.collectAsStateWithLifecycle()
    val reminderRows by vm.reminderRows.collectAsStateWithLifecycle()
    val leadMinutes by vm.reminderLeadMinutes.collectAsStateWithLifecycle()
    val railItems by liveVm.railItems.collectAsStateWithLifecycle()
    val liveSelected by liveVm.selectedKey.collectAsStateWithLifecycle()
    val playlistMarks by liveVm.playlistMarks.collectAsStateWithLifecycle()
    val livePreviewSetting by liveVm.livePreviewEnabled.collectAsStateWithLifecycle()
    // Settings → "Channel numbers": off hides the number here too, as in the channel list and player.
    val showChannelNumbers by liveVm.showChannelNumbers.collectAsStateWithLifecycle()
    val previewChannel by liveVm.previewChannel.collectAsStateWithLifecycle()
    val previewArmed by liveVm.previewArmed.collectAsStateWithLifecycle()
    val guidePreview by vm.guidePreview.collectAsStateWithLifecycle()

    // Live TV's Guide view shows Live TV's own category; the TV Guide keeps its own choice, remembered
    // per profile. With "TV Guide follows Live TV" on, a fresh open starts on Live TV's remembered
    // category instead, set before the first load so the guide does not load every channel's programmes
    // first. A return (from the player, Settings, or a startup that already chose the category) keeps
    // the one it has, and Live TV moving its focus never changes it.
    val categoryKey: LiveKey? = if (liveMode) liveSelected.takeUnless { it == LiveKey.All } else categoryFilter
    val followsLive by liveVm.guideFollowsLive.collectAsStateWithLifecycle()
    LaunchedEffect(liveMode, liveSelected) { if (liveMode) vm.placeCategoryFilter(liveSelected) }
    // A switch to another playlist can leave the Guide on a list that playlist does not have (Catch-up,
    // another playlist's folder). The header then reads "All channels" while the old filter still
    // empties the grid, so fall back to All, as Live TV does. Checked against the complete rail, never
    // the placeholder one, where a folder that still exists would look gone.
    LaunchedEffect(railItems, categoryFilter, liveMode) {
        val key = categoryFilter ?: return@LaunchedEffect
        if (liveMode) return@LaunchedEffect
        val rail = kotlinx.coroutines.withTimeoutOrNull(5_000) { liveVm.completeRail() } ?: return@LaunchedEffect
        if (rail.none { it.key == key }) vm.placeCategoryFilter(null)
    }
    LaunchedEffect(Unit) {
        // The opening category, before the first load: Live TV's when the Guide follows it, otherwise
        // the Guide's own — restored against the complete rail so a deleted folder falls back to All.
        if (!liveMode && !restoreFocus) {
            vm.placeOpeningCategory({ liveVm.guideOpeningKey() }, { liveVm.completeRail() }, liveVm::openingKey)
        }
        vm.open() // read again each time the guide is opened
    }
    DisposableEffect(vm) { onDispose { vm.close() } }

    // "OK previews first" on (the default): the preview stays on its channel while the guide is browsed;
    // OK on a row brings that row's channel into it at once, and OK again on the channel already there
    // watches it full screen. Off: OK watches straight away and the preview follows the highlight once
    // it settles.
    val previewOnOk by vm.guidePreviewOnOk.collectAsStateWithLifecycle()
    val paneChannel by liveVm.paneChannel.collectAsStateWithLifecycle()
    val effectivePreview = previewEnabled && livePreviewSetting && guidePreview
    val okPreviews: (ChannelEntity) -> Boolean = { ch ->
        okAction(previewOnOk, effectivePreview, paneChannel?.id?.takeIf { previewArmed }, ch.id) == OkAction.PREVIEW
    }
    // Switching the Guide's own preview off stops what is already playing, not only the next channel.
    LaunchedEffect(guidePreview) { if (!guidePreview && previewEnabled) liveVm.stopPreview() }
    GuidePreviewPlayer(liveVm, enabled = effectivePreview, follows = !previewOnOk)

    val scope = rememberCoroutineScope()

    // --- The grid and its focus ----------------------------------------------------------------------
    val grid = remember { GuideGridState() }
    val gridFocus = remember { FocusRequester() }
    var gridFocused by remember { mutableStateOf(false) }
    // Entering the guide lands in the grid. This is set while the guide itself moves the focus, to a tool for
    // example, so that is not taken for an entry.
    val moving = remember { booleanArrayOf(false) }
    fun focusOn(target: () -> Boolean): Boolean {
        moving[0] = true
        return try { runCatching(target).getOrDefault(false) } finally { moving[0] = false }
    }
    fun focusGrid(): Boolean = focusOn { gridFocus.requestFocus() }
    /** After a menu or a popup: its window can hold on to the focus for a moment. */
    fun focusSoon(target: () -> Boolean) {
        scope.launch { for (attempt in 0 until 3) { withFrameNanos { }; if (focusOn(target)) break } }
    }

    // Keep the row cache aware of visible rows plus a small bidirectional buffer so neither forward
    // prefetch nor quick scroll reversals evict rows right next to the viewport.
    LaunchedEffect(vm, grid) {
        snapshotFlow {
            val list = grid.channels
            val start = (grid.firstRow - ROW_CACHE_BUFFER).coerceIn(0, list.size)
            val end = (grid.firstRow + grid.visibleRows + ROW_CACHE_BUFFER).coerceAtMost(list.size)
            LongArray(end - start) { i -> list[start + i].id }
        }
            .distinctUntilChanged { a, b -> a.contentEquals(b) }
            .collect { vm.setVisibleChannels(it) }
    }

    // Back from the player: the row of the channel that was playing, zapped-to included, once the reload has
    // the grid on screen. That channel was chosen, so its preview starts without another OK. Any other return
    // (a menu, Settings) goes back to the channel last tuned here and leaves the preview as it was.
    // The playing channel's category is opened once; if the channel is still not listed, the old target is used.
    var categoryOpenedFor by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(restoreFocus, state.loading, state.channels) {
        if (!restoreFocus || state.loading) return@LaunchedEffect
        // Nothing to focus in an empty grid: drop the mark rather than carry it into the next mount,
        // where it would open a category for a channel this screen never showed.
        if (state.channels.isEmpty()) {
            vm.focusPlayingOnLoad = false
            focusGrid()
            onRestored()
            return@LaunchedEffect
        }
        val playing = previewChannel.takeIf { vm.focusPlayingOnLoad && previewEnabled }
        val playingIdx = playing?.let { ch -> state.channels.indexOfFirst { it.id == ch.id } } ?: -1
        if (playing != null && playingIdx < 0 && categoryOpenedFor != playing.id) {
            categoryOpenedFor = playing.id
            val key = liveVm.railKeyOf(playing)
            if (key != (categoryKey ?: LiveKey.All)) {
                if (liveMode) liveVm.show(key) else vm.placeCategoryFilter(key) // the playing channel's, not a pick
                return@LaunchedEffect // runs again when that category has loaded
            }
        }
        vm.focusPlayingOnLoad = false
        categoryOpenedFor = null
        val idx = if (playing != null && playingIdx >= 0) {
            vm.noteChannelTuned(playing)
            liveVm.onChannelFocused(playing)
            playingIdx
        } else {
            vm.lastTunedChannelId?.let { id -> state.channels.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        }
        delay(80)
        grid.moveTo(idx)
        focusGrid()
        onRestored()
    }


    // Back returns to now first, and only then leaves the grid.
    BackHandler(enabled = gridFocused && !grid.onNow && state.channels.isNotEmpty()) { grid.showNow(liveNow) }

    // What the cursor is on is the channel the Favorite key and the preview work with. Collected here and not a
    // key of the effect: a key is read by the whole screen, which then runs again for every row.
    val followsCursor by rememberUpdatedState(!effectivePreview || !previewOnOk)
    LaunchedEffect(gridFocused, restoreFocus) {
        if (!gridFocused || restoreFocus) return@LaunchedEffect
        snapshotFlow { grid.channel?.id }.collect {
            val channel = grid.channel
            vm.focusedChannel = channel
            if (channel != null && followsCursor) liveVm.onChannelFocused(channel)
        }
    }

    // --- Overlays --------------------------------------------------------------------------------------
    var menuFor by remember { mutableStateOf<Pair<ChannelEntity, EpgProgrammeEntity>?>(null) }
    var detailsFor by remember { mutableStateOf<Pair<ChannelEntity, EpgProgrammeEntity>?>(null) }
    var channelMenuFor by remember { mutableStateOf<ChannelEntity?>(null) }
    var matchingChannel by remember { mutableStateOf<ChannelEntity?>(null) }
    var offsetChannel by remember { mutableStateOf<ChannelEntity?>(null) }
    var orderOpen by remember { mutableStateOf(false) }
    var dayOpen by remember { mutableStateOf(false) }
    // Where the focus goes when an overlay closes: the tool that opened it, or the grid.
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    val anyOverlay = menuFor != null || detailsFor != null || channelMenuFor != null || matchingChannel != null ||
        offsetChannel != null || orderOpen || dayOpen || review.isNotEmpty()
    var hadOverlay by remember { mutableStateOf(false) }
    LaunchedEffect(anyOverlay) {
        if (anyOverlay) { hadOverlay = true; return@LaunchedEffect }
        if (!hadOverlay) return@LaunchedEffect
        hadOverlay = false
        delay(60)
        val target = returnTo ?: gridFocus
        returnTo = null
        focusSoon { target.requestFocus() }
    }
    // The outcome of Auto-match goes after a while. When there is something to review, the review says it.
    LaunchedEffect(matchSummary, review.isEmpty()) {
        if (matchSummary != null && review.isEmpty()) { delay(8_000); vm.clearSummary() }
    }

    val channelsNow = state.channels
    val watch: (ChannelEntity) -> Unit = { ch ->
        vm.noteChannelTuned(ch)
        // The Guide's visible list travels with the channel: it is the zap context, as it is for a row
        // in Live TV (see LiveViewModel.watchFromGuide).
        onPlayChannel(ch, channelsNow, categoryKey ?: LiveKey.All)
    }
    val playFromStart: (ChannelEntity, EpgProgrammeEntity) -> Unit = { ch, p ->
        vm.noteChannelTuned(ch)
        onPlayCatchup(ch, p)
    }
    /** What has been on and can be replayed. OK plays it from the archive, anything else is the channel. */
    fun fromArchive(ch: ChannelEntity, p: EpgProgrammeEntity?): Boolean = vm.fromArchive(ch, p, liveNow)

    val toast = rememberInAppToast()
    val sayFavourite = rememberFavouriteToast(toast)
    val favoriteIds by vm.favoriteChannelIds.collectAsStateWithLifecycle()
    val toggleFavourite: (ChannelEntity) -> Unit = { ch ->
        sayFavourite(shownChannelName(ch.name), ch.id !in favoriteIds)
        vm.toggleFavoriteChannel(ch)
    }

    // --- The groups: a panel over the left side --------------------------------------------------------
    val lockVm: CategoryLockViewModel = koinViewModel()
    val settingsVm: SettingsViewModel = koinViewModel()
    val chNavEnabled by settingsVm.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by settingsVm.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by settingsVm.chNavDownSkip.collectAsStateWithLifecycle()
    val categoryMove by liveVm.categoryMoveState.collectAsStateWithLifecycle()
    val column = rememberGroupColumnState(MediaType.LIVE)
    var groupsOpen by remember { mutableStateOf(false) }
    // The grid makes room once the focus is in the panel, not before: the tool that opened it would lose the focus.
    var groupsEntered by remember { mutableStateOf(false) }
    var groupsFocused by remember { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf<LiveRailItem?>(null) }
    var enterJob by remember { mutableStateOf<Job?>(null) }
    // The group a PIN was asked for on the way in, and whether the grid asked for it.
    var enterAfterPin by remember { mutableStateOf<LiveKey?>(null) }
    var pinFromGrid by remember { mutableStateOf(false) }
    val openGroup = railItems.firstOrNull { it.key == (categoryKey ?: LiveKey.All) }
    val latestState by rememberUpdatedState(state)

    fun openGroups() { groupsEntered = false; groupsOpen = true }
    fun closeGroups() { enterJob?.cancel(); groupsOpen = false; groupsEntered = false; groupsFocused = false }
    // The focus goes first. A panel that disappears with the focus in it would hand it to the menu.
    fun backToGrid() { focusGrid(); closeGroups() }
    fun showGroup(key: LiveKey) {
        if (liveMode) liveVm.select(key)
        else {
            vm.selectCategoryFilter(key)
            if (followsLive) liveVm.select(key) // one remembered category for both
        }
    }
    /** To the programmes of [key] once they are there. The focus stays in the panel for a group with none. */
    fun enterWhenLoaded(key: LiveKey, unlocked: Boolean) {
        enterJob?.cancel()
        enterJob = scope.launch {
            val list = key.takeUnless { it == LiveKey.All }
            val loaded = withTimeoutOrNull(if (unlocked) 5_000L else 15_000L) {
                // The list of a group that was just unlocked is read again, and is empty until then.
                snapshotFlow { latestState }.first { it.category == list && !it.loading && (!unlocked || it.channels.isNotEmpty()) }
            }
            withFrameNanos { }
            if (groupsFocused && loaded != null && (loaded.channels.isNotEmpty() || query.isNotBlank())) backToGrid()
        }
    }
    fun enterGroup(item: LiveRailItem) {
        enterJob?.cancel()
        if (item.key != (categoryKey ?: LiveKey.All)) showGroup(item.key)
        if (item.sealed) {
            enterAfterPin = item.key
            lockVm.open(MediaType.LIVE, item.key)
        } else enterWhenLoaded(item.key, unlocked = false)
    }

    LaunchedEffect(groupsOpen) {
        if (!groupsOpen) return@LaunchedEffect
        for (attempt in 0 until 10) { withFrameNanos { }; if (focusOn { column.focus() }) return@LaunchedEffect }
        groupsOpen = false
    }
    val groupsBusy = column.held || column.choosingLanguages || groupMenu != null || categoryMove != null
    LaunchedEffect(groupsOpen, groupsEntered, groupsFocused, groupsBusy) {
        if (!groupsOpen || !groupsEntered || groupsFocused || groupsBusy) return@LaunchedEffect
        delay(80) // the focus moving between the list and its search field
        closeGroups()
    }
    // The group's menu and the move list are windows over the panel. Once both are gone the focus is on the row
    // they came from. A PIN prompt that follows them does the same when it closes.
    val groupMenuOpen = groupMenu != null || categoryMove != null
    var groupMenuWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(groupMenuOpen) {
        if (groupMenuOpen) groupMenuWasOpen = true
        else if (groupMenuWasOpen) {
            groupMenuWasOpen = false
            withFrameNanos { }
            if (!lockVm.prompting) focusOn { column.release(); true }
        }
    }
    BackHandler(enabled = groupsOpen) { backToGrid() }

    // --- Names and marks -------------------------------------------------------------------------------
    val rawGroupName = openGroup?.displayLabel() ?: stringResource(R.string.content_category_all_channels)
    val ownName = categoryKey is LiveKey.Folder || categoryKey is LiveKey.Custom
    val groupName = if (ownName) providerName(rawGroupName).name else rawGroupName
    val remindersByChannel = remember(reminderRows) { reminderRows.groupBy({ it.channelId }, { it.startMs }).mapValues { it.value.toSet() } }

    val tools = remember { GuideTools() }
    LaunchedEffect(tools.searchOpen) { if (tools.searchOpen) { withFrameNanos { }; focusOn { tools.searchField.requestFocus() } } }
    DisposableEffect(onEntryHook) {
        onEntryHook?.invoke { focusGrid() }
        onDispose { onEntryHook?.invoke(null) }
    }

    fun openSort() { returnTo = tools.sort; orderOpen = true }
    val nothing: GuideNothing? = when {
        state.channels.isNotEmpty() -> null
        openGroup?.sealed == true -> GuideNothing(
            title = stringResource(R.string.content_category_locked_placeholder),
            action = stringResource(R.string.settings_customize_enter_pin), icon = OwnTVIcon.LOCK,
            run = { pinFromGrid = true; lockVm.open(MediaType.LIVE, openGroup.key) },
        )
        state.loading -> null
        !state.hasEpgSources -> GuideNothing(
            title = stringResource(R.string.content_epg_empty), help = stringResource(R.string.content_epg_add_description),
            action = stringResource(R.string.content_epg_add), icon = OwnTVIcon.ADD, run = onAddEpg,
        )
        else -> when (val message = state.message) {
            // The guide's channel ids are not the playlist's. Auto-match pairs them by name.
            EpgMessage.MismatchedIds -> GuideNothing(
                title = stringResource(R.string.content_epg_no_guide), help = epgMessageText(message),
                action = stringResource(R.string.content_epg_match_button), icon = OwnTVIcon.SPARKLE, run = vm::autoMatchEpg,
            )
            EpgMessage.NoFavourites -> GuideNothing(
                title = epgMessageText(message), help = stringResource(R.string.guide_no_favorites_help),
                action = stringResource(R.string.content_live_groups), icon = OwnTVIcon.LIST, run = ::openGroups,
            )
            EpgMessage.EmptyGroup -> GuideNothing(
                title = epgMessageText(message), help = stringResource(R.string.guide_empty_group_help),
                action = guideSortLabel(sortGuide), icon = OwnTVIcon.SORT, run = ::openSort,
            )
            is EpgMessage.NoChannelsForQuery -> GuideNothing(
                title = epgMessageText(message),
                action = stringResource(R.string.guide_clear_search), icon = OwnTVIcon.CLOSE, run = { tools.searchHadFocus = false; tools.searchOpen = false; vm.setQuery("") },
            )
            else -> GuideNothing(title = message?.let { epgMessageText(it) } ?: stringResource(R.string.content_epg_no_guide))
        }
    }

    // Resolve an unloaded row before dispatching a programme-dependent action (OK / Menu / Details),
    // so pressing OK on a past cursor right after scrolling back never falls through to live TV.
    var pendingRowAction by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun withLoadedProgramme(ch: ChannelEntity, run: (EpgProgrammeEntity?) -> Unit) {
        pendingRowAction?.cancel()
        val existing = grid.programmesOfChannel(ch.id)
        if (existing != null) {
            run(programmeAt(existing, grid.cursor))
            return
        }
        val targetChannelId = ch.id
        val targetCursor = grid.cursor
        val targetRow = grid.row
        pendingRowAction = scope.launch {
            val rows = vm.programmesFor(ch, targetRow)
            grid.loaded(ch.id, rows)
            if (grid.channel?.id == targetChannelId && grid.cursor == targetCursor) {
                run(programmeAt(rows, targetCursor))
            }
        }
    }

    val actions = GuideGridActions(
        onOk = {
            val ch = grid.channel
            if (ch == null) {
                nothing?.run?.invoke()
            } else {
                withLoadedProgramme(ch) { prog ->
                    when {
                        fromArchive(ch, prog) -> prog?.let { playFromStart(ch, it) }
                        okPreviews(ch) -> liveVm.onChannelFocused(ch)
                        else -> watch(ch)
                    }
                }
            }
        },
        onMenu = {
            returnTo = null
            grid.channel?.let { ch ->
                withLoadedProgramme(ch) { prog ->
                    prog?.let { menuFor = ch to it } ?: run { channelMenuFor = ch }
                }
            }
        },
        onDetails = {
            returnTo = null
            grid.channel?.let { ch ->
                withLoadedProgramme(ch) { prog -> prog?.let { detailsFor = ch to it } }
            }
        },
        onGroups = ::openGroups,
        onTop = { focusOn { tools.day.requestFocus() } },
    )

    val besides = groupsOpen && groupsEntered
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .focusProperties { onEnter = { if (!moving[0] && !groupsOpen) runCatching { gridFocus.requestFocus() } } }
            .focusGroup(),
    ) {
        val start = if (besides) StageFrame.Main else StageFrame.Start
        // From the settings, not from what plays: the rows must not move when the player opens over the guide.
        val withVideo = livePreviewSetting && guidePreview
        val bandHeight = if (withVideo) VIDEO_HEIGHT else BAND_HEIGHT
        val gridTop = BAND_TOP + bandHeight + TIMES_GAP + GuideSize.TIMES
        val density = LocalDensity.current
        val px = with(density) { 1.mpx.toPx() }
        val rowsHeight = (maxHeight - StageFrame.BodyBottom - gridTop.mpx).coerceAtLeast(0.mpx)
        val cellsWidth = maxWidth - start - GuideSize.CHANNEL.mpx
        val visibleRows = with(density) { rowsThatFit(rowsHeight.toPx() / px, GuideSize.ROW, GuideSize.ROW_GAP) }
        val span = with(density) { (cellsWidth.toPx() / px / GuideSize.PX_PER_MIN * 60_000f).toLong() }
        // Here and not in an effect: the rows below must be drawn with the focus already in its new place.
        grid.update(state.category, state.channels, visibleRows, span, state.windowStart, state.windowEnd, liveNow, state.query)
        // Nothing here reads the cursor itself: what follows it is in parts of its own, and the rest stays as it is.
        val day by remember(liveNow) { derivedStateOf { localMidnight(if (grid.cursor > 0L) grid.cursor else liveNow) } }

        if (besides) {
            StageHeader(
                title = groupName,
                count = state.channels.size.takeIf { it > 0 }?.let { LocalResources.current.channelCount(it) },
                modifier = Modifier.padding(start = start),
            )
        } else {
            GuideHeader(
                tools = tools, liveMode = liveMode,
                day = day,
                group = groupName, sort = sortGuide, query = query, onQueryChange = vm::setQuery,
                onDay = { returnTo = tools.day; dayOpen = true },
                onNow = { grid.showNow(liveNow); focusGrid() },
                onGroup = ::openGroups, onSort = ::openSort, onListView = onListView,
                width = (maxWidth - start) / 1.mpx,
                modifier = Modifier.padding(start = start),
            )
        }

        var spoken by remember { mutableStateOf("") }
        GuideCursorBand(
            vm = vm, liveVm = liveVm, grid = grid, now = liveNow, nothing = nothing?.title.orEmpty(),
            withVideo = withVideo, preview = effectivePreview, showChannelNumbers = showChannelNumbers, onSpoken = { spoken = it },
            modifier = Modifier.padding(start = start, end = StageFrame.End, top = BAND_TOP.mpx).fillMaxWidth().height(bandHeight.mpx),
        )

        if (state.channels.isNotEmpty()) {
            GuideTimeLine(
                grid, liveNow,
                Modifier.padding(start = start + GuideSize.CHANNEL.mpx, top = (gridTop - GuideSize.TIMES).mpx).fillMaxWidth(),
            )
        }
        GuideGrid(
            state = grid, now = liveNow, requester = gridFocus, actions = actions, description = { spoken },
            onFocusChanged = { gridFocused = it },
            modifier = Modifier
                .padding(start = start - GuideSize.CHANNEL_OUT.mpx, top = gridTop.mpx, bottom = StageFrame.BodyBottom)
                .fillMaxSize()
                .chNavPaging(
                    enabled = chNavEnabled, upSkip = chNavUpSkip, downSkip = chNavDownSkip,
                    isFocused = { gridFocused },
                    lastIndex = { grid.channels.lastIndex },
                    currentTargetIndex = { grid.row },
                    onJumpToIndex = grid::moveTo,
                    longPressEnabled = { categoryKey != null },
                ),
        ) {
            if (nothing != null) {
                Box(Modifier.fillMaxSize().padding(end = StageFrame.End, bottom = 80.mpx), contentAlignment = Alignment.Center) {
                    GuideNothingView(nothing, focused = gridFocused)
                }
            } else if (state.channels.isEmpty()) {
                RowsAreComing()
                // Mostly they are there before the page is, and a sign that comes and goes with it only flickers.
                if (rememberPageArrived()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { OwnTVSpinner(sizeDp = 44) }
            } else {
                val cacheRevision by vm.cacheRevision.collectAsStateWithLifecycle()
                GuideRows(grid) { index, ch, selected, look ->
                    GuideRow(
                        vm = vm, state = grid, look = look, index = index, channel = ch,
                        name = remember(ch.name, groupName, ownName) { guideChannelName(ch.name, groupName.takeIf { ownName }) },
                        dot = playlistMarks[ch.sourceId]?.shownColor,
                        favorite = ch.id in favoriteIds,
                        selected = selected, focused = gridFocused,
                        windowStart = state.windowStart, now = liveNow, cacheRevision = cacheRevision,
                        recordingStarts = recordingsByChannel[ch.id].orEmpty(),
                        reminderStarts = remindersByChannel[ch.id].orEmpty(),
                    )
                }
            }
        }

        val hintsAt = Modifier.padding(start = start)
        if (besides) GuideGroupHints(column, hintsAt)
        else {
            GuideHints(vm, grid, gridFocused, action = nothing?.action, now = liveNow, previews = okPreviews, modifier = hintsAt)
            GuideMatchStatus(
                matching = matching, summary = matchSummary?.takeIf { review.isEmpty() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = StageFrame.End, bottom = StageFrame.HintBottom - MATCH_OUT.mpx),
            )
        }

        if (groupsOpen) {
            val railCounts by liveVm.railCounts.collectAsStateWithLifecycle()
            val groupQuery by vm.categoryQuery.collectAsStateWithLifecycle()
            Box(
                Modifier.fillMaxHeight().onFocusChanged {
                    groupsFocused = it.hasFocus
                    if (it.hasFocus) groupsEntered = true
                },
            ) {
                // It lies over the guide for a moment, so it needs a panel of its own.
                CompositionLocalProvider(LocalPageColumn provides null) {
                    GroupColumn(
                        title = stringResource(if (liveMode) R.string.common_nav_live_tv else R.string.content_epg_title),
                        groups = railItems,
                        openKey = categoryKey ?: LiveKey.All,
                        counts = railCounts,
                        state = column,
                        onOpen = { enterJob?.cancel(); showGroup(it.key) },
                        onEnter = ::enterGroup,
                        onMenu = { groupMenu = it },
                        marks = playlistMarks,
                        query = groupQuery,
                        onQueryChange = vm::setCategoryQuery,
                        modifier = Modifier.groupColumnPaging(column, chNavEnabled, chNavUpSkip, chNavDownSkip),
                    )
                }
            }
        }
    }

    // --- Menus and popups ------------------------------------------------------------------------------
    menuFor?.let { (ch, p) ->
        val formatTime = rememberSystemTimeFormatter()
        GuideProgrammeMenu(
            title = p.title,
            subtitle = listOf(
                stringResource(R.string.content_live_time_range_plain, formatTime(p.startMs), formatTime(p.stopMs)),
                listOfNotNull(ch.number?.takeIf { showChannelNumbers }?.toString(), shownChannelName(ch.name)).joinToString(" "),
            ).joinToString(" · "),
            actions = guideProgrammeActions(
                vm, ch, p, liveNow,
                onWatch = { watch(ch) },
                onPlayFromStart = { playFromStart(ch, p) },
                onPickEpg = { matchingChannel = ch },
                onEpgOffset = { offsetChannel = ch },
                onFavorite = { toggleFavourite(ch) },
            ),
            leadMinutes = leadMinutes,
            onDetails = { detailsFor = ch to p },
            onDismiss = { menuFor = null },
        )
    }
    detailsFor?.let { (ch, p) ->
        ProgrammeDayPage(
            vm = vm,
            channel = ch,
            showNumber = showChannelNumbers,
            focusStartMs = p.startMs,
            onWatch = { watch(ch) },
            onPlayFromStart = { prog -> playFromStart(ch, prog) },
            onDismiss = { detailsFor = null },
        )
    }
    if (orderOpen) {
        val showEmpty by vm.showEmpty.collectAsStateWithLifecycle()
        GuideOrderMenu(
            x = tools.sortX,
            current = sortGuide, onPick = vm::setGuideSort,
            showEmpty = showEmpty, onShowEmpty = vm::setShowEmpty,
            showPreview = guidePreview, onShowPreview = vm::setGuidePreview,
            onAutoMatch = if (matching) null else vm::autoMatchEpg,
            onDismiss = { orderOpen = false },
        )
    }
    channelMenuFor?.let { ch ->
        GuideChannelMenu(
            channel = ch,
            isFavorite = ch.id in favoriteIds,
            epgOffsetValue = vm.currentEpgShift(ch)?.let { liveEpgShiftLabel(it) } ?: stringResource(R.string.content_epg_offset_global_short),
            showNumber = showChannelNumbers,
            onWatch = { watch(ch) },
            onFavorite = { toggleFavourite(ch) },
            onAutoMatch = { vm.autoMatchOne(ch) },
            onPickEpg = { matchingChannel = ch },
            onEpgOffset = { offsetChannel = ch },
            onDismiss = { channelMenuFor = null },
        )
    }
    if (dayOpen) {
        val days = remember(localMidnight(liveNow), state.windowEnd) {
            generateSequence(localMidnight(liveNow)) { localMidnight(it + 36L * 60 * 60 * 1000) }.takeWhile { it < state.windowEnd }.toList()
        }
        val today = localMidnight(liveNow)
        GuideDayMenu(
            x = tools.dayX,
            days = days,
            currentDay = localMidnight(grid.cursor),
            onWatchback = onWatchback?.let { open -> { returnTo = null; grid.channel?.let(vm::noteChannelTuned); open(grid.channel?.takeIf { it.catchup }) } },
            onPick = { day ->
                returnTo = null
                if (day == today) grid.showNow(liveNow) else grid.showTime(day + (liveNow - today))
            },
            onDismiss = { dayOpen = false },
        )
    }
    offsetChannel?.let { channel ->
        EpgOffsetDialog(
            channelName = shownChannelName(channel.name),
            currentMinutes = vm.currentEpgShift(channel),
            globalMinutes = vm.globalEpgShift(),
            onSet = { vm.setEpgShift(channel, it) },
            onDismiss = { offsetChannel = null },
        )
    }
    matchingChannel?.let { channel ->
        EpgMatchDialog(
            channelName = shownChannelName(channel.name),
            currentMatch = vm.currentEpgMatch(channel),
            loadChannels = { vm.availableEpgChannels(channel.name, it) },
            onPick = { vm.setEpgMatch(channel, it); matchingChannel = null },
            onClear = { vm.setEpgMatch(channel, null); matchingChannel = null },
            onDismiss = { matchingChannel = null },
        )
    }
    if (review.isNotEmpty()) {
        val includeLogos by vm.includeGuideLogos.collectAsStateWithLifecycle()
        GuideReviewPopup(
            suggestions = review,
            matchedCount = (matchSummary as? EpgMatchSummary.AutoMatched)?.applied,
            includeLogos = includeLogos,
            onIncludeLogos = vm::setIncludeGuideLogos,
            onAccept = vm::acceptSuggestion,
            onSkip = vm::dismissSuggestion,
            onAcceptAll = vm::acceptAllSuggestions,
            onSkipAll = vm::clearReview,
            onDone = vm::clearReview,
            chNavEnabled = chNavEnabled,
            chNavUpSkip = chNavUpSkip,
            chNavDownSkip = chNavDownSkip,
        )
    }

    categoryMove?.let { move ->
        MoveOrderOverlay(
            title = stringResource(R.string.content_move),
            itemNames = move.items,
            activeIndex = move.activeIndex,
            onMove = liveVm::moveCategory,
            onCommit = liveVm::commitCategoryMove,
            onCancel = liveVm::cancelCategoryMove,
        )
    }
    // Gone in the same frame the move list opens, so two popups never hold the focus at once.
    LaunchedEffect(categoryMove != null) { if (categoryMove != null) groupMenu = null }
    groupMenu?.takeIf { categoryMove == null }?.let { item ->
        val linkTargets by liveVm.moveTargets.collectAsStateWithLifecycle()
        RailCategoryMenu(
            item, item.displayLabel(), liveVm::categoryRestorePlan,
            onHide = liveVm::hideCategory, onMove = liveVm::enterCategoryMoveMode, onRestore = liveVm::restoreCategory,
            onToggleLock = { lockVm.toggleLock(MediaType.LIVE, it) },
            onSealedAction = { key, action -> lockVm.open(MediaType.LIVE, key, action) },
            linkTargets = linkTargets, onNewCategory = liveVm::createCustomCategory, onLinkFolder = liveVm::linkFolder,
            onToggleFavourite = liveVm::toggleFavouriteGroup, toast = toast,
            onClose = { groupMenu = null },
        )
    }
    CategoryLockPrompts(
        MediaType.LIVE,
        onAction = { key, action -> action.run(key, liveVm::hideCategory, liveVm::enterCategoryMoveMode, liveVm::restoreCategory) },
    ) { key, opened ->
        val entering = enterAfterPin == key
        enterAfterPin = null
        if (pinFromGrid) {
            pinFromGrid = false
            focusSoon { gridFocus.requestFocus() }
        } else if (groupsOpen) {
            focusOn { column.release(); true }
            if (opened && entering) enterWhenLoaded(key, unlocked = true)
        }
    }
    InAppToast(toast)
}

/** What has been on and can be replayed. */
private fun EpgViewModel.fromArchive(ch: ChannelEntity, p: EpgProgrammeEntity?, now: Long): Boolean = p != null && p.stopMs <= now && canCatchup(ch, p, now)

/** Plays the preview's channel. Apart from the screen, because that channel can follow the cursor. */
@Composable
private fun GuidePreviewPlayer(liveVm: LiveViewModel, enabled: Boolean, follows: Boolean) {
    val channel by liveVm.previewChannel.collectAsStateWithLifecycle()
    val armed by liveVm.previewArmed.collectAsStateWithLifecycle()
    LaunchedEffect(channel?.id, enabled, armed) {
        if (!enabled || !armed) return@LaunchedEffect
        val ch = channel ?: return@LaunchedEffect
        if (follows) delay(700) // following the highlight: only once it settles
        liveVm.playPreview(ch)
    }
}

/**
 * The band about what is under the cursor, with the video beside it. Apart from the screen, because it changes with
 * every key press and the screen does not. [onSpoken] gets the line a screen reader says, [nothing] in an empty grid.
 */
@Composable
private fun GuideCursorBand(
    vm: EpgViewModel,
    liveVm: LiveViewModel,
    grid: GuideGridState,
    now: Long,
    nothing: String,
    withVideo: Boolean,
    preview: Boolean,
    showChannelNumbers: Boolean,
    onSpoken: (String) -> Unit,
    modifier: Modifier,
) {
    val channel = grid.channel
    val programme = grid.programme
    val cacheRevision by vm.cacheRevision.collectAsStateWithLifecycle()
    // Read full details immediately on selection (produceState cancels prior lookups) and re-read
    // whenever cacheRevision bumps so in-place EPG updates with reused IDs refresh.
    val full by produceState<EpgProgrammeEntity?>(null, programme?.id, cacheRevision) {
        val id = programme?.id?.takeIf { it > 0 } ?: run { value = null; return@produceState }
        value = vm.programmeFull(id)
    }
    fun channelLine(ch: ChannelEntity) = listOfNotNull(ch.number?.takeIf { showChannelNumbers }?.toString(), providerName(ch.name).name).joinToString(" ")
    var spoken = nothing
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(40.mpx)) {
        if (channel != null) {
            val shown = full?.takeIf { it.id == programme?.id }?.copy(startMs = programme!!.startMs, stopMs = programme.stopMs) ?: programme
            val title = shown?.title ?: providerName(channel.name).name
            val times = if (shown != null) programmeEyebrow(shown, null, now) else stringResource(R.string.content_epg_no_programme)
            val by = if (shown != null) channelLine(channel) else null
            spoken = listOfNotNull(title, times, by).joinToString(", ")
            GuideBand(
                title = title, times = times, channel = by, facts = shown?.let { programmeDetailsLine(it) }, description = shown?.description,
                tall = withVideo, modifier = Modifier.weight(1f),
            )
        } else Spacer(Modifier.weight(1f))
        if (withVideo) {
            val previewChannel by liveVm.previewChannel.collectAsStateWithLifecycle()
            val armed by liveVm.previewArmed.collectAsStateWithLifecycle()
            val video = if (preview) previewChannel ?: channel else channel
            // The cache says nothing when it gets the programmes of a channel. Its row does, so that is a key too.
            val loaded by remember(video?.id) { derivedStateOf { video?.let { grid.programmesOfChannel(it.id) } } }
            val nowTitle = remember(video, loaded, channel, programme, now) { video?.let { programmeAt(vm.cachedProgrammes(it), now)?.title } }
            GuideVideo(
                channel = video,
                channelLine = video?.let(::channelLine),
                nowTitle = nowTitle,
                previewEngine = liveVm.previewEngine,
                showVideo = preview && armed,
                modifier = Modifier.height(VIDEO_HEIGHT.mpx),
            )
        }
    }
    SideEffect { onSpoken(spoken) }
}

/** What the keys do in the grid. Apart from the screen for the same reason; the line is only new when a word is. */
@Composable
private fun BoxScope.GuideHints(
    vm: EpgViewModel,
    grid: GuideGridState,
    focused: Boolean,
    /** The button of an empty grid. */
    action: String?,
    now: Long,
    /** OK brings this channel into the preview first. */
    previews: (ChannelEntity) -> Boolean,
    modifier: Modifier,
) {
    val channel = grid.channel
    val leaves by remember(now) { derivedStateOf { grid.leavesEarlier(grid.programmesOf(grid.row), now) } }
    val ok = stringResource(
        when {
            !focused || channel == null -> R.string.settings_key_open
            vm.fromArchive(channel, grid.programme, now) -> R.string.content_epg_watch_start
            previews(channel) -> R.string.guide_key_preview
            else -> R.string.content_key_watch
        },
    )
    val rows = focused && channel != null
    GuideHintLine(rows, empty = focused && !rows, ok = if (focused && !rows) action else ok, leaves = !rows || leaves, modifier)
}

@Composable
private fun BoxScope.GuideHintLine(rows: Boolean, empty: Boolean, ok: String?, leaves: Boolean, modifier: Modifier) {
    val okKey = stringResource(R.string.common_ok)
    val earlier = "◀" to stringResource(if (leaves) R.string.content_live_groups else R.string.content_programmes_earlier)
    val hints = when {
        rows -> listOf(
            okKey to ok.orEmpty(),
            stringResource(R.string.content_key_hold_ok) to stringResource(R.string.guide_key_more),
            earlier,
            "▶" to stringResource(R.string.content_programmes_later),
        )
        empty -> listOfNotNull(ok?.let { okKey to it }, earlier)
        else -> listOf(okKey to ok.orEmpty())
    }
    StageHintLine(hints, modifier)
}

/** Sizes of the parts above the grid, in design pixels. */
private const val BAND_TOP = 118f
private const val BAND_HEIGHT = 88f
private const val VIDEO_HEIGHT = 180f
private const val TIMES_GAP = 13f

/** How far two lines about Auto-match reach over and under the hint line. */
private const val MATCH_OUT = 8f

/** How wide those lines can be. */
private const val MATCH_WIDTH = 620f

/** Rows protected above and below the viewport so reversing scroll does not immediately blank rows. */
private const val ROW_CACHE_BUFFER = 4

/** The keys of the group panel. Apart from the screen, because they change with every row. */
@Composable
private fun BoxScope.GuideGroupHints(column: GroupColumnState, modifier: Modifier) = StageHintLine(groupColumnHints(column), modifier)

/**
 * At the end of the hint line: Auto-match at work, and what came of it. The answer can be a whole sentence, which
 * in Dutch does not fit beside the keys on one line, so it gets two, in the free space around that line.
 */
@Composable
private fun GuideMatchStatus(matching: Boolean, summary: EpgMatchSummary?, modifier: Modifier) {
    if (!matching && summary == null) return
    Row(
        modifier.height(StageFrame.HintHeight + MATCH_OUT.mpx * 2),
        horizontalArrangement = Arrangement.spacedBy(12.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (matching) OwnTVSpinner(sizeDp = 18)
        val style = stageText(24, 500).copy(lineHeight = 29.mpxSp)
        Text(
            when {
                matching || summary == null -> stringResource(R.string.content_epg_matching)
                summary is EpgMatchSummary.NoMatch -> noMatchText(shownChannelName(summary.channelName), style)
                else -> epgMatchSummaryText(summary)
            },
            style = style, color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = MATCH_WIDTH.mpx).clearOfRibs(),
        )
    }
}

/**
 * "No match found for “Channel”", with as much of the name as leaves room for the rest of the sentence: that says
 * what to do now. Measured and not counted in letters, because the language and the font of the app differ.
 */
@Composable
private fun noMatchText(channel: String, style: TextStyle): String {
    val resources = LocalResources.current
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { MATCH_WIDTH.mpx.roundToPx() }
    return remember(channel, style, resources, measurer, width) {
        val text = { name: String -> resources.getString(R.string.content_epg_no_match, name) }
        val fits = { name: String -> measurer.measure(text(name), style, constraints = Constraints(maxWidth = width)).lineCount <= 2 }
        // With large text even the sentence alone can be too long. Then the name stays and the end is cut.
        text(if (fits("…")) longestFit(channel, fits) else channel)
    }
}

/** [name] when it [fits], else as much of its start as does, with dots behind it. */
internal fun longestFit(name: String, fits: (String) -> Boolean): String {
    if (fits(name)) return name
    for (length in name.length - 1 downTo 1) {
        // Never half of a sign that takes two chars.
        if (name[length - 1].isHighSurrogate()) continue
        val cut = name.take(length).trimEnd() + "…"
        if (fits(cut)) return cut
    }
    return "…"
}
