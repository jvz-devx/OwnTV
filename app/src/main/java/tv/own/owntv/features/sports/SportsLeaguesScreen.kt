package tv.own.owntv.features.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.sports.LeagueCard
import tv.own.owntv.core.sports.LeagueCards
import tv.own.owntv.core.sports.MatchNotifications
import tv.own.owntv.core.sports.SportsBoard
import tv.own.owntv.core.sports.SportsCatalog
import tv.own.owntv.core.sports.SportsWindow
import tv.own.owntv.core.sports.WatchOption
import tv.own.owntv.core.sports.model.League
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.core.sports.model.MatchState
import tv.own.owntv.core.sports.model.RaceSession
import tv.own.owntv.core.sports.model.RankingKind
import tv.own.owntv.core.sports.model.Sport
import tv.own.owntv.features.more.LibraryFrame
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.listChange
import tv.own.owntv.ui.stage.ArrivingPage
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageMenu
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.stage.StageMenuItem
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTab
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.stageWash
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** A league's own tabs, which depend on its sport. */
internal enum class LeaguePane { TABLE, FIXTURES, RESULTS, DRIVERS, CONSTRUCTORS, RACES, RANKINGS, MATCHES }

/**
 * Football and the other team sports: Table | Fixtures | Results (no table: Fixtures | Results). F1:
 * Drivers | Constructors | Races; the other racing series Drivers | Races. ATP / WTA: Rankings | Matches.
 */
internal fun panesOf(league: League): List<LeaguePane> = when {
    league.sport == Sport.RACING -> listOfNotNull(LeaguePane.DRIVERS, LeaguePane.CONSTRUCTORS.takeIf { league.slug == "f1" }, LeaguePane.RACES)
    SportsWindow.hasRanking(league) -> listOf(LeaguePane.RANKINGS, LeaguePane.MATCHES)
    SportsWindow.hasTable(league) -> listOf(LeaguePane.TABLE, LeaguePane.FIXTURES, LeaguePane.RESULTS)
    else -> listOf(LeaguePane.FIXTURES, LeaguePane.RESULTS)
}

/** Football keeps "Table" and "Fixtures"; other sports say "Standings" and "Games". */
private fun LeaguePane.label(sport: Sport): Int = when (this) {
    LeaguePane.TABLE -> if (sport == Sport.SOCCER) R.string.sports_tab_table else R.string.sports_tab_standings
    LeaguePane.FIXTURES -> if (sport == Sport.SOCCER) R.string.sports_tab_fixtures else R.string.sports_tab_games
    LeaguePane.RESULTS -> R.string.sports_tab_results
    LeaguePane.DRIVERS -> R.string.sports_tab_drivers
    LeaguePane.CONSTRUCTORS -> R.string.sports_tab_constructors
    LeaguePane.RACES -> R.string.sports_tab_races
    LeaguePane.RANKINGS -> R.string.sports_tab_rankings
    LeaguePane.MATCHES -> R.string.sports_tab_matches
}

/**
 * The Leagues tab. With All, My teams or a sport with several leagues: a card per followed league (who
 * leads, what is next); OK picks that league (its chip turns on), Hold OK follows or unfollows it.
 * With one league chosen, or a sport whose only followed league it is, that league opens here: its
 * name, Following, and its own tabs; ▲ from them reaches the chips. Back returns to the cards when a
 * league chip was chosen, else to Scores.
 */
