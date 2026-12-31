package tv.own.owntv.features.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.sports.CalendarMonth
import tv.own.owntv.core.sports.CalendarStatus
import tv.own.owntv.core.sports.MatchNotifications
import tv.own.owntv.core.sports.SportsCatalog
import tv.own.owntv.core.sports.WatchOption
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.core.sports.model.MatchState
import tv.own.owntv.core.sports.model.Sport
import tv.own.owntv.features.more.LibraryFrame
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** Sports whose one-league month shows the day's pairings ("ARS – EVE") in each cell, not a count. */
private val PAIRING_SPORTS = setOf(
    Sport.SOCCER, Sport.BASKETBALL, Sport.HOCKEY, Sport.FOOTBALL, Sport.BASEBALL, Sport.RUGBY,
    Sport.RUGBY_LEAGUE, Sport.AUSSIE_RULES, Sport.VOLLEYBALL, Sport.LACROSSE,
)

/** How far back the arrows go while ESPN's season start is not known (cricket has none). */
private const val MONTHS_BACK_UNKNOWN = 12L

/** Where the focus is on the Calendar, for the key hints. */
private enum class CalendarFocus { ELSEWHERE, GRID, LIST }

/** Focus state for the Calendar tab; hints read [focusAt] and [focusedKey] inside their own scope. */
private class CalendarFocusState {
    var focusAt by mutableStateOf(CalendarFocus.ELSEWHERE)
    var focusedKey by mutableStateOf<String?>(null)
    /** Last focused row key in the open day, so ▶ from the month returns to it without recomposing. */
    var lastRow: String? = null
}

/** Focus requesters per match key for one open day; modifiers live in keyed item composition. */
private class CalendarRowFocus(
    private val gridFocus: FocusRequester,
    private val focusState: CalendarFocusState,
) {
    private val keys = KeyFocus()

    fun requester(key: String): FocusRequester = keys.requester(key)

    fun retain(activeKeys: Set<String>, keep: String? = null) = keys.retain(activeKeys, keep)

    fun modifier(key: String): Modifier =
        Modifier
            .focusRequester(keys.requester(key))
            .focusProperties { start = gridFocus }
            .onFocusChanged {
                if (it.isFocused) {
                    focusState.focusAt = CalendarFocus.LIST
                    focusState.focusedKey = key
                    focusState.lastRow = key
                } else if (focusState.focusedKey == key) {
                    focusState.focusAt = CalendarFocus.ELSEWHERE
                    focusState.focusedKey = null
                }
            }
}

/**
 * The Calendar tab: the month on the left, the chosen day's matches on the right. Only the followed
 * leagues the chips let through. In the month ◀ ▶ move a day, ▲ ▼ a week (past the last week the month
 * turns; above the first, the month's own buttons), OK or ▶ from the last column goes into the day's
 * list, ◀ comes back. A row: OK opens the match (or shows a hidden score first), Hold OK the menu.
 * Months go back to the season's start. Today and tomorrow are kept live from the Scores board.
 */
