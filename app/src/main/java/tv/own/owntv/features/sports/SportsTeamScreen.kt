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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import tv.own.owntv.R
import tv.own.owntv.core.sports.FollowedTeam
import tv.own.owntv.core.sports.MatchNotifications
import tv.own.owntv.core.sports.SportsCatalog
import tv.own.owntv.core.sports.WatchOption
import tv.own.owntv.core.sports.model.League
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.core.sports.model.MatchState
import tv.own.owntv.core.sports.model.Sport
import tv.own.owntv.core.sports.model.StandingsRow
import tv.own.owntv.features.more.LibraryFrame
import tv.own.owntv.features.more.LibraryTab
import tv.own.owntv.features.more.LibraryTabs
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** A finished match as the team saw it. */
private enum class Outcome { W, D, L }

private fun outcomeOf(m: Match, teamId: String): Outcome? {
    if (m.state != MatchState.POST) return null
    val us = m.competitors.firstOrNull { it.team.id == teamId } ?: return null
    return when {
        us.winner == true -> Outcome.W
        m.competitors.any { it.team.id != teamId && it.winner == true } -> Outcome.L
        else -> Outcome.D
    }
}

/**
 * A team's page: crest, name, "Sports · Football · Premier League" and In My teams; Fixtures | Results
 * on the left (ESPN's schedule, with the cups the team plays from the saved calendar months), grouped by
 * month; on the right the next match, the last five and its place in the table. OK on a row opens the
 * match, Hold OK the match menu. Spoiler-free hides scores and W / D / L until OK.
 */