@Composable
internal fun SportsLeaguesScreen(
    vm: SportsViewModel,
    frame: TabFrame,
    onOpenMatch: (Match) -> Unit,
    onOpenTeam: (TeamRef) -> Unit,
    restoreKey: String?,
    modifier: Modifier = Modifier,
) {
    val filter = rememberChipFilter(vm)
    val oneKey = filter.leagueKeys.singleOrNull()
    LaunchedEffect(oneKey, filter.leagueKeys) {
        vm.showLeague(oneKey)
        vm.showCards(if (oneKey == null) filter.leagueKeys else emptyList())
    }
    // Back from a league chosen by its chip: the sport's cards again.
    val backToCards = if (filter.activeLeagues.isNotEmpty() && filter.sportLeagues.size > 1) {
        { vm.setChips(filter.chips, emptySet()) }
    } else null
    val locale = LocalConfiguration.current.locales[0]
    val chipsHint = "▲" to stringResource(if (filter.sportLeagues.size > 1) R.string.sports_hint_league_chips else R.string.sports_hint_sport_chips)
    val view = vm.leagueView.collectAsStateWithLifecycle().value?.takeIf { it.league.key == oneKey }
    val league = oneKey?.let(SportsCatalog::league)
    val panes = league?.let(::panesOf).orEmpty()
    // Set when a card opens its league: the card is gone, so the league's open tab takes the focus.
    var focusPane by remember { mutableStateOf(false) }
    val paneIndex by vm.leagueTab.collectAsStateWithLifecycle()
    val pane = panes.getOrNull(paneIndex) ?: panes.firstOrNull()
    // A new league starts on its first tab; Back from one of its matches keeps the tab it was on.
    LaunchedEffect(oneKey) {
        if (oneKey != null && oneKey != vm.leagueTabOf) {
            vm.leagueTab.value = 0
            vm.leagueTabOf = oneKey
        }
    }

    SportsTabFrame(
        vm = vm, frame = frame, filter = filter, modifier = modifier,
        hints = {
            when (pane) {
                null -> listOf(
                    stringResource(R.string.common_ok) to stringResource(R.string.sports_hint_open_league),
                    "▲" to stringResource(R.string.sports_hint_sport_chips),
                    stringResource(R.string.content_key_hold_ok) to stringResource(R.string.sports_hint_follow_unfollow),
                )
                LeaguePane.TABLE -> listOf(
                    stringResource(R.string.common_ok) to stringResource(R.string.sports_team_page),
                    HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.sports_this_matchday),
                    chipsHint,
                )
                LeaguePane.FIXTURES, LeaguePane.MATCHES -> listOf(
                    stringResource(R.string.common_ok) to stringResource(R.string.sports_hint_match_page),
                    stringResource(R.string.content_key_hold_ok) to stringResource(R.string.sports_hint_follow_remind),
                    chipsHint,
                )
                LeaguePane.DRIVERS, LeaguePane.CONSTRUCTORS -> listOf(HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.sports_next_race_weekend), chipsHint)
                else -> listOf(stringResource(R.string.common_ok) to stringResource(R.string.sports_hint_match_page), chipsHint)
            }
        },
        subtitle = { LeaguesSubtitle(filter, league) },
        onBack = backToCards,
    ) {
        ArrivingPage(league?.key, if (league == null) 0 else 1, Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize()) {
                if (league == null) {
                    LeagueCardsPane(vm, filter, locale, frame, onOpen = { focusPane = true })
                } else {
                    LeaguePage(vm, league, view, panes, pane, filter, locale, frame, onOpenMatch, onOpenTeam, restoreKey, focusPane, onPaneFocused = { focusPane = false })
                }
            }
        }
    }
}

/** "**Premier League** · Football · Scores: ESPN"; the cards: "**Leagues** · Football", or "The leagues your teams play in". */
@Composable
private fun LeaguesSubtitle(filter: ChipFilter, league: League?) {
    val lead = StageColors.Body
    val sep = stringResource(R.string.content_epg_bits_separator)
    val credit = stringResource(R.string.sports_scores_espn)
    val myTeamsOnly = filter.myTeams && filter.chips.size == 1
    val head = league?.name ?: if (myTeamsOnly) stringResource(R.string.sports_my_teams_leagues) else stringResource(R.string.sports_tab_leagues)
    val scope = league?.sport?.let { sportLabel(it) } ?: filter.oneSport?.let { sportLabel(it) }
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = lead, fontWeight = FontWeight.SemiBold)) { append(head) }
            if (scope != null) { append(sep); append(scope) }
            append(sep)
            withStyle(SpanStyle(color = StageColors.Dim)) { append(credit) }
        },
        style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

// --- The cards ---------------------------------------------------------------------------------------

/** Cards per row. */
private const val CARDS_PER_ROW = 4