@Composable
internal fun SportsCalendarScreen(
    vm: SportsViewModel,
    frame: TabFrame,
    onOpenMatch: (Match) -> Unit,
    onOpenTeam: (TeamRef) -> Unit,
    onOpenLeague: (String) -> Unit,
    restoreKey: String?,
    modifier: Modifier = Modifier,
) {
    val filter = rememberChipFilter(vm)
    val config = filter.config
    val day by vm.calendarDay.collectAsStateWithLifecycle()
    // Keep one YearMonth and one LocalDate instance while the month/day stays the same so MonthGrid can skip.
    val month = remember(day.year, day.monthValue) { YearMonth.from(day) }
    val minuteTick by vm.minuteTick.collectAsStateWithLifecycle()
    val zone = rememberTimeZone()
    val today = rememberToday(minuteTick, zone)
    val thisMonth = remember(today) { YearMonth.from(today) }
    val keys = filter.leagueKeys
    val cricket = keys.any { SportsCatalog.league(it)?.sport == Sport.CRICKET }
    // Cricket's feed is per day: the chosen day is fetched first. Other feeds are per month.
    // Include [zone] so a device time-zone change restarts core's local-day grouping.
    LaunchedEffect(keys, month, if (cricket) day else null, zone) {
        vm.showMonth(keys.toSet(), month, if (cricket) day else null, zone)
    }
    val cal = vm.calendarMonth.collectAsStateWithLifecycle().value?.takeIf { it.month == month }
    val days = remember(cal, filter) { cal?.days.orEmpty().mapValues { (_, l) -> l.filter(filter::passes) }.filterValues { it.isNotEmpty() } }
    val totalMatches = remember(days) { days.values.sumOf { it.size } }
    val sortedDays = remember(days) { days.keys.sorted() }

    // The earliest season start seen for these leagues stops the arrows.
    var seasonStart by remember(keys) { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(cal?.seasonStart) { cal?.seasonStart?.let { s -> seasonStart = seasonStart?.let { minOf(it, s) } ?: s } }
    val minMonth = remember(seasonStart, thisMonth) {
        (seasonStart?.let(YearMonth::from) ?: thisMonth.minusMonths(MONTHS_BACK_UNKNOWN)).let { if (it > thisMonth) thisMonth else it }
    }
    val go = remember(vm, minMonth) {
        { to: LocalDate ->
            if (YearMonth.from(to) < minMonth) false
            else {
                vm.calendarDay.value = to
                true
            }
        }
    }

    val locale = LocalConfiguration.current.locales[0]
    val oneLeague = keys.singleOrNull()?.let(SportsCatalog::league)
    val focusState = remember { CalendarFocusState() }
    remember(day) { focusState.lastRow = restoreKey }
    val revealed = remember { mutableStateListOf<String>() }
    var menuFor by remember { mutableStateOf<Match?>(null) }
    var menuChannels by remember { mutableStateOf<List<WatchOption>>(emptyList()) }
    LaunchedEffect(menuFor) { menuChannels = menuFor?.let { vm.channelsFound(it) }.orEmpty() }
    val gridFocus = remember { FocusRequester() }
    // Scoped to the chosen day so browsing across days drops previous days' focus requesters.
    val rowFocus = remember(day, gridFocus, focusState) { CalendarRowFocus(gridFocus, focusState) }
    // Back from a match lands on the row it was opened from.
    LaunchedEffect(restoreKey) {
        val key = restoreKey ?: return@LaunchedEffect
        for (attempt in 0 until 10) {
            withFrameNanos { }
            if (runCatching { rowFocus.requester(key).requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
        runCatching { gridFocus.requestFocus() }
    }

    val calLayoutDirection = LocalLayoutDirection.current
    val dayMatches = days[day].orEmpty()
    val dayMatchKeys = remember(dayMatches) { dayMatches.mapTo(HashSet(dayMatches.size * 2)) { it.key } }
    LaunchedEffect(rowFocus, dayMatchKeys, restoreKey) {
        rowFocus.retain(dayMatchKeys, restoreKey)
    }
    val dayGroups = remember(dayMatches, filter) {
        dayMatches.groupBy { it.feed }.toList()
            .sortedWith { a, b -> filter.ranks.compare(a.second.first().sport, a.first, b.second.first().sport, b.first) }
    }
    val firstDayKey = dayGroups.firstOrNull()?.second?.firstOrNull()?.key
    val nextAfter = remember(days, sortedDays, day) {
        if (day in days) null
        else sortedDays.firstOrNull { it > day }?.let { days[it]?.firstOrNull() }
    }
    val reminders by vm.reminderSet.collectAsStateWithLifecycle()
    val spoilerHidden = { m: Match -> config.spoilerFree && m.state == MatchState.POST && m.key !in revealed }
    val firstDay = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekdayNames = remember(firstDay, locale) { List(7) { i -> firstDay.plus(i.toLong()).getDisplayName(TextStyle.SHORT, locale) } }
    val columnOf = remember(firstDay) { { d: LocalDate -> (d.dayOfWeek.value - firstDay.value + 7) % 7 } }

    SportsTabFrame(
        vm = vm, frame = frame, filter = filter, modifier = modifier,
        hints = {
            when (focusState.focusAt) {
                CalendarFocus.GRID -> listOf(
                    stringResource(R.string.common_ok) to stringResource(R.string.sports_hint_day_matches),
                    "◀▶" to stringResource(R.string.sports_hint_day),
                    "▲▼" to stringResource(R.string.sports_hint_week),
                    stringResource(R.string.common_back) to stringResource(R.string.sports_tab_scores),
                )
                CalendarFocus.LIST -> {
                    val focused = focusState.focusedKey?.let { key -> dayMatches.firstOrNull { it.key == key } }
                    listOf(
                        stringResource(R.string.common_ok) to stringResource(if (focused?.let(spoilerHidden) == true) R.string.sports_hint_show_score else R.string.sports_hint_match_page),
                        stringResource(R.string.content_key_hold_ok) to stringResource(R.string.sports_hint_follow_remind),
                        HorizontalDirection.START.arrow(calLayoutDirection) to stringResource(R.string.sports_hint_back_to_day),
                    )
                }
                CalendarFocus.ELSEWHERE -> listOf(stringResource(R.string.common_back) to stringResource(R.string.sports_tab_scores))
            }
        },
        subtitle = { CalendarSubtitle(month, filter, oneLeague?.name, locale) },
    ) {
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = frame.contentStart, end = StageFrame.End, top = 16.mpx, bottom = StageFrame.BodyBottom),
            horizontalArrangement = Arrangement.spacedBy(32.mpx),
        ) {
            // --- The month ---------------------------------------------------------------------------
            Column(Modifier.width(980.mpx).fillMaxHeight()) {
                MonthHead(
                    month = month, locale = locale, cal = cal, total = totalMatches,
                    canGoBack = month > minMonth,
                    onMonth = { m -> go(if (m == thisMonth) today else m.atDay(1)) },
                    onToday = { go(today) },
                )
                Row(Modifier.fillMaxWidth().padding(top = 14.mpx), horizontalArrangement = Arrangement.spacedBy(6.mpx)) {
                    weekdayNames.forEach { label ->
                        Text(
                            label,
                            style = stageText(22, 700), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 8.mpx),
                        )
                    }
                }
                CalendarMonthBox(
                    month = month, day = day, today = today, days = days, dayMatchKeys = dayMatchKeys, firstDayKey = firstDayKey, filter = filter,
                    pairings = oneLeague != null && oneLeague.sport in PAIRING_SPORTS,
                    firstDay = firstDay, columnOf = columnOf, gridFocus = gridFocus, rowFocus = rowFocus,
                    focusState = focusState, layoutDirection = calLayoutDirection, go = go,
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.mpx),
                )
            }

            // --- The chosen day ----------------------------------------------------------------------
            DayPanel(
                day = day, today = today, zone = zone, matches = dayMatches, groups = dayGroups, cal = cal, filter = filter, locale = locale,
                nextAfter = nextAfter,
                onOpenLeague = onOpenLeague, gridFocus = gridFocus, openAt = restoreKey,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) { m ->
                val rowMod = remember(rowFocus, m.key) { rowFocus.modifier(m.key) }
                CalendarRow(
                    m = m, filter = filter, reminders = reminders, zone = zone,
                    hidden = spoilerHidden(m),
                    onClick = { if (spoilerHidden(m)) revealed.add(m.key) else onOpenMatch(m) },
                    onHold = { menuFor = m },
                    modifier = rowMod,
                )
            }
        }
    }

    RefocusWhenGone({ focusState.focusedKey }, dayMatchKeys) { runCatching { gridFocus.requestFocus() } }

    menuFor?.let { m ->
        MatchMenu(
            match = m, config = config, channels = menuChannels, now = System.currentTimeMillis(),
            onFollow = { vm.toggleTeam(it) },
            onRemind = { vm.remind(m, menuChannels) },
            onOpenTeam = onOpenTeam,
            onOpenMatch = { onOpenMatch(m) },
            onDismiss = { menuFor = null },
        )
    }
}