@Composable
internal fun SportsTeamScreen(
    vm: SportsViewModel,
    ref: TeamRef,
    onOpenMatch: (Match) -> Unit,
    onOpenTeam: (TeamRef) -> Unit,
    onBack: () -> Unit,
    active: Boolean,
    contentStart: Dp,
    modifier: Modifier = Modifier,
) {
    androidx.activity.compose.BackHandler(enabled = active) { onBack() }
    val state = remember(ref) { vm.teamPage(ref) }.collectAsStateWithLifecycle(null).value
    val config by vm.sportsConfig.collectAsStateWithLifecycle()
    val reminders by vm.reminderSet.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val team = ref.team
    val followed = FollowedTeam(ref.league.sport, team.id, team.name, team.abbreviation, ref.league.key)
    val inMyTeams = config.teams.any { it.key == followed.key }
    var resultsTab by remember(ref) { mutableStateOf(false) }
    val revealed = remember(ref) { mutableStateListOf<String>() }
    var menuFor by remember { mutableStateOf<Match?>(null) }
    var menuChannels by remember { mutableStateOf<List<WatchOption>>(emptyList()) }
    LaunchedEffect(menuFor) { menuChannels = menuFor?.let { vm.channelsFound(it) }.orEmpty() }
    val schedule = state?.schedule
    val next = schedule?.fixtures?.firstOrNull()
    var nextChannels by remember { mutableStateOf<List<WatchOption>>(emptyList()) }
    LaunchedEffect(next?.key) { nextChannels = next?.let { vm.channelsFound(it) }.orEmpty() }
    val tabFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        for (attempt in 0 until 10) {
            withFrameNanos { }
            if (runCatching { tabFocus.requestFocus() }.getOrDefault(false)) break
        }
    }
    val hiddenOf = { m: Match -> config.spoilerFree && m.state == MatchState.POST && m.key !in revealed }

    Box(modifier.fillMaxSize()) {
        StageHeader(team.name, Modifier.padding(start = contentStart + 60.mpx + 20.mpx), large = true) {
            val sep = stringResource(R.string.content_epg_bits_separator)
            Text(
                listOf(sportLabel(ref.league.sport), ref.league.name).joinToString(sep),
                style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            SportsChip(stringResource(if (inMyTeams) R.string.sports_in_my_teams else R.string.sports_follow), on = inMyTeams, icon = OwnTVIcon.STAR) {
                vm.toggleTeam(followed)
            }
        }
        // The crest stands before the name, on the header line.
        Box(Modifier.padding(start = contentStart, top = StageFrame.HeadTop)) { Crest(team, 60) }
        Column(Modifier.fillMaxSize().padding(start = contentStart, end = StageFrame.End, top = LibraryFrame.ToolsTop)) {
            LibraryTabs(
                listOf(
                    LibraryTab(stringResource(if (ref.league.sport == Sport.SOCCER) R.string.sports_tab_fixtures else R.string.sports_tab_games)),
                    LibraryTab(stringResource(R.string.sports_tab_results)),
                ),
                selected = if (resultsTab) 1 else 0,
                onSelect = { resultsTab = it == 1 },
                modifier = Modifier.height(LibraryFrame.ToolsHeight),
                focus = tabFocus,
            )
            Row(Modifier.weight(1f).fillMaxWidth().padding(top = 16.mpx, bottom = StageFrame.BodyBottom), horizontalArrangement = Arrangement.spacedBy(32.mpx)) {
                // --- Fixtures | Results ------------------------------------------------------------
                val list = if (resultsTab) schedule?.results.orEmpty() else schedule?.fixtures.orEmpty()
                LazyColumn(Modifier.width(910.mpx).fillMaxHeight().focusRestorer().focusGroup(), contentPadding = PaddingValues(bottom = 24.mpx)) {
                    when {
                        schedule == null -> Unit
                        list.isEmpty() && schedule.failed -> item { Text(stringResource(R.string.sports_empty_unreachable), style = stageText(24, 500), color = StageColors.Muted, modifier = Modifier.padding(16.mpx)) }
                        else -> list.groupBy { monthOf(it.startMs) }.forEach { (month, ms) ->
                            item(key = "m:$month") {
                                Text(
                                    month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale) + if (month.year != java.time.Year.now().value) " ${month.year}" else "",
                                    style = stageText(22, 700), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 16.mpx, top = 18.mpx, bottom = 8.mpx),
                                )
                            }
                            items(ms, key = { it.key }) { m ->
                                val hidden = hiddenOf(m)
                                TeamMatchRow(
                                    m = m, teamId = team.id, locale = locale, isNext = m === next, hidden = hidden,
                                    reminded = SportsViewModel.reminderKey(m.startMs, MatchNotifications.pair(LocalContext.current, m)) in reminders,
                                    onClick = { if (hidden) revealed.add(m.key) else onOpenMatch(m) },
                                    onHold = { menuFor = m },
                                )
                            }
                        }
                    }
                }
                // --- Next match, last five, league position -----------------------------------------
                Column(Modifier.weight(1f).fillMaxHeight().focusGroup(), verticalArrangement = Arrangement.spacedBy(18.mpx)) {
                    next?.let { n ->
                        InfoBox(stringResource(R.string.sports_next_match)) {
                            NextMatch(n, locale)
                            Row(Modifier.fillMaxWidth().padding(top = 20.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx, Alignment.CenterHorizontally)) {
                                SportsChip(stringResource(R.string.sports_hint_match_page), on = false) { onOpenMatch(n) }
                                if (n.state == MatchState.PRE && nextChannels.isNotEmpty()) {
                                    SportsChip(stringResource(R.string.content_remind_me), on = false, icon = OwnTVIcon.BELL) { vm.remind(n, nextChannels) }
                                }
                            }
                        }
                    }
                    val five = schedule?.results.orEmpty().take(5).mapNotNull { outcomeOf(it, team.id) }
                    if (five.isNotEmpty() && !config.spoilerFree) {
                        InfoBox(stringResource(R.string.sports_last_five)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.mpx)) { five.forEach { OutcomeBadge(it) } }
                        }
                    }
                    val rows = state?.board?.standings?.get(ref.league.key)?.groups?.firstOrNull { g -> g.rows.any { it.team.id == team.id } }?.rows
                    val at = rows?.indexOfFirst { it.team.id == team.id } ?: -1
                    if (rows != null && at >= 0) {
                        InfoBox(stringResource(R.string.sports_league_position)) {
                            StandingsHeader(ref.league.sport)
                            neighbours(rows, at).forEach { r -> StandingsLine(r, ref.league.sport, highlight = r.team.id == team.id) }
                        }
                    }
                }
            }
        }
        StageHintLine(
            listOfNotNull(
                stringResource(R.string.common_ok) to stringResource(R.string.sports_hint_match_page),
                (stringResource(R.string.content_key_hold_ok) to stringResource(R.string.sports_hint_follow_remind)).takeIf { !resultsTab },
                stringResource(R.string.common_back) to stringResource(R.string.common_back),
            ),
            Modifier.padding(start = contentStart),
        )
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

/** The team's row and the two either side (at the top or bottom, the three nearest). */
private fun neighbours(rows: List<StandingsRow>, at: Int): List<StandingsRow> {
    val from = (at - 1).coerceIn(0, (rows.size - 3).coerceAtLeast(0))
    return rows.subList(from, (from + 3).coerceAtMost(rows.size))
}

private fun monthOf(ms: Long): java.time.YearMonth = java.time.YearMonth.from(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** A panel on the right with its heading. */
@Composable
private fun InfoBox(title: String, content: @Composable () -> Unit) {
    val r = StageRadii.Row
    Column(
        Modifier.fillMaxWidth()
            .background(StageColors.Panel, RoundedCornerShape(r))
            .padding(horizontal = 24.mpx, vertical = 22.mpx),
    ) {
        Text(title, style = stageText(22, 700), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 14.mpx))
        content()
    }
}

