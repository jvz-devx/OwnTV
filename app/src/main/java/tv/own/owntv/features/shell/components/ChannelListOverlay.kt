package tv.own.owntv.features.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.epg.EpgViewModel
import tv.own.owntv.features.epg.ProgrammeDayPage
import tv.own.owntv.features.home.relativeLastWatchedLabel
import tv.own.owntv.features.live.ChannelRowGap
import tv.own.owntv.features.live.ChannelRowWidth
import tv.own.owntv.features.live.LiveChannelRow
import tv.own.owntv.features.live.RowPart
import tv.own.owntv.features.live.channelCount
import tv.own.owntv.features.live.channelRowHints
import tv.own.owntv.features.live.edgeScrollSpec
import tv.own.owntv.features.live.rememberMinuteClock
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.ui.components.OwnScope
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.jumpLazyListTo
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** The panel is as wide as the channel rows with this much beside them. */
private val PanelSide = 16.mpx
internal val ChannelPanelWidth = ChannelRowWidth + PanelSide * 2

/**
 * Lets a channel list open one channel's guide, the Program details page, over itself. "Watch" there is the
 * list's own OK on that channel; [onPlayFromStart] is the shell's one route for a programme from its start.
 */
class ChannelListGuide(
    val vm: EpgViewModel,
    /** For a channel that can go back: Watch back, in the place of the list. */
    val onWatchback: (ChannelEntity) -> Unit,
    val onPlayFromStart: (ChannelEntity, EpgProgrammeEntity) -> Unit,
)

/**
 * A channel list over the playing video, with the rows of Live TV on a solid panel at the side of the screen.
 *
 * The player has two of them: the channels of the playing group at the start, and the recently watched ones at
 * the end ([alignEnd], with [watchedAt] set). OK switches to a channel and Back closes the list. The heart is
 * one press towards the end of a row. Past the row and past the heart lie the groups ([onOpenCategories]), the
 * programmes of the channel ([guide]), or the way out of the list, whichever the list has on that side.
 *
 * The playing channel is focused first. In the recently watched list that is the newest row, so the focus
 * starts on the row after it and OK there really changes channel. The remote's paging keys page through it as
 * in Live TV. A favorite that is taken off stays in the list, because the list is a copy made when it opened.
 */
