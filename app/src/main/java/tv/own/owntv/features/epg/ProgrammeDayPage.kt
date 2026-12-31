package tv.own.owntv.features.epg

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.parser.EpgDetails
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.player.shownChannelName
import tv.own.owntv.ui.components.OwnScope
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.focusWhenThere
import tv.own.owntv.ui.format.forOneLine
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.stage.PageTurnsHost
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The facts line of a programme: "S2 E5 · 2023 · FSK 12 · 95 min" — only what the feed carries. */
internal fun programmeFacts(d: EpgDetails, lengthText: String?): List<String> =
    listOfNotNull(d.episode, d.year?.toString(), d.rating, lengthText)

/** Where a programme sits against the clock: its group on the page and the actions it offers. */
internal enum class ProgrammeTime { PAST, NOW, LATER }

internal fun programmeTime(p: EpgProgrammeEntity, now: Long): ProgrammeTime = when {
    p.stopMs <= now -> ProgrammeTime.PAST
    p.startMs <= now -> ProgrammeTime.NOW
    else -> ProgrammeTime.LATER
}

/**
 * The row the page opens on: the programme asked for (matched by start time — a row only the provider
 * gave has no id), else the one on [now], else the next one to start, else the first.
 */
internal fun openingIndex(list: List<EpgProgrammeEntity>, wantedStartMs: Long?, now: Long): Int {
    if (list.isEmpty()) return 0
    wantedStartMs?.let { s -> list.indexOfFirst { it.startMs == s }.takeIf { it >= 0 }?.let { return it } }
    list.indexOfFirst { programmeTime(it, now) == ProgrammeTime.NOW }.takeIf { it >= 0 }?.let { return it }
    list.indexOfFirst { it.startMs > now }.takeIf { it >= 0 }?.let { return it }
    return 0
}

/** What was read for the day that starts at [dayStart], when [EpgViewModel.guideWrites] was [guideWrites]. */
internal class DayList(val dayStart: Long, val programmes: List<EpgProgrammeEntity>, private val guideWrites: Int) {
    /** Whether a page can open with it: the day is right, no guide was written since, and not all of it is over by [now]. */
    fun opensPage(dayStart: Long, guideWrites: Int, now: Long): Boolean =
        this.dayStart == dayStart && this.guideWrites == guideWrites && programmes.any { it.stopMs > now }
}

internal enum class PageAction { WATCH, WATCH_FROM_START, RECORD, RECORD_SERIES, RECORD_FROM_CATCHUP, REMIND }

/** The buttons an open programme shows, by where it sits; ones the channel cannot do are dimmed, not hidden. */
internal fun pageActions(time: ProgrammeTime): List<PageAction> = when (time) {
    ProgrammeTime.PAST -> listOf(PageAction.WATCH_FROM_START, PageAction.RECORD_FROM_CATCHUP)
    ProgrammeTime.NOW -> listOf(PageAction.WATCH, PageAction.WATCH_FROM_START, PageAction.RECORD, PageAction.RECORD_SERIES)
    ProgrammeTime.LATER -> listOf(PageAction.REMIND, PageAction.RECORD, PageAction.RECORD_SERIES)
}

private const val DAY_MS = 24L * 60 * 60 * 1000

/** The days of the page: today and tomorrow, as offsets from today. What was on before is Watch back's. */
private val PageDays = listOf(0, 1)

/** Local midnight of the day [offset] days from [today]; the noon step keeps a 23 or 25 hour day from slipping a date. */
private fun dayStartAt(today: Long, offset: Int): Long = localMidnight(today + offset * DAY_MS + DAY_MS / 2)

/** The day of the page that [startMs] is on, else today. */
internal fun openingDay(today: Long, startMs: Long?): Int =
    startMs?.let { daysBetween(today, localMidnight(it)).toInt() }?.coerceIn(PageDays.first(), PageDays.last()) ?: 0

/**
 * The day [ProgrammeDayPage] would open on with [startMs], read while the menu with "Program details" is open: the page
 * then has its rows before anything of it can be seen. Null until it is there, and when the provider has to be asked:
 * the page does that.
 */
