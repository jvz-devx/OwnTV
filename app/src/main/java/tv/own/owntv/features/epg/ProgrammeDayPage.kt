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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.CatchupJumps
import tv.own.owntv.core.live.CatchupWindow
import tv.own.owntv.core.parser.EpgDetails
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.player.shownChannelName
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.focusWhenThere
import tv.own.owntv.ui.format.forOneLine
import tv.own.owntv.ui.format.rememberBestDateFormatter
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

/**
 * The row to stay on when the same day is read again with other programmes in it: the one that starts at [startMs],
 * else the one that runs then, else the first.
 */
internal fun indexAfterReload(list: List<EpgProgrammeEntity>, startMs: Long): Int =
    list.indexOfLast { it.startMs <= startMs }.coerceAtLeast(0)

/** What was read for the day that starts at [dayStart]. */
private class DayList(val dayStart: Long, val programmes: List<EpgProgrammeEntity>)

internal enum class PageAction { WATCH, WATCH_FROM_START, RECORD, RECORD_SERIES, RECORD_FROM_CATCHUP, REMIND }

/** The buttons an open programme shows, by where it sits; ones the channel cannot do are dimmed, not hidden. */
internal fun pageActions(time: ProgrammeTime): List<PageAction> = when (time) {
    ProgrammeTime.PAST -> listOf(PageAction.WATCH_FROM_START, PageAction.RECORD_FROM_CATCHUP)
    ProgrammeTime.NOW -> listOf(PageAction.WATCH, PageAction.WATCH_FROM_START, PageAction.RECORD, PageAction.RECORD_SERIES)
    ProgrammeTime.LATER -> listOf(PageAction.REMIND, PageAction.RECORD, PageAction.RECORD_SERIES)
}

private const val DAY_MS = 24L * 60 * 60 * 1000

/** The guide never runs further ahead than tomorrow on this page. */
private const val NEWEST_DAY = 1

/**
 * The oldest day the page offers, as an offset from today (0 or less). A catch-up channel goes back as far
 * as its archive does; one without keeps yesterday, which is what its stored guide still shows. The depth
 * is core's [CatchupWindow], which "Watch from start" follows too, so a day listed here is a day the
 * channel can play.
 */
internal fun oldestDay(channel: ChannelEntity): Int {
    if (!channel.catchup) return -1
    val windowSec = CatchupWindow.days(channel.catchupDays) * 24 * 3600
    return -(CatchupJumps.selectableDays(windowSec) - 1)
}

/** Local midnight of the day [offset] days from [today]; the noon step keeps a 23 or 25 hour day from slipping a date. */
private fun dayStartAt(today: Long, offset: Int): Long = localMidnight(today + offset * DAY_MS + DAY_MS / 2)

