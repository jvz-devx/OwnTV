package tv.own.owntv.features.multiview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderName
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.features.groups.sectionName
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.OnEachMinute
import tv.own.owntv.features.live.channelCount
import tv.own.owntv.features.live.rememberMinuteClockState
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.shell.LocalShowChannelNumbers
import tv.own.owntv.ui.components.OwnScope
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageFocusPalette
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.stage.StageKeyHints
import tv.own.owntv.ui.stage.StagePlaylistMark
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageRow
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageSheetItem
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

private enum class Pane { GROUPS, CHANNELS }

private val PANEL_WIDTH = 1360.mpx
private val LIST_WIDTH = 840.mpx

/** How long an answer may take before the list says there is nothing: an empty group never reports back. */
private const val EMPTY_AFTER_MS = 2_500L

/**
 * Picks the channel for a tile: the groups on the left, the channels of the chosen one beside them, and the
 * other tiles still in view at the end of the screen. It opens on the favorites.
 *
 * OK on a group opens it and goes to its channels. There OK gives the channel to the tile, and one press
 * towards the end reaches the heart. Back and the arrow towards the start go to the groups, Back there closes.
 */
@Composable
internal fun MultiviewChannelPicker(
    /** The channel the tile has now; null for an empty tile. */
    current: ChannelEntity?,
    onPick: (ChannelEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    vm: LiveViewModel = koinViewModel(),
) {
    val rail by vm.railItems.collectAsStateWithLifecycle()
    val countsState = vm.railCounts.collectAsStateWithLifecycle()
    val favoritesState = vm.favoriteIds.collectAsStateWithLifecycle()
    val loadedKey by vm.peekKey.collectAsStateWithLifecycle()
    val loaded by vm.peekChannels.collectAsStateWithLifecycle()
    val programmesState = vm.nowProgrammes.collectAsStateWithLifecycle()
    val marksState = vm.playlistMarks.collectAsStateWithLifecycle()

    // Only the few groups the app names itself need the resources. The names of the others are worked out once per list.
    val favGroupLabel = stringResource(R.string.content_category_favorites)
    val historyGroupLabel = stringResource(R.string.content_category_recently_watched)
    val catchupGroupLabel = stringResource(R.string.content_catchup)
    val allGroupLabel = stringResource(R.string.content_category_all_channels)
    val labels = remember(rail, favGroupLabel, historyGroupLabel, catchupGroupLabel, allGroupLabel) {
        pickerLabels(rail, pickerOwnNames(rail, favGroupLabel, historyGroupLabel, catchupGroupLabel, allGroupLabel))
    }
    var query by remember { mutableStateOf("") }
    val groups = remember(rail, labels, query) { pickerGroups(rail, labels, query) }
    var picked by remember { mutableStateOf<LiveKey?>(null) }
    val pickedRef = remember { arrayOfNulls<LiveKey>(1) }
    pickedRef[0] = picked
    val ready = picked != null && loadedKey == picked
    // Sorted once per list, so a heart changes in place and its row stays until the list is left.
    val channels = remember(loaded, ready, picked) {
        if (ready) favoritesFirst(loaded, Snapshot.withoutReadObservation { favoritesState.value }, picked) else emptyList()
    }

    val scope = rememberCoroutineScope()
    val groupList = rememberLazyListState()
    val channelList = rememberLazyListState()
    val groupFocus = remember { FocusRequester() }
    val channelFocus = remember { FocusRequester() }
    // The row that owns each requester. Kept as State objects read only inside per-row derivedStateOf so
    // moving targets recomposes only the old and new rows, never the picker body.
    val initialChannelTarget = remember(channels, current?.id) { channels.indexOfFirst { it.id == current?.id }.coerceAtLeast(0) }
    val groupTarget = remember { mutableIntStateOf(0) }
    val channelTarget = remember(channels) { mutableIntStateOf(initialChannelTarget) }
    val focusedGroup = remember { mutableIntStateOf(0) }
    val focusedChannel = remember(channels) { mutableIntStateOf(initialChannelTarget) }
    val pane = remember { mutableStateOf(Pane.GROUPS) }
    // Non-snapshot flags read only inside effects and key/focus handlers so flipping them never recomposes the picker.
    val following = remember { booleanArrayOf(false) }
    // Counts the times a group was opened: opening the same one again brings no new list.
    var opened by remember { mutableIntStateOf(0) }
    val hasFocus = remember { booleanArrayOf(false) }

    fun toGroup(index: Int) {
        val clamped = index.coerceIn(0, groups.lastIndex.coerceAtLeast(0))
        groupTarget.intValue = clamped
        scope.launch { groupList.reveal(clamped); runCatching { groupFocus.requestFocus() } }
    }
    fun toChannel(index: Int) {
        if (channels.isEmpty()) return
        val clamped = index.coerceIn(0, channels.lastIndex)
        channelTarget.intValue = clamped
        scope.launch { channelList.reveal(clamped); runCatching { channelFocus.requestFocus() } }
    }
    // The open group, so the way back is the way in.
    fun toOpenGroup() = toGroup(groups.indexOfFirst { it.key == picked }.takeIf { it >= 0 } ?: focusedGroup.intValue)
    fun open(key: LiveKey) {
        picked = key
        pickedRef[0] = key
        following[0] = true
        opened++
        vm.peekCategory(key)
    }

    val latestOpen = rememberUpdatedState(::open)
    val onOpenGroup = remember { { key: LiveKey -> latestOpen.value(key) } }
    val onFocusGroup = remember(focusedGroup, following, pickedRef) {
        { index: Int, key: LiveKey ->
            focusedGroup.intValue = index
            // Moved on before the channels came: the focus stays with the remote.
            if (key != pickedRef[0]) following[0] = false
        }
    }
    val latestToOpenGroup = rememberUpdatedState(::toOpenGroup)
    val onChannelStart = remember { { latestToOpenGroup.value() } }
    val latestOnPick = rememberUpdatedState(onPick)
    val onPickChannel = remember { { ch: ChannelEntity -> latestOnPick.value(ch) } }
    val onToggleChannelFavorite = remember(vm) { { ch: ChannelEntity -> vm.toggleFavorite(ch) } }
    val onFocusChannel = remember(focusedChannel) { { index: Int -> focusedChannel.intValue = index } }

    LaunchedEffect(groups.isEmpty()) {
        if (picked != null || groups.isEmpty()) return@LaunchedEffect
        val first = openingGroup(groups, favoritesState.value.isNotEmpty(), current?.categoryId) ?: return@LaunchedEffect
        toGroup(groups.indexOfFirst { it.key == first })
        open(first)
    }
    LaunchedEffect(channels, opened) {
        when {
            channels.isNotEmpty() && following[0] -> {
                following[0] = false
                channelList.scrollToItem(0)
                toChannel(channelTarget.intValue)
            }
            // The list was read again, or locked, while it had the focus.
            pane.value == Pane.CHANNELS && channels.isNotEmpty() -> toChannel(channelTarget.intValue)
            pane.value == Pane.CHANNELS -> toOpenGroup()
        }
    }
    // The focused group can go, when it is hidden or locked on another screen or the playlist is read again.
    LaunchedEffect(groups) {
        withFrameNanos { }
        if (!hasFocus[0] && picked != null) toOpenGroup()
    }
    // Ask the guide only for rows near the viewport while up to four streams decode, not all 2,000.
    LaunchedEffect(channels) {
        if (channels.isEmpty()) return@LaunchedEffect
        // Another round starts it over, as in the Live list.
        vm.nowProgrammesRound.collectLatest {
            var asked = pickerRowsNear(channelTarget.intValue, channels.size)
            vm.ensureNowPlaying(channels.slice(asked))
            repeat(2) { withFrameNanos { } }
            snapshotFlow { pickerRowsNear(channelList.firstVisibleItemIndex, channels.size) }.collect { near ->
                if (near != asked) {
                    asked = near
                    vm.ensureNowPlaying(channels.slice(near))
                }
            }
        }
    }
    val clock = rememberMinuteClockState()
    OnEachMinute {
        // Only the rows on screen: a group can hold thousands.
        vm.refreshNowPlaying(channelList.layoutInfo.visibleItemsInfo.mapNotNull { channels.getOrNull(it.index) })
    }
    BackHandler { if (pane.value == Pane.CHANNELS) toOpenGroup() else onDismiss() }

    val direction = LocalLayoutDirection.current
    val browseSettings: BrowseSettings = koinInject()
    val paging by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val pageUp by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val pageDown by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()
    val title = stringResource(if (current == null) R.string.multiview_add_channel else R.string.multiview_tile_change_channel)
    val currentChannelId = current?.id

    Row(
        modifier.width(PANEL_WIDTH).fillMaxHeight().background(StageColors.Page)
            .onFocusChanged { hasFocus[0] = it.hasFocus }
            .trapAllFocusExit().focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(StageFrame.Main - StageFrame.Column),
    ) {
        // While a name is typed the arrows move the text cursor.
        val typing = remember { booleanArrayOf(false) }
        StageColumn(
            title,
            Modifier
                .onFocusChanged { if (it.hasFocus) pane.value = Pane.GROUPS }
                .onKeyEvent { e ->
                    if (typing[0] || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key.horizontalDirection(direction)) {
                        HorizontalDirection.END -> { toChannel(focusedChannel.intValue); true }
                        // Nothing lies before the groups: Back is the way out.
                        HorizontalDirection.START -> true
                        null -> false
                    }
                }
                .staysInColumn()
                .chNavPaging(
                    enabled = paging, upSkip = pageUp, downSkip = pageDown,
                    isFocused = { pane.value == Pane.GROUPS }, lastIndex = { groups.lastIndex },
                    currentTargetIndex = { focusedGroup.intValue }, onJumpToIndex = ::toGroup,
                )
                .focusGroup(),
        ) {
            Column {
                StageSearchField(
                    query = query, onQueryChange = { query = it }, placeholder = stringResource(R.string.content_search_categories),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.mpx), onEditingChange = { typing[0] = it },
                    onEnd = { toChannel(focusedChannel.intValue) },
                )
                if (groups.isEmpty() && query.isNotBlank()) {
                    PickerNote(stringResource(R.string.search_nothing_found, query.trim()), Modifier.padding(horizontal = 28.mpx, vertical = 24.mpx))
                }
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f), state = groupList,
                    contentPadding = PaddingValues(horizontal = 12.mpx, vertical = 14.mpx),
                    verticalArrangement = Arrangement.spacedBy(2.mpx),
                ) {
                    itemsIndexed(groups, key = { _, item -> item.key.toString() }, contentType = { _, _ -> 0 }) { index, item ->
                        val section = item.section?.takeIf { it != groups.getOrNull(index - 1)?.section }
                        PickerGroupRow(
                            item = item,
                            index = index,
                            label = labels[item.key].orEmpty(),
                            section = section,
                            selected = item.key == picked,
                            countsState = countsState,
                            groupTarget = groupTarget,
                            groupFocus = groupFocus,
                            onOpen = onOpenGroup,
                            onFocus = onFocusGroup,
                        )
                    }
                }
            }
        }
        Column(
            Modifier.width(LIST_WIDTH).fillMaxHeight()
                .onFocusChanged { if (it.hasFocus) pane.value = Pane.CHANNELS }
                .staysInColumn()
                .chNavPaging(
                    enabled = paging, upSkip = pageUp, downSkip = pageDown,
                    isFocused = { pane.value == Pane.CHANNELS }, lastIndex = { channels.lastIndex },
                    currentTargetIndex = { focusedChannel.intValue }, onJumpToIndex = ::toChannel,
                )
                .focusGroup(),
        ) {
            Row(
                Modifier.padding(top = StageFrame.HeadTop).fillMaxWidth().height(StageFrame.HeadHeight),
                horizontalArrangement = Arrangement.spacedBy(20.mpx), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    picked?.let { labels[it] }.orEmpty(), style = stageText(30, 600), color = StageColors.Body,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (channels.isNotEmpty()) {
                    Text(
                        LocalResources.current.channelCount(channels.size),
                        style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.padding(top = StageFrame.BodyTop - StageFrame.HeadTop - StageFrame.HeadHeight).weight(1f)) {
                if (channels.isEmpty()) {
                    OwnScope {
                        var late by remember(picked, ready) { mutableStateOf(false) }
                        LaunchedEffect(picked, ready) { delay(EMPTY_AFTER_MS); late = true }
                        val pickedCount by remember(picked, countsState) { derivedStateOf { picked?.let { countsState.value[it] } } }
                        if (picked != null && (late || pickedCount == 0)) PickerNote(stringResource(R.string.content_no_channels_here))
                    }
                } else {
                    LazyColumn(state = channelList, verticalArrangement = Arrangement.spacedBy(2.mpx)) {
                        itemsIndexed(channels, key = { _, channel -> channel.id }, contentType = { _, _ -> 1 }) { index, channel ->
                            val now by remember(channel.id, programmesState) { derivedStateOf { programmesState.value[channel.id] } }
                            val favorite by remember(channel.id, favoritesState) { derivedStateOf { channel.id in favoritesState.value } }
                            val mark by remember(channel.sourceId, marksState) { derivedStateOf { marksState.value[channel.sourceId] } }
                            val isTarget by remember(index, channelTarget) { derivedStateOf { channelTarget.intValue == index } }
                            PickerRow(
                                channel = channel,
                                index = index,
                                nowTitle = now?.title,
                                nowStartMs = now?.startMs ?: 0L,
                                nowStopMs = now?.stopMs ?: 0L,
                                clock = clock,
                                favorite = favorite,
                                onTile = channel.id == currentChannelId,
                                mark = mark,
                                isTarget = isTarget,
                                channelFocus = channelFocus,
                                onFocus = onFocusChannel,
                                onPick = onPickChannel,
                                onToggleFavorite = onToggleChannelFavorite,
                                onStart = onChannelStart,
                            )
                        }
                    }
                }
            }
            Box(
                Modifier.padding(top = StageFrame.BodyBottom - StageFrame.HintBottom - StageFrame.HintHeight, bottom = StageFrame.HintBottom)
                    .height(StageFrame.HintHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                OwnScope {
                    val inChannels = pane.value == Pane.CHANNELS
                    val ok = stringResource(R.string.common_ok)
                    val back = stringResource(R.string.common_back)
                    val favoriteHint = stringResource(R.string.player_tool_favorite)
                    val browserHint = stringResource(R.string.content_category_browser_title)
                    val channelsHint = stringResource(R.string.content_key_channels)
                    val closeHint = stringResource(R.string.content_close)
                    val hints = remember(inChannels, ok, title, direction, favoriteHint, back, browserHint, channelsHint, closeHint) {
                        if (inChannels) listOf(
                            ok to title,
                            HorizontalDirection.END.arrow(direction) to favoriteHint,
                            back to browserHint,
                        ) else listOf(
                            ok to channelsHint,
                            back to closeHint,
                        )
                    }
                    StageKeyHints(hints)
                }
            }
        }
    }
}

@Composable
private fun PickerGroupRow(
    item: LiveRailItem,
    index: Int,
    label: String,
    section: tv.own.owntv.features.groups.GroupSection?,
    selected: Boolean,
    countsState: State<Map<LiveKey, Int>>,
    groupTarget: State<Int>,
    groupFocus: FocusRequester,
    onOpen: (LiveKey) -> Unit,
    onFocus: (Int, LiveKey) -> Unit,
) {
    val count by remember(item.key, countsState) { derivedStateOf { countsState.value[item.key]?.toString() } }
    val isTarget by remember(index, groupTarget) { derivedStateOf { groupTarget.value == index } }
    val onClick = remember(onOpen, item.key) { { onOpen(item.key) } }
    val latestIndex = rememberUpdatedState(index)
    val latestKey = rememberUpdatedState(item.key)
    val focusTracker = remember(onFocus) {
        Modifier.onFocusChanged {
            if (it.isFocused) onFocus(latestIndex.value, latestKey.value)
        }
    }
    Column {
        if (section != null) StageGroupLabel(sectionName(section))
        StageSheetItem(
            text = label,
            onClick = onClick,
            icon = groupIcon(item),
            count = count,
            selected = selected,
            modifier = (if (isTarget) Modifier.focusRequester(groupFocus) else Modifier).then(focusTracker),
        )
    }
}

/** One channel and its heart. The heart is a stop of its own, one press towards the end. */
@Composable
private fun PickerRow(
    channel: ChannelEntity,
    index: Int,
    nowTitle: String?,
    nowStartMs: Long,
    nowStopMs: Long,
    clock: State<Long>,
    favorite: Boolean,
    /** The channel the tile has now. */
    onTile: Boolean,
    mark: PlaylistMark?,
    isTarget: Boolean,
    channelFocus: FocusRequester,
    onFocus: (Int) -> Unit,
    onPick: (ChannelEntity) -> Unit,
    onToggleFavorite: (ChannelEntity) -> Unit,
    onStart: () -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val showNumbers = LocalShowChannelNumbers.current
    val name = remember(channel.name) { ProviderTags.parse(channel.name) }
    // Read only inside the heart cell's OwnScope so moving focus does not recompose PickerRow itself.
    val inFocus = remember { mutableStateOf(false) }
    val latestIndex = rememberUpdatedState(index)
    val rowFocusModifier = remember(onFocus, inFocus) {
        Modifier.fillMaxWidth().height(84.mpx).onFocusChanged {
            inFocus.value = it.hasFocus
            if (it.hasFocus) onFocus(latestIndex.value)
        }
    }
    val clickPick = remember(onPick, channel) { { onPick(channel) } }
    val clickToggle = remember(onToggleFavorite, channel) { { onToggleFavorite(channel) } }
    val startKeyModifier = remember(direction, onStart) {
        Modifier.onPreviewKeyEvent { e ->
            val start = e.type == KeyEventType.KeyDown && e.key.horizontalDirection(direction) == HorizontalDirection.START
            if (start) onStart()
            start
        }
    }
    val selectedBar = if (onTile) Modifier.stageSelectedBar(stageAccent.accent, 22.mpx) else Modifier
    val targetModifier = if (isTarget) Modifier.focusRequester(channelFocus) else Modifier
    Row(rowFocusModifier) {
        val surfaceModifier = Modifier.weight(1f).then(selectedBar).then(targetModifier).then(startKeyModifier)
        if (!showNumbers) {
            StageRow(
                onClick = clickPick,
                onLongClick = clickToggle,
                height = 84.mpx,
                modifier = surfaceModifier,
                picture = { LivePlate(channel.displayLogoUrl, 76.mpx, 54.mpx, name = channel.name) },
            ) { focused ->
                PickerRowBody(name, nowTitle, nowStartMs, nowStopMs, clock, onTile, focused, mark)
            }
        } else {
            val numberText = remember(channel.number) { channel.number?.toString().orEmpty() }
            StageSurface(
                onClick = clickPick,
                onLongClick = clickToggle,
                radius = StageRadii.Row,
                modifier = surfaceModifier.height(84.mpx),
                focusStyle = StageFocus.FX,
                providePalette = false,
            ) { focused ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.mpx),
                    horizontalArrangement = Arrangement.spacedBy(18.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StageFocusPalette(focused) {
                        Text(
                            numberText, style = stageText(22, 500).copy(textAlign = TextAlign.End), color = StageColors.Dim,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(56.mpx),
                        )
                    }
                    LivePlate(channel.displayLogoUrl, 76.mpx, 54.mpx, name = channel.name)
                    StageFocusPalette(focused) {
                        PickerRowBody(name, nowTitle, nowStartMs, nowStopMs, clock, onTile, focused, mark)
                    }
                }
            }
        }
        val heartLabel = stringResource(if (favorite) R.string.content_epg_remove_favourite else R.string.content_epg_add_favourite)
        OwnScope {
            StageHeartCell(
                favorite = favorite,
                label = heartLabel,
                onToggle = clickToggle,
                visible = inFocus.value || favorite,
            )
        }
    }
}

