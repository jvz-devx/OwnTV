package tv.own.owntv.features.watchback

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.features.epg.EpgViewModel
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.groups.sectionName
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.channelCount
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.focusWhenThere
import tv.own.owntv.ui.format.forOneLine
import tv.own.owntv.ui.format.providerName
import tv.own.owntv.ui.format.rememberBestDateFormatter
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.PageTurnsHost
import tv.own.owntv.ui.stage.ROW_GLIDE_MS
import tv.own.owntv.ui.stage.RowsAreComing
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.glideBy
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.rememberFocusTrail
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The days beside the channel column, and the room before the programs. */
private val DaysWidth = 236.mpx
private val ColumnGap = 20.mpx

private val ChannelHeight = 64.mpx
private val DayHeight = 58.mpx

/** While the user walks over the channels nothing is read for the ones that only pass. */
private const val REST_MS = 250L

/** How long the page waits for the provider before a hole in the guide becomes hours. */
private const val ASK_MS = 4_000L

/** What the page asks of whoever shows it. */
internal class WatchbackActions(
    /** From the start of the program. */
    val onPlay: (ChannelEntity, EpgProgrammeEntity) -> Unit,
    /** From a moment, where the guide does not know what was on. */
    val onPlayFrom: (ChannelEntity, startMs: Long) -> Unit,
    val onWatchLive: (ChannelEntity) -> Unit,
)

/**
 * Watch back: everything that has been on and can still be played, in three columns: the channels that can go back, the days
 * of the one in the middle of attention, and what was on that day. The arrows to the side go from one column to the next, up
 * and down move in them, OK plays.
 *
 * The page is one stop for the focus, as the guide and the group column are, and draws the cursor from [state].
 */
@Composable
internal fun WatchbackPage(
    state: WatchbackState,
    actions: WatchbackActions,
    modifier: Modifier = Modifier,
    /** The press to the start from the channels goes to the menu. False over the player, which has none. */
    besideMenu: Boolean = true,
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
) {
    val epgVm: EpgViewModel = koinViewModel()
    val liveVm: LiveViewModel = koinViewModel()
    val browseSettings: BrowseSettings = koinInject()
    val list by liveVm.watchbackChannels.collectAsStateWithLifecycle()
    // Before the rows below are drawn: they read the state, and must not be a frame behind it.
    remember(state) { state.tick(System.currentTimeMillis()); true }
    remember(list) { list?.let(state::take); true }
    LaunchedEffect(state) {
        while (true) { delay(30_000L); state.tick(System.currentTimeMillis()) }
    }
    ReadDays(state, epgVm)

    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Pair<WatchbackChannel, EpgProgrammeEntity>?>(null) }
    val latest by rememberUpdatedState(actions)
    fun play(entry: WatchbackEntry) {
        val channel = state.channel?.channel ?: return
        when (entry) {
            is WatchbackEntry.Program -> latest.onPlay(channel, entry.programme)
            is WatchbackEntry.Time -> latest.onPlayFrom(channel, entry.startMs)
        }
    }
    fun press() { state.press()?.let(::play) }
    /** False where holding OK has nothing to offer. */
    fun hold(): Boolean {
        val program = (state.entry as? WatchbackEntry.Program)?.takeIf { state.column == WatchbackColumn.PROGRAMS } ?: return false
        menuFor = (state.channel ?: return false) to program.programme
        return true
    }

    DisposableEffect(onEntryHook) {
        onEntryHook?.invoke { runCatching { focus.requestFocus() }.getOrDefault(false) }
        onDispose { onEntryHook?.invoke(null) }
    }
    LaunchedEffect(restoreFocus) {
        if (!restoreFocus) return@LaunchedEffect
        focusWhenThere(focus)
        onRestored()
    }

    val chNavEnabled by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()
    val spoken = spokenCursor(state)
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .watchbackKeys(state, focused, ::press, ::hold, besideMenu)
            .chNavPaging(
                enabled = chNavEnabled, upSkip = chNavUpSkip, downSkip = chNavDownSkip,
                isFocused = { focused }, lastIndex = { state.last }, currentTargetIndex = { state.place }, onJumpToIndex = state::moveTo,
            )
            // The rows are no focus stops of their own, so a screen reader hears them from here.
            .semantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
                onClick { press(); true }
                onLongClick { hold() }
            }
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .focusable(),
    ) {
        StageColumn(stringResource(R.string.nav_watch_back)) {
            Channels(state, focused, onPoint = { runCatching { focus.requestFocus() }; if (state.point(WatchbackColumn.CHANNELS, it)) press() })
        }
        val channel = state.channel
        if (channel != null) {
            StageHeader(
                channel.name, Modifier.padding(start = StageFrame.Main),
                count = pluralStringResource(R.plurals.watchback_goes_back, channel.days, channel.days),
            )
            // The dates grow with the text the user chose, and what tells two of them apart is at their end.
            val daysWidth = DaysWidth * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
            val body = Modifier.padding(top = StageFrame.BodyTop - 8.mpx, bottom = StageFrame.BodyBottom).fillMaxHeight()
            Days(
                state, focused, body.padding(start = StageFrame.Main - StageFrame.RowInset).width(daysWidth),
                onPoint = { runCatching { focus.requestFocus() }; if (state.point(WatchbackColumn.DAYS, it)) press() },
            )
            Programs(
                state, focused, epgVm,
                body.padding(start = StageFrame.Main - StageFrame.RowInset + daysWidth + ColumnGap).width(maxWidth - StageFrame.Main - daysWidth - ColumnGap - StageFrame.End + StageFrame.RowInset),
                onPoint = { runCatching { focus.requestFocus() }; if (state.point(WatchbackColumn.PROGRAMS, it)) press() },
                onHold = { state.point(WatchbackColumn.PROGRAMS, it); hold() },
            )
        } else if (state.isRead) {
            Text(
                stringResource(R.string.watchback_empty), style = stageText(28, 500), color = StageColors.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(start = StageFrame.Main).widthIn(max = 900.mpx),
            )
        }
        Hints(state, focused, besideMenu, Modifier.padding(start = StageFrame.Main))
    }
    // Leaving the app closes the groups the PIN opened, and a menu about a channel of one closes with it.
    LaunchedEffect(menuFor) {
        val category = menuFor?.first?.channel?.categoryId ?: return@LaunchedEffect
        liveVm.sealedFolders.filterNotNull().map { category in it }.dropWhile { it }.first { it }
        menuFor = null
    }
    menuFor?.let { (channel, programme) ->
        WatchbackMenu(
            epgVm, channel, programme, state.now,
            onPlay = { menuFor = null; latest.onPlay(channel.channel, programme) },
            onWatchLive = { menuFor = null; latest.onWatchLive(channel.channel) },
            onDismiss = { menuFor = null },
        )
    }
}

