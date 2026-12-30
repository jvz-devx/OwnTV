package tv.own.owntv.features.live

import tv.own.owntv.core.epg.displayLogoUrl
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.FocusRequester as RowFocus
import tv.own.owntv.ui.theme.mpx
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import androidx.tv.material3.Text
import tv.own.owntv.R
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.ContentOrderEntity
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.features.categorylock.rememberListPinFocus
import tv.own.owntv.features.customize.MoveToCategoryDialog
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.shell.components.RailCategoryMenu
import kotlin.math.abs
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.components.MoveOrderOverlay
import tv.own.owntv.core.live.hasFixedOrder
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.jumpLazyListTo
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.core.model.ContentMenu
import tv.own.owntv.ui.components.FAVOURITE_ACTION
import tv.own.owntv.ui.components.favouriteFirst
import tv.own.owntv.ui.components.showFavourite
import tv.own.owntv.ui.components.MenuAction
import tv.own.owntv.ui.components.arranged
import tv.own.owntv.ui.components.OwnScope
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.TextInputDialog
import tv.own.owntv.ui.components.gridFocusTarget
import tv.own.owntv.ui.format.rememberBestDateFormatter
import tv.own.owntv.ui.format.providerName
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.player.shownChannelName
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.groups.GroupColumn
import tv.own.owntv.features.groups.GroupColumnState
import tv.own.owntv.features.groups.groupColumnHints
import tv.own.owntv.features.groups.groupColumnPaging
import tv.own.owntv.features.groups.rememberGroupColumnState
import tv.own.owntv.features.groups.rememberShownKey
import tv.own.owntv.ui.stage.ChangingList
import tv.own.owntv.ui.stage.FocusTrail
import tv.own.owntv.ui.stage.InTurn
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.LocalPageTurns
import tv.own.owntv.ui.stage.ROW_GLIDE_MS
import tv.own.owntv.ui.stage.RowsAreComing
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.glideBy
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.rememberFocusTrail
import androidx.compose.foundation.layout.BoxScope
import tv.own.owntv.features.look.intro.LocalFocusHeld
import tv.own.owntv.ui.stage.stageWash