@Composable
private fun RowScope.PickerRowBody(
    name: ProviderName,
    nowTitle: String?,
    nowStartMs: Long,
    nowStopMs: Long,
    clock: State<Long>,
    onTile: Boolean,
    focused: Boolean,
    mark: PlaylistMark?,
) {
    Column(Modifier.weight(1f)) {
        Text(
            name.name, style = stageText(26, 600), color = if (onTile && !focused) stageAccent.accent else StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (nowTitle != null) {
            Text(nowTitle, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val length = (nowStopMs - nowStartMs).coerceAtLeast(1L)
            OwnScope {
                StageProgress((clock.value - nowStartMs).toFloat() / length, Modifier.padding(top = 4.mpx).width(260.mpx), flat = true)
            }
        }
    }
    name.tags.forEach { StageTag(it) }
    mark?.let { StagePlaylistMark(it) }
}

@Composable
private fun PickerNote(text: String, modifier: Modifier = Modifier) {
    Text(text, style = stageText(24, 500), color = StageColors.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

private fun groupIcon(item: LiveRailItem): OwnTVIcon? = when (item.key) {
    LiveKey.Favorites -> OwnTVIcon.FAVORITE
    LiveKey.History -> OwnTVIcon.HISTORY
    LiveKey.Catchup -> OwnTVIcon.REWIND
    LiveKey.All -> OwnTVIcon.LIVE_TV
    is LiveKey.Folder, is LiveKey.Custom -> if (item.locked) OwnTVIcon.LOCK else null
}

/** Up and Down end at the list's ends instead of crossing to the list beside it. */
private fun Modifier.staysInColumn(): Modifier = focusProperties {
    onExit = { if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) cancelFocusChange() }
}

/** Brings row [index] on screen, only when it is not there yet, and waits until it can take the focus. */
private suspend fun LazyListState.reveal(index: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) runCatching { scrollToItem((index - 2).coerceAtLeast(0)) }
    withFrameNanos { }
}

/** Step size for [pickerRowsNear]: asks at most 90 channels around the viewport instead of 2,000. */
private const val PICKER_NEAR_BLOCK = 30

internal fun pickerRowsNear(first: Int, size: Int): IntRange {
    if (size <= 0) return IntRange.EMPTY
    val block = first.coerceIn(0, size - 1) / PICKER_NEAR_BLOCK * PICKER_NEAR_BLOCK
    return (block - PICKER_NEAR_BLOCK).coerceAtLeast(0)..(block + 2 * PICKER_NEAR_BLOCK - 1).coerceAtMost(size - 1)
}

internal fun pickerOwnNames(
    rail: List<LiveRailItem>,
    favorites: String,
    history: String,
    catchup: String,
    all: String,
): Map<LiveKey, String> = buildMap {
    for (item in rail) {
        if (item.title == null) {
            put(
                item.key,
                when (item.key) {
                    LiveKey.Favorites -> favorites
                    LiveKey.History -> history
                    LiveKey.Catchup -> catchup
                    LiveKey.All, is LiveKey.Folder, is LiveKey.Custom -> all
                },
            )
        }
    }
}