/** The same page over the player, for the channel that plays. Back returns to the picture, which goes on all the time. */
@Composable
internal fun WatchbackOverPlayer(state: WatchbackState, actions: WatchbackActions, onDismiss: () -> Unit) {
    OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true, stageScaled = false, page = stringResource(R.string.nav_watch_back)) {
        PageTurnsHost {
            WatchbackPage(
                state,
                WatchbackActions(
                    onPlay = { channel, programme -> onDismiss(); actions.onPlay(channel, programme) },
                    onPlayFrom = { channel, start -> onDismiss(); actions.onPlayFrom(channel, start) },
                    onWatchLive = { channel -> onDismiss(); actions.onWatchLive(channel) },
                ),
                Modifier.lookBackdrop(LookScreen.PROGRAMMES), besideMenu = false, restoreFocus = true,
            )
        }
    }
}

/** Keeps the day on screen filled: from the stored guide at once, and from the provider when the user stays. */
@Composable
private fun ReadDays(state: WatchbackState, vm: EpgViewModel) {
    var added by remember { mutableIntStateOf(0) }
    LaunchedEffect(vm) { vm.archiveGuideAdded.collect { id -> state.asked += id; if (id == state.channel?.channel?.id) added++ } }
    val channel = state.channel?.channel
    val day = state.wantedDay
    LaunchedEffect(channel?.id, day, state.dayStart(), state.isShort, added) {
        if (channel == null || state.isShort) return@LaunchedEffect
        if (state.isWalking) delay(REST_MS)
        val from = state.dayStart(day)
        val to = state.dayEnd(day)
        val now = System.currentTimeMillis()
        suspend fun read(ask: suspend () -> List<EpgProgrammeEntity>): List<EpgProgrammeEntity> = try {
            ask()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Watchback", "day not read channelId=${channel.id}", e)
            emptyList()
        }
        var known = read { vm.storedProgrammes(channel, from, to) }
        val holes = hasHoles(known, from, to, keptSince(channel, now), now)
        val asks = holes && channel.id !in state.asked && vm.hasGuideId(channel)
        fun show(isAsking: Boolean) = state.loaded(WatchbackDay(channel.id, from, known, isAsking))
        show(asks)
        delay(REST_MS)
        vm.requestArchiveGuide(channel)
        // Only today: the provider's short guide begins with what is on now. Beside the wait below, because it can take long.
        if (day == 0 && known.none { now in it.startMs until it.stopMs }) launch {
            known = read { vm.dayProgrammes(channel, from, to) }
            show(isAsking = asks && channel.id !in state.asked)
        }
        if (asks) {
            delay(ASK_MS)
            state.asked += channel.id
            show(isAsking = false)
        }
    }
}