@Composable
internal fun rememberDayAhead(vm: EpgViewModel, channel: ChannelEntity, startMs: Long?): State<DayList?> =
    produceState<DayList?>(null, channel.id, startMs) {
        val today = localMidnight(System.currentTimeMillis())
        val day = openingDay(today, startMs)
        val dayStart = dayStartAt(today, day)
        val writes = vm.guideWrites // before the read: a sync can write during it
        value = vm.storedDay(channel, dayStart, dayStartAt(today, day + 1))?.let { DayList(dayStart, it, writes) }
    }

/**
 * Tells the page's own key presses from one that began before it opened: the key held to open it is still
 * down then, and its repeats or its release must not act on the page.
 */
internal class OwnKeyPresses {
    private var begun = false

    fun accepts(down: Boolean, repeatCount: Int): Boolean {
        if (down && repeatCount == 0) begun = true
        return begun
    }
}

/** One line of the page's list: a group heading or a programme. */
internal sealed interface PageLine {
    data class Heading(val text: String) : PageLine
    data class Programme(val index: Int) : PageLine
}

/**
 * Fingerprint of each programme's [ProgrammeTime] phase at [now]. Stays equal across minute ticks
 * while the same programme keeps running, and changes as soon as any programme crosses a start or
 * stop boundary.
 */
internal fun programmePhaseKey(list: List<EpgProgrammeEntity>, now: Long): Long {
    var past = 0
    var running = 0
    var hash = 1L
    for (i in list.indices) {
        val phase = programmeTime(list[i], now)
        when (phase) {
            ProgrammeTime.PAST -> past++
            ProgrammeTime.NOW -> running++
            ProgrammeTime.LATER -> Unit
        }
        hash = hash * 31L + (phase.ordinal + 1)
    }
    return (past.toLong() shl 44) xor (running.toLong() shl 28) xor (hash and 0x0FFFFFFFL)
}

internal fun buildPageLines(
    list: List<EpgProgrammeEntity>,
    day: Int,
    now: Long,
    earlierHeading: String,
    onNowHeading: String,
    laterHeading: String,
): List<PageLine> = buildList(list.size + 3) {
    var last: ProgrammeTime? = null
    list.forEachIndexed { i, p ->
        val t = programmeTime(p, now)
        if (day == 0 && t != last) {
            add(
                PageLine.Heading(
                    when (t) {
                        ProgrammeTime.PAST -> earlierHeading
                        ProgrammeTime.NOW -> onNowHeading
                        ProgrammeTime.LATER -> laterHeading
                    },
                ),
            )
            last = t
        }
        add(PageLine.Programme(i))
    }
}

internal fun filterDayProgrammes(raw: List<EpgProgrammeEntity>, clockMs: Long): List<EpgProgrammeEntity> =
    raw.filter { it.stopMs > clockMs }

/**
 * Packed `(index, line)` key for scrolling to programme [index] inside [lines], or `-1L` when absent.
 * Stationary ticks leave both `index` and `line` unchanged so no scroll runs; a cursor move or a heading
 * shift that moves the selected programme's line produces a new key and restores the two-line offset.
 */
internal fun programmeScrollKey(lines: List<PageLine>, index: Int): Long {
    val line = lines.indexOfFirst { it is PageLine.Programme && it.index == index }
    if (line < 0) return -1L
    return (index.toLong() shl 32) or (line.toLong() and 0xFFFFFFFFL)
}

internal fun programmeScrollTargetFromKey(key: Long): Int? {
    if (key < 0L) return null
    val line = (key and 0xFFFFFFFFL).toInt()
    return (line - 2).coerceAtLeast(0)
}

/**
 * The line the list can start at when it opens on programme [index]: the one it would scroll to. Null when too little
 * comes after it to fill the page: the list would slide down again as it grows ([inTurns]).
 */
internal fun openingLine(list: List<EpgProgrammeEntity>, lines: List<PageLine>, index: Int): Int? =
    if (list.lastIndex - index < 4) null else programmeScrollTargetFromKey(programmeScrollKey(lines, index))