@Composable
fun ChannelListOverlay(
    channels: List<ChannelEntity>,
    currentId: Long?,
    onSelect: (ChannelEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    nowProgrammes: Map<Long, XtEpgEntry> = emptyMap(),
    favoriteIds: Set<Long> = emptySet(),
    playlistMarks: Map<Long, PlaylistMark> = emptyMap(),
    title: String? = null,
    /** How many channels the group has, where [channels] is only a part of them. */
    total: Int? = null,
    alignEnd: Boolean = false,
    showNumbers: Boolean = true,
    /** Recently watched only: channel id → when it was last watched, shown at the row's end. */
    watchedAt: Map<Long, Long>? = null,
    onOpenCategories: (() -> Unit)? = null,
    onMinute: (List<ChannelEntity>) -> Unit = {},
    onNearRows: ((List<ChannelEntity>) -> Unit)? = null,
    guide: ChannelListGuide? = null,
    onToggleFavorite: ((ChannelEntity) -> Unit)? = null,
) {
    val history = watchedAt != null
    val currentIndex = remember(channels, currentId, history) {
        val playing = channels.indexOfFirst { it.id == currentId }
        if (history && playing == 0 && channels.size > 1) 1 else playing.coerceAtLeast(0)
    }
    BackHandler { onDismiss() }
    // A list that comes from the groups opens where they were, whatever side was asked for.
    val atEnd = alignEnd && onOpenCategories == null
    Box(modifier.fillMaxSize()) {
        ChannelListPanel(
            channels = channels,
            currentId = currentId,
            entryIndex = currentIndex,
            onSelect = onSelect,
            nowProgrammes = nowProgrammes,
            favoriteIds = favoriteIds,
            playlistMarks = playlistMarks,
            title = title,
            total = total,
            showNumbers = showNumbers,
            watchedAt = watchedAt,
            onMinute = onMinute,
            onNearRows = onNearRows,
            guide = guide,
            onToggleFavorite = onToggleFavorite,
            outward = if (atEnd) HorizontalDirection.END else HorizontalDirection.START,
            onOutward = onOpenCategories ?: onDismiss,
            outwardLabel = stringResource(if (onOpenCategories != null) R.string.content_live_groups else R.string.content_close),
            // Multiview asks for the end side and has the groups behind the list, so Back leads there.
            closesOnBack = !alignEnd,
            modifier = Modifier.align(if (atEnd) Alignment.CenterEnd else Alignment.CenterStart),
        )
    }
}

/**
 * The list itself: the header, the rows and the key hints on the same lines as in Live TV. Shared by
 * [ChannelListOverlay] and [ChannelBrowserOverlay]. [entryIndex] is the row the focus lands on. With
 * [autoFocus] the list takes the focus as it opens. Without it the list waits for [focusTarget] to be asked,
 * and scrolls back to [entryIndex] whenever [channels] changes. When the channels change while the list has the
 * focus, it keeps it, on [entryIndex]. Going towards [outward] past the rows calls
 * [onOutward], and past the other side opens the [guide]. The caller owns Back.
 */
@Composable
internal fun ChannelListPanel(
    channels: List<ChannelEntity>,
    currentId: Long?,
    entryIndex: Int,
    onSelect: (ChannelEntity) -> Unit,
    outward: HorizontalDirection,
    onOutward: () -> Unit,
    outwardLabel: String,
    modifier: Modifier = Modifier,
    nowProgrammes: Map<Long, XtEpgEntry> = emptyMap(),
    favoriteIds: Set<Long> = emptySet(),
    playlistMarks: Map<Long, PlaylistMark> = emptyMap(),
    /** The name of the list, shown without the provider's country prefix and tags as in the header of Live TV. */
    title: String? = null,
    /** How many channels the group has, where [channels] is only a part of them. */
    total: Int? = null,
    showNumbers: Boolean = true,
    watchedAt: Map<Long, Long>? = null,
    focusTarget: FocusRequester = remember { FocusRequester() },
    autoFocus: Boolean = true,
    onFocusChannel: (ChannelEntity) -> Unit = {},
    /** Each minute, the channels whose rows are on screen, so their programmes can be read again. */
    onMinute: (List<ChannelEntity>) -> Unit = {},
    /** The channels around the rows on screen, as the list moves. For a list too long to read all its programmes. */
    onNearRows: ((List<ChannelEntity>) -> Unit)? = null,
    guide: ChannelListGuide? = null,
    onToggleFavorite: ((ChannelEntity) -> Unit)? = null,
    /** Whether Back closes the list, for the hints. Not where it goes back to the groups, as Left does. */
    closesOnBack: Boolean = true,
    /** The key hints while the focus is not in this list but in the groups beside it. */
    idleHints: List<Pair<String, String>> = emptyList(),
    /** Drawn under the header instead of the rows while there are none. */
    empty: @Composable () -> Unit = {},
) {
    val listState = rememberLazyListState()
    // The row that owns [focusTarget]: the entry row at first, then wherever paging jumped to.
    var targetIndex by remember(channels, entryIndex) { mutableIntStateOf(entryIndex) }
    var focusedIndex by remember(channels, entryIndex) { mutableIntStateOf(entryIndex) }
    var focusedPart by remember { mutableStateOf(RowPart.CHANNEL) }
    var listFocused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Time left, progress and "watched 5 min ago" move with the clock while the list stays open.
    val nowMs = rememberMinuteClock()
    // Only the rows on screen: an "All channels" list can hold tens of thousands, and a channel whose
    // guide had nothing on when the list opened must still show what starts while it stays open.
    val openedAt = remember { nowMs }
    LaunchedEffect(nowMs) {
        if (nowMs == openedAt) return@LaunchedEffect
        val onScreen = listState.layoutInfo.visibleItemsInfo.mapNotNull { channels.getOrNull(it.index) }
        if (onScreen.isNotEmpty()) onMinute(onScreen)
    }
    if (onNearRows != null) {
        val latestNearRows by rememberUpdatedState(onNearRows)
        LaunchedEffect(channels, entryIndex) {
            if (channels.isEmpty()) return@LaunchedEffect
            var asked = rowsNear(entryIndex, channels.size)
            latestNearRows(channels.slice(asked))
            // By then the list has gone to its entry row.
            repeat(2) { withFrameNanos { } }
            snapshotFlow { rowsNear(listState.firstVisibleItemIndex, channels.size) }.collect { near ->
                if (near != asked) { asked = near; latestNearRows(channels.slice(near)) }
            }
        }
    }
    val settingsVm: SettingsViewModel = koinViewModel()
    val chNavEnabled by settingsVm.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by settingsVm.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by settingsVm.chNavDownSkip.collectAsStateWithLifecycle()
    LaunchedEffect(if (autoFocus) Unit else channels) {
        runCatching { listState.scrollToItem(entryIndex) }
        if (autoFocus) runCatching { focusTarget.requestFocus() }
    }
    // The row with the focus can go when another list comes in, as when the whole group is read after a part of it.
    // Whether this list had the focus is noted before the new channels are drawn.
    val hadFocus = remember(channels) { Snapshot.withoutReadObservation { listFocused } }
    LaunchedEffect(channels) {
        if (!hadFocus || channels.isEmpty()) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        if (listFocused) return@LaunchedEffect
        runCatching { listState.scrollToItem(targetIndex) }
        repeat(5) {
            withFrameNanos { }
            if (runCatching { focusTarget.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }

    // The channel whose programmes are open over the list. The list stays composed behind the page, so
    // closing it finds the same rows.
    var guideFor by remember { mutableStateOf<ChannelEntity?>(null) }
    if (guide != null) {
        ChannelGuidePage(guide, guideFor, showNumbers, onSelect) { closed ->
            guideFor = null
            channels.indexOfFirst { it.id == closed.id }.takeIf { it >= 0 }?.let { targetIndex = it }
            scope.launch {
                withFrameNanos { }
                runCatching { focusTarget.requestFocus() }
            }
        }
    }

    val line = StageColors.Line
    val lineAtStart = (outward == HorizontalDirection.END) == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    val openGuide: (ChannelEntity) -> Unit = { ch ->
        if (guide != null) { if (ch.catchup) guide.onWatchback(ch) else guideFor = ch }
    }
    Box(
        modifier
            .width(ChannelPanelWidth)
            .fillMaxHeight()
            .background(StageColors.Page)
            .drawBehind {
                val w = 2.mpx.toPx()
                drawRect(line, topLeft = Offset(if (lineAtStart) 0f else size.width - w, 0f), size = Size(w, size.height))
            },
    ) {
        Row(
            Modifier.padding(start = PanelSide + StageFrame.RowInset, end = PanelSide + StageFrame.RowInset, top = StageFrame.HeadTop).fillMaxWidth().height(StageFrame.HeadHeight),
            horizontalArrangement = Arrangement.spacedBy(20.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title?.let { remember(it) { ProviderTags.parse(it).name } } ?: stringResource(R.string.content_channel_overlay_title), style = stageText(30, 600), color = StageColors.Body,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                if (total != null && total > channels.size) stringResource(R.string.live_part_of_channels, formatCount(channels.size), formatCount(total))
                else LocalResources.current.channelCount(channels.size),
                style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (channels.isEmpty()) Box(Modifier.padding(start = PanelSide + StageFrame.RowInset, end = PanelSide, top = StageFrame.BodyTop + 24.mpx)) { empty() }
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        CompositionLocalProvider(LocalBringIntoViewSpec provides edgeScrollSpec) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .padding(start = PanelSide, end = PanelSide, top = StageFrame.BodyTop, bottom = StageFrame.BodyBottom)
                    .fillMaxSize()
                    .onFocusChanged { listFocused = it.hasFocus }
                    .chNavPaging(
                        enabled = chNavEnabled,
                        upSkip = chNavUpSkip,
                        downSkip = chNavDownSkip,
                        isFocused = { listFocused },
                        lastIndex = { channels.lastIndex },
                        currentTargetIndex = { focusedIndex },
                        onJumpToIndex = { idx ->
                            targetIndex = idx
                            scope.jumpLazyListTo(listState, idx) { focusTarget.requestFocus() }
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(ChannelRowGap),
            ) {
                itemsIndexed(channels, key = { _, ch -> ch.id }) { index, ch ->
                    val isPlaying = ch.id == currentId
                    LiveChannelRow(
                        nowMs = nowMs,
                        channel = ch,
                        name = remember(ch.name) { ProviderTags.parse(ch.name) },
                        now = nowProgrammes[ch.id],
                        favorite = ch.id in favoriteIds,
                        showNumber = showNumbers,
                        mark = playlistMarks[ch.sourceId],
                        playing = isPlaying,
                        trailing = watchedAt?.let { times ->
                            if (isPlaying) stringResource(R.string.shell_now_playing) else times[ch.id]?.let { relativeLastWatchedLabel(it, nowMs) }
                        },
                        onFocus = { part -> focusedIndex = index; focusedPart = part; onFocusChannel(ch) },
                        onClick = { onSelect(ch) },
                        onLongClick = { onToggleFavorite?.invoke(ch) },
                        onStart = { if (outward == HorizontalDirection.START) onOutward() else openGuide(ch) },
                        onEnd = { if (outward == HorizontalDirection.END) onOutward() else openGuide(ch) },
                        onToggleFavorite = onToggleFavorite?.let { toggle -> { toggle(ch) } },
                        rowModifier = if (index == targetIndex) Modifier.focusRequester(focusTarget) else Modifier,
                    )
                }
            }
        }
        // The hints change with every row, the list and the panel around it do not.
        OwnScope {
            val goesBack = channels.getOrNull(focusedIndex)?.catchup == true
            val programmes = stringResource(if (goesBack) R.string.nav_watch_back else R.string.content_key_programmes).takeIf { guide != null }
            val hints = if (!listFocused) idleHints else channelRowHints(
                focusedPart,
                favorite = channels.getOrNull(focusedIndex)?.id in favoriteIds,
                start = if (outward == HorizontalDirection.START) outwardLabel else programmes,
                end = if (outward == HorizontalDirection.END) outwardLabel else programmes,
                back = stringResource(R.string.common_back),
            ) + listOfNotNull(
                // The list at the other side says so on the heart, and has no room for it here.
                (stringResource(R.string.common_back) to stringResource(R.string.content_close))
                    .takeIf { closesOnBack && focusedPart == RowPart.CHANNEL && outward == HorizontalDirection.START },
            )
            StageHintLine(hints, Modifier.padding(start = PanelSide + StageFrame.RowInset))
        }
    }
}

/** How many rows [rowsNear] goes on at a time. */
private const val NEAR_BLOCK = 100

/**
 * The rows to read the programmes of while row [first] of [size] is at the top. At least 200 rows on both
 * sides, so they are there before the rows are, and the same for all rows of a block, so most steps through the
 * list ask nothing.
 */
internal fun rowsNear(first: Int, size: Int): IntRange {
    val block = first / NEAR_BLOCK * NEAR_BLOCK
    return (block - 2 * NEAR_BLOCK).coerceAtLeast(0)..(block + 3 * NEAR_BLOCK - 1).coerceAtMost(size - 1)
}

/** One channel's programmes over the list, while [channel] is set. "Watch" and "Watch from start" leave the
 *  list as well; anything else comes back to it through [onClosed]. */
@Composable
private fun ChannelGuidePage(
    guide: ChannelListGuide,
    channel: ChannelEntity?,
    showNumbers: Boolean,
    onWatch: (ChannelEntity) -> Unit,
    onClosed: (ChannelEntity) -> Unit,
) {
    if (channel == null) return
    ProgrammeDayPage(
        vm = guide.vm,
        channel = channel,
        showNumber = showNumbers,
        focusStartMs = null,
        onWatch = { onWatch(channel) },
        onPlayFromStart = { p -> guide.onPlayFromStart(channel, p) },
        onDismiss = { onClosed(channel) },
    )
}