/** The keys of the page, on the one element that has the focus. */
@Composable
private fun Modifier.watchbackKeys(state: WatchbackState, focused: Boolean, press: () -> Unit, hold: () -> Boolean, besideMenu: Boolean): Modifier {
    val scope = rememberCoroutineScope()
    val direction = LocalLayoutDirection.current
    val holdMs = LocalViewConfiguration.current.longPressTimeoutMillis
    val latestPress by rememberUpdatedState(press)
    val latestHold by rememberUpdatedState(hold)
    // OK went down here and is not used up yet by holding it.
    var pressed by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(focused) { if (!focused) { pressed = false; holding?.cancel() } }
    return onKeyEvent { e ->
        val down = e.type == KeyEventType.KeyDown
        val again = e.nativeKeyEvent.repeatCount > 0
        when (e.key) {
            Key.DirectionUp -> { if (down) state.step(-1); true }
            Key.DirectionDown -> { if (down) state.step(1); true }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                if (down && !again) {
                    pressed = true
                    holding?.cancel()
                    holding = scope.launch { delay(holdMs); if (pressed && latestHold()) pressed = false }
                } else if (e.type == KeyEventType.KeyUp && pressed) {
                    pressed = false
                    holding?.cancel()
                    latestPress()
                }
                true
            }
            Key.Menu, Key.Info -> if (down && !again) latestHold() else false
            else -> when (e.key.horizontalDirection(direction)) {
                // A held arrow stops in the next column and does not run through to the menu.
                HorizontalDirection.END -> { if (down && !again) state.forward(); true }
                HorizontalDirection.START -> if (!down || again) true else state.back() || !besideMenu
                else -> false
            }
        }
    }
}

/** Scrolls no further than needed to have row [index] on screen, with a little of the next one. Another [list] starts at that row. */
@Composable
private fun KeepOnScreen(listState: LazyListState, index: Int, list: Any?, isWalking: () -> Boolean) {
    val ms = pageMotionMs(ROW_GLIDE_MS)
    val shown = remember { arrayOfNulls<Any>(1) }
    LaunchedEffect(index, list) {
        if (index < 0) return@LaunchedEffect
        val info = listState.layoutInfo
        val height = info.viewportEndOffset - info.viewportStartOffset
        val isNew = shown[0] != list
        shown[0] = list
        if (isNew || info.visibleItemsInfo.none { it.index == index }) {
            // The first time there is no height yet.
            listState.scrollToItem(index, -(if (height > 0) height * 2 / 5 else 0))
            if (height == 0) { withFrameNanos { }; listState.scrollToItem(index, -listState.layoutInfo.viewportSize.height * 2 / 5) }
        }
        // The line under the cursor opens, and its text comes a moment later: each time it is higher it may need more room.
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size }.collectLatest { size ->
            if (size == null) return@collectLatest
            val now = listState.layoutInfo
            val row = now.visibleItemsInfo.firstOrNull { it.index == index } ?: return@collectLatest
            val room = now.viewportEndOffset - now.viewportStartOffset
            val edge = room / 9
            val by = when {
                row.offset < edge -> row.offset - edge
                row.offset + row.size > room - edge -> row.offset + row.size - (room - edge)
                else -> return@collectLatest
            }.toFloat()
            if (ms == 0 || isWalking()) listState.scrollBy(by) else listState.glideBy(by, ms)
        }
    }
}

/** A row that never has the focus itself: the page has it, and says which row looks like it. */
@Composable
private fun CursorRow(isHere: Boolean, isChosen: Boolean, onClick: () -> Unit, modifier: Modifier, onLongClick: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit) {
    StageSurface(
        onClick = onClick, onLongClick = onLongClick, radius = StageRadii.Row, highlighted = isHere,
        idle = if (isChosen) Modifier.background(StageColors.Raised, RoundedCornerShape(StageRadii.Row)) else Modifier,
        modifier = modifier.focusProperties { canFocus = false },
    ) { content() }
}