/** Non-snapshot holder for the open programme's button handler, read only inside key events. */
private class ProgrammeActionsSlot {
    var count: Int = 0
    var run: (Int) -> Boolean = { false }
}

/**
 * Program details as a full page: one channel's day, every programme one line, the one under the cursor
 * opened in place with its facts, categories, whole description and what it can do. Today and tomorrow stand in a
 * panel at the left; today begins with what is on now and is grouped On now · Later. What has been on is Watch back's.
 *
 * The page owns the remote, as the film details page does, and draws its own highlight: ▲▼ programmes,
 * ▶ or OK into the open programme's buttons, ◀▶ between them, OK runs one, ▲▼ or Back leave them; ◀ from
 * the programmes reaches the days panel, where ▲▼ change the day and ▶ or OK go into its programmes. Back closes. Keys act on release so the
 * release of a press that closes the page cannot land on the screen behind it.
 */
@Composable
internal fun ProgrammeDayPage(
    vm: EpgViewModel,
    channel: ChannelEntity,
    /** Settings → "Channel numbers": off leaves the number out of the header. */
    showNumber: Boolean,
    /** Open on this programme (its start time, on the user's clock); null opens on the one on now. */
    focusStartMs: Long?,
    onWatch: () -> Unit,
    onPlayFromStart: (EpgProgrammeEntity) -> Unit,
    onDismiss: () -> Unit,
    /** From [rememberDayAhead], when a menu led here. */
    ahead: DayList? = null,
) {
    // Keep the page's 30-second cadence so off-minute programme boundaries and live progress updates
    // keep their timing, while storing it as State so stationary ticks do not recompose the page.
    val clock = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            clock.longValue = System.currentTimeMillis()
        }
    }
    val today = remember { localMidnight(System.currentTimeMillis()) }
    var day by remember { mutableIntStateOf(openingDay(today, focusStartMs)) }
    val wantedSlot = remember { arrayOfNulls<Long>(1).apply { this[0] = focusStartMs } }
    val dayStart = remember(today, day) { dayStartAt(today, day) }
    // The day ends at the next local midnight, so a 23 or 25 hour day neither loses nor doubles an hour.
    val dayEnd = remember(today, day) { dayStartAt(today, day + 1) }
    // Read inside small per-row and panel scopes so stepping through programmes does not recompose the page.
    val indexState = remember { mutableIntStateOf(0) }
    val inActionsState = remember { mutableStateOf(false) }
    val actionState = remember { mutableIntStateOf(0) }
    // A CH+ / CH− page or a jump to an end scrolls at once: animating a long way janks on low-end TVs.
    val pagingJump = remember { booleanArrayOf(false) }
    val listState = rememberLazyListState()
    val earlier = stringResource(R.string.content_programmes_earlier)
    val onNow = stringResource(R.string.home_row_on_now)
    val later = stringResource(R.string.content_programmes_later)
    // The list and the row of the cursor change together, so a key can never act on a row of the list before.
    val read by produceState<DayList?>(null, channel.id, dayStart) {
        // What the menu has read is for the first list only.
        val writes = vm.guideWrites
        val there = ahead?.takeIf { value == null && it.opensPage(dayStart, writes, System.currentTimeMillis()) }?.programmes
        var at = 0L
        val programmes = try {
            val raw = there ?: vm.dayProgrammes(channel, dayStart, dayEnd)
            // Read the same page clock once after the query returns so filtering, selection, headings and buttons agree.
            at = Snapshot.withoutReadObservation { clock.longValue }
            filterDayProgrammes(raw, at)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("ProgrammeDayPage", "Day read failed channelId=${channel.id}", e)
            at = Snapshot.withoutReadObservation { clock.longValue }
            value?.takeIf { it.dayStart == dayStart }?.programmes.orEmpty()
        }
        pagingJump[0] = false
        val index = openingIndex(programmes, wantedSlot[0], at)
        indexState.intValue = index
        // The first list starts at its row. Going there would compose every row on the way while the page comes in.
        if (value == null) openingLine(programmes, buildPageLines(programmes, day, at, earlier, onNow, later), index)?.let { listState.requestScrollToItem(it) }
        wantedSlot[0] = null
        inActionsState.value = false
        value = DayList(dayStart, programmes, writes)
    }
    // Another day has nothing to show until it is read. The same day keeps its list until the new one is there.
    val loaded = read?.takeIf { it.dayStart == dayStart }?.programmes
    val list = loaded.orEmpty()
    // Leaving the app closes the categories the PIN opened. A page on a channel of one closes with it.
    val sealedFolders = koinViewModel<LiveViewModel>().sealedFolders
    LaunchedEffect(channel.id) {
        sealedFolders.filterNotNull().map { channel.categoryId in it }.dropWhile { it }.first { it }
        onDismiss()
    }

    val onDaysState = remember { mutableStateOf(false) }
    val dayOrder = PageDays

    val locale = androidx.compose.ui.text.intl.Locale.current.platformLocale
    val phaseKey by remember(list, day, clock) {
        derivedStateOf { if (day == 0) programmePhaseKey(list, clock.value) else 0L }
    }
    val lines = remember(list, day, phaseKey, earlier, onNow, later, locale) {
        val at = Snapshot.withoutReadObservation { clock.value }
        buildPageLines(list, day, at, earlier.uppercase(locale), onNow.uppercase(locale), later.uppercase(locale))
    }
    // One for all the rows: cached per locale, time zone and 12/24 h setting in TimeFormat.
    val formatTime = rememberSystemTimeFormatter()
    val linesState = rememberUpdatedState(lines)
    LaunchedEffect(read, dayStart) {
        val current = read ?: return@LaunchedEffect
        if (current.dayStart != dayStart || current.programmes.isEmpty()) return@LaunchedEffect
        // Observes both index and the selected programme's line position: stationary ticks emit nothing,
        // while a cursor move or a heading change restores the two-line offset.
        snapshotFlow { programmeScrollKey(linesState.value, indexState.intValue) }.collectLatest { key ->
            val to = programmeScrollTargetFromKey(key) ?: return@collectLatest
            val jump = pagingJump[0]
            pagingJump[0] = false
            runCatching { if (jump) listState.scrollToItem(to) else listState.animateScrollToItem(to) }
        }
    }
    val browseSettings: BrowseSettings = koinInject()
    val chNavEnabled by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()

    // The open programme's buttons, filled in by the open row (they read the guide's live state).
    val actionsSlot = remember { ProgrammeActionsSlot() }
    val onActions = remember(actionsSlot) {
        { count: Int, run: (Int) -> Boolean ->
            actionsSlot.count = count
            actionsSlot.run = run
        }
    }
    val onWatchAndDismiss = remember(onDismiss, onWatch) { { onDismiss(); onWatch() } }

    val layoutDirection = LocalLayoutDirection.current
    val ownPresses = remember { OwnKeyPresses() }
    val focus = remember { FocusRequester() }
    tv.own.owntv.ui.components.OwnTVPopup(
        onDismissRequest = onDismiss, stageLayout = true, stageScaled = false, page = stringResource(R.string.content_programme_details),
    ) {
        LaunchedEffect(Unit) { focusWhenThere(focus) }
        PageTurnsHost { Box(
            Modifier.fillMaxSize().lookBackdrop(LookScreen.PROGRAMMES)
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    val up = e.type == KeyEventType.KeyUp
                    if (e.type != KeyEventType.KeyDown && !up) return@onPreviewKeyEvent false
                    if (!ownPresses.accepts(!up, e.nativeKeyEvent.repeatCount)) return@onPreviewKeyEvent true
                    val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if ((isOk || e.key == Key.Back) && !up) return@onPreviewKeyEvent true
                    if (!isOk && e.key != Key.Back && up) return@onPreviewKeyEvent false
                    when {
                        e.key == Key.Back -> when {
                            inActionsState.value -> inActionsState.value = false
                            else -> onDismiss()
                        }
                        isOk -> when {
                            onDaysState.value -> if (list.isNotEmpty()) onDaysState.value = false
                            !inActionsState.value -> if (list.isNotEmpty() && actionsSlot.count > 0) {
                                inActionsState.value = true
                                actionState.intValue = 0
                            }
                            else -> actionsSlot.run(actionState.intValue)
                        }
                        e.key == Key.DirectionUp -> when {
                            inActionsState.value -> inActionsState.value = false
                            onDaysState.value -> dayOrder.getOrNull(dayOrder.indexOf(day) - 1)?.let { day = it }
                            else -> indexState.intValue = (indexState.intValue - 1).coerceAtLeast(0)
                        }
                        e.key == Key.DirectionDown -> when {
                            inActionsState.value -> inActionsState.value = false
                            onDaysState.value -> dayOrder.getOrNull(dayOrder.indexOf(day) + 1)?.let { day = it }
                            else -> indexState.intValue = (indexState.intValue + 1).coerceAtMost((list.size - 1).coerceAtLeast(0))
                        }
                        // Reading direction: the days panel is at the start, the programmes and their buttons after it.
                        e.key.horizontalDirection(layoutDirection) == HorizontalDirection.END -> when {
                            onDaysState.value -> if (list.isNotEmpty()) onDaysState.value = false
                            !inActionsState.value -> if (list.isNotEmpty() && actionsSlot.count > 0) {
                                inActionsState.value = true
                                actionState.intValue = 0
                            }
                            else -> actionState.intValue = (actionState.intValue + 1).coerceAtMost(actionsSlot.count - 1)
                        }
                        e.key.horizontalDirection(layoutDirection) == HorizontalDirection.START -> when {
                            inActionsState.value -> if (actionState.intValue == 0) inActionsState.value = false else actionState.intValue--
                            !onDaysState.value -> onDaysState.value = true
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                // CH+ / CH− page the programmes as they page every list; the jump closes the open
                // programme's buttons and the days, as ▲ ▼ do.
                .chNavPaging(
                    enabled = chNavEnabled,
                    upSkip = chNavUpSkip,
                    downSkip = chNavDownSkip,
                    isFocused = { list.isNotEmpty() },
                    lastIndex = { list.lastIndex },
                    currentTargetIndex = { indexState.intValue },
                    onJumpToIndex = { i ->
                        if (i != indexState.intValue) {
                            pagingJump[0] = true
                            indexState.intValue = i
                        }
                        inActionsState.value = false
                        onDaysState.value = false
                    },
                )
                .focusable(),
        ) {
            Column(Modifier.fillMaxSize().padding(start = 120.mpx, end = 120.mpx, top = 56.mpx, bottom = 40.mpx)) {
                PageHeader(channel, showNumber)
                Row(Modifier.weight(1f).fillMaxWidth().padding(top = 24.mpx), horizontalArrangement = Arrangement.spacedBy(32.mpx)) {
                OwnScope { DayPanel(day, onDaysState.value, Modifier.width(280.mpx).fillMaxHeight()) }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when {
                        loaded == null -> tv.own.owntv.ui.components.OwnTVSpinner(sizeDp = 28, modifier = Modifier.align(Alignment.Center))
                        list.isEmpty() -> Text(
                            stringResource(R.string.content_epg_no_programme), style = stageText(26, 500), color = StageColors.Muted,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        else -> LazyColumn(
                            state = listState, contentPadding = PaddingValues(bottom = 200.mpx),
                            // The cursor is drawn by the page, so no row has to be there for the focus.
                            modifier = Modifier.fillMaxSize().inTurns(listState, first = 220.mpx, step = 80.mpx),
                        ) {
                            items(
                                count = lines.size,
                                key = { i -> lines[i].let { if (it is PageLine.Programme) "p${it.index}-${list[it.index].startMs}" else "h$i" } },
                                contentType = { i -> if (lines[i] is PageLine.Heading) 0 else 1 },
                            ) { i ->
                                when (val line = lines[i]) {
                                    is PageLine.Heading -> Text(
                                        line.text,
                                        style = stageText(22, 700, 0.08.em), color = StageColors.Dim,
                                        modifier = Modifier.padding(start = 8.mpx, top = 18.mpx, bottom = 8.mpx),
                                    )
                                    is PageLine.Programme -> ProgrammeRowItem(
                                        vm = vm,
                                        channel = channel,
                                        programme = list[line.index],
                                        programmeIndex = line.index,
                                        indexState = indexState,
                                        onDaysState = onDaysState,
                                        inActionsState = inActionsState,
                                        actionState = actionState,
                                        clock = clock,
                                        formatTime = formatTime,
                                        onActions = onActions,
                                        onWatch = onWatchAndDismiss,
                                        onDismiss = onDismiss,
                                        onPlayFromStart = onPlayFromStart,
                                    )
                                }
                            }
                        }
                    }
                }
                }
                OwnScope { PageHints(inActionsState.value, onDaysState.value) }
            }
        } }
    }
}

@Composable
private fun ProgrammeRowItem(
    vm: EpgViewModel,
    channel: ChannelEntity,
    programme: EpgProgrammeEntity,
    programmeIndex: Int,
    indexState: State<Int>,
    onDaysState: State<Boolean>,
    inActionsState: State<Boolean>,
    actionState: State<Int>,
    clock: State<Long>,
    formatTime: (Long) -> String,
    onActions: (count: Int, run: (Int) -> Boolean) -> Unit,
    onWatch: () -> Unit,
    onDismiss: () -> Unit,
    onPlayFromStart: (EpgProgrammeEntity) -> Unit,
) {
    val selected by remember(programmeIndex, indexState) { derivedStateOf { indexState.value == programmeIndex } }
    val open by remember(selected, onDaysState) { derivedStateOf { selected && !onDaysState.value } }
    if (open) {
        val playFromStart = remember(onDismiss, onPlayFromStart, programme) { { onDismiss(); onPlayFromStart(programme) } }
        OpenProgramme(
            vm, channel, programme, clock, formatTime,
            inActions = inActionsState.value, action = actionState.value,
            onActions = onActions,
            onWatch = onWatch,
            onPlayFromStart = playFromStart,
        )
    } else {
        ProgrammeLine(programme, clock, highlighted = selected, formatTime)
    }
}

@Composable
private fun PageHeader(channel: ChannelEntity, showNumber: Boolean) {
    val title = remember(channel.number, showNumber, channel.name) {
        listOfNotNull(channel.number?.takeIf { showNumber }?.toString(), shownChannelName(channel.name)).joinToString(" · ")
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.mpx)) {
        LivePlate(channel.displayLogoUrl, 84.mpx, 60.mpx, name = channel.name)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = stageText(40, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(stringResource(R.string.content_programme_details), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The days, one per line; the chosen one lights up while the panel holds the remote. */
@Composable
private fun DayPanel(day: Int, focused: Boolean, modifier: Modifier) {
    val a = stageAccent
    val names = listOf(stringResource(R.string.content_epg_today), stringResource(R.string.content_epg_tomorrow))
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.mpx)) {
        PageDays.forEach { d ->
            val chosen = d == day
            val bg = when {
                chosen && focused -> a.focus
                chosen -> StageColors.Raised
                else -> Color.Transparent
            }
            val fg = when {
                chosen && focused -> a.onAccent
                chosen -> a.accent
                else -> StageColors.Muted
            }
            Text(
                names[d], style = stageText(26, 600), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().background(bg, RoundedCornerShape(StageRadii.Row)).padding(horizontal = 20.mpx, vertical = 12.mpx),
            )
        }
    }
}

/** A programme on one line: times, title, the start of its description, a LIVE mark on the one on now. */
@Composable
private fun ProgrammeLine(p: EpgProgrammeEntity, clock: State<Long>, highlighted: Boolean, formatTime: (Long) -> String) {
    val time by remember(p.startMs, p.stopMs, clock) { derivedStateOf { programmeTime(p, clock.value) } }
    val titleColor = if (time == ProgrammeTime.PAST) StageColors.Dim else StageColors.Text
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.mpx)
            .background(if (time == ProgrammeTime.NOW) StageColors.Panel else Color.Transparent, RoundedCornerShape(StageRadii.Row))
            .then(if (highlighted) Modifier.border(2.mpx, StageColors.LineStrong, RoundedCornerShape(StageRadii.Row)) else Modifier)
            .padding(horizontal = 20.mpx, vertical = 12.mpx),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.mpx),
    ) {
        Column(Modifier.width(130.mpx)) {
            Text(formatTime(p.startMs), style = stageText(26, 600), color = if (time == ProgrammeTime.PAST) StageColors.Dim else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatTime(p.stopMs), style = stageText(22, 500), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.weight(1f)) {
            Text(p.title, style = stageText(28, 600).copy(textDirection = TextDirection.Content), color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            p.description?.takeIf { it.isNotBlank() }?.let {
                Text(it.forOneLine(), style = stageText(22, 400).copy(textDirection = TextDirection.Content), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.mpx))
            }
            if (time == ProgrammeTime.NOW) {
                OwnScope { StageProgress(progressOf(p, clock.value), Modifier.width(340.mpx).padding(top = 8.mpx)) }
            }
        }
        if (time == ProgrammeTime.NOW) tv.own.owntv.ui.stage.StageLiveBadge(stringResource(R.string.player_live))
    }
}