/** Four of them and the gaps fill the line. */
private val LeagueCardWidth = 403.mpx

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LeagueCardsPane(vm: SportsViewModel, filter: ChipFilter, locale: Locale, frame: TabFrame, onOpen: () -> Unit) {
    val state = vm.leagueCards.collectAsStateWithLifecycle().value
    val minuteTick by vm.minuteTick.collectAsStateWithLifecycle()
    val zone = rememberTimeZone()
    val today = rememberToday(minuteTick, zone)
    var menuFor by remember { mutableStateOf<League?>(null) }
    val myTeamsOnly = filter.myTeams && filter.chips.size == 1
    val teamIds = remember(filter.config.teams) { filter.config.teams.mapTo(HashSet()) { it.sport to it.id } }
    fun mineIn(card: LeagueCard, board: SportsBoard) = board.standings[card.league.key]?.groups?.flatMap { it.rows }
        ?.firstOrNull { (card.league.sport to it.team.id) in teamIds }
    val cardRows = remember(state, filter, myTeamsOnly, teamIds) {
        val cards = state?.cards.orEmpty().filter { c ->
            !myTeamsOnly || mineIn(c, state!!.board) != null || c.next?.let(filter::isMine) == true
        }
        cards.chunked(CARDS_PER_ROW)
    }
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().padding(bottom = StageFrame.BodyBottom).focusRestorer().focusGroup(),
        contentPadding = PaddingValues(start = frame.contentStart, end = StageFrame.End, top = 20.mpx, bottom = 24.mpx),
        verticalArrangement = Arrangement.spacedBy(18.mpx),
    ) {
        items(cardRows, key = { row -> row.first().league.key }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(18.mpx)) {
                row.forEach { c ->
                    LeagueCardView(
                        card = c, locale = locale, today = today, zone = zone,
                        top = state?.board?.standings?.get(c.league.key)?.groups?.flatMap { it.rows }?.firstOrNull { it.team.id == c.leader?.id },
                        mine = if (myTeamsOnly) state?.board?.let { mineIn(c, it) } else null,
                        onClick = { onOpen(); vm.setChips(setOf(HubChip.One(c.league.sport)), setOf(c.league.key)) },
                        onHold = { menuFor = c.league },
                    )
                }
            }
        }
    }
    menuFor?.let { l ->
        FollowLeagueMenu(l, following = l.key in filter.config.followedLeagues(), onToggle = { vm.toggleLeague(l.key) }, onDismiss = { menuFor = null })
    }
}

/**
 * A league card: "⚽ Football ›", the league, "🏆 Man City · 21 Pts" (cricket: no table),
 * "Next: Today 15:00 · Bournemouth – Sunderland", and with My teams the team's place.
 */
@Composable
private fun LeagueCardView(card: LeagueCard, locale: Locale, today: LocalDate, zone: ZoneId, top: tv.own.owntv.core.sports.model.StandingsRow?, mine: tv.own.owntv.core.sports.model.StandingsRow?, onClick: () -> Unit, onHold: () -> Unit) {
    val r = StageRadii.Row
    val sep = stringResource(R.string.content_epg_bits_separator)
    val pts = stringResource(R.string.sports_table_points)
    StageSurface(
        onClick = onClick, onLongClick = onHold, radius = r, focusStyle = StageFocus.FX, contentAlignment = Alignment.TopStart,
        modifier = Modifier.width(LeagueCardWidth).height(if (mine != null) 252.mpx else 216.mpx),
        idle = Modifier.background(StageColors.Panel, RoundedCornerShape(r)),
    ) { _ ->
        Column(Modifier.fillMaxSize().padding(horizontal = 20.mpx, vertical = 16.mpx)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${sportEmoji(card.league.sport)} ${sportLabel(card.league.sport)}", style = stageText(22, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("›", style = stageText(24, 700), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val name = if (card.league.sport == Sport.CRICKET) sportLabel(Sport.CRICKET) else card.league.name
            Text(name, style = stageText(24, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx))
            val lead = when {
                card.league.sport == Sport.CRICKET -> stringResource(R.string.sports_no_table_series)
                // No league points in these sports: the leader's wins and losses ("6–2").
                card.league.sport in LeagueCards.RECORD_SPORTS && top != null -> "🏆 " + top.team.shortName + sep + "${top.won}–${top.lost}"
                card.leader != null -> "🏆 " + card.leader!!.shortName + (card.leaderPoints?.let { "$sep$it $pts" } ?: "")
                else -> null
            }
            lead?.let { Text(it, style = stageText(22, 500), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx)) }
            card.next?.let { n ->
                val what = whenText(n.startMs, locale, today, zone) + sep + MatchNotifications.pair(LocalContext.current, n)
                Text(stringResource(R.string.sports_next, what), style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx))
            }
            mine?.let { row ->
                val figure = if (card.league.sport in LeagueCards.RECORD_SPORTS) "${row.won}–${row.lost}" else "${row.points} $pts"
                Text("★ ${row.team.shortName}$sep#${row.rank}$sep$figure", style = stageText(22, 700), color = SportsStar, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.mpx))
            }
        }
    }
}