/** The time the page's days cover for [channel]: from the start of its oldest day to the end of tomorrow. */
internal fun archivePageSpan(channel: ChannelEntity, nowMs: Long): LongRange {
    val today = localMidnight(nowMs)
    return dayStartAt(today, oldestDay(channel)) until dayStartAt(today, NEWEST_DAY + 1)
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
private sealed interface PageLine {
    data class Heading(val text: String) : PageLine
    data class Programme(val index: Int) : PageLine
}

/**
 * Program details as a full page: one channel's day, every programme one line, the one under the cursor
 * opened in place with its facts, categories, whole description and what it can do. The days stand in a
 * panel at the left, tomorrow on top, then today and back as far as the channel's archive goes (see [oldestDay]);
 * today is grouped Earlier · On now · Later.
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
    /** The day to open on when no programme is asked for: 0 today, -1 yesterday. */
    startDay: Int = 0,
    onWatch: () -> Unit,
    onPlayFromStart: (EpgProgrammeEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val today = remember { localMidnight(System.currentTimeMillis()) }
    val oldest = remember(channel.id) { oldestDay(channel) }
    var day by remember {
        mutableIntStateOf(
            focusStartMs?.let { daysBetween(today, localMidnight(it)).toInt() }?.coerceIn(oldest, NEWEST_DAY)
                ?: startDay.coerceIn(oldest, NEWEST_DAY),
        )
    }
    var wanted by remember { mutableStateOf(focusStartMs) }
    val dayStart = dayStartAt(today, day)
    // The day ends at the next local midnight, so a 23 or 25 hour day neither loses nor doubles an hour.
    val dayEnd = dayStartAt(today, day + 1)
    // Bumped when the provider's archive adds past days of this channel, so the shown day is read again.
    var archiveRevision by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    var inActions by remember { mutableStateOf(false) }
    var action by remember { mutableIntStateOf(0) }
    // A CH+ / CH− page or a jump to an end scrolls at once: animating a long way janks on low-end TVs.
    var pagingJump by remember { mutableStateOf(false) }
    // The list and the row of the cursor change together, so a key can never act on a row of the list before.
    val read by produceState<DayList?>(null, dayStart, archiveRevision) {
        val programmes = try {
            vm.dayProgrammes(channel, dayStart, dayEnd)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("ProgrammeDayPage", "Day read failed channelId=${channel.id}", e)
            value?.takeIf { it.dayStart == dayStart }?.programmes.orEmpty()
        }
        // The archive arrived for the day that is open: stay on the programme, with its buttons open.
        val open = value?.takeIf { it.dayStart == dayStart }?.programmes?.getOrNull(index)
        if (open != null) {
            index = indexAfterReload(programmes, open.startMs)
            if (programmes.getOrNull(index)?.startMs != open.startMs) inActions = false
            pagingJump = true
        } else {
            index = openingIndex(programmes, wanted, now)
            wanted = null
            inActions = false
        }
        value = DayList(dayStart, programmes)
    }
    // Another day has nothing to show until it is read. The same day keeps its list until the new one is there.
    val loaded = read?.takeIf { it.dayStart == dayStart }?.programmes
    val list = loaded.orEmpty()
    // The stored guide lacks the provider's past days: ask for them once, as the Guide's rows do.
    LaunchedEffect(channel.id) {
        if (channel.catchup) vm.requestArchiveGuide(channel)
        vm.archiveGuideAdded.collect { id -> if (id == channel.id) archiveRevision++ }
    }

    // Leaving the app closes the categories the PIN opened. A page on a channel of one closes with it.
    val sealedFolders = koinViewModel<LiveViewModel>().sealedFolders
    LaunchedEffect(channel.id) {
        sealedFolders.filterNotNull().map { channel.categoryId in it }.dropWhile { it }.first { it }
        onDismiss()
    }

    // The days panel holds the remote when the page opens on a day rather than on a programme.
    var onDays by remember { mutableStateOf(focusStartMs == null && startDay != 0) }
    val dayOrder = remember(oldest) { dayPanelOrder(oldest) }

    val earlier = stringResource(R.string.content_programmes_earlier)
    val onNow = stringResource(R.string.home_row_on_now)
    val later = stringResource(R.string.content_programmes_later)
    val lines = remember(list, day, now) {
        buildList {
            var last: ProgrammeTime? = null
            list.forEachIndexed { i, p ->
                val t = programmeTime(p, now)
                if (day == 0 && t != last) {
                    add(PageLine.Heading(when (t) { ProgrammeTime.PAST -> earlier; ProgrammeTime.NOW -> onNow; ProgrammeTime.LATER -> later }))
                    last = t
                }
                add(PageLine.Programme(i))
            }
        }
    }
    // One for all the rows: a formatter is slow to make.
    val formatTime = rememberSystemTimeFormatter()
    val listState = rememberLazyListState()
    LaunchedEffect(index, lines) {
        val line = lines.indexOfFirst { it is PageLine.Programme && it.index == index }
        if (line < 0) return@LaunchedEffect
        val to = (line - 2).coerceAtLeast(0)
        runCatching { if (pagingJump) listState.scrollToItem(to) else listState.animateScrollToItem(to) }
        pagingJump = false
    }
    val settingsVm: SettingsViewModel = koinViewModel()
    val chNavEnabled by settingsVm.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by settingsVm.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by settingsVm.chNavDownSkip.collectAsStateWithLifecycle()

    // The open programme's buttons, filled in by the open row (they read the guide's live state).
    var runAction by remember { mutableStateOf<(Int) -> Boolean>({ false }) }
    var actionCount by remember { mutableIntStateOf(0) }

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
                            inActions -> inActions = false
                            else -> onDismiss()
                        }
                        isOk -> when {
                            onDays -> if (list.isNotEmpty()) onDays = false
                            !inActions -> if (list.isNotEmpty() && actionCount > 0) { inActions = true; action = 0 }
                            else -> runAction(action)
                        }
                        e.key == Key.DirectionUp -> when {
                            inActions -> inActions = false
                            onDays -> dayOrder.getOrNull(dayOrder.indexOf(day) - 1)?.let { day = it }
                            else -> index = (index - 1).coerceAtLeast(0)
                        }
                        e.key == Key.DirectionDown -> when {
                            inActions -> inActions = false
                            onDays -> dayOrder.getOrNull(dayOrder.indexOf(day) + 1)?.let { day = it }
                            else -> index = (index + 1).coerceAtMost((list.size - 1).coerceAtLeast(0))
                        }
                        // Reading direction: the days panel is at the start, the programmes and their buttons after it.
                        e.key.horizontalDirection(layoutDirection) == HorizontalDirection.END -> when {
                            onDays -> if (list.isNotEmpty()) onDays = false
                            !inActions -> if (list.isNotEmpty() && actionCount > 0) { inActions = true; action = 0 }
                            else -> action = (action + 1).coerceAtMost(actionCount - 1)
                        }
                        e.key.horizontalDirection(layoutDirection) == HorizontalDirection.START -> when {
                            inActions -> if (action == 0) inActions = false else action--
                            !onDays -> onDays = true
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
                    currentTargetIndex = { index },
                    onJumpToIndex = { i -> pagingJump = true; inActions = false; onDays = false; index = i },
                )
                .focusable(),
        ) {
            Column(Modifier.fillMaxSize().padding(start = 120.mpx, end = 120.mpx, top = 56.mpx, bottom = 40.mpx)) {
                PageHeader(channel, showNumber)
                Row(Modifier.weight(1f).fillMaxWidth().padding(top = 24.mpx), horizontalArrangement = Arrangement.spacedBy(32.mpx)) {
                DayPanel(dayOrder, day, today, onDays, Modifier.width(280.mpx).fillMaxHeight())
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
                            items(lines.size, key = { i -> lines[i].let { if (it is PageLine.Programme) "p${it.index}-${list[it.index].startMs}" else "h$i" } }) { i ->
                                when (val line = lines[i]) {
                                    is PageLine.Heading -> Text(
                                        line.text.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
                                        style = stageText(22, 700, 0.08.em), color = StageColors.Dim,
                                        modifier = Modifier.padding(start = 8.mpx, top = 18.mpx, bottom = 8.mpx),
                                    )
                                    is PageLine.Programme -> {
                                        val p = list[line.index]
                                        val open = line.index == index && !onDays
                                        if (open) {
                                            OpenProgramme(
                                                vm, channel, p, now, formatTime,
                                                inActions = inActions, action = action,
                                                onActions = { count, run -> actionCount = count; runAction = run },
                                                onWatch = { onDismiss(); onWatch() },
                                                onPlayFromStart = { onDismiss(); onPlayFromStart(p) },
                                            )
                                        } else {
                                            ProgrammeLine(p, now, highlighted = line.index == index, formatTime)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
                PageHints(inActions, onDays)
            }
        } }
    }
}

@Composable
private fun PageHeader(channel: ChannelEntity, showNumber: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.mpx)) {
        LivePlate(channel.displayLogoUrl, 84.mpx, 60.mpx, name = channel.name)
        Column(Modifier.weight(1f)) {
            Text(
                listOfNotNull(channel.number?.takeIf { showNumber }?.toString(), shownChannelName(channel.name)).joinToString(" · "),
                style = stageText(40, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(stringResource(R.string.content_programme_details), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The panel's days top to bottom, newest first: tomorrow, today, then back to the oldest the archive holds. */
internal fun dayPanelOrder(oldest: Int): List<Int> = listOf(NEWEST_DAY) + (0 downTo oldest)

/** The days of the archive, one per line; the chosen one stays in view and lights up while the panel holds the remote. */
@Composable
private fun DayPanel(days: List<Int>, day: Int, today: Long, focused: Boolean, modifier: Modifier) {
    val a = stageAccent
    val todayLabel = stringResource(R.string.content_epg_today)
    val yesterdayLabel = stringResource(R.string.content_epg_yesterday)
    val tomorrowLabel = stringResource(R.string.content_epg_tomorrow)
    // Weekday and date in the system's own pattern, so an older day needs no translated string.
    val weekdayDate = rememberBestDateFormatter("EEEd")
    val state = rememberLazyListState()
    LaunchedEffect(day, days) { runCatching { state.animateScrollToItem((days.indexOf(day) - 3).coerceAtLeast(0)) } }
    LazyColumn(state = state, modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.mpx), contentPadding = PaddingValues(bottom = 80.mpx)) {
        items(days.size, key = { days[it] }) { i ->
            val d = days[i]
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
                when (d) {
                    0 -> todayLabel
                    -1 -> yesterdayLabel
                    NEWEST_DAY -> tomorrowLabel
                    else -> weekdayDate(dayStartAt(today, d) + DAY_MS / 2)
                },
                style = stageText(26, 600), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().background(bg, RoundedCornerShape(StageRadii.Row)).padding(horizontal = 20.mpx, vertical = 12.mpx),
            )
        }
    }
}

/** A programme on one line: times, title, the start of its description, a LIVE mark on the one on now. */
@Composable
private fun ProgrammeLine(p: EpgProgrammeEntity, now: Long, highlighted: Boolean, formatTime: (Long) -> String) {
    val time = programmeTime(p, now)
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
            if (time == ProgrammeTime.NOW) StageProgress(progressOf(p, now), Modifier.width(340.mpx).padding(top = 8.mpx))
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
    now: Long,
    formatTime: (Long) -> String,
    inActions: Boolean,
    action: Int,
    onActions: (count: Int, run: (Int) -> Boolean) -> Unit,
    onWatch: () -> Unit,
    onPlayFromStart: () -> Unit,
) {
    val time = programmeTime(p, now)
    val actions = guideProgrammeActions(
        vm, channel, p, now,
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
    // The stored copy carries the synopsis and details; the times stay this row's (they carry the EPG offset).
    val full by produceState<EpgProgrammeEntity?>(null, p.id) { value = if (p.description == null && p.id > 0) vm.programmeFull(p.id) else null }
    val shown = full?.copy(startMs = p.startMs, stopMs = p.stopMs) ?: p
    val length = shown.details.lengthMin?.let { stringResource(R.string.player_duration_minutes, it) }
    val facts = listOfNotNull(
        stringResource(R.string.content_live_now).takeIf { time == ProgrammeTime.NOW },
        stringResource(R.string.content_live_time_range_plain, formatTime(shown.startMs), formatTime(shown.stopMs)),
    ) + programmeFacts(shown.details, length)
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
            Text(formatTime(shown.startMs), style = stageText(26, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatTime(shown.stopMs), style = stageText(22, 500), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.weight(1f)) {
            Text(shown.title, style = stageText(34, 700, (-0.5).mpxSp).copy(textDirection = TextDirection.Content), color = StageColors.Text)
            Text(facts.joinToString(" · "), style = stageText(24, 500), color = StageColors.Muted, modifier = Modifier.padding(top = 6.mpx))
            if (time == ProgrammeTime.NOW) StageProgress(progressOf(shown, now), Modifier.width(560.mpx).padding(top = 10.mpx))
            val tags = shown.details.categoryList
            if (tags.isNotEmpty()) {
                FlowRow(Modifier.padding(top = 12.mpx), horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalArrangement = Arrangement.spacedBy(8.mpx)) {
                    tags.forEach { StageTag(it) }
                }
            }
            shown.description?.takeIf { it.isNotBlank() }?.let {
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