/** The programme under the cursor, opened: facts, categories, the whole description and its buttons. */
@Composable
private fun OpenProgramme(
    vm: EpgViewModel,
    channel: ChannelEntity,
    p: EpgProgrammeEntity,
    clock: State<Long>,
    formatTime: (Long) -> String,
    inActions: Boolean,
    action: Int,
    onActions: (count: Int, run: (Int) -> Boolean) -> Unit,
    onWatch: () -> Unit,
    onPlayFromStart: () -> Unit,
) {
    val time by remember(p.startMs, p.stopMs, clock) { derivedStateOf { programmeTime(p, clock.value) } }
    val canCatchup by remember(vm, channel, p.startMs, clock) { derivedStateOf { vm.canCatchup(channel, p, clock.value) } }
    val actionNow = remember(time, canCatchup, p.startMs, p.stopMs) { Snapshot.withoutReadObservation { clock.value } }
    val actions = guideProgrammeActions(
        vm, channel, p, actionNow,
        onWatch = onWatch, onPlayFromStart = onPlayFromStart,
        onPickEpg = {}, onEpgOffset = {}, autoMatch = false,
    )
    val buttons = pageActions(time).map { kind ->
        when (kind) {
            PageAction.WATCH -> Triple(stringResource(R.string.content_epg_watch_channel), true, actions.onWatchChannel)
            PageAction.WATCH_FROM_START -> Triple(stringResource(R.string.content_epg_watch_start), actions.onWatchFromStart != null, { actions.onWatchFromStart?.invoke(); Unit })
            PageAction.RECORD -> Triple(actions.recordLabel, actions.onRecord != null, { actions.onRecord?.invoke(); Unit })
            PageAction.RECORD_SERIES -> Triple(stringResource(R.string.recording_record_series), actions.onSeries != null, { actions.onSeries?.invoke(); Unit })
            PageAction.RECORD_FROM_CATCHUP -> Triple(stringResource(R.string.recording_from_archive), actions.onRecordFromCatchup != null, { actions.onRecordFromCatchup?.invoke(); Unit })
            PageAction.REMIND -> Triple(
                stringResource(if (actions.reminderSet) R.string.content_reminder_set else R.string.content_remind_me),
                actions.onReminder != null, { actions.onReminder?.invoke(); Unit },
            )
        }
    }
    val checked = pageActions(time).map { (it == PageAction.REMIND && actions.reminderSet) || (it == PageAction.RECORD_SERIES && actions.seriesActive) }
    // Read at the moment OK is pressed: after Record the same button stops, and must not record twice.
    val latest = androidx.compose.runtime.rememberUpdatedState(buttons)
    LaunchedEffect(buttons.size) {
        onActions(buttons.size) { i -> latest.value.getOrNull(i)?.takeIf { it.second }?.let { it.third(); true } ?: false }
    }
    val length = p.details.lengthMin?.let { stringResource(R.string.player_duration_minutes, it) }
    val facts = listOfNotNull(
        stringResource(R.string.content_live_now).takeIf { time == ProgrammeTime.NOW },
        stringResource(R.string.content_live_time_range_plain, formatTime(p.startMs), formatTime(p.stopMs)),
    ) + programmeFacts(p.details, length)
    // The block has the focus until one of its buttons does. Then it steps back and the button is filled.
    val outer = LocalStagePalette.current
    CompositionLocalProvider(LocalStagePalette provides if (inActions) outer else outer.onFocus) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.mpx)
            .background(if (inActions) outer.raised else outer.focusFill, RoundedCornerShape(StageRadii.Row))
            .padding(horizontal = 24.mpx, vertical = 20.mpx),
        horizontalArrangement = Arrangement.spacedBy(20.mpx),
    ) {
        Column(Modifier.width(130.mpx)) {
            Text(formatTime(p.startMs), style = stageText(26, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatTime(p.stopMs), style = stageText(22, 500), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.weight(1f)) {
            Text(p.title, style = stageText(34, 700, (-0.5).mpxSp).copy(textDirection = TextDirection.Content), color = StageColors.Text)
            Text(facts.joinToString(" · "), style = stageText(24, 500), color = StageColors.Muted, modifier = Modifier.padding(top = 6.mpx))
            if (time == ProgrammeTime.NOW) {
                OwnScope { StageProgress(progressOf(p, clock.value), Modifier.width(560.mpx).padding(top = 10.mpx)) }
            }
            val tags = p.details.categoryList
            if (tags.isNotEmpty()) {
                FlowRow(Modifier.padding(top = 12.mpx), horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalArrangement = Arrangement.spacedBy(8.mpx)) {
                    tags.forEach { StageTag(it) }
                }
            }
            p.description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it, style = stageText(24, 400).copy(lineHeight = 35.mpxSp, textDirection = TextDirection.Content),
                    color = StageColors.ItemText, modifier = Modifier.padding(top = 12.mpx).widthIn(max = 1300.mpx),
                )
            }
            FlowRow(Modifier.padding(top = 16.mpx), horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalArrangement = Arrangement.spacedBy(10.mpx)) {
                buttons.forEachIndexed { i, (label, enabled, _) ->
                    val on = inActions && i == action
                    Text(
                        (if (checked[i]) "✓ " else "") + label,
                        style = stageText(24, 600), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = when { on -> outer.focusInk; enabled -> StageColors.Text; else -> StageColors.Dim },
                        modifier = Modifier
                            .background(if (on) outer.focusFill else StageColors.Ink.copy(alpha = 0.08f), RoundedCornerShape(StageRadii.Row))
                            .padding(horizontal = 18.mpx, vertical = 10.mpx),
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun PageHints(inActions: Boolean, onDays: Boolean) {
    val hints = when {
        inActions -> listOf("◀ ▶" to stringResource(R.string.settings_key_actions), stringResource(R.string.common_back) to stringResource(R.string.content_key_programmes))
        onDays -> listOf("▲ ▼" to stringResource(R.string.content_key_browse), HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.content_key_programmes), stringResource(R.string.common_back) to stringResource(R.string.content_close))
        else -> listOf("▲ ▼" to stringResource(R.string.content_key_programmes), HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.settings_key_actions), stringResource(R.string.common_back) to stringResource(R.string.content_close))
    }
    tv.own.owntv.ui.stage.StageKeyHints(hints, modifier = Modifier.padding(top = 14.mpx))
}

private fun progressOf(p: EpgProgrammeEntity, now: Long): Float =
    if (p.stopMs <= p.startMs) 0f else ((now - p.startMs).toFloat() / (p.stopMs - p.startMs)).coerceIn(0f, 1f)
