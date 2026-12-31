package tv.own.owntv.features.multiview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.groups.sectionName
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.OnEachMinute
import tv.own.owntv.features.live.channelCount
import tv.own.owntv.features.live.displayLabel
import tv.own.owntv.features.live.rememberMinuteClockState
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.shell.LocalShowChannelNumbers
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.stage.StageKeyHints
import tv.own.owntv.ui.stage.StagePlaylistMark
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageRow
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageSheetItem
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.StageColors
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
    val counts by vm.railCounts.collectAsStateWithLifecycle()
    val favorites by vm.favoriteIds.collectAsStateWithLifecycle()
    val loadedKey by vm.peekKey.collectAsStateWithLifecycle()
    val loaded by vm.peekChannels.collectAsStateWithLifecycle()
    val programmes by vm.nowProgrammes.collectAsStateWithLifecycle()
    val marks by vm.playlistMarks.collectAsStateWithLifecycle()

    // Only the few groups the app names itself need the resources. The names of the others are worked out once per list.
    val unnamed = remember(rail) { rail.filter { it.title == null } }
    val ownNames = unnamed.associate { it.key to it.displayLabel() }
    val labels = remember(rail, ownNames) { pickerLabels(rail, ownNames) }
    var query by remember { mutableStateOf("") }
    val groups = remember(rail, labels, query) { pickerGroups(rail, labels, query) }
    var picked by remember { mutableStateOf<LiveKey?>(null) }
    val ready = picked != null && loadedKey == picked
    // Sorted once per list, so a heart changes in place and its row stays until the list is left.
    val channels = remember(loaded, ready, picked) { if (ready) favoritesFirst(loaded, favorites, picked) else emptyList() }

    val scope = rememberCoroutineScope()
    val groupList = rememberLazyListState()
    val channelList = rememberLazyListState()
    val groupFocus = remember { FocusRequester() }
    val channelFocus = remember { FocusRequester() }
    // The row that owns each requester. The focused one is kept apart: it changes on every key.
    var groupTarget by remember { mutableIntStateOf(0) }
    var channelTarget by remember(channels) { mutableIntStateOf(channels.indexOfFirst { it.id == current?.id }.coerceAtLeast(0)) }
    val focusedGroup = remember { mutableIntStateOf(0) }
    val focusedChannel = remember(channels) { mutableIntStateOf(channelTarget) }
    var pane by remember { mutableStateOf(Pane.GROUPS) }
    // The group was opened with OK, so the focus follows as soon as its channels are there.
    var following by remember { mutableStateOf(false) }
    // Counts the times a group was opened: opening the same one again brings no new list.
    var opened by remember { mutableIntStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }

    fun toGroup(index: Int) {
        groupTarget = index.coerceIn(0, groups.lastIndex.coerceAtLeast(0))
        scope.launch { groupList.reveal(groupTarget); runCatching { groupFocus.requestFocus() } }
    }
    fun toChannel(index: Int) {
        if (channels.isEmpty()) return
        channelTarget = index.coerceIn(0, channels.lastIndex)
        scope.launch { channelList.reveal(channelTarget); runCatching { channelFocus.requestFocus() } }
    }
    // The open group, so the way back is the way in.
    fun toOpenGroup() = toGroup(groups.indexOfFirst { it.key == picked }.takeIf { it >= 0 } ?: focusedGroup.intValue)
    fun open(key: LiveKey) {
        picked = key
        following = true
        opened++
        vm.peekCategory(key)
    }

    LaunchedEffect(groups.isEmpty()) {
        if (picked != null || groups.isEmpty()) return@LaunchedEffect
        val first = openingGroup(groups, favorites.isNotEmpty(), current?.categoryId) ?: return@LaunchedEffect
        toGroup(groups.indexOfFirst { it.key == first })
        open(first)
    }
    LaunchedEffect(channels, opened) {
        when {
            channels.isNotEmpty() && following -> {
                following = false
                channelList.scrollToItem(0)
                toChannel(channelTarget)
            }
            // The list was read again, or locked, while it had the focus.
            pane == Pane.CHANNELS && channels.isNotEmpty() -> toChannel(channelTarget)
            pane == Pane.CHANNELS -> toOpenGroup()
        }
    }
    // The focused group can go, when it is hidden or locked on another screen or the playlist is read again.
    LaunchedEffect(groups) {
        withFrameNanos { }
        if (!hasFocus && picked != null) toOpenGroup()
    }
    // Ask the guide only for rows near the viewport while up to four streams decode, not all 2,000.
    LaunchedEffect(channels) {
        if (channels.isEmpty()) return@LaunchedEffect
        // Another round starts it over, as in the Live list.
        vm.nowProgrammesRound.collectLatest {
            var asked = pickerRowsNear(channelTarget, channels.size)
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
    BackHandler { if (pane == Pane.CHANNELS) toOpenGroup() else onDismiss() }

    val direction = LocalLayoutDirection.current
    val settings: SettingsViewModel = koinViewModel()
    val paging by settings.chNavEnabled.collectAsStateWithLifecycle()
    val pageUp by settings.chNavUpSkip.collectAsStateWithLifecycle()
    val pageDown by settings.chNavDownSkip.collectAsStateWithLifecycle()
    val title = stringResource(if (current == null) R.string.multiview_add_channel else R.string.multiview_tile_change_channel)

    Row(
        modifier.width(PANEL_WIDTH).fillMaxHeight().background(StageColors.Page)
            .onFocusChanged { hasFocus = it.hasFocus }
            .trapAllFocusExit().focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(StageFrame.Main - StageFrame.Column),
    ) {
        // While a name is typed the arrows move the text cursor.
        var typing by remember { mutableStateOf(false) }
        StageColumn(
            title,
            Modifier
                .onFocusChanged { if (it.hasFocus) pane = Pane.GROUPS }
                .onKeyEvent { e ->
                    if (typing || e.type != KeyEventType.KeyDown) return@onKeyEvent false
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
                    isFocused = { pane == Pane.GROUPS }, lastIndex = { groups.lastIndex },
                    currentTargetIndex = { focusedGroup.intValue }, onJumpToIndex = ::toGroup,
                )
                .focusGroup(),
        ) {
            Column {
                StageSearchField(
                    query = query, onQueryChange = { query = it }, placeholder = stringResource(R.string.content_search_categories),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.mpx), onEditingChange = { typing = it },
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
                    itemsIndexed(groups, key = { _, item -> item.key.toString() }) { index, item ->
                        Column {
                            item.section?.takeIf { it != groups.getOrNull(index - 1)?.section }?.let { StageGroupLabel(sectionName(it)) }
                            StageSheetItem(
                                text = labels[item.key].orEmpty(),
                                onClick = { open(item.key) },
                                icon = groupIcon(item),
                                count = counts[item.key]?.toString(),
                                selected = item.key == picked,
                                modifier = Modifier
                                    .then(if (index == groupTarget) Modifier.focusRequester(groupFocus) else Modifier)
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            focusedGroup.intValue = index
                                            // Moved on before the channels came: the focus stays with the remote.
                                            if (item.key != picked) following = false
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }
        Column(
            Modifier.width(LIST_WIDTH).fillMaxHeight()
                .onFocusChanged { if (it.hasFocus) pane = Pane.CHANNELS }
                .staysInColumn()
                .chNavPaging(
                    enabled = paging, upSkip = pageUp, downSkip = pageDown,
                    isFocused = { pane == Pane.CHANNELS }, lastIndex = { channels.lastIndex },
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
                    var late by remember(picked, ready) { mutableStateOf(false) }
                    LaunchedEffect(picked, ready) { delay(EMPTY_AFTER_MS); late = true }
                    if (picked != null && (late || counts[picked] == 0)) PickerNote(stringResource(R.string.content_no_channels_here))
                } else {
                    LazyColumn(state = channelList, verticalArrangement = Arrangement.spacedBy(2.mpx)) {
                        itemsIndexed(channels, key = { _, channel -> channel.id }) { index, channel ->
                            val now by remember(channel.id) { derivedStateOf { programmes[channel.id] } }
                            val favorite by remember(channel.id) { derivedStateOf { channel.id in favorites } }
                            PickerRow(
                                channel = channel,
                                now = now,
                                clock = clock,
                                favorite = favorite,
                                onTile = channel.id == current?.id,
                                mark = marks[channel.sourceId],
                                onFocus = { focusedChannel.intValue = index },
                                onPick = { onPick(channel) },
                                onToggleFavorite = { vm.toggleFavorite(channel) },
                                onStart = ::toOpenGroup,
                                rowModifier = if (index == channelTarget) Modifier.focusRequester(channelFocus) else Modifier,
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
                val ok = stringResource(R.string.common_ok)
                val back = stringResource(R.string.common_back)
                StageKeyHints(
                    if (pane == Pane.CHANNELS) listOf(
                        ok to title,
                        HorizontalDirection.END.arrow(direction) to stringResource(R.string.player_tool_favorite),
                        back to stringResource(R.string.content_category_browser_title),
                    ) else listOf(
                        ok to stringResource(R.string.content_key_channels),
                        back to stringResource(R.string.content_close),
                    ),
                )
            }
        }
    }
}

/** One channel and its heart. The heart is a stop of its own, one press towards the end. */
@Composable
private fun PickerRow(
    channel: ChannelEntity,
    now: XtEpgEntry?,
    clock: State<Long>,
    favorite: Boolean,
    /** The channel the tile has now. */
    onTile: Boolean,
    mark: PlaylistMark?,
    onFocus: () -> Unit,
    onPick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onStart: () -> Unit,
    rowModifier: Modifier,
) {
    val direction = LocalLayoutDirection.current
    val name = remember(channel.name) { ProviderTags.parse(channel.name) }
    var inFocus by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(84.mpx).onFocusChanged { inFocus = it.hasFocus; if (it.hasFocus) onFocus() }) {
        StageRow(
            onClick = onPick,
            onLongClick = onToggleFavorite,
            height = 84.mpx,
            modifier = Modifier.weight(1f).then(if (onTile) Modifier.stageSelectedBar(stageAccent.accent, 22.mpx) else Modifier).then(rowModifier)
                .onPreviewKeyEvent { e ->
                    val start = e.type == KeyEventType.KeyDown && e.key.horizontalDirection(direction) == HorizontalDirection.START
                    if (start) onStart()
                    start
                },
        ) { focused ->
            if (LocalShowChannelNumbers.current) {
                Text(
                    channel.number?.toString().orEmpty(), style = stageText(22, 500).copy(textAlign = TextAlign.End), color = StageColors.Dim,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(56.mpx),
                )
            }
            LivePlate(channel.displayLogoUrl, 76.mpx, 54.mpx, name = channel.name)
            Column(Modifier.weight(1f)) {
                Text(
                    name.name, style = stageText(26, 600), color = if (onTile && !focused) stageAccent.accent else StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (now != null) {
                    Text(now.title, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val length = (now.stopMs - now.startMs).coerceAtLeast(1)
                    StageProgress((clock.value - now.startMs).toFloat() / length, Modifier.padding(top = 4.mpx).width(260.mpx), flat = true)
                }
            }
            name.tags.forEach { StageTag(it) }
            mark?.let { StagePlaylistMark(it) }
        }
        StageHeartCell(
            favorite = favorite,
            label = stringResource(if (favorite) R.string.content_epg_remove_favourite else R.string.content_epg_add_favourite),
            onToggle = onToggleFavorite,
            visible = inFocus || favorite,
        )
    }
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