/** Both sides with 74 px crests, the kick-off big between them, its day and venue under it. */
@Composable
private fun NextMatch(m: Match, locale: Locale) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        listOfNotNull(m.home, m.away).forEachIndexed { i, c ->
            if (i == 1) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 12.mpx)) {
                    if (m.isLive) LiveMark(clockText(m), 26) else Text(timeText(m.startMs), style = stageText(46, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(dayOf(m.startMs, locale) ?: stringResource(R.string.content_epg_today), style = stageText(22, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    m.venue?.let { Text(it, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.mpx)) {
                Crest(c.team, 74)
                Text(teamLabel(c.team), style = stageText(26, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

/** W, D or L on green, grey or red. */
@Composable
private fun OutcomeBadge(o: Outcome) {
    val (bg, fg, label) = when (o) {
        Outcome.W -> Triple(TierGuide.copy(alpha = 0.2f), TierGuide, R.string.sports_table_won)
        Outcome.D -> Triple(StageColors.Muted.copy(alpha = 0.2f), StageColors.Muted, R.string.sports_table_drawn)
        Outcome.L -> Triple(StageColors.Danger.copy(alpha = 0.2f), StageColors.Danger, R.string.sports_table_lost)
    }
    Box(Modifier.size(34.mpx).background(bg, RoundedCornerShape(StageRadii.Plate)), contentAlignment = Alignment.Center) {
        Text(stringResource(label), style = stageText(22, 700), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The day and kick-off, the competition's tag ("PL", "UCL"), ⌂ for a home match, the opponent's
 * crest and the pairing; NEXT on the next one, 🔔 for a reminder; on Results the score and W / D / L.
 */
@Composable
private fun TeamMatchRow(m: Match, teamId: String, locale: Locale, isNext: Boolean, hidden: Boolean, reminded: Boolean, onClick: () -> Unit, onHold: () -> Unit) {
    val home = m.competitors.firstOrNull { it.team.id == teamId }?.home == true
    val opponent = m.competitors.firstOrNull { it.team.id != teamId }?.team
    StageSurface(
        onClick = onClick, onLongClick = onHold, radius = StageRadii.Row,
        modifier = Modifier.fillMaxWidth().height(LibraryFrame.RowHeight),
        idle = if (isNext) Modifier.background(StageColors.Ink.copy(alpha = 0.06f), RoundedCornerShape(StageRadii.Row)) else Modifier,
    ) { focused ->
        val text = if (focused) stageAccent.onAccent else StageColors.Text
        val muted = if (focused) stageAccent.onAccent else StageColors.Muted
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.mpx), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
            Column(Modifier.width(120.mpx)) {
                Text(dayOf(m.startMs, locale) ?: stringResource(R.string.content_epg_today), style = stageText(22, 700), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(timeText(m.startMs), style = stageText(22, 600), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            StageTag(competitionTag(m), onAccent = if (focused) stageAccent.onAccent else null)
            Text(if (home) "⌂" else "", style = stageText(22, 500), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(26.mpx), textAlign = TextAlign.Center)
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
                if (opponent != null) Crest(opponent, 40)
                Text(MatchNotifications.pair(LocalContext.current, m), style = stageText(24, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (m.isLive) LiveMark(clockText(m))
            if (m.state == MatchState.POST) {
                Text(if (hidden) "• – •" else "${scoreText(m.sport, m.home?.score)} – ${scoreText(m.sport, m.away?.score)}", style = stageText(24, 700), color = if (hidden) muted else text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!hidden) outcomeOf(m, teamId)?.let { OutcomeBadge(it) }
            }
            if (isNext) StageTag(stringResource(R.string.sports_next_badge).uppercase(locale), tint = StageColors.Text)
            if (reminded) tv.own.owntv.ui.components.OwnTVIcon(OwnTVIcon.BELL, StageColors.Text, Modifier.size(24.mpx))
        }
    }
}

/** A competition's short tag: the catalogue's abbreviation when it is short, else the name's initials ("UCL"). */
private fun competitionTag(m: Match): String {
    val league = SportsCatalog.league(League.keyOf(m.sport, m.leagueSlug))
    val abbr = league?.abbreviation?.takeIf { it.length <= 5 }
    val words = (league?.name ?: m.leagueName).split(' ', '-').filter { it.isNotBlank() }
    // One word ("Bundesliga") reads by its first three letters; several by their initials.
    val tag = if (words.size == 1) words.first().take(3) else words.joinToString("") { it.take(1) }
    return abbr ?: tag.uppercase(Locale.ROOT).take(4)
}