/** Own scope for the grid's focus flag so moving between the month and the day list does not recompose the page. */
@Composable
private fun CalendarMonthBox(
    month: YearMonth,
    day: LocalDate,
    today: LocalDate,
    days: Map<LocalDate, List<Match>>,
    dayMatchKeys: Set<String>,
    firstDayKey: String?,
    filter: ChipFilter,
    pairings: Boolean,
    firstDay: DayOfWeek,
    columnOf: (LocalDate) -> Int,
    gridFocus: FocusRequester,
    rowFocus: CalendarRowFocus,
    focusState: CalendarFocusState,
    layoutDirection: androidx.compose.ui.unit.LayoutDirection,
    go: (LocalDate) -> Boolean,
    modifier: Modifier,
) {
    var gridFocused by remember { mutableStateOf(false) }
    fun dayEntryRequester(): FocusRequester? {
        val key = focusState.lastRow?.takeIf { it in dayMatchKeys } ?: firstDayKey ?: return null
        return rowFocus.requester(key)
    }
    MonthGrid(
        month = month, day = day, today = today, days = days, filter = filter,
        pairings = pairings, focused = gridFocused, firstDay = firstDay, columnOf = columnOf,
        modifier = modifier
            .focusRequester(gridFocus)
            .focusProperties {
                end = dayEntryRequester() ?: FocusRequester.Cancel
            }
            .onFocusChanged {
                gridFocused = it.isFocused
                if (it.isFocused) focusState.focusAt = CalendarFocus.GRID
                else if (focusState.focusAt == CalendarFocus.GRID) focusState.focusAt = CalendarFocus.ELSEWHERE
            }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionUp -> YearMonth.from(day.minusDays(7)) == month && go(day.minusDays(7))
                    Key.DirectionDown -> { go(day.plusDays(7)); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        dayEntryRequester()?.let { runCatching { it.requestFocus() } }
                        true
                    }
                    else -> when (e.key.horizontalDirection(layoutDirection)) {
                        HorizontalDirection.START -> go(day.minusDays(1))
                        HorizontalDirection.END -> columnOf(day) != 6 && go(day.plusDays(1))
                        null -> false
                    }
                }
            }
            .focusable(),
    )
}