/** Live TV: the group column, the channels of the open group with their hearts, and what is on beside them. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun LiveScreen(
    onFullscreen: () -> Unit,
    /** "Watch from start" on a programme that has been on: the shell follows "Play catch-up in…". */
    onPlayCatchup: (ChannelEntity, tv.own.owntv.core.database.entity.EpgProgrammeEntity) -> Unit,
    onChildFocused: () -> Unit,
    modifier: Modifier = Modifier,
    previewEnabled: Boolean = true,
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
    /**
     * Pins the list to one folder and takes the group column away — how More → Favourites and
     * More → History show channels without a second copy of this list existing.
     */
    lockedKey: LiveKey? = null,
    /** [onFullscreen] for OK on a channel in the list, when no window of this screen is open. */
    onFullscreenFromList: () -> Unit = onFullscreen,
    /** Guide view (Live TV tool row): opens the TV Guide until an in-place guide exists. */
    onOpenGuide: () -> Unit = {},
    /** Back from the channels goes to the groups. Off where the shell has somewhere closer to go back to, such as Search. */
    backToGroups: Boolean = true,
) {
    val vm: LiveViewModel = koinViewModel()
    val lockVm: tv.own.owntv.features.categorylock.CategoryLockViewModel = koinViewModel()
    // Locking and unlocking are one pair: the pin belongs to this screen's lifetime, not to the view
    // model's. On the television that view model is a single instance shared with the browse section,
    // so a pin left behind froze its category rail. `DisposableEffect` (not `LaunchedEffect`) also
    // means the pin is in place before the first frame, so the list never flashes the wrong folder.
    if (lockedKey != null) {
        val pinned = lockedKey
        DisposableEffect(pinned) {
            vm.lock(pinned)
            onDispose { vm.unlock() }
        }
    }
    val railItems by vm.railItems.collectAsStateWithLifecycle()
    val selectedKey by vm.selectedKey.collectAsStateWithLifecycle()
    val count by vm.count.collectAsStateWithLifecycle()
    val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
    val showChannelNumbers by vm.showChannelNumbers.collectAsStateWithLifecycle()
    // These, and [place] below, change with every step through the list. They are read in callbacks, in the rows and
    // in an [OwnScope], never by the screen itself, which would draw all of it again at each step.
    val previewChannel by vm.previewChannel.collectAsStateWithLifecycle()
    val previewArmed by vm.previewArmed.collectAsStateWithLifecycle()
    val previewBlockedSingleSession by vm.previewBlockedSingleSession.collectAsStateWithLifecycle()
    val previewGuide by vm.zapGuide.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val sortMode by vm.sortMode.collectAsStateWithLifecycle()
    val livePreviewSetting by vm.livePreviewEnabled.collectAsStateWithLifecycle()
    val previewOnOk by vm.livePreviewOnOk.collectAsStateWithLifecycle()
    val paneChannel by vm.paneChannel.collectAsStateWithLifecycle()
    val channels = vm.channels.collectAsLazyPagingItems()
    val moveState by vm.moveState.collectAsStateWithLifecycle()
    val categoryMoveState by vm.categoryMoveState.collectAsStateWithLifecycle()

    // The current programme of each loaded channel, against the stored guide. A channel without a guide is
    // absent from the map, and its row shows no second line.
    //
    // An appended page asks only about the channels it added; the view model keeps the rest. This
    // used to re-query every loaded channel on every append and again every 60 seconds, which deep
    // in a large category was a dozen chunked queries a minute to learn nothing new.
    val nowProgrammes by vm.nowProgrammes.collectAsStateWithLifecycle()
    val loadedChannels = channels.itemSnapshotList.items.filterNotNull()
    LaunchedEffect(loadedChannels.size, loadedChannels.firstOrNull()?.id, loadedChannels.lastOrNull()?.id) {
        vm.ensureNowPlaying(loadedChannels)
    }
    // Turnover happens on the minute, so wait for the next one rather than 60s from mount — otherwise
    // rows change late and at different instants from each other.
    OnEachMinute { vm.refreshNowPlaying(channels.itemSnapshotList.items.filterNotNull()) }
    val rowClockMs = rememberMinuteClock()
    // Preview runs only when the player isn't busy (previewEnabled) AND the user hasn't turned it off.
    val effectivePreview = previewEnabled && livePreviewSetting

    // NOTE: do NOT stop the player when LiveScreen leaves composition — going fullscreen disposes
    // this screen, and stopping here would abort the stream that was just started. Playback is
    // stopped on fullscreen exit (shell BackHandler) instead.

    // In-pane preview: play the focused channel after the focus settles (700ms). Disabled while the
    // fullscreen/mini player owns the surface (previewEnabled=false) to avoid two surfaces fighting.
    OwnScope {
        LaunchedEffect(previewChannel?.id, effectivePreview, previewArmed, previewOnOk) {
            // previewArmed gates the case where the last channel was restored on startup — we don't auto-preview
            // it until the user actually focuses a channel (then it plays normally).
            if (previewOnOk || !effectivePreview || !previewArmed) return@LaunchedEffect
            val ch = previewChannel ?: return@LaunchedEffect
            delay(700)
            vm.playPreview(ch)
        }
    }
    // With "OK previews first" the pane plays only what OK chose (or the channel just watched full
    // screen); this takes it back whenever the pane can play again — back from the player or another tab.
    LaunchedEffect(effectivePreview, previewArmed, previewOnOk) {
        if (!previewOnOk || !effectivePreview || !previewArmed) return@LaunchedEffect
        vm.paneChannel.value?.let(vm::playPreview)
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val selFocus = remember { FocusRequester() }
    val firstItemFocus = remember { FocusRequester() }
    // The first tool of the header. Also where the focus goes from the groups when a search found nothing, so it can be cleared.
    val toolFocus = remember { FocusRequester() }
    var toolsFocused by remember { mutableStateOf(false) }
    // The user comes from another part of the app, not back from the player: favorites taken off before are gone now.
    LaunchedEffect(Unit) { if (!restoreFocus) vm.leaveFavorites() }

    // CH+- key paging: shared settings + a hoisted rail state so the same modifier can page both the
    // category rail and this channel list. Channel-list pane focus is tracked separately from rail
    // focus so chNavPaging only consumes the keys for whichever pane is active.
    val settingsVm: SettingsViewModel = koinViewModel()
    val chNavEnabled by settingsVm.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by settingsVm.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by settingsVm.chNavDownSkip.collectAsStateWithLifecycle()
    val rememberLive by settingsVm.rememberLastLive.collectAsStateWithLifecycle()

    // "Remember last item per category": ON → each category keeps its own scroll position via a per-category
    // state map (so A→B→A lands back where you were in A). OFF → reset the shared state to the top whenever
    // the category changes (fixes the cross-category scroll-leak bug). Both follow the list on screen
    // ([listKey]), which stays the old one until the new group's channels are in.
    val listKey = rememberShownKey(selectedKey, channels.itemSnapshotList, loading = channels.loadState.refresh is LoadState.Loading)
    val latestListKey = androidx.compose.runtime.rememberUpdatedState(listKey)
    val perCategoryStates = remember { mutableStateMapOf<LiveKey, androidx.compose.foundation.lazy.LazyListState>() }
    val perCategoryChannelIds = remember { mutableStateMapOf<LiveKey, Long>() }
    val effectiveListState =
        if (rememberLive) perCategoryStates.getOrPut(listKey) { androidx.compose.foundation.lazy.LazyListState() }
        else listState
    LaunchedEffect(listKey, rememberLive) {
        if (!rememberLive) runCatching { listState.scrollToItem(0) }
    }
    val categoryQuery by vm.categoryQuery.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val column = rememberGroupColumnState(MediaType.LIVE)
    var channelPaneFocused by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ChannelEntity?>(null) }
    var matchingEpg by remember { mutableStateOf<ChannelEntity?>(null) }
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    var offsettingEpg by remember { mutableStateOf<ChannelEntity?>(null) }
    var catchupChannel by remember { mutableStateOf<ChannelEntity?>(null) }
    // The channel the "Schedule recording…" dialog is open for (#2).
    var schedulingChannel by remember { mutableStateOf<ChannelEntity?>(null) }
    // Programme picked in the catch-up dialog, awaiting the "Watch from start / Watch channel" choice.
    // The Live picker used to start the archive straight from the pick, so the same programme opened
    // from the Guide (which asks) and from here behaved differently — this makes the two match.
    var catchupDetail by remember {
        mutableStateOf<Pair<ChannelEntity, tv.own.owntv.core.database.entity.EpgProgrammeEntity>?>(null)
    }
    var contextChannel by remember { mutableStateOf<ChannelEntity?>(null) } // long-press quick menu
    // Multiview: whether the menu offers it at all, how many tiles the grid has, and the confirmation
    // after a channel is kept (null = nothing to say).
    val liveSettings = koinInject<tv.own.owntv.core.settings.SettingsRepository>()
    val multiviewEnabled by liveSettings.multiviewEnabled.collectAsStateWithLifecycle(false)
    val multiviewTiles by liveSettings.multiviewTiles.collectAsStateWithLifecycle(
        tv.own.owntv.core.live.DEFAULT_MULTIVIEW_TILES,
    )
    // Also says where a scheduled recording landed ("Will record Sat 21:00").
    val multiviewToast = tv.own.owntv.ui.components.rememberInAppToast()
    val recordingChannelIds by vm.recordingChannelIds.collectAsStateWithLifecycle()
    // Resolved through resources rather than stringResource: the count is only known inside the click.
    val multiviewRes = androidx.compose.ui.platform.LocalResources.current
    var contextCategory by remember { mutableStateOf<LiveRailItem?>(null) }
    // The channel the "Move to category…" flow is moving, with the origin captured at
    // menu-open time (the rail can't change under the modal, but capturing is still safer).
    var moveItem by remember { mutableStateOf<ChannelEntity?>(null) }
    var moveOriginKey by remember { mutableStateOf<String?>(null) }
    var moveOriginName by remember { mutableStateOf<String?>(null) }
    var creatingCategory by remember { mutableStateOf(false) }
    // When the long-press menu closes (Cancel, Favourite, Hide) WITHOUT opening another dialog, return focus
    // to the channel it was opened from — otherwise focus falls back to the nav panel.
    var contextMenuOpen by remember { mutableStateOf(false) }
    // Id of the channel the context menu was opened on, plus a dedicated requester bound to that row.
    // The previous restore was racy (delay(60) + selFocus bound to the *previewed* channel): when the
    // menu scrim disposed the focused menu button, Compose auto-restored focus and the category rail's
    // entry-redirect pinned it to the rail before selFocus.requestFocus() ran. Tracking the long-press
    // target by id and binding a dedicated requester makes the restore deterministic.
    var contextChannelId by remember { mutableStateOf<Long?>(null) }
    val contextFocus = remember { FocusRequester() }
    var enteringMoveMode by remember { mutableStateOf(false) }
    LaunchedEffect(moveState) { if (moveState != null) enteringMoveMode = false }
    val turns = LocalPageTurns.current
    // Bring row [idx] on screen only when it is not already fully there: returning focus to a row
    // that is visible must not yank the list so that row jumps to the top.
    suspend fun revealRow(idx: Int) {
        fun isOnScreen(): Boolean {
            val info = effectiveListState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == idx } ?: return false
            return row.offset >= info.viewportStartOffset && row.offset + row.size <= info.viewportEndOffset
        }
        if (isOnScreen()) return
        // A list that still gets its rows is too low to tell.
        turns?.finish()
        if (!isOnScreen()) runCatching { effectiveListState.scrollToItem(idx) }
    }
    // One requester per row position, for ▲/▼ stepping, and one for its heart. Only composed rows are attached.
    val rowRequesters = remember { HashMap<Int, RowFocus>() }
    fun rowFocus(i: Int): RowFocus = rowRequesters.getOrPut(i) { RowFocus() }
    val heartRequesters = remember { HashMap<Int, RowFocus>() }
    fun heartFocus(i: Int): RowFocus = heartRequesters.getOrPut(i) { RowFocus() }
    // Where the focus is, or last was, in the list; null once it went to the groups or the tools by itself.
    var place by remember { mutableStateOf<ListPlace?>(null) }
    val selectedIndex = railItems.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    val selectedItem = railItems.getOrNull(selectedIndex)
    // A locked group shows its Enter PIN button and nothing else. Its channels are left out after the query, so
    // the list alone says so only once every page has been read.
    val sealed = selectedItem?.sealed == true
    val latestSealed by androidx.compose.runtime.rememberUpdatedState(sealed)
    fun rowOf(channelId: Long): Int = channels.itemSnapshotList.rowOf { it.id == channelId }
    /**
     * Focuses the row of [channelId] when that is loaded, else the one at [i], or the last one of a list that got
     * shorter. A row whose page is still being read is waited for. An empty list gives the focus to the groups.
     * False when the row did not come in time, or when it is no longer [wanted] once it is there.
     */
    suspend fun focusNear(i: Int, channelId: Long? = null, wanted: () -> Boolean = { true }): Boolean {
        fun target(): Int? = if (latestSealed) null else channelId?.let(::rowOf)?.takeIf { it >= 0 } ?: rowAfterLoss(i, channels.itemCount)
        // Drawing the row, also without its channel, is what asks for its page.
        target()?.let { revealRow(it) }
        withTimeoutOrNull(PAGE_WAIT_MS) {
            snapshotFlow {
                val at = target()
                if (at == null) channels.loadState.refresh !is LoadState.Loading else channels.itemSnapshotList.getOrNull(at) != null
            }.first { it }
        }
        if (!wanted()) return false
        val at = target()
        if (at == null) {
            return (lockedKey == null && column.focus()) || runCatching { toolFocus.requestFocus() }.getOrDefault(false)
        }
        if (channels.itemSnapshotList.getOrNull(at) == null) return false
        revealRow(at)
        withFrameNanos { }
        // Coming from outside, the first request lands on the row the list prefers. The second one is from inside.
        runCatching { rowFocus(at).requestFocus() }
        return runCatching { rowFocus(at).requestFocus() }.getOrDefault(false)
    }
    // Move to row [i]: scroll just enough to show it with one row of room (the edge-scroll rule), wait for
    // it to be laid out, then focus it. Works for a held key: nothing depends on focus search.
    // The row a burst of presses is heading for: every press counts from there, not from the row that
    // still has focus, and the newest press cancels the step still in flight.
    var stepTarget by remember { mutableStateOf<Int?>(null) }
    var stepJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val stepMs = pageMotionMs(ROW_GLIDE_MS)
    val listScroll = remember { StepScrollSpec() }
    fun stepTo(i: Int) {
        stepTarget = i
        stepJob?.cancel()
        stepJob = scope.launch {
            val info = effectiveListState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == i }
            val step = ((info.visibleItemsInfo.firstOrNull()?.size ?: 0) + info.mainAxisItemSpacing).toFloat()
            val delta = when {
                row == null -> if (i > (info.visibleItemsInfo.lastOrNull()?.index ?: 0)) step else -step
                row.offset - step < info.viewportStartOffset -> row.offset - step - info.viewportStartOffset
                row.offset + row.size + step > info.viewportEndOffset -> row.offset + row.size + step - info.viewportEndOffset
                else -> 0f
            }
            // One row further: the focus goes at once and the list glides after it. The next press works out its own way
            // from where the list is then. A held key is ahead of any glide and jumps.
            if (row != null && stepMs > 0 && !HeldKeys.isHeld && abs(delta) <= 2 * step && channels.itemSnapshotList.getOrNull(i) != null) {
                listScroll.isGliding = true
                if (runCatching { (if (place?.part == RowPart.HEART) heartFocus(i) else rowFocus(i)).requestFocus() }.getOrDefault(false)) {
                    stepTarget = null
                    if (delta != 0f) effectiveListState.glideBy(delta, stepMs)
                    listScroll.isGliding = false
                    return@launch
                }
            }
            listScroll.isGliding = false
            if (delta != 0f) runCatching { effectiveListState.scrollBy(delta) }
            if (effectiveListState.layoutInfo.visibleItemsInfo.none { it.index == i }) runCatching { effectiveListState.scrollToItem(i) }
            withFrameNanos { }
            // Past the rows that are loaded: the step ends when the next page is in.
            if (channels.itemSnapshotList.getOrNull(i) == null) focusNear(i)
            // From a heart to the next heart, so several channels can be marked in one go.
            else runCatching { (if (place?.part == RowPart.HEART) heartFocus(i) else rowFocus(i)).requestFocus() }
            stepTarget = null
        }
    }
    /** Jumps to row [i] for the paging keys, and back when that row cannot be read. */
    fun jumpTo(i: Int) {
        stepTarget = i
        stepJob?.cancel()
        listScroll.isGliding = false
        stepJob = scope.launch {
            val from = place?.index
            if (!focusNear(i) && from != null) focusNear(from)
            stepTarget = null
        }
    }
    // Land focus back on the long-pressed channel's row (or a sensible fallback if it's gone).
    suspend fun restoreToContextRow() {
        val targetId = contextChannelId
        if (targetId == null) { runCatching { selFocus.requestFocus() }; return }

        val idx = rowOf(targetId)
        if (idx >= 0) {
            revealRow(idx)
            withFrameNanos { } // wait one frame so the row is laid out and contextFocus is attached
            runCatching { contextFocus.requestFocus() }
        } else {
            // The row is gone (Hide channel took it away): the one that is now on its place.
            contextChannelId = null
            focusNear(place?.index ?: 0)
        }
    }
    LaunchedEffect(contextChannel) {
        val opened = contextChannel != null
        if (opened) { contextMenuOpen = true; return@LaunchedEffect }
        if (!contextMenuOpen) return@LaunchedEffect
        contextMenuOpen = false
        // A follow-up dialog (rename / match EPG / catch-up / move) grabs focus itself — only restore
        // for plain closes (Cancel, Favourite, Hide, Close). Those dialogs restore on their own close.
        if (renaming != null || matchingEpg != null || offsettingEpg != null || catchupChannel != null || schedulingChannel != null || enteringMoveMode ||
            moveItem != null || creatingCategory
        ) return@LaunchedEffect
        restoreToContextRow()
    }
    // The context menu closes before the shared Move-to-category dialog opens. Treat both the move
    // picker and its nested New-category prompt as one focus-owning flow, then restore the original
    // row only after the whole flow closes. Otherwise the menu-close effect can steal focus behind
    // the new dialog.
    var moveCategoryWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(moveItem, creatingCategory) {
        if (moveItem != null || creatingCategory) {
            moveCategoryWasOpen = true
        } else if (moveCategoryWasOpen) {
            moveCategoryWasOpen = false
            restoreToContextRow()
        }
    }
    // Rename restoration: re-assert row focus after dialog closes.
    var renameWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(renaming) {
        if (renaming != null) { renameWasOpen = true; return@LaunchedEffect }
        if (!renameWasOpen) return@LaunchedEffect
        renameWasOpen = false
        repeat(5) {
            delay(200)
            restoreToContextRow()
        }
    }
    // Catch-up restoration.
    var catchupWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(catchupChannel, catchupDetail) {
        if (catchupChannel != null || catchupDetail != null) { catchupWasOpen = true; return@LaunchedEffect }
        if (!catchupWasOpen) return@LaunchedEffect
        catchupWasOpen = false
        restoreToContextRow()
    }
    // Schedule-recording restoration.
    var schedulingWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(schedulingChannel) {
        if (schedulingChannel != null) { schedulingWasOpen = true; return@LaunchedEffect }
        if (!schedulingWasOpen) return@LaunchedEffect
        schedulingWasOpen = false
        restoreToContextRow()
    }
    // Channel reorder restoration.
    var reorderWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(moveState) {
        if (moveState != null) { reorderWasOpen = true; return@LaunchedEffect }
        if (!reorderWasOpen) return@LaunchedEffect
        reorderWasOpen = false
        restoreToContextRow()
    }
    // The Match EPG dialog grabbed focus while open — when it closes (pick/clear/dismiss), put focus
    // back on the channel it was opened for instead of letting it fall to the nav panel.
    var matchEpgWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(matchingEpg) {
        if (matchingEpg != null) { matchEpgWasOpen = true; return@LaunchedEffect }
        if (!matchEpgWasOpen) return@LaunchedEffect
        matchEpgWasOpen = false
        restoreToContextRow()
        // Picking a match rewrites customizations, which recreates the pager on its own schedule —
        // the rebuilt rows land a moment later and yank focus off the row we just restored, and the
        // exact timing varies with list size. Re-assert the target row briefly instead of racing a
        // single load-state transition.
        repeat(5) {
            delay(200)
            restoreToContextRow()
        }
    }
    // Same for the EPG-offset dialog: it owns focus while open, so hand it back to the channel row.
    var epgOffsetWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(offsettingEpg) {
        if (offsettingEpg != null) { epgOffsetWasOpen = true; return@LaunchedEffect }
        if (!epgOffsetWasOpen) return@LaunchedEffect
        epgOffsetWasOpen = false
        restoreToContextRow()
    }
    // The menu of the group column and the move list are windows over it: once both are gone the focus is on the
    // row they came from, or on the one that took its place. A PIN prompt that follows them says so itself.
    val columnMenuOpen = contextCategory != null || categoryMoveState != null
    var columnMenuWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(columnMenuOpen) {
        if (columnMenuOpen) columnMenuWasOpen = true
        else if (columnMenuWasOpen) {
            columnMenuWasOpen = false
            withFrameNanos { }
            if (!lockVm.prompting) column.release()
        }
    }
    // Returning from fullscreen: scroll to and focus the channel you were watching (waits for the list to load).
    // Also used by "Startup → Live · Favorites": there's no remembered channel yet, so land on the first row
    // (not the nav panel).
    val nothingHere = sealed || (channels.itemCount == 0 && channels.loadState.refresh is LoadState.NotLoading)
    val focusHeld = LocalFocusHeld.current
    LaunchedEffect(restoreFocus, channels.itemCount, nothingHere, focusHeld) {
        if (!restoreFocus || focusHeld) return@LaunchedEffect
        if (nothingHere) {
            // Wait for a list that is still being chosen, then settle for the groups.
            delay(1_500)
            focusNear(0)
            onRestored()
            return@LaunchedEffect
        }
        if (channels.itemCount == 0) return@LaunchedEffect
        if (!focusNear(0, channelId = previewChannel?.id)) column.focus()
        onRestored()
    }
    // Search's "Go to channel": scroll to where the channel sits so that part of the list loads, find
    // its row by id and focus it. The list can still be the old category's for a moment, so focus is
    // re-asserted for a short while; nothing found after ~5 s lands on the first row.
    val reveal by vm.reveal.collectAsStateWithLifecycle()
    LaunchedEffect(reveal, listKey) {
        val r = reveal ?: return@LaunchedEffect
        if (listKey != r.key) return@LaunchedEffect
        if (rememberLive) perCategoryChannelIds[listKey] = r.id
        var found = false
        for (attempt in 0 until 50) {
            if (channels.itemCount > 0) {
                val idx = rowOf(r.id)
                if (idx >= 0) {
                    revealRow(idx)
                    withFrameNanos { }
                    if (runCatching { selFocus.requestFocus() }.getOrDefault(false)) found = true
                    if (found && attempt >= 8) break
                } else {
                    runCatching { effectiveListState.scrollToItem(r.position.coerceAtMost(channels.itemCount - 1)) }
                }
            }
            delay(100)
        }
        if (!found) focusNear(0)
        vm.revealDone()
    }

    val selectedLabel = selectedItem?.displayLabel() ?: stringResource(R.string.content_category_all_channels)

    val playlistMarks by vm.playlistMarks.collectAsStateWithLifecycle()
    // The current channel's row. After a long-press that row carries contextFocus instead of selFocus
    // (gridFocusTarget prefers it), so both are tried before falling back to the first row.
    fun focusCurrentRow(): Boolean =
        runCatching { selFocus.requestFocus() }.getOrDefault(false) ||
            runCatching { contextFocus.requestFocus() }.getOrDefault(false) ||
            runCatching { firstItemFocus.requestFocus() }.getOrDefault(false)
    val railCounts by vm.railCounts.collectAsStateWithLifecycle()
    // The channel whose Program details page is open; focus returns to its row when it closes.
    var programmeDetails by remember { mutableStateOf<ChannelEntity?>(null) }
    // The day the page opens on: today for Program details, yesterday for the channel's archive.
    var programmeDay by remember { mutableIntStateOf(0) }
    // Focus from the groups or the tools to the channel list: the remembered channel, else the first row (a
    // locked category's Enter PIN button holds its requester), else the search.
    fun focusChannelList() {
        val targetId = if (rememberLive) perCategoryChannelIds[listKey] ?: previewChannel?.id else previewChannel?.id
        val fromColumn = column.hasFocus
        scope.launch {
            // Not when the user has gone on through the groups while the row was read.
            if (channels.itemCount > 0 && !sealed) focusNear(0, channelId = targetId) { !fromColumn || column.hasFocus }
            else if (!runCatching { firstItemFocus.requestFocus() }.getOrDefault(false)) {
                runCatching { toolFocus.requestFocus() }
            }
        }
    }
    val listPin = rememberListPinFocus(if (sealed) 0 else channels.itemCount, firstItemFocus, { revealRow(0) }, firstItem = rowFocus(0)) { focusChannelList() }
    BackHandler(enabled = lockedKey == null && backToGroups && channelPaneFocused) { column.focus() }

    // The focused row left the list without the user going anywhere: a playlist was synced, or a channel
    // disappeared from the history. The focus goes to the row that is now on its place.
    val placeGone by remember(channels) {
        derivedStateOf { place?.let { p -> channels.itemSnapshotList.items.none { it.id == p.id } } == true }
    }
    // The focused row went to another place in the list, as in the history, where the channel just watched goes to the
    // top. The list keeps the rows on screen where they are, so that place can be outside it.
    val movedTo by remember(channels) {
        derivedStateOf {
            place?.takeIf { channels.itemSnapshotList.getOrNull(it.index)?.id != it.id }?.let { rowOf(it.id) }?.takeIf { it >= 0 }
        }
    }
    LaunchedEffect(movedTo) {
        val row = movedTo ?: return@LaunchedEffect
        if (channelPaneFocused) revealRow(row)
        place = place?.copy(index = row)
    }
    val overlayOpen = contextChannel != null || moveState != null || programmeDetails != null || restoreFocus || reveal != null
    LaunchedEffect(column.hasFocus) { if (column.hasFocus) place = null }
    // The focus left the channels some time ago, for the menu for instance: then a lost row is no reason to take it back.
    var away by remember { mutableStateOf(true) }
    LaunchedEffect(channelPaneFocused) { if (channelPaneFocused) away = false else { delay(500); away = true } }
    // Kept until the focus is back: a row can also be gone only while its page is read again, and then it returns
    // without the focus.
    var rowLost by remember { mutableStateOf(false) }
    LaunchedEffect(placeGone) { if (placeGone) rowLost = true }
    LaunchedEffect(rowLost, overlayOpen) {
        if (!rowLost || overlayOpen) return@LaunchedEffect
        // The focus of a row that was taken away is gone a frame later.
        withFrameNanos { }
        withFrameNanos { }
        val lost = place
        val nowhere = { !channelPaneFocused && !column.hasFocus }
        if (lost != null && nowhere() && !away && !focusNear(lost.index, channelId = lost.id, wanted = nowhere) && nowhere()) column.focus()
        rowLost = false
    }

    // OK and ▶ on a group. The focus waits in the column until the group's channels are on screen, and stays
    // there when it has none. With a search in the channels it goes on, so that search can be cleared.
    var enterJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var enterAfterPin by remember { mutableStateOf<LiveKey?>(null) }
    val latestFocusList by androidx.compose.runtime.rememberUpdatedState(::focusChannelList)
    fun enterGroup(item: LiveRailItem) {
        enterJob?.cancel()
        if (item.key != selectedKey) vm.select(item.key)
        if (item.sealed) {
            enterAfterPin = item.key
            lockVm.open(MediaType.LIVE, item.key)
            return
        }
        enterJob = scope.launch {
            snapshotFlow { latestListKey.value }.first { it == item.key }
            withFrameNanos { }
            val stayed = column.awaitList { channels.itemCount > 0 || channels.loadState.refresh !is LoadState.Loading }
            if (stayed && (channels.itemCount > 0 || searchQuery.isNotBlank())) latestFocusList()
        }
    }

    val headerLabel = if (selectedItem?.key is LiveKey.Folder || selectedItem?.key is LiveKey.Custom) remember(selectedLabel) { ProviderTags.parse(selectedLabel).name } else selectedLabel

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onFocusChanged { if (it.hasFocus) onChildFocused() },
    ) {
        val start = if (lockedKey == null) StageFrame.Main else StageFrame.Start
        val listX = start - StageFrame.RowInset
        // On a screen with a larger zoom there is less room: the preview keeps its size and the rows give way.
        val paneX = minOf(start + 856.mpx, maxWidth - StageFrame.End - 364.mpx)
        val listWidth = minOf(ChannelRowWidth, paneX - listX - 44.mpx)

        // Browsing the groups keeps the preview playing, like a TV: only picking another channel or leaving
        // Live TV changes it.
        if (lockedKey == null) {
            GroupColumn(
                title = stringResource(R.string.common_nav_live_tv),
                groups = railItems,
                openKey = selectedKey,
                counts = railCounts,
                state = column,
                onOpen = { enterJob?.cancel(); vm.select(it.key) },
                onEnter = ::enterGroup,
                onMenu = { contextCategory = it },
                query = categoryQuery,
                onQueryChange = vm::setCategoryQuery,
                marks = playlistMarks,
                modifier = Modifier.groupColumnPaging(column, chNavEnabled, chNavUpSkip, chNavDownSkip),
            )
        }

        val targetChannelIdState = remember {
            derivedStateOf {
                if (rememberLive) perCategoryChannelIds[latestListKey.value] ?: previewChannel?.id else previewChannel?.id
            }
        }
        val targetChannelId by targetChannelIdState

        // The header with its tools and the channels: one focus group.
        Box(
            modifier = Modifier
                .padding(start = listX)
                .fillMaxSize()
                .onFocusChanged { channelPaneFocused = it.hasFocus }
                .chNavPaging(
                    enabled = chNavEnabled,
                    upSkip = chNavUpSkip,
                    downSkip = chNavDownSkip,
                    isFocused = { channelPaneFocused },
                    longPressEnabled = { selectedKey != LiveKey.All },
                    lastIndex = { channels.itemCount - 1 },
                    // Presses that follow each other quickly count from where the last one is going.
                    currentTargetIndex = {
                        stepTarget ?: previewChannel?.id?.let(::rowOf)?.takeIf { it >= 0 } ?: effectiveListState.firstVisibleItemIndex
                    },
                    onJumpToIndex = ::jumpTo,
                )
                // Entering this pane lands on a channel row, never the search field.
                .focusProperties {
                    onEnter = {
                        if (targetChannelId == null || !focusCurrentRow()) runCatching { firstItemFocus.requestFocus() }
                    }
                }
                // Held Up/Down never escape the list; pinned (More) keeps Up for its tabs.
                .focusProperties {
                    onExit = {
                        when (requestedFocusDirection) {
                            // The rows handle ◀ and ▶ themselves; from the tools neither leaves the pane.
                            FocusDirection.Left, FocusDirection.Right -> cancelFocusChange()
                            FocusDirection.Up, FocusDirection.Down -> if (lockedKey == null) cancelFocusChange()
                            else -> Unit
                        }
                    }
                }
                .focusGroup(),
        ) {
            val shownCount = count.takeUnless { sealed }
            LiveHeader(
                title = headerLabel,
                count = shownCount?.let { androidx.compose.ui.platform.LocalResources.current.channelCount(it) },
                query = searchQuery,
                onQueryChange = vm::setSearchQuery,
                sort = sortMode,
                fixedOrder = selectedKey.hasFixedOrder,
                onSort = vm::toggleSort,
                onGuide = onOpenGuide,
                toolFocus = toolFocus,
                onDown = { if (channels.itemCount > 0 || sealed) focusChannelList() },
                onStart = { column.focus(); Unit }.takeIf { lockedKey == null },
                onFocus = { toolsFocused = it; if (it) place = null },
                width = (this@BoxWithConstraints.maxWidth - start) / 1.mpx,
                modifier = Modifier.padding(start = StageFrame.RowInset),
            )
            val listModifier = Modifier.padding(top = StageFrame.BodyTop, bottom = StageFrame.BodyBottom).width(listWidth).fillMaxHeight()
            // The channels of the group before go softly, and those of the open one come, also when they come later than the page.
            ChangingList(listKey to (channels.itemCount == 0 || sealed)) {
            if (channels.itemCount == 0 || sealed) {
                // Not before the list is read: a group that is being opened is not empty.
                if (!nothingHere) RowsAreComing() else Box(listModifier.padding(start = StageFrame.RowInset, top = 24.mpx)) {
                    if (selectedKey == LiveKey.Favorites && searchQuery.isBlank() && !sealed) NoFavorites()
                    else tv.own.owntv.features.categorylock.CategoryEmptyState(
                        if (sealed) stringResource(R.string.content_category_locked_placeholder) else if (searchQuery.isNotBlank()) stringResource(R.string.content_no_channels_found, searchQuery.trim()) else stringResource(R.string.content_no_channels_here),
                        sealed = sealed, pinFocus = firstItemFocus,
                        onEnterPin = { selectedItem?.let { listPin.askedFromList(); lockVm.open(MediaType.LIVE, it.key) } },
                        onNavigateLeft = { column.focus(); Unit }.takeIf { lockedKey == null },
                    )
                }
            } else {
                // Scroll only as far as the focused row needs to be on screen, as Home does: the TV
                // default pins focus a third of the way down, so each ▼ moved the highlight a row
                // and then slid the whole list back under it.
                val trail = rememberFocusTrail(FocusTrail.SHORT) { effectiveListState.isScrollInProgress }
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides listScroll, LocalFocusTrail provides trail) {
                LazyColumn(
                    state = effectiveListState,
                    verticalArrangement = Arrangement.spacedBy(ChannelRowGap),
                    modifier = listModifier.focusTrail(trail).inTurns(
                        effectiveListState, first = ChannelRowHeight + ChannelRowGap, step = ChannelRowHeight + ChannelRowGap,
                        key = listKey, enabled = !restoreFocus && reveal == null,
                    ),
                ) {
                    items(
                        count = channels.itemCount,
                        key = channels.itemKey { it.id },
                        contentType = channels.itemContentType { "channel" },
                    ) { index ->
                        val channel = channels[index]
                        if (channel != null) {
                            // The channel under the cursor answers from the preview itself, so the row
                            // and the text beside it can never disagree.
                            val now by remember(channel.id) {
                                derivedStateOf {
                                    val known = nowProgrammes[channel.id]
                                    if (previewChannel?.id == channel.id) previewGuide?.now ?: known else known
                                }
                            }
                            val favorite by remember(channel.id) { derivedStateOf { channel.id in favoriteIds } }
                            val isTarget by remember(channel.id) {
                                derivedStateOf { targetChannelIdState.value == channel.id }
                            }
                            val parsed = remember(channel.name) { providerName(channel.name) }
                            fun details() { contextChannelId = channel.id; programmeDay = 0; programmeDetails = channel }
                            LiveChannelRow(
                                nowMs = rowClockMs,
                                channel = channel,
                                name = parsed,
                                now = now,
                                favorite = favorite,
                                showNumber = showChannelNumbers,
                                mark = playlistMarks[channel.sourceId],
                                modifier = Modifier.onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (e.key) {
                                        // The remote's Menu key opens the same menu as holding OK.
                                        Key.Menu -> { contextChannel = channel; contextChannelId = channel.id; true }
                                        // Info: this channel's Program details page.
                                        Key.Info -> { details(); true }
                                        // ▲/▼ step by row number, not by focus search: a held key outran the
                                        // lazy list at the edge or a page boundary and stopped.
                                        Key.DirectionDown -> (stepTarget ?: index).let { from -> from + 1 < channels.itemCount && run { stepTo(from + 1); true } }
                                        // Above the first row are the tools. A held key stops at that row.
                                        Key.DirectionUp -> {
                                            val from = stepTarget ?: index
                                            if (from > 0) stepTo(from - 1)
                                            else if (e.nativeKeyEvent.repeatCount == 0) runCatching { toolFocus.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                },
                                rowModifier = Modifier.gridFocusTarget(
                                    itemId = channel.id, index = index,
                                    contextId = contextChannelId, contextFocus = contextFocus,
                                    selectedId = if (isTarget) channel.id else null, selectedFocus = selFocus,
                                    firstItemFocus = firstItemFocus,
                                ).focusRequester(rowFocus(index)),
                                heartModifier = Modifier.focusRequester(heartFocus(index)),
                                onStart = { if (lockedKey == null) column.focus() },
                                // Past the heart are the channel's programmes.
                                onEnd = ::details,
                                onToggleFavorite = {
                                    multiviewToast.showFavourite(multiviewRes, shownChannelName(channel.name), added = channel.id !in favoriteIds)
                                    vm.toggleFavorite(channel)
                                },
                                onFocus = { part ->
                                    place = ListPlace(index, channel.id, part)
                                    vm.onChannelFocused(channel)
                                    if (rememberLive) perCategoryChannelIds[listKey] = channel.id
                                },
                                onClick = {
                                    when (okAction(previewOnOk, effectivePreview, paneChannel?.id, channel.id)) {
                                        OkAction.PREVIEW -> vm.playPreview(channel)
                                        OkAction.WATCH -> {
                                            vm.watchFullscreen(channel, channels.itemSnapshotList.items.filterNotNull())
                                            if (vm.playsInApp(channel)) onFullscreenFromList()
                                        }
                                    }
                                },
                                onLongClick = { contextChannel = channel; contextChannelId = channel.id },
                            )
                        // A row that is still being read keeps its room. Without it a jump far down the list ends on
                        // other rows as soon as the ones above get their height.
                        } else Spacer(Modifier.fillMaxWidth().height(ChannelRowHeight))
                    }
                }
                }
            }
            }
        }

        OwnScope {
            LiveHintLine(
                column, toolsFocused, place?.part ?: RowPart.CHANNEL, favorite = place?.id in favoriteIds,
                sealed = sealed,
                previews = place?.let { okAction(previewOnOk, effectivePreview, paneChannel?.id, it.id) } == OkAction.PREVIEW,
                groups = lockedKey == null, backToGroups = backToGroups, Modifier.padding(start = start),
            )
        }

        OwnScope {
            // With "OK previews first" the video stays on the channel OK chose while the text below follows the
            // highlight, so the picture then says which channel it is; before any OK, the highlight as before.
            val shown = previewChannel
            val videoChannel = if (previewOnOk) paneChannel ?: shown else shown
            InTurn(
                Modifier.padding(start = paneX, top = StageFrame.BodyTop, bottom = StageFrame.BodyBottom).width(364.mpx).fillMaxHeight(),
                enabled = !restoreFocus,
            ) {
                LiveStagePane(
                    channel = videoChannel,
                    channelName = videoChannel?.let { remember(it.name) { providerName(it.name).name } },
                    // The row knows what is on before the whole answer for this channel is in.
                    nowNext = previewGuide ?: shown?.let { nowProgrammes[it.id] }?.let { EpgNowNext(now = it, next = null) },
                    previewEngine = vm.previewEngine,
                    showVideo = effectivePreview && (!previewOnOk || paneChannel != null),
                    singleSessionBlocked = previewBlockedSingleSession,
                    showNumber = showChannelNumbers,
                    title = shown?.let { remember(it.name) { providerName(it.name).name } },
                    plate = videoChannel?.id != shown?.id,
                    descriptionLines = 9,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    programmeDetails?.let { ch ->
        val epgVm: tv.own.owntv.features.epg.EpgViewModel = koinViewModel()
        tv.own.owntv.features.epg.ProgrammeDayPage(
            vm = epgVm,
            channel = ch,
            showNumber = showChannelNumbers,
            focusStartMs = null,
            startDay = programmeDay,
            onWatch = { vm.watchFullscreen(ch, emptyList()); if (vm.playsInApp(ch)) onFullscreen() },
            onPlayFromStart = { p -> onPlayCatchup(ch, p) },
            onDismiss = { programmeDetails = null; scope.launch { restoreToContextRow() } },
        )
    }
    catchupChannel?.let { ch ->
        CatchupDialog(
            channelName = shownChannelName(ch.name),
            loadProgrammes = { vm.catchupProgrammes(ch) },
            onPick = { prog -> catchupChannel = null; catchupDetail = ch to prog },
            jumpOffsetsSec = remember(ch.id) { vm.catchupJumpOptions(ch) },
            jumpWindowSec = remember(ch.id) { vm.catchupWindowOf(ch) },
            onJump = { offset ->
                catchupChannel = null
                vm.playCatchupAt(ch, offset)
                // Always in the app, whatever plays live channels: the archive is OwnTV's own playback.
                onFullscreen()
            },
            onDismiss = { catchupChannel = null },
        )
    }

    // Same dialog the Guide shows for a programme, so both routes offer the identical choice:
    // replay from the start, tune the channel live, favourite it, or back out.
    catchupDetail?.let { (ch, prog) ->
        tv.own.owntv.features.epg.ProgrammeDetailDialog(
            channelName = shownChannelName(ch.name),
            programme = prog,
            loadDescription = { vm.programmeDescription(it) },
            canCatchup = true, // only reachable from the catch-up picker, which already gated on this
            isFavorite = favoriteIds.contains(ch.id),
            onToggleFavorite = { vm.toggleFavorite(ch) },
            onWatch = { catchupDetail = null; vm.watchFullscreen(ch, emptyList()); if (vm.playsInApp(ch)) onFullscreen() },
            onPlayCatchup = { catchupDetail = null; onPlayCatchup(ch, prog) },
            onDismiss = { catchupDetail = null },
            compact = true,
        )
    }

    renaming?.let { ch ->
        TextInputDialog(
            title = stringResource(R.string.content_rename_channel),
            initial = ch.name,
            hint = stringResource(R.string.content_rename_hint),
            onConfirm = { vm.renameChannel(ch, it.takeIf { t -> t.isNotBlank() }); renaming = null },
            onDismiss = { renaming = null },
        )
    }

    matchingEpg?.let { ch ->
        EpgMatchDialog(
            channelName = shownChannelName(ch.name),
            currentMatch = vm.currentEpgMatch(ch),
            loadChannels = { q -> vm.availableEpgChannels(ch.name, q) },
            onPick = { epgId -> vm.setEpgMatch(ch, epgId); matchingEpg = null },
            onClear = { vm.setEpgMatch(ch, null); matchingEpg = null },
            onDismiss = { matchingEpg = null },
        )
    }

    offsettingEpg?.let { ch ->
        EpgOffsetDialog(
            channelName = shownChannelName(ch.name),
            currentMinutes = vm.currentEpgShift(ch),
            globalMinutes = vm.globalEpgShift(),
            onSet = { vm.setEpgShift(ch, it) },
            onDismiss = { offsettingEpg = null },
        )
    }

    // Long-press a channel → quick actions.
    contextChannel?.let { ch ->
        // Names the entry: Archive with a guide, the upstream "Catch-up" label without one.
        val menuHasGuide by produceState(false, ch.id) { value = vm.hasGuideData(ch) }
        ChannelContextMenu(
            channel = ch,
            showNumber = showChannelNumbers,
            title = ch.name,
            subtitle = listOfNotNull(headerLabel, vm.sourceNameOf(ch.sourceId)).joinToString(" · "),
            isFavorite = favoriteIds.contains(ch.id),
            epgMatchManual = vm.currentEpgMatch(ch) != null,
            epgShiftMinutes = vm.currentEpgShift(ch),
            // A channel that only stays in Favorites until the list is left has no place there to move.
            canMove = selectedKey is LiveKey.Folder || selectedKey is LiveKey.Custom || (selectedKey == LiveKey.Favorites && ch.id in favoriteIds),
            isHistory = selectedKey == LiveKey.History,
            onToggleFavorite = {
                multiviewToast.showFavourite(multiviewRes, shownChannelName(ch.name), added = ch.id !in favoriteIds)
                vm.toggleFavorite(ch)
                contextChannel = null
            },
            onRename = { renaming = ch; contextChannel = null },
            onHide = { vm.hideChannel(ch); contextChannel = null },
            onMatchEpg = { matchingEpg = ch; contextChannel = null },
            onEpgOffset = { offsettingEpg = ch; contextChannel = null },
            // Asked at the press, so a channel matched since the menu opened gets the Archive page.
            onCatchup = {
                contextChannel = null
                scope.launch { if (vm.hasGuideData(ch)) { programmeDay = -1; programmeDetails = ch } else catchupChannel = ch }
            },
            hasGuide = menuHasGuide,
            isRecording = ch.id in recordingChannelIds,
            onRecord = { if (ch.id in recordingChannelIds) vm.stopRecordingOn(ch) else vm.recordNow(ch); contextChannel = null },
            onScheduleRecord = { schedulingChannel = ch; contextChannel = null },
            onDetails = { programmeDay = 0; programmeDetails = ch; contextChannel = null },
            onPlayExternal = { vm.playExternal(ch); contextChannel = null },
            // Only offered once Multiview is switched on. Adding is silent apart from the toast: the
            // grid opens when the user plays a channel, which is the gesture that says "now".
            onAddToMultiview = if (multiviewEnabled) {
                {
                    vm.addToMultiview(ch, multiviewTiles)
                    multiviewToast.show(
                        multiviewRes.getString(
                            R.string.multiview_added,
                            vm.multiviewSelection.value.size,
                            multiviewTiles,
                        ),
                    )
                    contextChannel = null
                }
            } else {
                null
            },
            onMove = { contextChannel = null; enteringMoveMode = true; vm.enterMoveMode(ch, selectedKey) },
            onMoveToCategory = {
                moveOriginKey = when (val k = selectedKey) {
                    is LiveKey.Folder -> vm.folderKey(k.id)
                    is LiveKey.Custom -> k.id
                    LiveKey.Favorites -> ContentOrderEntity.FAV_CONTEXT
                    else -> null
                }
                moveOriginName = railItems.firstOrNull { it.key == selectedKey }?.title
                moveItem = ch
                contextChannel = null
            },
            onRemoveFromHistory = { vm.removeFromHistory(ch.id); contextChannel = null },
            onRemoveFromCategory = (selectedKey as? LiveKey.Custom)?.takeIf { vm.canRemoveFromCategory(ch, it) }?.let { k -> { vm.removeFromCustomCategory(ch, k); contextChannel = null } },
            onDismiss = { contextChannel = null },
        )
    }

    schedulingChannel?.let { ch ->
        val scheduledDay = rememberBestDateFormatter("EEEMMMd")
        val scheduledTime = rememberSystemTimeFormatter()
        ScheduleRecordingDialog(
            channelName = shownChannelName(ch.name),
            clashesFor = { start, stop -> vm.recordingClashes(ch, start, stop) },
            onSchedule = { start, stop ->
                schedulingChannel = null
                vm.scheduleRecording(ch, start, stop) { at ->
                    multiviewToast.show(multiviewRes.getString(R.string.recording_scheduled_for, scheduledDay(at) + " " + scheduledTime(at)))
                }
            },
            onDismiss = { schedulingChannel = null },
        )
    }

    tv.own.owntv.ui.components.InAppToast(multiviewToast)

    // Move to… a combined category, incl. the "＋ New category…" name prompt.
    val moveTargets by vm.moveTargets.collectAsStateWithLifecycle()
    if (creatingCategory) {
        TextInputDialog(
            title = stringResource(R.string.settings_customize_new_category_title),
            hint = stringResource(R.string.settings_customize_new_category_description),
            confirmLabel = stringResource(R.string.common_create),
            allowBlank = false,
            onConfirm = { vm.createCustomCategory(it); creatingCategory = false },
            onDismiss = { creatingCategory = false },
        )
    } else {
        moveItem?.let { ch ->
            val originKey = moveOriginKey
            if (originKey != null) {
                MoveToCategoryDialog(
                    moveTargets = moveTargets.filterNot { it.id == originKey },
                    originName = moveOriginName ?: stringResource(R.string.settings_customize_this_category),
                    onNewCategory = { creatingCategory = true },
                    onMove = { targetId, keepInOrigin ->
                        vm.moveToCategory(CustomizeKeys.channel(ch), ch.id, originKey, targetId, keepInOrigin)
                        moveItem = null
                    },
                    onDismiss = { moveItem = null },
                )
            }
        }
    }

    // Move mode overlay — intercepts D-pad Up/Down/OK/Back while reordering.
    moveState?.let { ms ->
        MoveOrderOverlay(
            title = stringResource(R.string.content_reorder_channel),
            itemNames = ms.items.map { it.name },
            activeIndex = ms.activeIndex,
            onMove = vm::move,
            onCommit = vm::commitMove,
            onCancel = vm::cancelMove,
        )
    }

    // Category Move mode overlay — intercepts D-pad Up/Down/OK/Back while reordering.
    categoryMoveState?.let { ms ->
        MoveOrderOverlay(
            title = stringResource(R.string.content_move),
            itemNames = ms.items,
            activeIndex = ms.activeIndex,
            onMove = vm::moveCategory,
            onCommit = vm::commitCategoryMove,
            onCancel = vm::cancelCategoryMove,
        )
    }

    // Gone in the same frame the move list opens, so two popups never hold focus at once.
    LaunchedEffect(categoryMoveState != null) { if (categoryMoveState != null) contextCategory = null }
    contextCategory?.takeIf { categoryMoveState == null }?.let { item ->
        RailCategoryMenu(
            item, ProviderTags.parse(item.displayLabel()).name, vm::categoryRestorePlan,
            onHide = vm::hideCategory, onMove = vm::enterCategoryMoveMode, onRestore = vm::restoreCategory,
            onToggleLock = { lockVm.toggleLock(MediaType.LIVE, it) },
            onSealedAction = { key, action -> lockVm.open(MediaType.LIVE, key, action) },
            linkTargets = moveTargets, onNewCategory = vm::createCustomCategory, onLinkFolder = vm::linkFolder,
            onToggleFavourite = vm::toggleFavouriteGroup, toast = multiviewToast,
            onClose = { contextCategory = null },
        )
    }
    tv.own.owntv.features.categorylock.CategoryLockPrompts(
        MediaType.LIVE,
        onAction = { key, action -> action.run(key, vm::hideCategory, vm::enterCategoryMoveMode, vm::restoreCategory) },
    ) { key, opened ->
        val entering = enterAfterPin == key
        enterAfterPin = null
        if (listPin.takeClose(opened)) return@CategoryLockPrompts
        column.release()
        // The group the PIN was asked for on the way in: on to its channels once they are loaded.
        if (opened && entering) listPin.openedFromCategories()
    }
}

/** A place in the channel list: the row, its channel, and whether the focus is on the channel or on its heart. */
private data class ListPlace(val index: Int, val id: Long, val part: RowPart)

/** How long a row may take to be read before a move to it is given up. */
private const val PAGE_WAIT_MS = 5_000L

/** The keys of whatever has the focus. Apart from the screen, because the ones of the column change with every row. */
@Composable
private fun BoxScope.LiveHintLine(
    column: GroupColumnState,
    onTools: Boolean,
    part: RowPart,
    favorite: Boolean,
    /** The open group is locked, so the only thing in the list is its Enter PIN button. */
    sealed: Boolean,
    /** OK on the channel in focus starts its preview first. */
    previews: Boolean,
    groups: Boolean,
    /** Back goes to the groups as well, not to where the list was opened from. */
    backToGroups: Boolean,
    modifier: Modifier,
) {
    val toGroups = stringResource(R.string.content_live_groups).takeIf { groups }
    val hints = when {
        column.hasFocus -> groupColumnHints(column)
        onTools -> listOfNotNull(
            stringResource(R.string.common_ok) to stringResource(R.string.content_key_select),
            toGroups?.takeIf { backToGroups }?.let { stringResource(R.string.common_back) to it },
        )
        sealed -> listOfNotNull(
            stringResource(R.string.common_ok) to stringResource(R.string.settings_customize_enter_pin),
            toGroups?.let { HorizontalDirection.START.arrow(androidx.compose.ui.platform.LocalLayoutDirection.current) to it },
        )
        else -> channelRowHints(
            part, favorite,
            start = toGroups,
            end = stringResource(R.string.content_key_programmes),
            back = stringResource(R.string.live_key_to_channel),
            hold = stringResource(R.string.live_key_menu),
            okOnChannel = if (previews) stringResource(R.string.guide_key_preview) else null,
        )
    }
    StageHintLine(hints, modifier)
}

/**
 * ☰ Channel options: the Stage options menu, 540 wide over the stage, above the scrim. Header
 * = the logo plate, "256 · Sky Cinema Premieren" and "category · playlist"; the actions in the groups
 * WATCH · CHANNEL · GUIDE DATA · ORGANISE with their values (Catch-up "7 days", Match EPG "Auto",
 * EPG time offset "Global"). The order and visibility are the user's (Settings › Long-press menus ›
 * Live TV); in the shipped order a group label is drawn wherever the group changes, in the user's own
 * order there are none.
 */
@Composable
private fun ChannelContextMenu(
    channel: ChannelEntity,
    showNumber: Boolean,
    title: String,
    subtitle: String?,
    isFavorite: Boolean,
    canMove: Boolean,
    isHistory: Boolean,
    epgMatchManual: Boolean,
    epgShiftMinutes: Int?,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onHide: () -> Unit,
    onMatchEpg: () -> Unit,
    onEpgOffset: () -> Unit,
    onCatchup: () -> Unit,
    // Whether the catch-up entry opens the Archive page; without a guide it opens "Go back to…".
    hasGuide: Boolean,
    // A recording of this channel is running: Record becomes Stop recording.
    isRecording: Boolean,
    onRecord: () -> Unit,
    onScheduleRecord: () -> Unit,
    onPlayExternal: () -> Unit,
    // Null unless Multiview is switched on: keep this channel for the grid.
    onAddToMultiview: (() -> Unit)?,
    onMove: () -> Unit,
    // "Move to category…": send this channel into a user's combined category.
    onMoveToCategory: () -> Unit,
    onRemoveFromHistory: () -> Unit,
    // Only inside a custom category: take the channel out of that category alone.
    onRemoveFromCategory: (() -> Unit)?,
    // This channel's Program details page (a TV-only action in core's catalogue).
    onDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    androidx.activity.compose.BackHandler { onDismiss() }
    val catchupValue = channel.catchupDays.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_epg_guide_days_value, it, it) }
    val matchValue = if (epgMatchManual) stringResource(R.string.settings_manual) else stringResource(R.string.settings_auto)
    val offsetValue = epgShiftMinutes?.let { liveEpgShiftLabel(it) } ?: stringResource(R.string.content_epg_offset_global_short)
    // Group ids = the four groups, in their order.
    val watch = 0; val chan = 1; val guide = 2; val organise = 3; val details = 4
    val actions = buildList {
        add(MenuAction("programme_details", stringResource(R.string.content_programme_details), OwnTVIcon.INFO, group = details, onClick = onDetails))
        if (channel.catchup) add(MenuAction("catchup", stringResource(if (hasGuide) R.string.content_channel_archive else R.string.content_catchup), OwnTVIcon.REWIND, group = watch, onClick = onCatchup))
        // Record this channel from now. The guide's Record needs a programme, so a channel
        // the provider publishes no guide for can only be recorded from here. While it records, the
        // same row stops it — pressing Record again would start a second copy on another connection.
        add(MenuAction("record", stringResource(if (isRecording) R.string.recording_stop else R.string.recording_record), OwnTVIcon.REC, group = watch, onClick = onRecord))
        add(MenuAction("schedule_record", stringResource(R.string.recording_schedule), OwnTVIcon.CLOCK, group = watch, onClick = onScheduleRecord))
        if (onAddToMultiview != null) {
            add(MenuAction("add_to_multiview", stringResource(R.string.multiview_add_to), OwnTVIcon.MULTIVIEW, group = watch, onClick = onAddToMultiview))
        }
        // Always offered, regardless of the Live TV external-player default — this is the per-channel
        // escape hatch for a stream neither in-app engine can open (same as Movies/Series/Downloads).
        add(MenuAction("play_external", stringResource(R.string.content_play_external_short), OwnTVIcon.EXTERNAL, group = watch, onClick = onPlayExternal))
        add(MenuAction(FAVOURITE_ACTION, if (isFavorite) stringResource(R.string.content_remove_favourite) else stringResource(R.string.content_add_favourite), OwnTVIcon.FAVORITE, group = chan, onClick = onToggleFavorite))
        add(MenuAction("rename", stringResource(R.string.content_rename), OwnTVIcon.PENCIL, group = chan, onClick = onRename))
        add(MenuAction("hide", stringResource(R.string.content_hide_channel), OwnTVIcon.EYE_OFF, group = chan, onClick = onHide))
        if (isHistory) add(MenuAction("remove_history", stringResource(R.string.content_remove_history), OwnTVIcon.HISTORY, group = chan, onClick = onRemoveFromHistory))
        add(MenuAction("match_epg", stringResource(R.string.content_match_epg), OwnTVIcon.EPG, group = guide, onClick = onMatchEpg))
        add(MenuAction("epg_offset", stringResource(R.string.content_epg_time_offset), OwnTVIcon.CLOCK, group = guide, onClick = onEpgOffset))
        if (canMove) {
            add(MenuAction("move", stringResource(R.string.content_move), OwnTVIcon.MOVE, group = organise, onClick = onMove))
            add(MenuAction("move_to_category", stringResource(R.string.content_move_to_category), OwnTVIcon.FOLDER, group = organise, onClick = onMoveToCategory))
        }
        if (onRemoveFromCategory != null) {
            add(MenuAction("remove_from_category", stringResource(R.string.content_remove_from_category), OwnTVIcon.CLOSE, group = organise, onClick = onRemoveFromCategory))
        }
    }
    val values = mapOf("catchup" to catchupValue, "match_epg" to matchValue, "epg_offset" to offsetValue)
    val groupLabels = listOf(
        stringResource(R.string.content_menu_group_watch),
        stringResource(R.string.content_menu_group_channel),
        stringResource(R.string.content_menu_group_guide_data),
        stringResource(R.string.content_menu_group_organise),
        stringResource(R.string.content_menu_group_details),
    ).map { it.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale) }
    tv.own.owntv.ui.components.OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true) {
        BoxWithConstraints(
            Modifier.fillMaxSize().stageWash().longPressMenuGuard(),
        ) {
            val w = maxWidth
            tv.own.owntv.ui.stage.StageMenu(
                Modifier
                    .padding(start = w * (930f / 1920f), top = 118.mpx, bottom = 24.mpx)
                    .width(540.mpx)
                    .verticalScroll(rememberScrollState())
                    .trapAllFocusExit()
                    .focusGroup(),
            ) {
                tv.own.owntv.ui.stage.StageMenuHeader(
                    title = listOfNotNull(channel.number?.takeIf { showNumber }?.toString(), ProviderTags.parse(channel.name).name).joinToString(" · "),
                    subtitle = subtitle,
                    leading = {
                        LivePlate(channel.displayLogoUrl, 70.mpx, 50.mpx, name = channel.name)
                    },
                )
                val menu = arranged(ContentMenu.LIVE, actions).favouriteFirst()
                // The favourite has the focus wherever the user put it; hidden, the first item has.
                val focused = menu.actions.indexOfFirst { it.key == FAVOURITE_ACTION }.coerceAtLeast(0)
                var previousGroup: Int? = null
                menu.actions.forEachIndexed { index, action ->
                    if (menu.headings && action.key != FAVOURITE_ACTION) {
                        if (action.group != previousGroup) tv.own.owntv.ui.stage.StageGroupLabel(groupLabels[action.group])
                        previousGroup = action.group
                    }
                    tv.own.owntv.ui.stage.StageMenuItem(
                        text = action.label,
                        icon = action.icon,
                        iconFilled = action.icon == OwnTVIcon.REC || (action.key == FAVOURITE_ACTION && isFavorite),
                        value = values[action.key],
                        onClick = action.onClick,
                        modifier = if (index == focused) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun formatCatchupTime(
    startMs: Long,
    stopMs: Long,
    formatTime: (Long) -> String,
): String {
    val formatDay = rememberBestDateFormatter("EEE")
    val day = formatDay(startMs)
    return stringResource(R.string.content_live_day_time_range, day, formatTime(startMs), formatTime(stopMs))
}

/** Live TV catch-up: pick a recent (already-aired) programme on a catch-up channel to replay from start. */
@Composable
private fun CatchupDialog(
    channelName: String,
    loadProgrammes: suspend () -> List<tv.own.owntv.core.database.entity.EpgProgrammeEntity>,
    onPick: (tv.own.owntv.core.database.entity.EpgProgrammeEntity) -> Unit,
    // Fallback for a channel with an archive but no guide: there are no programmes to name, but the
    // archive is still there, so offer times instead of a dead-end "go match your EPG" message.
    jumpOffsetsSec: List<Int>,
    jumpWindowSec: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val formatTime = rememberSystemTimeFormatter()
    val settingsVm: SettingsViewModel = koinViewModel()
    val chNavEnabled by settingsVm.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by settingsVm.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by settingsVm.chNavDownSkip.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val list by androidx.compose.runtime.produceState<List<tv.own.owntv.core.database.entity.EpgProgrammeEntity>?>(initialValue = null) {
        value = runCatching { loadProgrammes() }.getOrDefault(emptyList())
    }
    // "Choose exact time…" opens on top of this dialog, same as the player's route into it.
    var manualTime by remember { mutableStateOf(false) }
    if (manualTime) {
        CatchupManualTimeDialog(
            windowSec = jumpWindowSec,
            onPick = { manualTime = false; onJump(it) },
            onDismiss = { manualTime = false },
        )
    }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(list) {
        // Still loading, or nothing focusable at all (no programmes AND no archive to jump into).
        if (list == null || (list!!.isEmpty() && jumpOffsetsSec.isEmpty())) return@LaunchedEffect
        kotlinx.coroutines.delay(60); runCatching { firstFocus.requestFocus() }
    }
    val noGuide = list?.isEmpty() == true && jumpOffsetsSec.isNotEmpty()
    // A Stage popup: its own window, so nothing behind can take focus (as EpgMatchDialog / the menus).
    tv.own.owntv.ui.stage.StagePopup(
        onDismiss = onDismiss,
        title = stringResource(R.string.content_catchup_title, channelName),
        body = stringResource(if (noGuide) R.string.content_catchup_jump_prompt else R.string.content_catchup_prompt),
        eyebrow = null,
        scroll = false,
        buttons = { tv.own.owntv.ui.stage.StageButton(stringResource(R.string.content_close), onClick = onDismiss, height = 56.mpx, textSize = 22) },
    ) {
        when (val progs = list) {
            null -> Box(Modifier.fillMaxWidth().height(100.mpx), contentAlignment = Alignment.Center) { OwnTVSpinner(sizeDp = 28) }
            else -> if (progs.isEmpty()) {
                // No guide for this channel. The archive still exists, so offer times to jump to; only
                // fall back to the "match your EPG" note when there is no archive window either.
                if (jumpOffsetsSec.isNotEmpty()) {
                    CatchupJumpRows(
                        offsetsSec = jumpOffsetsSec,
                        firstFocus = firstFocus,
                        onPick = onJump,
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        onChooseExact = { manualTime = true },
                    )
                } else {
                    Text(stringResource(R.string.content_catchup_empty), style = tv.own.owntv.ui.theme.stageText(24, 500), color = tv.own.owntv.ui.theme.StageColors.Muted)
                }
            } else {
                // CH+ / CH− page the list as they do every other list: the row jumped to takes over
                // [firstFocus], so the focus request lands on it.
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                var targetIndex by remember(progs) { androidx.compose.runtime.mutableIntStateOf(0) }
                var focusedIndex by remember(progs) { androidx.compose.runtime.mutableIntStateOf(0) }
                var listFocused by remember { mutableStateOf(false) }
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f, fill = false)
                        .onFocusChanged { listFocused = it.hasFocus }
                        .chNavPaging(
                            enabled = chNavEnabled,
                            upSkip = chNavUpSkip,
                            downSkip = chNavDownSkip,
                            isFocused = { listFocused },
                            lastIndex = { progs.lastIndex },
                            currentTargetIndex = { focusedIndex },
                            onJumpToIndex = { idx ->
                                targetIndex = idx
                                scope.jumpLazyListTo(listState, idx) { firstFocus.requestFocus() }
                            },
                        ),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(2.mpx),
                ) {
                    itemsIndexed(progs, key = { _, p -> p.id }) { index, p ->
                        tv.own.owntv.ui.stage.StagePopupOption(
                            title = p.title, subtitle = formatCatchupTime(p.startMs, p.stopMs, formatTime), onClick = { onPick(p) },
                            modifier = Modifier
                                .onFocusChanged { if (it.isFocused) focusedIndex = index }
                                .then(if (index == targetIndex) Modifier.focusRequester(firstFocus) else Modifier),
                            leading = { tv.own.owntv.ui.stage.StagePopupIcon(tv.own.owntv.ui.components.OwnTVIcon.CATCHUP) },
                        )
                    }
                }
            }
        }
    }
}

/** Manual EPG matching: pick which guide channel this channel uses (search across all EPG feeds).
 *  Shared with the Guide screen (long-press a channel → Match EPG). */
@Composable
internal fun EpgMatchDialog(
    channelName: String,
    currentMatch: String?,
    loadChannels: suspend (String) -> List<tv.own.owntv.core.epg.GuideCandidate>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val epgMatchLayoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    var query by remember { mutableStateOf("") }
    val results by androidx.compose.runtime.produceState<List<tv.own.owntv.core.epg.GuideCandidate>?>(initialValue = null, query) {
        kotlinx.coroutines.delay(250)
        value = runCatching { loadChannels(query) }.getOrDefault(emptyList())
    }
    androidx.activity.compose.BackHandler { onDismiss() }

    // Pull focus into the dialog once the list first arrives (first result, else the search bar).
    // One-shot, so later search-driven reloads don't steal focus from the field while typing.
    val firstItemFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    // The buttons sit below a list of up to a few hundred guide channels, so ▶ on any row jumps to them:
    // walking the whole list down was the only other way to reach Clear match.
    val buttonsFocus = remember { FocusRequester() }
    var didInitialFocus by remember { mutableStateOf(false) }
    LaunchedEffect(results) {
        if (didInitialFocus || results == null) return@LaunchedEffect
        didInitialFocus = true
        kotlinx.coroutines.delay(60)
        if (results!!.isNotEmpty()) runCatching { firstItemFocus.requestFocus() }
        else runCatching { searchFocus.requestFocus() }
    }

    // The Stage picker: a menu panel over the scrim, focus trapped inside, the list capped so Close stays reachable.
    tv.own.owntv.ui.components.OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true) {
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().stageWash(),
            contentAlignment = Alignment.Center,
        ) {
            tv.own.owntv.ui.stage.StageMenu(Modifier.width(640.mpx).trapAllFocusExit().focusGroup()) {
                tv.own.owntv.ui.stage.StageMenuHeader(
                    title = stringResource(R.string.content_match_epg),
                    subtitle = if (currentMatch != null) {
                        stringResource(R.string.content_epg_match_prompt_current, channelName, currentMatch)
                    } else {
                        stringResource(R.string.content_epg_match_prompt, channelName)
                    },
                )
                tv.own.owntv.ui.stage.StageSearchField(
                    query = query, onQueryChange = { query = it },
                    placeholder = stringResource(R.string.content_search_guide_channels).trimEnd('…'),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.mpx),
                    fieldModifier = Modifier.focusRequester(searchFocus),
                )
                Spacer(Modifier.height(12.mpx))
                val list = results
                when {
                    list == null -> androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(120.mpx), contentAlignment = Alignment.Center) { OwnTVSpinner(sizeDp = 24) }
                    list.isEmpty() -> Text(
                        if (query.isBlank()) stringResource(R.string.content_no_epg_data) else stringResource(R.string.content_no_guide_channels, query),
                        style = tv.own.owntv.ui.theme.stageText(24, 500), color = tv.own.owntv.ui.theme.StageColors.Muted,
                        modifier = Modifier.padding(horizontal = 14.mpx, vertical = 12.mpx),
                    )
                    else -> LazyColumn(
                        Modifier.fillMaxWidth().height(400.mpx).onPreviewKeyEvent { e ->
                            if (e.key.horizontalDirection(epgMatchLayoutDirection) == HorizontalDirection.END) {
                                if (e.type == KeyEventType.KeyDown) runCatching { buttonsFocus.requestFocus() }
                                true
                            } else {
                                false
                            }
                        },
                    ) {
                        items(list, key = { it.epgChannelId }) { epg ->
                            tv.own.owntv.ui.stage.StageMenuItem(
                                text = epg.displayName ?: epg.epgChannelId,
                                value = epg.epgChannelId.takeIf { epg.displayName != null },
                                checked = epg.epgChannelId == currentMatch,
                                onClick = { onPick(epg.epgChannelId) },
                                modifier = if (epg == list.first()) Modifier.focusRequester(firstItemFocus) else Modifier,
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.mpx),
                    horizontalArrangement = Arrangement.spacedBy(12.mpx, Alignment.End),
                ) {
                    if (currentMatch != null) {
                        tv.own.owntv.ui.stage.StageButton(stringResource(R.string.content_clear_match), onClick = onClear, height = 56.mpx, textSize = 22, modifier = Modifier.focusRequester(buttonsFocus))
                    }
                    tv.own.owntv.ui.stage.StageButton(
                        stringResource(R.string.content_close), onClick = onDismiss, height = 56.mpx, textSize = 22, tinted = true,
                        modifier = if (currentMatch == null) Modifier.focusRequester(buttonsFocus) else Modifier,
                    )
                }
            }
        }
    }
}

/**
 * Per-channel EPG time offset. Providers often hang both the East and the West stream of a network
 * off ONE guide, so one of them runs hours out; this moves that channel's guide only. Shared with the
 * Guide screen (long-press a channel → EPG offset). The change is written on "Done", so stepping
 * through a few hours is a single edit.
 */
@Composable
internal fun EpgOffsetDialog(
    channelName: String,
    currentMinutes: Int?,
    globalMinutes: Int,
    onSet: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    var minutes by remember { mutableIntStateOf(currentMinutes ?: globalMinutes) }
    val valueFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { valueFocus.requestFocus() } }
    tv.own.owntv.ui.stage.StagePopup(
        onDismiss = onDismiss,
        title = stringResource(R.string.content_epg_time_offset),
        body = stringResource(R.string.content_epg_offset_channel_description, channelName),
        eyebrow = null,
        // Wide enough for the three buttons in the longer languages.
        width = 880.mpx,
        buttons = {
            if (currentMinutes != null) tv.own.owntv.ui.stage.StageButton(stringResource(R.string.content_epg_offset_use_global), onClick = { onSet(null); onDismiss() }, height = 56.mpx, textSize = 22)
            tv.own.owntv.ui.stage.StageButton(stringResource(R.string.common_cancel), onClick = onDismiss, height = 56.mpx, textSize = 22)
            tv.own.owntv.ui.stage.StageButton(stringResource(R.string.common_done), onClick = { onSet(minutes); onDismiss() }, height = 56.mpx, textSize = 22, tinted = true)
        },
    ) {
        // ◀ ▶ shift by half an hour, -12 h … +14 h; Done keeps it.
        tv.own.owntv.ui.stage.StageSurface(
            onClick = { onSet(minutes); onDismiss() },
            radius = 18.mpx,
            focusStyle = tv.own.owntv.ui.stage.StageFocus.FX,
            modifier = Modifier.fillMaxWidth().height(84.mpx).focusRequester(valueFocus).onPreviewKeyEvent { e ->
                val d = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                if (d != 0 && e.type == KeyEventType.KeyDown) minutes = (minutes + d * 30).coerceIn(-12 * 60, 14 * 60)
                d != 0
            },
            contentAlignment = Alignment.Center,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.mpx), verticalAlignment = Alignment.CenterVertically) {
                tv.own.owntv.ui.components.OwnTVIcon(tv.own.owntv.ui.components.OwnTVIcon.CHEVRON, tv.own.owntv.ui.theme.StageColors.Muted, Modifier.size(26.mpx).graphicsLayer { rotationZ = 180f })
                Text(liveEpgShiftLabel(minutes), style = tv.own.owntv.ui.theme.stageText(36, 800), color = tv.own.owntv.ui.theme.stageAccent.accent, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
                tv.own.owntv.ui.components.OwnTVIcon(tv.own.owntv.ui.components.OwnTVIcon.CHEVRON, tv.own.owntv.ui.theme.StageColors.Muted, Modifier.size(26.mpx))
            }
        }
        Text(
            stringResource(if (currentMinutes == null) R.string.content_epg_offset_following_global else R.string.content_epg_offset_channel_only, liveEpgShiftLabel(globalMinutes)),
            style = tv.own.owntv.ui.theme.stageText(22, 500), color = tv.own.owntv.ui.theme.StageColors.Muted, modifier = Modifier.padding(top = 12.mpx),
        )
    }
}

/** Remind me's value: "5 min before", or "At the start" when the reminder comes at the start. */
@Composable
internal fun reminderLeadText(minutes: Int): String =
    if (minutes == 0) stringResource(R.string.settings_reminder_at_start)
    else stringResource(R.string.content_remind_before, stringResource(R.string.player_duration_minutes, minutes))

@Composable
internal fun liveEpgShiftLabel(minutes: Int): String {
    if (minutes == 0) return stringResource(R.string.common_off)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: java.util.Locale.US
    val number = java.text.NumberFormat.getIntegerInstance(locale)
    val sign = if (minutes < 0) "−" else "+"
    val absolute = kotlin.math.abs(minutes)
    val hours = absolute / 60
    val remainder = absolute % 60
    return when {
        hours == 0 -> stringResource(R.string.content_epg_shift_minutes, sign, number.format(remainder))
        remainder == 0 -> stringResource(R.string.content_epg_shift_hours, sign, number.format(hours))
        else -> stringResource(
            R.string.content_epg_shift_hours_minutes,
            sign,
            number.format(hours),
            number.format(remainder),
        )
    }
}
