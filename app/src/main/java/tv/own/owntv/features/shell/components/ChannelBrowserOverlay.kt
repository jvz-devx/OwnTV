package tv.own.owntv.features.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.groups.GroupColumn
import tv.own.owntv.features.groups.GroupColumnState
import tv.own.owntv.features.groups.groupColumnPaging
import tv.own.owntv.features.groups.rememberGroupColumnState
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.NoFavorites
import tv.own.owntv.features.live.displayLabel
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.stageText

/**
 * Live TV over the playing video, opened by a second Left in the in-player channel list: the group column and
 * the channels of the open group beside it, on solid panels.
 *
 * It works as in Live TV. The focus starts on the group the player zaps in. Resting on a group shows its
 * channels, OK and Right go into them, and Left goes back to the groups. OK on a channel plays it and closes.
 * Back closes from either side. Browsing never tunes: only the channel finally picked does, and only then does
 * CH± take the list it was picked from.
 */
@Composable
fun ChannelBrowserOverlay(
    railItems: List<LiveRailItem>,
    railCounts: Map<LiveKey, Int>,
    shownKey: LiveKey?,
    channels: List<ChannelEntity>,
    /** The heading where the shown list is none of [railItems]. */
    channelsTitle: String,
    playingId: Long?,
    entryChannelId: () -> Long?,
    onPickCategory: (LiveKey) -> Unit,
    /** The user goes into a group, which can be the one that is open. */
    onEnterCategory: (LiveKey) -> Unit,
    onFocusChannel: (ChannelEntity) -> Unit,
    onWatch: (ChannelEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    nowProgrammes: Map<Long, XtEpgEntry> = emptyMap(),
    favoriteIds: Set<Long> = emptySet(),
    playlistMarks: Map<Long, PlaylistMark> = emptyMap(),
    showNumbers: Boolean = true,
    /** The channels' programmes, opened past the heart as in the channel list. */
    guide: ChannelListGuide? = null,
    onMinute: (List<ChannelEntity>) -> Unit = {},
    onNearRows: ((List<ChannelEntity>) -> Unit)? = null,
    onToggleFavorite: ((ChannelEntity) -> Unit)? = null,
) {
    val column = rememberGroupColumnState(MediaType.LIVE)
    val channelFocus = remember { FocusRequester() }
    // The group whose channels get the focus once they are here.
    var entering by remember { mutableStateOf<LiveKey?>(null) }
    var inChannels by remember { mutableStateOf(false) }
    // The row the channel list is entered on: the one last focused in this group, else the playing one.
    val entryIndex = remember(channels) {
        val id = entryChannelId()
        channels.indexOfFirst { it.id == id }.coerceAtLeast(0)
    }
    // Before the column, whose search has a Back of its own.
    BackHandler { onDismiss() }
    LaunchedEffect(entering, shownKey, channels) {
        if (entering == null || entering != shownKey) return@LaunchedEffect
        if (channels.isNotEmpty()) {
            withFrameNanos { }
            withFrameNanos { }
            if (!inChannels) runCatching { channelFocus.requestFocus() }
        }
        // Last, because it is a key of this effect: clearing it first would stop the effect before the focus moves.
        entering = null
    }
    // The channels under the focus can go, when their group is locked. The groups are always there.
    LaunchedEffect(channels) {
        withFrameNanos { }
        if (channels.isEmpty() && !column.hasFocus) column.focus()
    }

    Row(modifier.fillMaxSize()) {
        OverlayGroupColumn(
            state = column,
            railItems = railItems,
            railCounts = railCounts,
            openKey = shownKey,
            playlistMarks = playlistMarks,
            // The rest on a group also ends while it is being entered. Reading it again then would lose the way in.
            onOpen = {
                if (entering != it.key) {
                    entering = null
                    onPickCategory(it.key)
                }
            },
            onEnter = { item ->
                entering = item.key
                onEnterCategory(item.key)
            },
            // Nothing lies beyond the groups: Back is the way out.
            onStart = {},
        )
        ChannelListPanel(
            channels = channels,
            currentId = playingId,
            entryIndex = entryIndex,
            onSelect = onWatch,
            outward = HorizontalDirection.START,
            onOutward = { column.focus() },
            outwardLabel = stringResource(R.string.content_live_groups),
            modifier = Modifier.onFocusChanged { inChannels = it.hasFocus },
            nowProgrammes = nowProgrammes,
            favoriteIds = favoriteIds,
            playlistMarks = playlistMarks,
            // From the same row the column marks as open, so the two never name different lists.
            title = railItems.firstOrNull { it.key == shownKey }?.displayLabel() ?: channelsTitle,
            total = shownKey?.let(railCounts::get)?.takeIf { it > LiveViewModel.ZAP_LIST_LIMIT },
            showNumbers = showNumbers,
            focusTarget = channelFocus,
            autoFocus = false,
            onFocusChannel = onFocusChannel,
            onMinute = onMinute,
            onNearRows = onNearRows,
            guide = guide,
            onToggleFavorite = onToggleFavorite,
            idleHints = listOf(
                stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
                stringResource(R.string.common_back) to stringResource(R.string.content_close),
            ),
            empty = {
                if (shownKey == LiveKey.Favorites) NoFavorites()
                else Text(stringResource(R.string.content_no_channels_here), style = stageText(28, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
        )
    }
}

/**
 * The group column over the player. It takes the focus as it appears, pages with CH+ and CH−, and calls
 * [onStart] for the arrow away from the picture, which the column itself leaves to the app's menu.
 */
@Composable
internal fun OverlayGroupColumn(
    state: GroupColumnState,
    railItems: List<LiveRailItem>,
    railCounts: Map<LiveKey, Int>,
    openKey: LiveKey?,
    onEnter: (LiveRailItem) -> Unit,
    onStart: () -> Unit,
    playlistMarks: Map<Long, PlaylistMark> = emptyMap(),
    onOpen: ((LiveRailItem) -> Unit)? = null,
) {
    val layoutDirection = LocalLayoutDirection.current
    val settingsVm: SettingsViewModel = koinViewModel()
    val chNavEnabled by settingsVm.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by settingsVm.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by settingsVm.chNavDownSkip.collectAsStateWithLifecycle()
    // Its own search: the one in Live TV stays as the user left it.
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        // The column is there after the first layout.
        repeat(10) {
            withFrameNanos { }
            if (state.focus()) return@LaunchedEffect
        }
    }
    GroupColumn(
        title = stringResource(R.string.common_nav_live_tv),
        groups = railItems,
        openKey = openKey,
        counts = railCounts,
        state = state,
        onOpen = onOpen,
        onEnter = onEnter,
        marks = playlistMarks,
        query = query,
        onQueryChange = { query = it },
        modifier = Modifier
            // After the search field, which uses both arrows for the cursor and its microphone.
            .onKeyEvent { e ->
                val start = e.key.horizontalDirection(layoutDirection) == HorizontalDirection.START
                if (start && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onStart()
                start
            }
            .groupColumnPaging(state, chNavEnabled, chNavUpSkip, chNavDownSkip),
    )
}