/** Hold OK on a league card: Follow league or Unfollow league, as in Settings. */
@Composable
private fun FollowLeagueMenu(league: League, following: Boolean, onToggle: () -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
    OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true) {
        Box(Modifier.fillMaxSize().stageWash().longPressMenuGuard(), contentAlignment = Alignment.Center) {
            StageMenu(Modifier.width(560.mpx).trapAllFocusExit().focusGroup()) {
                StageMenuHeader(league.name, sportLabel(league.sport))
                StageMenuItem(
                    text = stringResource(if (following) R.string.sports_unfollow_league else R.string.sports_follow_league),
                    icon = OwnTVIcon.STAR, iconFilled = following,
                    onClick = { onToggle(); onDismiss() },
                    modifier = Modifier.focusRequester(first),
                )
            }
        }
    }
}

// --- One league --------------------------------------------------------------------------------------

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LeaguePage(
    vm: SportsViewModel,
    league: League,
    view: LeagueView?,
    panes: List<LeaguePane>,
    pane: LeaguePane?,
    filter: ChipFilter,
    locale: Locale,
    frame: TabFrame,
    onOpenMatch: (Match) -> Unit,
    onOpenTeam: (TeamRef) -> Unit,
    restoreKey: String?,
    focusPane: Boolean,
    onPaneFocused: () -> Unit,
) {
    val config = filter.config
    val zone = rememberTimeZone()
    val paneFocus = remember { FocusRequester() }
    LaunchedEffect(focusPane) {
        if (!focusPane) return@LaunchedEffect
        for (attempt in 0 until 10) {
            withFrameNanos { }
            if (runCatching { paneFocus.requestFocus() }.getOrDefault(false)) break
        }
        onPaneFocused()
    }
    var menuFor by remember { mutableStateOf<Match?>(null) }
    var menuChannels by remember { mutableStateOf<List<WatchOption>>(emptyList()) }
    LaunchedEffect(menuFor) { menuChannels = menuFor?.let { vm.channelsFound(it) }.orEmpty() }
    val revealed = remember { mutableStateListOf<String>() }
    val rowFocus = remember(league.key) { KeyFocus() }
    // Back from a match lands on the row it was opened from.
    LaunchedEffect(restoreKey, view != null) {
        val key = restoreKey ?: return@LaunchedEffect
        if (view == null) return@LaunchedEffect
        for (attempt in 0 until 10) {
            withFrameNanos { }
            if (runCatching { rowFocus.requester(key).requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
        runCatching { paneFocus.requestFocus() }
    }
    LaunchedEffect(view, restoreKey, rowFocus) {
        val v = view ?: return@LaunchedEffect
        val groups = v.board.standings[league.key]?.groups
        rowFocus.retainWhere(restoreKey) { key ->
            key in v.matchKeys || isStandingTeamKey(key, groups)
        }
    }
    RefocusWhenGone({ rowFocus.focused }, view?.matchKeys ?: emptySet()) { runCatching { paneFocus.requestFocus() } }
    val rowOf: @Composable (Match, Boolean) -> Unit = { m, withDay ->
        val hidden = config.spoilerFree && m.state == MatchState.POST && m.key !in revealed
        val rowMod = remember(rowFocus, m.key) { rowFocus.trackingModifier(m.key) }
        LeagueMatchRow(
            m = m, locale = locale, withDay = withDay, hidden = hidden, mine = filter.isMine(m),
            onClick = { if (hidden) revealed.add(m.key) else onOpenMatch(m) },
            onHold = { menuFor = m },
            modifier = rowMod,
            zone = zone,
        )
    }

    // The league's name, Following, and its own tabs.
    Row(
        Modifier.padding(start = frame.contentStart, top = 16.mpx, end = StageFrame.End).height(60.mpx),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.mpx),
    ) {
        Text(if (league.sport == Sport.CRICKET) sportLabel(Sport.CRICKET) else league.name, style = stageText(32, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val following = vm.follows(config, league.key)
        SportsChip(stringResource(if (following) R.string.sports_following else R.string.sports_follow), on = following, icon = OwnTVIcon.STAR) { vm.toggleLeague(league.key) }
        Box(Modifier.padding(horizontal = 10.mpx).size(1.mpx, 30.mpx).background(StageColors.Ink.copy(alpha = 0.12f)))
        // Coming in from the chips lands on the open tab, not the one below the chip.
        Row(Modifier.focusProperties { onEnter = { runCatching { paneFocus.requestFocus() } } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.mpx)) {
            panes.forEachIndexed { i, p ->
                StageTab(
                    label = stringResource(p.label(league.sport)), count = "", selected = p == pane, onClick = { vm.leagueTab.value = i },
                    modifier = if (p == pane) Modifier.focusRequester(paneFocus) else Modifier,
                )
            }
        }
    }

    Row(
        Modifier.weight(1f).fillMaxWidth().padding(start = frame.contentStart, end = StageFrame.End, top = 14.mpx, bottom = StageFrame.BodyBottom)
            .listChange(pane),
        horizontalArrangement = Arrangement.spacedBy(32.mpx),
    ) {
        if (view == null) return@Row
        val left = Modifier.width(910.mpx).fillMaxHeight()
        val right = Modifier.weight(1f).fillMaxHeight()
        val myTeamIds = remember(config.teams, league.sport) {
            config.teams.filter { it.sport == league.sport }.mapTo(HashSet()) { it.id }
        }
        when (pane) {
            LeaguePane.TABLE -> {
                val groups = view.board.standings[league.key]?.groups.orEmpty()
                // The column heads are the first row, then each group, with its name above it when there are more.
                val opened = groups.map { it.rows }.let { rows ->
                    if (rows.size > 1) indexUnderHeadings(rows) { teamKey(it.team.id) == restoreKey }.let { if (it > 0) it + 1 else 0 }
                    else indexUnderHeadings(rows) { teamKey(it.team.id) == restoreKey }
                }
                LazyColumn(left.focusRestorer().focusGroup(), state = rememberLazyListState(opened), contentPadding = PaddingValues(bottom = 24.mpx)) {
                    item { StandingsHeader(league.sport) }
                    groups.forEach { g ->
                        if (groups.size > 1) item { Heading(g.name) }
                        items(g.rows, key = { "t:${g.name}:${it.team.id}" }) { r ->
                            val mine = r.team.id in myTeamIds
                            val ref = teamRefOf(league, r.team)
                            val key = teamKey(r.team.id)
                            val rowMod = remember(rowFocus, key) { rowFocus.requesterModifier(key) }
                            StandingsLine(
                                r, league.sport, highlight = mine, star = mine, modifier = rowMod,
                                onClick = ref?.let { { onOpenTeam(it.copy(from = key)) } },
                            )
                        }
                    }
                }
                // This matchday: today's and tomorrow's games, else the next round from the fixtures.
                val matchday = remember(view) {
                    view.onBoard.ifEmpty {
                        view.fixtures.let { f -> f.firstOrNull()?.let { first -> f.filter { it.startMs - first.startMs < 4 * 86_400_000L } }.orEmpty() }
                    }
                }
                val matchdayRange = remember(matchday, locale, zone) { rangeText(matchday, locale, zone) }
                SidePanel(right, stringResource(R.string.sports_this_matchday), matchdayRange) {
                    items(matchday, key = { it.key }) { m -> rowOf(m, true) }
                }
            }
            LeaguePane.FIXTURES, LeaguePane.RESULTS -> {
                val rounds = remember(view, pane, locale, zone) {
                    byRound(if (pane == LeaguePane.FIXTURES) view.fixtures else view.results, locale, zone)
                }
                val state = rememberLazyListState(indexUnderHeadings(rounds.map { it.second }) { it.key == restoreKey })
                LazyColumn(left.focusRestorer().focusGroup(), state = state, contentPadding = PaddingValues(bottom = 24.mpx)) {
                    rounds.forEach { (heading, ms) ->
                        item(key = "w:$heading") { Heading(heading) }
                        items(ms, key = { it.key }) { m -> rowOf(m, true) }
                    }
                }
                val mine = remember(view, filter, pane) {
                    if (pane == LeaguePane.FIXTURES) view.fixtures.filter(filter::isMine) else emptyList()
                }
                if (mine.isNotEmpty()) {
                    SidePanel(right, stringResource(R.string.sports_my_teams), null) {
                        items(mine, key = { "m:${it.key}" }) { m -> rowOf(m, true) }
                    }
                }
            }
            LeaguePane.DRIVERS, LeaguePane.CONSTRUCTORS, LeaguePane.RANKINGS -> {
                val kind = when (pane) {
                    LeaguePane.CONSTRUCTORS -> RankingKind.CONSTRUCTORS
                    LeaguePane.DRIVERS -> RankingKind.DRIVERS
                    else -> RankingKind.PLAYERS
                }
                val rows = view.board.rankings[league.key]?.groups?.firstOrNull { it.kind == kind }?.rows.orEmpty()
                LazyColumn(left.focusRestorer().focusGroup(), contentPadding = PaddingValues(bottom = 24.mpx)) {
                    item { RankingHeader(stringResource(pane.label(league.sport))) }
                    items(rows, key = { "r:${it.rank}:${it.team.id}" }) { r -> RankingLine(r, rows.first().points) }
                }
                if (league.sport == Sport.RACING) {
                    NextRaceWeekend(right, view, locale, zone, rowFocus = rowFocus, onOpenMatch = onOpenMatch, onHold = { menuFor = it })
                } else {
                    val today = view.onBoard
                    SidePanel(right, stringResource(R.string.content_epg_today) + stringResource(R.string.content_epg_bits_separator) + league.name, null) {
                        items(today, key = { it.key }) { m -> rowOf(m, false) }
                    }
                }
            }
            LeaguePane.RACES -> {
                val events = remember(view) { raceWeekends(view.fixtures + view.results) }
                val next = remember(events) { events.firstOrNull { e -> e.sessions.any { it.state != MatchState.POST } } }
                val state = rememberLazyListState(events.indexOfFirst { it.main.key == restoreKey }.coerceAtLeast(0))
                LazyColumn(left.focusRestorer().focusGroup(), state = state, contentPadding = PaddingValues(bottom = 24.mpx)) {
                    items(events, key = { "e:${it.name}:${it.sessions.first().key}" }) { e ->
                        val raceMod = remember(rowFocus, e.main.key) { rowFocus.requesterModifier(e.main.key) }
                        RaceRow(e, isNext = e === next, locale = locale, zone = zone, onClick = { onOpenMatch(e.main) }, modifier = raceMod)
                    }
                }
            }
            LeaguePane.MATCHES -> {
                val list = remember(view) { view.onBoard.ifEmpty { view.fixtures.take(30) } }
                val state = rememberLazyListState(list.indexOfFirst { it.key == restoreKey }.coerceAtLeast(0))
                LazyColumn(left.focusRestorer().focusGroup(), state = state, contentPadding = PaddingValues(bottom = 24.mpx)) {
                    items(list, key = { it.key }) { m -> rowOf(m, true) }
                }
            }
            null -> Unit
        }
    }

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

/** What a team's row in the table is remembered by, next to the keys of the matches. */
private fun teamKey(id: String) = "team:$id"

private val TEAM_KEY_PREFIX = teamKey(StringBuilder().toString())

internal fun isStandingTeamKey(
    key: String,
    groups: List<tv.own.owntv.core.sports.model.StandingsGroup>?,
): Boolean {
    if (groups.isNullOrEmpty() || !key.startsWith(TEAM_KEY_PREFIX)) return false
    val prefixLen = TEAM_KEY_PREFIX.length
    val idLen = key.length - prefixLen
    for (i in 0 until groups.size) {
        val rows = groups[i].rows
        for (j in 0 until rows.size) {
            val id = rows[j].team.id
            if (id.length == idLen && key.regionMatches(prefixLen, id, 0, idLen)) return true
        }
    }
    return false
}

/** A heading between the parts of a list. */
@Composable
private fun Heading(text: String) {
    Text(
        text, style = stageText(22, 700), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 16.mpx, top = 18.mpx, bottom = 8.mpx),
    )
}

/** On the right: a title, a small line, and its rows. */
@Composable
private fun SidePanel(modifier: Modifier, title: String, small: String?, rows: LazyListScope.() -> Unit) {
    val r = StageRadii.Row
    Column(
        modifier
            .background(StageColors.Panel, RoundedCornerShape(r))
            .padding(horizontal = 22.mpx, vertical = 20.mpx),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
            Text(title, style = stageText(26, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            small?.let { Text(it, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 10.mpx).focusRestorer().focusGroup(), contentPadding = PaddingValues(bottom = 24.mpx), content = rows)
    }
}

/**
 * A match in a league list, its day ("Sat 24 Oct") when [withDay], both sides with crests, then
 * the kick-off, the live minute, or the result with FT ("• – •" while Spoiler-free hides it).
 */
@Composable
internal fun LeagueMatchRow(
    m: Match,
    locale: Locale,
    withDay: Boolean,
    hidden: Boolean,
    mine: Boolean,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    StageSurface(onClick = onClick, onLongClick = onHold, radius = StageRadii.Row, modifier = modifier.fillMaxWidth().height(LibraryFrame.RowHeight)) { focused ->
        val text = if (focused) stageAccent.onAccent else StageColors.Text
        val muted = if (focused) stageAccent.onAccent else StageColors.Muted
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.mpx), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
            if (withDay) Text(dateText(m.startMs, locale, zone), style = stageText(22, 700), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(130.mpx))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.mpx)) {
                val home = m.home
                val away = m.away
                if (home == null || away == null) {
                    Text(listOfNotNull(sessionLabel(m), m.title).joinToString(stringResource(R.string.content_epg_bits_separator)), style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Crest(home.team, 36)
                    Text(teamLabel(home.team), style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("–", style = stageText(24, 600), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(teamLabel(away.team), style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Crest(away.team, 36)
                }
            }
            if (mine) Text("★", style = stageText(22, 700), color = SportsStar, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when {
                m.isLive -> LiveMark(clockText(m))
                m.state == MatchState.POST && m.competitors.size == 2 -> {
                    Text(if (hidden) "• – •" else "${scoreText(m.sport, m.home?.score)} – ${scoreText(m.sport, m.away?.score)}", style = stageText(24, 700), color = if (hidden) muted else text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.statusText, style = stageText(22, 700), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.mpx))
                }
                m.state == MatchState.POST || m.off -> Text(m.statusText, style = stageText(22, 700), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else -> Text(timeText(m.startMs, zone), style = stageText(22, 700), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// --- Racing ------------------------------------------------------------------------------------------

/** A race weekend: its sessions in order; [main] is the race itself (else the last session). */
private class RaceWeekend(val name: String, val sessions: List<Match>) {
    val main: Match = sessions.lastOrNull { RaceSession.of(it.subtitle) == RaceSession.RACE } ?: sessions.last()
}

/** The season's sessions grouped into weekends by their event name, in date order. */
private fun raceWeekends(sessions: List<Match>): List<RaceWeekend> =
    sessions.sortedBy { it.startMs }.groupBy { it.title }.map { (name, list) -> RaceWeekend(name, list) }.sortedBy { it.sessions.first().startMs }

/** The dates, the race, NEXT on the coming one, 🏆 and the winner on a finished one. */
@Composable
private fun RaceRow(e: RaceWeekend, isNext: Boolean, locale: Locale, zone: ZoneId, onClick: () -> Unit, modifier: Modifier) {
    StageSurface(
        onClick = onClick, radius = StageRadii.Row, modifier = modifier.fillMaxWidth().height(LibraryFrame.RowHeight),
        idle = if (isNext) Modifier.background(StageColors.Ink.copy(alpha = 0.06f), RoundedCornerShape(StageRadii.Row)) else Modifier,
    ) { focused ->
        val text = if (focused) stageAccent.onAccent else StageColors.Text
        val muted = if (focused) stageAccent.onAccent else StageColors.Muted
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.mpx), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
            Text(rangeText(e.sessions, locale, zone).orEmpty(), style = stageText(22, 700), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(210.mpx))
            Text(e.name, style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val winner = e.main.takeIf { it.state == MatchState.POST }?.competitors?.firstOrNull { it.winner == true }?.team?.name
            when {
                winner != null -> Text("🏆 $winner", style = stageText(22, 600), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                isNext -> StageTag(stringResource(R.string.sports_next_badge).uppercase(locale), tint = StageColors.Text)
            }
        }
    }
}

/** The right of Drivers / Constructors: the next race weekend with every session in local time, then the three after it. */
@Composable
private fun NextRaceWeekend(modifier: Modifier, view: LeagueView, locale: Locale, zone: ZoneId, rowFocus: KeyFocus, onOpenMatch: (Match) -> Unit, onHold: (Match) -> Unit) {
    val events = remember(view) { raceWeekends(view.fixtures + view.results) }
    val nextIndex = remember(events) { events.indexOfFirst { e -> e.sessions.any { it.state != MatchState.POST } } }
    val next = events.getOrNull(nextIndex)
    val after = remember(events, nextIndex) { if (nextIndex < 0) emptyList() else events.drop(nextIndex + 1).take(3) }
    SidePanel(modifier, stringResource(R.string.sports_next_race_weekend), null) {
        if (next == null) return@SidePanel
        item(key = "name") {
            Column(Modifier.padding(start = 12.mpx, bottom = 10.mpx)) {
                Text(next.name, style = stageText(24, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(next.main.venue, rangeText(next.sessions, locale, zone)).joinToString(stringResource(R.string.content_epg_bits_separator)), style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        items(next.sessions, key = { "s:${it.key}" }) { s ->
            val sessionMod = remember(rowFocus, s.key) {
                Modifier.fillMaxWidth().height(64.mpx).then(rowFocus.requesterModifier(s.key))
            }
            StageSurface(onClick = { onOpenMatch(s) }, onLongClick = { onHold(s) }, radius = StageRadii.Row, modifier = sessionMod) { focused ->
                val color = if (focused) stageAccent.onAccent else StageColors.Text
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.mpx), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
                    Text(dateText(s.startMs, locale, zone), style = stageText(22, 600), color = if (focused) color else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(150.mpx))
                    Text(sessionLabel(s) ?: s.subtitle.orEmpty(), style = stageText(24, 700), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (s.isLive) LiveMark(clockText(s)) else Text(timeText(s.startMs, zone), style = stageText(24, 700), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        items(after, key = { "a:${it.name}:${it.sessions.first().key}" }) { e ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.mpx, vertical = 10.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
                Text(rangeText(e.sessions, locale, zone).orEmpty(), style = stageText(22, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(210.mpx))
                Text(e.name, style = stageText(22, 600), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// --- Dates -------------------------------------------------------------------------------------------

internal fun localDate(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/** "Sat 24 Oct" in the user's language. */
internal fun dateText(ms: Long, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
    sportsDateFormatter("EEEdMMM", locale).format(localDate(ms, zone))

/** "Today 15:00", "Sat 24 Oct 16:00": when a match starts. */
@Composable
private fun whenText(ms: Long, locale: Locale, today: LocalDate, zone: ZoneId): String {
    val day = if (localDate(ms, zone) == today) stringResource(R.string.content_epg_today) else dateText(ms, locale, zone)
    return day + " " + timeText(ms, zone)
}

internal fun roundDaySpan(matches: List<Match>, zone: ZoneId): Pair<LocalDate, LocalDate>? {
    if (matches.isEmpty()) return null
    var minMs = matches[0].startMs
    var maxMs = minMs
    for (i in 1 until matches.size) {
        val ms = matches[i].startMs
        if (ms < minMs) minMs = ms
        if (ms > maxMs) maxMs = ms
    }
    return localDate(minMs, zone) to localDate(maxMs, zone)
}

/** "23 – 25 Oct" (or one day, "Sat 24 Oct"): the days [matches] cover. Null when empty. */
internal fun rangeText(matches: List<Match>, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String? {
    val (first, last) = roundDaySpan(matches, zone) ?: return null
    if (first == last) return sportsDateFormatter("EEEdMMM", locale).format(first)
    // Both ends in full: joining a bare day number to a date reads wrongly where the month comes first ("2 – Nov 7").
    val dm = sportsDateFormatter("dMMM", locale)
    return "${dm.format(first)} – ${dm.format(last)}"
}

/** Groups [list] into rounds of consecutive local calendar days in [zone], preserving [list]'s order. */
internal fun groupRounds(list: List<Match>, zone: ZoneId): List<List<Match>> {
    val rounds = ArrayList<MutableList<Match>>()
    var lastDay: LocalDate? = null
    for (m in list) {
        val day = localDate(m.startMs, zone)
        if (lastDay == null || kotlin.math.abs(day.toEpochDay() - lastDay.toEpochDay()) > 1) rounds.add(ArrayList())
        rounds.last().add(m)
        lastDay = day
    }
    return rounds
}

/** [list] in rounds, matches on days next to each other ("6 – 8 Nov"), each headed by the days it covers, in [list]'s order. */
private fun byRound(list: List<Match>, locale: Locale, zone: ZoneId): List<Pair<String, List<Match>>> =
    groupRounds(list, zone).map { ms -> rangeText(ms, locale, zone).orEmpty() to ms }