@Composable
private fun Channels(state: WatchbackState, focused: Boolean, onPoint: (Int) -> Unit) {
    val rows = state.rows
    if (!state.isRead && rows.isEmpty()) return RowsAreComing()
    val listState = rememberLazyListState()
    KeepOnScreen(listState, state.row, Unit) { state.isWalking }
    val trail = rememberFocusTrail { listState.isScrollInProgress }
    CompositionLocalProvider(LocalFocusTrail provides trail) {
        LazyColumn(
            state = listState, contentPadding = PaddingValues(start = 12.mpx, end = 12.mpx, bottom = 40.mpx),
            modifier = Modifier.fillMaxSize().focusTrail(trail).inTurns(listState, first = ChannelHeight * 3, step = ChannelHeight),
        ) {
            itemsIndexed(rows, key = { _, row -> row.id }, contentType = { _, row -> row::class }) { i, row ->
                val isHere = focused && state.column == WatchbackColumn.CHANNELS && i == state.row
                when (row) {
                    is WatchbackRow.Heading -> Text(
                        headingText(row.heading), style = stageText(26, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 14.mpx, end = 14.mpx, top = if (i == 0) 4.mpx else 22.mpx, bottom = 8.mpx),
                    )
                    is WatchbackRow.Others -> Box(Modifier.padding(top = 14.mpx)) {
                        CursorRow(isHere, isChosen = false, { onPoint(i) }, Modifier.fillMaxWidth().height(ChannelHeight)) {
                            Row(Modifier.padding(horizontal = 14.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.groups_others), style = stageText(26, 700), color = StageColors.Text,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Text(LocalResources.current.channelCount(row.channels), style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    is WatchbackRow.Channel -> ChannelRow(row.channel, isHere, isChosen = !isHere && row.channel.channel.id == state.channel?.channel?.id) { onPoint(i) }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(channel: WatchbackChannel, isHere: Boolean, isChosen: Boolean, onClick: () -> Unit) {
    CursorRow(isHere, isChosen, onClick, Modifier.fillMaxWidth().height(ChannelHeight)) {
        Row(Modifier.padding(horizontal = 14.mpx), horizontalArrangement = Arrangement.spacedBy(16.mpx), verticalAlignment = Alignment.CenterVertically) {
            LivePlate(channel.channel.displayLogoUrl, 78.mpx, 48.mpx, name = channel.channel.name)
            Text(
                channel.name, style = stageText(28, 600), color = if (isChosen) stageAccent.accent else StageColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun headingText(heading: WatchbackHeading): String = when (heading) {
    WatchbackHeading.Favorites -> stringResource(R.string.content_category_favorites)
    is WatchbackHeading.Section -> if (heading.section == GroupSection.General) stringResource(R.string.watchback_more_channels) else sectionName(heading.section)
    is WatchbackHeading.Group -> if (heading.title.isEmpty()) stringResource(R.string.watchback_more_channels) else remember(heading.title) { providerName(heading.title).name }
}

/** "Today", "Yesterday", and the weekday with its date before that. */
@Composable
private fun rememberDayNames(state: WatchbackState): (Int) -> String {
    val today = stringResource(R.string.content_epg_today)
    val yesterday = stringResource(R.string.content_epg_yesterday)
    val date = rememberBestDateFormatter("EEEdMMM")
    val start = state.dayStart(0)
    return remember(today, yesterday, date, start) {
        { back -> when (back) { 0 -> today; 1 -> yesterday; else -> date(dayStart(start, back)) } }
    }
}

@Composable
private fun Days(state: WatchbackState, focused: Boolean, modifier: Modifier, onPoint: (Int) -> Unit) {
    val listState = rememberLazyListState()
    val name = rememberDayNames(state)
    KeepOnScreen(listState, state.wantedDay.coerceAtMost(state.oldestDay), Unit) { state.isWalking }
    val trail = rememberFocusTrail { listState.isScrollInProgress }
    CompositionLocalProvider(LocalFocusTrail provides trail) {
        LazyColumn(state = listState, modifier = modifier.focusTrail(trail).inTurns(listState, first = DayHeight * 2, step = DayHeight), verticalArrangement = Arrangement.spacedBy(6.mpx)) {
            items(state.oldestDay + 1, key = { it }) { back ->
                val isChosen = back == state.wantedDay
                val isHere = isChosen && focused && state.column == WatchbackColumn.DAYS
                CursorRow(isHere, isChosen, { onPoint(back) }, Modifier.fillMaxWidth().height(DayHeight)) {
                    Text(
                        name(back), style = stageText(27, 600), color = if (isHere) StageColors.Text else if (isChosen) stageAccent.accent else StageColors.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.mpx),
                    )
                }
            }
        }
    }
}

/** A line of the program column: the part of the day, or what was on. */
private sealed interface ProgramLine {
    data class Part(val part: DayPart) : ProgramLine
    data class Entry(val index: Int, val entry: WatchbackEntry) : ProgramLine
}

@Composable
private fun Programs(state: WatchbackState, focused: Boolean, vm: EpgViewModel, modifier: Modifier, onPoint: (Int) -> Unit, onHold: (Int) -> Unit) {
    if (state.isShort) return ShortNote(state, modifier)
    val entries = state.entries
    if (entries == null) {
        // Most days are there in a moment. Something that turns for that moment is only restless.
        val waits by produceState(false, state.channel, state.wantedDay) { value = false; delay(400); value = true }
        Box(modifier) { if (waits) OwnTVSpinner(sizeDp = 28, modifier = Modifier.align(Alignment.Center)) else RowsAreComing() }
        return
    }
    if (entries.isEmpty()) return Box(modifier) {
        Text(
            stringResource(R.string.watchback_nothing), style = stageText(28, 500), color = StageColors.Muted,
            modifier = Modifier.padding(start = 20.mpx, top = 14.mpx),
        )
    }
    val lines = remember(entries) {
        buildList {
            var last: DayPart? = null
            entries.forEachIndexed { i, entry ->
                val part = dayPart(entry.startMs)
                if (part != last && !(last == null && entry.startMs < state.dayStart())) add(ProgramLine.Part(part))
                last = part
                add(ProgramLine.Entry(i, entry))
            }
        }
    }
    val listState = rememberLazyListState()
    val formatTime = rememberSystemTimeFormatter()
    val cursor = lines.indexOfFirst { it is ProgramLine.Entry && it.index == state.index }
    KeepOnScreen(listState, cursor, state.channel?.channel?.id to state.wantedDay) { state.isWalking }
    val trail = rememberFocusTrail { listState.isScrollInProgress }
    val inColumn = focused && state.column == WatchbackColumn.PROGRAMS
    CompositionLocalProvider(LocalFocusTrail provides trail) {
        LazyColumn(
            state = listState, contentPadding = PaddingValues(bottom = 24.mpx),
            modifier = modifier.focusTrail(trail).inTurns(listState, first = 400.mpx, step = 64.mpx),
        ) {
            itemsIndexed(
                lines, key = { _, line -> when (line) { is ProgramLine.Part -> "p${line.part}"; is ProgramLine.Entry -> line.entry.startMs } },
                contentType = { _, line -> line is ProgramLine.Part },
            ) { _, line ->
                when (line) {
                    is ProgramLine.Part -> Text(
                        partName(line.part).uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
                        style = stageText(21, 700, 0.08.em), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 20.mpx, top = 18.mpx, bottom = 8.mpx),
                    )
                    is ProgramLine.Entry -> EntryRow(
                        line.entry, vm, state.now, formatTime, isHere = inColumn && line.index == state.index,
                        onClick = { onPoint(line.index) }, onLongClick = { onHold(line.index) },
                    )
                }
            }
        }
    }
}

/** What was on, on one line. The one under the cursor opens and says what it is about. */
@Composable
private fun EntryRow(entry: WatchbackEntry, vm: EpgViewModel, now: Long, formatTime: (Long) -> String, isHere: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val programme = (entry as? WatchbackEntry.Program)?.programme
    val isOn = programme != null && now in entry.startMs until entry.stopMs
    val scale = LocalDensity.current.fontScale
    CursorRow(isHere, isChosen = false, onClick, Modifier.fillMaxWidth(), onLongClick) {
        Row(Modifier.padding(horizontal = 20.mpx, vertical = 13.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
            Text(
                formatTime(entry.startMs), style = stageText(26, 600).copy(fontFeatureSettings = "tnum"), color = StageColors.Muted,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.width((136 * scale.coerceIn(1f, 1.6f)).toInt().mpx).alignByBaseline(),
            )
            Column(Modifier.weight(1f).alignByBaseline()) {
                Text(
                    programme?.title ?: stringResource(R.string.watchback_from, formatTime(entry.startMs)),
                    style = stageText(29, 600).copy(textDirection = TextDirection.Content), color = StageColors.Text,
                    maxLines = if (isHere) 2 else 1, overflow = TextOverflow.Ellipsis,
                )
                if (isHere) {
                    val about = if (programme == null) stringResource(R.string.watchback_from_help) else descriptionOf(vm, programme)
                    if (!about.isNullOrBlank()) Text(
                        about.forOneLine(), style = stageText(24, 400).copy(textDirection = TextDirection.Content), color = StageColors.Muted,
                        maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx),
                    )
                }
                if (isOn) StageProgress(((now - entry.startMs).toFloat() / (entry.stopMs - entry.startMs)).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(top = 10.mpx))
            }
            if (isOn) Text(
                stringResource(R.string.home_row_on_now), style = stageText(22, 700), color = stageAccent.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

/** The list of a day has only the titles: the text is read when the cursor is on it. */
@Composable
internal fun descriptionOf(vm: EpgViewModel, programme: EpgProgrammeEntity): String? {
    val read by produceState(programme.description, programme.id) {
        if (value == null && programme.id > 0) value = vm.programmeFull(programme.id)?.description
    }
    return read
}

@Composable
private fun ShortNote(state: WatchbackState, modifier: Modifier) {
    val channel = state.channel ?: return
    // With its date: a week back it is the same weekday again.
    val date = rememberBestDateFormatter("EEEdMMM")
    Column(modifier.padding(start = 20.mpx, top = 14.mpx), verticalArrangement = Arrangement.spacedBy(8.mpx)) {
        Text(
            stringResource(R.string.watchback_short, channel.name, date(state.dayStart(state.oldestDay))),
            style = stageText(29, 600), color = StageColors.Text,
        )
        Text(stringResource(R.string.watchback_short_stays, date(state.dayStart())), style = stageText(26, 500), color = StageColors.Muted)
    }
}

@Composable
private fun partName(part: DayPart): String = stringResource(
    when (part) {
        DayPart.MORNING -> R.string.watchback_morning
        DayPart.AFTERNOON -> R.string.watchback_afternoon
        DayPart.EVENING -> R.string.watchback_evening
        DayPart.NIGHT -> R.string.watchback_night
    },
)

/** What a screen reader says for the cursor. */
@Composable
private fun spokenCursor(state: WatchbackState): String {
    val time = rememberSystemTimeFormatter()
    val day = rememberDayNames(state)
    val channel = state.channel?.name.orEmpty()
    return when (state.column) {
        WatchbackColumn.CHANNELS -> when (val row = state.rows.getOrNull(state.row)) {
            is WatchbackRow.Channel -> row.channel.name
            is WatchbackRow.Others -> stringResource(R.string.groups_others) + ", " + LocalResources.current.channelCount(row.channels)
            else -> stringResource(if (state.isRead) R.string.watchback_empty else R.string.nav_watch_back)
        }
        WatchbackColumn.DAYS -> channel + ", " + day(state.wantedDay)
        WatchbackColumn.PROGRAMS -> when (val entry = state.entry) {
            is WatchbackEntry.Program -> time(entry.startMs) + ", " + entry.programme.title
            is WatchbackEntry.Time -> stringResource(R.string.watchback_from, time(entry.startMs))
            null -> channel
        }
    }
}

@Composable
private fun BoxScope.Hints(state: WatchbackState, focused: Boolean, besideMenu: Boolean, modifier: Modifier) {
    val direction = LocalLayoutDirection.current
    val toStart = HorizontalDirection.START.arrow(direction)
    val toEnd = HorizontalDirection.END.arrow(direction)
    val hints = when {
        !focused -> listOf(stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open))
        state.column == WatchbackColumn.CHANNELS -> listOfNotNull(
            "▲ ▼" to stringResource(R.string.watchback_key_channel),
            toEnd to stringResource(R.string.watchback_key_days),
            if (besideMenu) toStart to stringResource(R.string.watchback_key_menu) else null,
        )
        state.column == WatchbackColumn.DAYS -> listOf(
            "▲ ▼" to stringResource(R.string.watchback_key_day),
            toEnd to stringResource(R.string.content_key_programmes),
            toStart to stringResource(R.string.content_channel_overlay_title),
        )
        else -> listOfNotNull(
            stringResource(R.string.common_ok) to stringResource(R.string.content_epg_watch_start),
            if (state.entry is WatchbackEntry.Program) stringResource(R.string.content_key_hold_ok) to stringResource(R.string.watchback_key_more) else null,
            toStart to stringResource(R.string.watchback_key_days),
        )
    }
    StageHintLine(hints, modifier)
}