/** "**October 2026** · Premier League · Scores: ESPN". */
@Composable
private fun CalendarSubtitle(month: YearMonth, filter: ChipFilter, leagueName: String?, locale: Locale) {
    val lead = StageColors.Body
    val sep = stringResource(R.string.content_epg_bits_separator)
    val scope = leagueName ?: filter.oneSport?.let { sportLabel(it) } ?: stringResource(R.string.sports_my_teams).takeIf { filter.myTeams && filter.chips.size == 1 }
    val credit = stringResource(R.string.sports_scores_espn)
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = lead, fontWeight = FontWeight.SemiBold)) { append(monthTitle(month, locale)) }
            if (scope != null) { append(sep); append(scope) }
            append(sep)
            withStyle(SpanStyle(color = StageColors.Dim)) { append(credit) }
        },
        style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** ‹ "October 2026" › and Today, then the month's count (or "Loading October…") on the right. */
@Composable
private fun MonthHead(
    month: YearMonth,
    locale: Locale,
    cal: CalendarMonth?,
    total: Int,
    canGoBack: Boolean,
    onMonth: (YearMonth) -> Unit,
    onToday: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(52.mpx).focusGroup(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
        ArrowButton(OwnTVIcon.CHEVRON_LEFT, enabled = canGoBack) { onMonth(month.minusMonths(1)) }
        Text(monthTitle(month, locale), style = stageText(28, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 250.mpx))
        ArrowButton(OwnTVIcon.CHEVRON, enabled = true) { onMonth(month.plusMonths(1)) }
        SportsChip(stringResource(R.string.content_epg_today), on = false, modifier = Modifier.padding(start = 6.mpx)) { onToday() }
        Spacer(Modifier.weight(1f))
        val sum = if (cal == null || cal.status == CalendarStatus.Loading) {
            stringResource(R.string.sports_loading_month, month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale))
        } else pluralStringResource(R.plurals.sports_hub_matches, total, total)
        Text(sum, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A month arrow. */
@Composable
private fun ArrowButton(icon: OwnTVIcon, enabled: Boolean, onClick: () -> Unit) {
    StageSurface(
        onClick = onClick, radius = StageRadii.Tool, enabled = enabled, contentAlignment = Alignment.Center,
        modifier = Modifier.size(52.mpx).alpha(if (enabled) 1f else 0.4f),
        idle = Modifier.background(StageColors.ControlFill, RoundedCornerShape(StageRadii.Tool)),
    ) { focused ->
        tv.own.owntv.ui.components.OwnTVIcon(icon, if (focused) stageAccent.onAccent else StageColors.Body, Modifier.size(26.mpx))
    }
}

/**
 * The month's weeks, the cells filling the height. Each day shows its matches per sport
 * ("⚽ 14 · 🏀 11"), or with one league its pairings ("ARS – EVE", two, then "+3"); ★ for a day one of
 * My teams plays, a red dot while something is live. Past days dimmed, today with a mark behind its number, the chosen day
 * in the accent (in the focus colours while the month has the focus). One focus target: the keys move the day.
 */
@Composable
private fun MonthGrid(
    month: YearMonth,
    day: LocalDate,
    today: LocalDate,
    days: Map<LocalDate, List<Match>>,
    filter: ChipFilter,
    pairings: Boolean,
    focused: Boolean,
    firstDay: DayOfWeek,
    columnOf: (LocalDate) -> Int,
    modifier: Modifier,
) {
    // Kept per month so every unchanged DayCell receives the same LocalDate instance and skips.
    val cells = remember(month, firstDay) {
        val first = month.atDay(1)
        val lead = columnOf(first)
        val start = first.minusDays(lead.toLong())
        val weeks = (lead + month.lengthOfMonth() + 6) / 7
        Array(weeks * 7) { i -> start.plusDays(i.toLong()) }
    }
    val weeks = cells.size / 7
    val shape = remember { RoundedCornerShape(StageRadii.Row) }
    val accent = stageAccent.accent
    BoxWithConstraints(modifier) {
        val gap = 6.mpx
        val cellHeight = (maxHeight - gap * (weeks - 1)) / weeks
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            repeat(weeks) { w ->
                Row(Modifier.fillMaxWidth().height(cellHeight), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(7) { c ->
                        val d = cells[w * 7 + c]
                        val inMonth = d.monthValue == month.monthValue && d.year == month.year
                        val under = d == day && focused
                        val look = when {
                            !inMonth -> Modifier
                            under -> Modifier.background(stageAccent.focus, shape)
                            d == day -> Modifier.background(accent.copy(alpha = 0.16f), shape).border(3.mpx, accent, shape)
                            else -> Modifier.background(StageColors.Panel, shape)
                        }
                        val palette = LocalStagePalette.current
                        Box(Modifier.weight(1f).fillMaxHeight().then(look).padding(horizontal = 10.mpx, vertical = 8.mpx)) {
                            // The whole month is one focus target, so the day under it takes the focus colours by hand.
                            CompositionLocalProvider(LocalStagePalette provides if (under) palette.onFocus else palette) {
                                DayCell(d, inMonth, past = d < today, today = d == today, matches = if (inMonth) days[d].orEmpty() else emptyList(), filter = filter, pairings = pairings)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(d: LocalDate, inMonth: Boolean, past: Boolean, today: Boolean, matches: List<Match>, filter: ChipFilter, pairings: Boolean) {
    val hasLive = remember(matches) { matches.any { it.isLive } }
    val hasMine = remember(matches, filter) { matches.any(filter::isMine) }
    val sportCounts = remember(matches, filter, pairings) {
        if (pairings || matches.isEmpty()) emptyList()
        else {
            val bySport = matches.groupBy { it.sport }
            filter.config.orderSports(bySport.keys.toList()).map { s -> "${sportEmoji(s)} ${bySport[s].orEmpty().size}" }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val number = d.dayOfMonth.toString()
            if (today) {
                Text(number, style = stageText(24, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.background(StageColors.Ink.copy(alpha = 0.2f), RoundedCornerShape(StageRadii.Plate)).padding(horizontal = 8.mpx))
            } else {
                Text(
                    number, style = stageText(24, 700), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when {
                        !inMonth -> StageColors.Dim.copy(alpha = 0.5f)
                        past -> StageColors.Muted
                        else -> StageColors.Text
                    },
                )
            }
            Spacer(Modifier.weight(1f))
            if (pairings && matches.size > 2) Text("+${matches.size - 2}", style = stageText(20, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 6.mpx))
            if (hasLive) Box(Modifier.size(9.mpx).background(SportsLive, CircleShape))
            if (hasMine) Text("★", style = stageText(22, 700), color = SportsStar, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.mpx))
        }
        if (matches.isEmpty()) return@Column
        val dim = Modifier.alpha(if (past) 0.6f else 1f)
        if (pairings) {
            matches.take(2).forEach { m ->
                Text(
                    listOfNotNull(m.home, m.away).joinToString(" – ") { code(it.team) },
                    style = stageText(20, 600), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = dim.padding(top = 2.mpx),
                )
            }
        } else {
            FlowRow(dim.padding(top = 4.mpx), horizontalArrangement = Arrangement.spacedBy(8.mpx), verticalArrangement = Arrangement.spacedBy(2.mpx)) {
                sportCounts.forEach { count ->
                    Text(count, style = stageText(22, 700), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A side's three-letter code in a cell: ESPN's abbreviation, else the start of its short name. */
private fun code(t: tv.own.owntv.core.sports.model.Team): String =
    t.abbreviation.ifBlank { t.shortName.take(3) }.uppercase(Locale.ROOT)

/**
 * The chosen day: its title and count, the "saved earlier" note when ESPN cannot be reached,
 * then the matches grouped by league in the profile's order, each heading opening that league in the
 * Leagues tab. Nothing that day: says so, where to change the leagues, and what comes next.
 */
@Composable
private fun DayPanel(
    day: LocalDate,
    today: LocalDate,
    zone: ZoneId,
    matches: List<Match>,
    groups: List<Pair<String, List<Match>>>,
    cal: CalendarMonth?,
    filter: ChipFilter,
    locale: Locale,
    nextAfter: Match?,
    onOpenLeague: (String) -> Unit,
    gridFocus: FocusRequester,
    /** The match whose row the list opens at (Back from its page). */
    openAt: String?,
    modifier: Modifier,
    row: @Composable (Match) -> Unit,
) {
    val r = StageRadii.Row
    Column(
        modifier
            .background(StageColors.Panel, RoundedCornerShape(r))
            .padding(horizontal = 22.mpx, vertical = 20.mpx),
    ) {
        (cal?.status as? CalendarStatus.Offline)?.let { off ->
            Text(
                stringResource(R.string.sports_offline_saved, savedText(off.savedAt, locale, zone)),
                style = stageText(22, 500), color = StageColors.Warn, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.mpx).background(StageColors.Warn.copy(alpha = 0.12f), RoundedCornerShape(StageRadii.Row)).padding(horizontal = 16.mpx, vertical = 12.mpx),
            )
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
            Text(sportsDateFormatter("EEEEdMMMM", locale).format(day), style = stageText(26, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (matches.isNotEmpty()) Text(pluralStringResource(R.plurals.sports_hub_matches, matches.size, matches.size), style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val loading = cal == null || cal.status == CalendarStatus.Loading
        when {
            matches.isEmpty() && loading -> Column(Modifier.padding(top = 14.mpx), verticalArrangement = Arrangement.spacedBy(16.mpx)) {
                repeat(6) { i ->
                    Row(Modifier.height(36.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.mpx, 18.mpx).background(StageColors.ControlFill, RoundedCornerShape(StageRadii.Tag)))
                        Box(Modifier.size((280 + i * 20).mpx, 18.mpx).background(StageColors.ControlFill, RoundedCornerShape(StageRadii.Tag)))
                    }
                }
            }
            matches.isEmpty() && cal?.status == CalendarStatus.Failed -> Text(
                stringResource(R.string.sports_empty_unreachable), style = stageText(24, 500), color = StageColors.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 60.mpx),
            )
            matches.isEmpty() -> Column(Modifier.fillMaxWidth().padding(top = 60.mpx, start = 20.mpx, end = 20.mpx), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.mpx)) {
                val sport = filter.oneSport
                Text(
                    if (sport != null) stringResource(R.string.sports_nothing_in_sport, sportLabel(sport)) else stringResource(R.string.sports_nothing_on_day),
                    style = stageText(24, 700), color = StageColors.Text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(stringResource(R.string.sports_change_leagues_hint), style = stageText(24, 500), color = StageColors.Muted, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                nextAfter?.let { n ->
                    val what = (dayOf(n.startMs, locale, today, zone) ?: stringResource(R.string.content_epg_today)) + stringResource(R.string.content_epg_bits_separator) + MatchNotifications.pair(LocalContext.current, n)
                    Text(stringResource(R.string.sports_next, what), style = stageText(24, 600), color = StageColors.Body, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            else -> {
                val groupKeys = remember(groups) { groups.map { it.first } }
                // A new day, or a new chip choice, starts the list at the top.
                key(day, groupKeys) {
                    val state = rememberLazyListState(indexUnderHeadings(groups.map { it.second }) { it.key == openAt })
                    LazyColumn(Modifier.fillMaxSize().padding(top = 6.mpx).focusGroup(), state = state, contentPadding = PaddingValues(bottom = 24.mpx)) {
                        groups.forEach { (feed, list) ->
                            item(key = "h:$feed") { GroupHeading(feed, list, onOpenLeague, gridFocus) }
                            list.forEach { m ->
                                item(key = m.key) { row(m) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "⚽ Premier League" and its count; OK opens the league in the Leagues tab. */
@Composable
private fun GroupHeading(feed: String, list: List<Match>, onOpenLeague: (String) -> Unit, gridFocus: FocusRequester) {
    val league = SportsCatalog.league(feed)
    val sport = list.first().sport
    val name = if (league == null || sport == Sport.CRICKET) sportLabel(sport) else league.name
    StageSurface(
        onClick = { if (league != null) onOpenLeague(feed) }, radius = StageRadii.Row, enabled = league != null,
        modifier = Modifier.fillMaxWidth().padding(top = 14.mpx).focusProperties { start = gridFocus },
    ) { focused ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.mpx, vertical = 6.mpx), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.mpx)) {
            val color = if (focused) stageAccent.onAccent else StageColors.Dim
            Text("${sportEmoji(sport)} $name", style = stageText(22, 700), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(list.size.toString(), style = stageText(22, 700), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Kick-off (or the live dot and minute), both sides with their crests, a racing session by its
 * name, then the result and FT, ★ for one of My teams, 🔔 for a reminder. Spoiler-free shows "• – •"
 * until OK.
 */
@Composable
private fun CalendarRow(m: Match, filter: ChipFilter, reminders: Set<String>, zone: ZoneId, hidden: Boolean, onClick: () -> Unit, onHold: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    StageSurface(onClick = onClick, onLongClick = onHold, radius = StageRadii.Row, modifier = modifier.fillMaxWidth().height(LibraryFrame.RowHeight)) { focused ->
        val text = if (focused) stageAccent.onAccent else StageColors.Text
        val muted = if (focused) stageAccent.onAccent else StageColors.Muted
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.mpx), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
            // Wide enough for a live cricket clock ("● 74.1 ov").
            Box(Modifier.width(112.mpx)) {
                when {
                    m.isLive -> LiveMark(clockText(m))
                    m.state == MatchState.PRE -> Text(timeText(m.startMs, zone), style = stageText(22, 700), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.mpx)) {
                val home = m.home
                val away = m.away
                if (home == null || away == null) {
                    val name = listOfNotNull(sessionLabel(m), m.title).joinToString(stringResource(R.string.content_epg_bits_separator))
                    Text(name, style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Crest(home.team, 36)
                    Text(teamLabel(home.team), style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("–", style = stageText(24, 600), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(teamLabel(away.team), style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Crest(away.team, 36)
                }
            }
            if (m.state == MatchState.POST && m.competitors.size == 2) {
                val score = if (hidden) "• – •" else "${scoreText(m.sport, m.home?.score)} – ${scoreText(m.sport, m.away?.score)}"
                Text(score, style = stageText(24, 700), color = if (hidden) muted else text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (m.state == MatchState.POST || m.off) Text(m.statusText, style = stageText(22, 700), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.mpx))
            if (filter.isMine(m)) Text("★", style = stageText(22, 700), color = SportsStar, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (SportsViewModel.reminderKey(m.startMs, MatchNotifications.pair(context, m)) in reminders) {
                tv.own.owntv.ui.components.OwnTVIcon(OwnTVIcon.BELL, StageColors.Text, Modifier.size(24.mpx))
            }
        }
    }
}

/** "October 2026", in the user's language. */
private fun monthTitle(month: YearMonth, locale: Locale): String =
    sportsDateFormatter("MMMMyyyy", locale).format(month)

/** When an offline month was saved: "Fri 16 Oct, 21:00" in the user's language. */
private fun savedText(ms: Long, locale: Locale, zone: ZoneId): String =
    sportsDateFormatter("EEEdMMMHHmm", locale)
        .format(Instant.ofEpochMilli(ms).atZone(zone))
