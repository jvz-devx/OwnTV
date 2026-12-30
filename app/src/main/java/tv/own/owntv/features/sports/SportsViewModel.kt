package tv.own.owntv.features.sports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.reminder.ReminderManager
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sports.Demand
import tv.own.owntv.core.sports.RebuildState
import tv.own.owntv.core.sports.FollowedTeam
import tv.own.owntv.core.sports.GuideSport
import tv.own.owntv.core.sports.GuideSportItem
import tv.own.owntv.core.sports.SportOnChannels
import tv.own.owntv.core.sports.SportsAlertsSetup
import tv.own.owntv.core.sports.CalendarMonth
import tv.own.owntv.core.sports.LeagueCard
import tv.own.owntv.core.sports.LeagueCards
import tv.own.owntv.core.sports.TeamSchedule
import tv.own.owntv.core.sports.model.MatchState
import tv.own.owntv.core.sports.SportsBoard
import tv.own.owntv.core.sports.SportsCalendar
import tv.own.owntv.core.sports.SportsCatalog
import tv.own.owntv.core.sports.SportsTeams
import tv.own.owntv.core.sports.SportsHomeRow
import tv.own.owntv.core.sports.SportsConfig
import tv.own.owntv.core.sports.SportsMemory
import tv.own.owntv.core.sports.SportsRepository
import tv.own.owntv.core.sports.WatchFilter
import tv.own.owntv.core.sports.WatchList
import tv.own.owntv.core.sports.WatchOption
import tv.own.owntv.core.sports.WatchReader
import tv.own.owntv.core.sports.WatchWindow
import tv.own.owntv.core.sports.model.League
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.core.sports.model.MatchSummary
import tv.own.owntv.core.sports.model.StandingsTable
import tv.own.owntv.core.sports.model.Sport
import tv.own.owntv.core.sports.model.Team
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/** Where a match page's Find channels stands (channels are searched only when asked). */
sealed interface ChannelSearch {
    /** The match is being fetched afresh to judge Find channels' window. */
    data object Checking : ChannelSearch
    data class Closed(val window: WatchWindow) : ChannelSearch
    data class NotSearched(val remembered: ChannelEntity? = null) : ChannelSearch
    data object Searching : ChannelSearch
    data class Found(val options: List<WatchOption>) : ChannelSearch
}

/** The Sports header's three tabs. The section always opens on [SCORES]. */
enum class SportsTab { SCORES, CALENDAR, LEAGUES }

/** One chip of the first chip row: the followed teams, or one sport (none chosen = everything). */
internal sealed interface HubChip {
    data object MyTeams : HubChip
    data class One(val sport: Sport) : HubChip
}

/** Atomic selection of both chip rows so sport and league updates never split across emissions. */
internal data class ChipSelection(
    val chips: Set<HubChip> = emptySet(),
    val leagues: Set<String> = emptySet(),
)

/** O(1) sport and league ranks for one [SportsConfig], avoiding linear indexOf and Pair boxing in sorts. */
internal class RankTable(config: SportsConfig) {
    private val sportRanks = IntArray(Sport.entries.size) { i -> config.sportOrder.size + i }.apply {
        for (i in config.sportOrder.lastIndex downTo 0) this[config.sportOrder[i].ordinal] = i
    }
    private val leagueRanks = HashMap<String, Int>(config.leagues.size * 2).apply {
        config.leagues.forEachIndexed { i, key -> putIfAbsent(key, i) }
    }

    fun sportRank(sport: Sport): Int = sportRanks[sport.ordinal]

    fun leagueRank(leagueKey: String): Int = leagueRanks[leagueKey] ?: Int.MAX_VALUE

    fun compare(aSport: Sport, aFeed: String, bSport: Sport, bFeed: String): Int {
        val s = sportRank(aSport).compareTo(sportRank(bSport))
        return if (s != 0) s else leagueRank(aFeed).compareTo(leagueRank(bFeed))
    }
}

/**
 * What the two chip rows let through, the same on every tab. Row 1: a match passes when no chip is
 * chosen, or its sport is chosen, or My teams is chosen and it is one of theirs. Row 2: a chosen sport
 * with leagues chosen keeps only those leagues.
 */
internal class ChipFilter(val config: SportsConfig, val selection: ChipSelection) {
    constructor(config: SportsConfig, chips: Set<HubChip>, leagues: Set<String>) :
        this(config, ChipSelection(chips, leagues))

    val chips: Set<HubChip> get() = selection.chips
    val rawLeagues: Set<String> get() = selection.leagues
    val ranks = RankTable(config)
    private val chosenSports = chips.filterIsInstance<HubChip.One>().mapTo(HashSet()) { it.sport }
    private val myTeamsBySport: Array<Set<String>?> = arrayOfNulls<Set<String>>(Sport.entries.size).apply {
        for (t in config.teams) {
            val set = (this[t.sport.ordinal] as? HashSet<String>) ?: HashSet<String>().also { this[t.sport.ordinal] = it }
            set.add(t.id)
        }
    }

    /** The followed leagues of the chosen sports, in the profile's order: the second chip row. */
    val sportLeagues: List<League> = config.followedLeagues().mapNotNull(SportsCatalog::league).filter { it.sport in chosenSports }
        .sortedWith { a, b -> ranks.compare(a.sport, a.key, b.sport, b.key) }

    /** The chosen leagues; a remembered league the profile no longer follows filters nothing. */
    val activeLeagues: Set<String> = rawLeagues.filterTo(HashSet()) { k -> sportLeagues.any { it.key == k } }

    private val activeLeaguesBySport: Array<Set<String>?> = arrayOfNulls<Set<String>>(Sport.entries.size).apply {
        if (activeLeagues.isNotEmpty()) {
            for (l in sportLeagues) {
                if (l.key in activeLeagues) {
                    val set = (this[l.sport.ordinal] as? HashSet<String>) ?: HashSet<String>().also { this[l.sport.ordinal] = it }
                    set.add(l.key)
                }
            }
        }
    }

    val myTeams: Boolean get() = HubChip.MyTeams in chips

    /** The one sport chosen, if exactly one is. */
    val oneSport: Sport? get() = chosenSports.singleOrNull()

    fun isMine(m: Match): Boolean {
        val ids = myTeamsBySport[m.sport.ordinal] ?: return false
        val competitors = m.competitors
        for (i in 0 until competitors.size) {
            if (competitors[i].team.id in ids) return true
        }
        return false
    }

    fun passes(m: Match): Boolean {
        if (chips.isEmpty()) return true
        val bySport = m.sport in chosenSports && activeLeaguesBySport[m.sport.ordinal].let { mine -> mine == null || m.feed in mine }
        return bySport || (myTeams && isMine(m))
    }

    /** The followed leagues whose matches can pass, in the profile's order. */
    val leagueKeys: List<String> by lazy {
        val followed = config.followedLeagues().mapNotNull(SportsCatalog::league)
            .sortedWith { a, b -> ranks.compare(a.sport, a.key, b.sport, b.key) }
        if (chips.isEmpty()) return@lazy followed.map { it.key }
        val teamSports = config.teams.mapTo(HashSet()) { it.sport }
        followed.filter { l ->
            (l.sport in chosenSports && activeLeaguesBySport[l.sport.ordinal].let { it == null || l.key in it }) || (myTeams && l.sport in teamSports)
        }.map { it.key }
    }
}

/** A team page: the team, in the league its schedule is fetched for. [from] is the match row it was opened from, which takes focus again on Back. */
data class TeamRef(val league: League, val team: Team, val from: String? = null)

/** Sports whose sides have a team page. Athletes (tennis, golf, racing, MMA) have no season list; cricket's teams have no league. */
private val NO_TEAM_PAGE = setOf(Sport.TENNIS, Sport.GOLF, Sport.RACING, Sport.MMA, Sport.CRICKET)

internal fun hasTeamPages(sport: Sport): Boolean = sport !in NO_TEAM_PAGE

/** [team]'s page in [league], or null where there is none. */
internal fun teamRefOf(league: League, team: Team): TeamRef? =
    if (!hasTeamPages(league.sport) || team.isAthlete || team.id.isBlank()) null else TeamRef(league, team)

/** [team]'s page from a match of [m]'s competition, or null where there is none. */
internal fun teamRefOf(m: Match, team: Team): TeamRef? {
    val league = SportsCatalog.league(League.keyOf(m.sport, m.leagueSlug)) ?: SportsCatalog.league(m.feed) ?: return null
    return teamRefOf(league, team)
}

/** The match page: the match, its summary and table from the board, and "Watch live" once searched. */
data class MatchPageState(
    val match: Match,
    val summary: MatchSummary?,
    val standings: StandingsTable?,
    val config: SportsConfig,
    val search: ChannelSearch,
    val list: WatchList,
    val filter: WatchFilter,
    val playlists: List<Pair<Long, String>>,
    val preferredLanguages: List<String>,
) {
    val hasPlaylist: Boolean get() = playlists.isNotEmpty()
}

/** A team page: [schedule] is null while it loads; the [board] holds the league's table. */
data class TeamPageState(val schedule: TeamSchedule?, val board: SportsBoard)

/** The Leagues tab's cards, and the board they were read from (a My teams card shows the team's place). */
data class LeagueCardsState(val cards: List<LeagueCard>, val board: SportsBoard)

/**
 * One league in the Leagues tab: the board (its table, rankings, live matches) and the calendar's
 * months around today, which hold its fixtures and results.
 */
data class LeagueView(val league: League, val board: SportsBoard, val months: List<CalendarMonth>) {
    private val allLazy = lazy {
        val byKey = LinkedHashMap<String, Match>()
        for (i in 0 until months.size) {
            for (dayList in months[i].days.values) {
                for (j in 0 until dayList.size) {
                    val m = dayList[j]
                    byKey[m.key] = m
                }
            }
        }
        val seenBoard = HashSet<String>()
        for (list in board.today.values) {
            for (i in 0 until list.size) {
                val m = list[i]
                if (m.feed == league.key && seenBoard.add(m.key)) byKey[m.key] = m
            }
        }
        for (list in board.tomorrow.values) {
            for (i in 0 until list.size) {
                val m = list[i]
                if (m.feed == league.key && seenBoard.add(m.key)) byKey[m.key] = m
            }
        }
        ArrayList(byKey.values)
    }

    private val all: List<Match> get() = allLazy.value

    private val fixturesLazy = lazy {
        val src = all
        val out = ArrayList<Match>()
        for (i in 0 until src.size) {
            val m = src[i]
            if (m.state != MatchState.POST) out.add(m)
        }
        if (out.size > 1) out.sortBy { it.startMs }
        out
    }

    /** Still to be played (live first, then the soonest). */
    val fixtures: List<Match> get() = fixturesLazy.value

    private val resultsLazy = lazy {
        val src = all
        val out = ArrayList<Match>()
        for (i in 0 until src.size) {
            val m = src[i]
            if (m.state == MatchState.POST) out.add(m)
        }
        if (out.size > 1) out.sortByDescending { it.startMs }
        out
    }

    /** Played, latest first. */
    val results: List<Match> get() = resultsLazy.value

    private val onBoardLazy = lazy {
        val todayList = board.today[league.key].orEmpty()
        val tomorrowList = board.tomorrow[league.key].orEmpty()
        if (todayList.isEmpty() && tomorrowList.isEmpty()) return@lazy emptyList()
        val seen = HashSet<String>((todayList.size + tomorrowList.size) * 2)
        val out = ArrayList<Match>(todayList.size + tomorrowList.size)
        for (i in 0 until todayList.size) {
            val m = todayList[i]
            if (seen.add(m.key)) out.add(m)
        }
        for (i in 0 until tomorrowList.size) {
            val m = tomorrowList[i]
            if (seen.add(m.key)) out.add(m)
        }
        if (out.size > 1) out.sortBy { it.startMs }
        out
    }

    /** Today's and tomorrow's matches on the board, live kept fresh: "This matchday". */
    val onBoard: List<Match> get() = onBoardLazy.value

    private val matchKeysLazy = lazy {
        val keys = HashSet<String>()
        for (i in 0 until months.size) {
            for (dayList in months[i].days.values) {
                for (j in 0 until dayList.size) keys.add(dayList[j].key)
            }
        }
        board.today[league.key]?.let { list ->
            for (i in 0 until list.size) keys.add(list[i].key)
        }
        board.tomorrow[league.key]?.let { list ->
            for (i in 0 until list.size) keys.add(list[i].key)
        }
        for ((k, list) in board.today) {
            if (k == league.key) continue
            for (i in 0 until list.size) {
                val m = list[i]
                if (m.feed == league.key) keys.add(m.key)
            }
        }
        for ((k, list) in board.tomorrow) {
            if (k == league.key) continue
            for (i in 0 until list.size) {
                val m = list[i]
                if (m.feed == league.key) keys.add(m.key)
            }
        }
        keys
    }

    /** Every match key shown on any pane of this league, built without sorting for focus recovery. */
    val matchKeys: Set<String> get() = matchKeysLazy.value

    internal val hasComputedAll: Boolean get() = allLazy.isInitialized()
    internal val hasComputedOnBoard: Boolean get() = onBoardLazy.isInitialized()
    internal val hasComputedMatchKeys: Boolean get() = matchKeysLazy.isInitialized()
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun leagueViewFlow(
    league: League,
    board: Flow<SportsBoard>,
    previousMonth: Flow<CalendarMonth>,
    currentMonth: Flow<CalendarMonth>,
    nextMonth: Flow<CalendarMonth>,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Flow<LeagueView> = combine(board, previousMonth, currentMonth, nextMonth) { b, m0, m1, m2 ->
    LeagueView(league, b, listOf(m0, m1, m2))
}.mapLatest { view ->
    // Precompute membership keys and sorted lists on the worker dispatcher so LeaguePage never flattens or sorts on Main.
    view.matchKeys
    view.onBoard
    view.fixtures
    view.results
    view
}.flowOn(dispatcher)

/** Pre-filtered and ranked lists for the Scores tab, built off the main thread once per board, filter, config and minute. */
internal data class SportsHubLists(
    val todayCount: Int = 0,
    val liveCount: Int = 0,
    val live: List<Match> = emptyList(),
    val soon: List<Match> = emptyList(),
    val cardKeys: Set<String> = emptySet(),
)

internal fun buildHubLists(
    board: SportsBoard,
    filter: ChipFilter,
    nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): SportsHubLists {
    // ESPN's tennis and golf feeds list a whole tournament; "today" is what is live or starts today.
    val todayDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val startOfDayMs = todayDate.atStartOfDay(zone).toInstant().toEpochMilli()
    val endOfDayMs = todayDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val seen = HashSet<String>()
    var todayCount = 0
    val live = ArrayList<Match>()
    for (list in board.today.values) {
        for (i in 0 until list.size) {
            val m = list[i]
            if (!seen.add(m.key)) continue
            if (!m.isLive && m.startMs !in startOfDayMs until endOfDayMs) continue
            if (!filter.passes(m)) continue
            todayCount++
            if (m.isLive) live.add(m)
        }
    }
    val ranks = filter.ranks
    if (live.size > 1) {
        live.sortWith { a, b ->
            val r = ranks.compare(a.sport, a.feed, b.sport, b.feed)
            if (r != 0) return@sortWith r
            val aMine = filter.isMine(a)
            val bMine = filter.isMine(b)
            if (aMine != bMine) return@sortWith if (aMine) -1 else 1
            a.startMs.compareTo(b.startMs)
        }
    }
    val soonAll = board.startingSoon(nowMs) { filter.passes(it) }
    val soon = if (soonAll.isEmpty()) emptyList() else {
        val sorted = ArrayList(soonAll)
        if (sorted.size > 1) {
            sorted.sortWith { a, b ->
                val r = ranks.compare(a.sport, a.feed, b.sport, b.feed)
                if (r != 0) r else a.startMs.compareTo(b.startMs)
            }
        }
        if (sorted.size > 12) sorted.subList(0, 12).toList() else sorted
    }
    val cardKeys = HashSet<String>((live.size + soon.size) * 2)
    for (i in 0 until live.size) cardKeys.add(live[i].key)
    for (i in 0 until soon.size) cardKeys.add(soon[i].key)
    return SportsHubLists(
        todayCount = todayCount,
        liveCount = live.size,
        live = live,
        soon = soon,
        cardKeys = cardKeys,
    )
}

/** Worker output for the Scores tab: carries the exact [filter], [today] and [zone] used to compute [lists]. */
internal class HubSnapshot(
    val board: SportsBoard,
    val filter: ChipFilter,
    val today: LocalDate,
    val zone: ZoneId,
    val lists: SportsHubLists,
)

/**
 * Builds hub snapshots off the main thread. [mapLatest] discards superseded work on rapid chip or
 * board changes, [filter] travels alongside [SportsHubLists] so chips, counts, cards and scroll reset
 * always agree, and wall time is sampled fresh on each calculation rather than from a stale tick.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun hubSnapshotsFlow(
    board: Flow<SportsBoard>,
    filter: Flow<ChipFilter>,
    minuteTick: Flow<Long>,
    zoneFlow: Flow<ZoneId> = flowOf(ZoneId.systemDefault()),
    nowProvider: () -> Long = System::currentTimeMillis,
    compute: suspend (SportsBoard, ChipFilter, Long, ZoneId) -> SportsHubLists = { b, f, now, z -> buildHubLists(b, f, now, z) },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Flow<HubSnapshot> {
    var keptToday: LocalDate? = null
    return combine(board, filter, minuteTick, zoneFlow) { b, f, _, z -> Triple(b, f, z) }
        .mapLatest { (b, f, zone) ->
            val now = nowProvider()
            val computedToday = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val today = keptToday?.takeIf { it == computedToday } ?: computedToday.also { keptToday = it }
            HubSnapshot(b, f, today, zone, compute(b, f, now, zone))
        }
        .flowOn(dispatcher)
}

/**
 * Guards the first cached [SportsHubState] when entering Scores: if chips changed on another tab
 * while Scores was unsubscribed, hold off displaying the previous filter's lists until the worker
 * emits a matching selection. Once settled on Scores, every part renders from the same hub emission.
 */
internal fun isHubEntrySettled(
    alreadySettled: Boolean,
    stateSelection: ChipSelection,
    wantedSelection: ChipSelection,
): Boolean = alreadySettled || stateSelection == wantedSelection

/**
 * Everything the hub draws. No channels: those are found per match, on the
 * match page ([SportsViewModel.matchPage]). [rebuilding] is true while the board is being rebuilt.
 */
data class SportsHubState(
    val board: SportsBoard = SportsBoard(),
    val config: SportsConfig = SportsConfig(),
    val onNow: Map<GuideSport, List<GuideSportItem>> = emptyMap(),
    val hasPlaylist: Boolean = true,
    val rebuilding: Boolean = false,
    /** Start times of the profile's programme reminders, keyed `start|title`, so a card can show "Reminder". */
    val reminders: Set<String> = emptySet(),
    internal val filter: ChipFilter = ChipFilter(SportsConfig(), ChipSelection()),
    val today: LocalDate = LocalDate.now(),
    val zone: ZoneId = ZoneId.systemDefault(),
    val todayCount: Int = 0,
    val liveCount: Int = 0,
    val live: List<Match> = emptyList(),
    val soon: List<Match> = emptyList(),
    val cardKeys: Set<String> = emptySet(),
)

/**
 * The Sports hub's state. Collecting [hub] is what asks core for scores (`Demand.Hub`); nothing is
 * fetched while no sports screen is shown, and core drops the board five minutes after.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsViewModel(
    private val settings: SettingsRepository,
    private val repository: SportsRepository,
    private val watchReader: WatchReader,
    private val onChannels: SportOnChannels,
    private val alerts: SportsAlertsSetup,
    private val reminders: ReminderManager,
    private val playback: SportsPlayback,
    private val calendar: SportsCalendar,
    private val teams: SportsTeams,
    sourceDao: SourceDao,
) : ViewModel() {

    private val config = settings.activeSportsConfig.distinctUntilChanged()

    private val board = repository.observe(Demand.Hub)

    /** The profile's live playlists (id → name), for the filter panel's Playlist choice. */
    private val playlists = activeProfileSources(settings, sourceDao)
        .map { a -> a.sources.filter { it.syncLive }.map { it.id to it.name } }.distinctUntilChanged()

    private val hasPlaylist = playlists.map { it.isNotEmpty() }.distinctUntilChanged()

    /** This device's live playlist ids: a Settings playlist filter only counts these (core `WatchFilter.from`). */
    private val liveSources = playlists.map { l -> l.map { it.first } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * The chips' ⟳, as Settings → Sports → Refresh sports data now: the whole board built again, and
     * the saved current and future calendar months marked out of date.
     */
    fun rebuild() {
        repository.rebuild()
        calendar.markStale()
    }

    private val onNow = combine(board, hasPlaylist) { b, has -> has to b.matches.filter { it.isLive }.map { it.key } }
        .distinctUntilChanged()
        .flatMapLatest { (has, _) ->
            if (!has) flowOf(emptyMap()) else onChannels.observe { repository.board.value.matches.filter { it.isLive } }
        }
        .flowOn(Dispatchers.Default)
        .onStart { emit(emptyMap()) }

    private val reminderKeys = settings.activeProfileId.flatMapLatest { pid ->
        if (pid < 0) flowOf(emptySet()) else reminders.observe(pid).map { list -> list.map { reminderKey(it.startMs, it.title) }.toSet() }
    }

    private var minuteCounter = 0L

    /** Minute-boundary refresh trigger shared by the Sports tabs; stops when no Sports screen is shown. */
    val minuteTick: StateFlow<Long> = flow {
        while (true) {
            emit(++minuteCounter)
            val now = System.currentTimeMillis()
            delay(60_000L - (now % 60_000L))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    // --- The chips, shared by the three tabs ---------------------------------------------------------

    private val _selection = MutableStateFlow(ChipSelection(playback.hubChip, playback.hubLeague))

    /** Both chip rows are multi-select and published atomically: nothing chosen = All. Kept in [SportsPlayback]. */
    internal val selection: StateFlow<ChipSelection> = _selection.asStateFlow()

    /** One [ChipFilter] built per (config, selection), shared by all tabs and the hub worker. */
    internal val chipFilter: StateFlow<ChipFilter> = combine(config, _selection) { c, s ->
        ChipFilter(c, s)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChipFilter(SportsConfig(), _selection.value))

    private val _zone = MutableStateFlow(ZoneId.systemDefault())

    internal fun syncTimeZone(zone: ZoneId) {
        if (_zone.value != zone) _zone.value = zone
    }

    private val hubBoard: Flow<HubSnapshot> = hubSnapshotsFlow(board, chipFilter, minuteTick, _zone)

    val hub: StateFlow<SportsHubState> = combine(hubBoard, onNow, hasPlaylist, repository.rebuild, reminderKeys) { snap, n, has, r, rem ->
        SportsHubState(
            board = snap.board,
            config = snap.filter.config,
            onNow = n,
            hasPlaylist = has,
            rebuilding = r is RebuildState.Running,
            reminders = rem,
            filter = snap.filter,
            today = snap.today,
            zone = snap.zone,
            todayCount = snap.lists.todayCount,
            liveCount = snap.lists.liveCount,
            live = snap.lists.live,
            soon = snap.lists.soon,
            cardKeys = snap.lists.cardKeys,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SportsHubState(filter = chipFilter.value),
    )

    /** The profile's programme reminders, keyed `start|title` ([reminderKey]), so a row can show its bell. */
    val reminderSet: StateFlow<Set<String>> = reminderKeys.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** The profile's sports settings alone — no scores are asked for by reading it. */
    val sportsConfig: StateFlow<SportsConfig> = config.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SportsConfig())

    internal fun setChips(chips: Set<HubChip>, leagues: Set<String>) {
        _selection.value = ChipSelection(chips, leagues)
        playback.hubChip = chips
        playback.hubLeague = leagues
    }

    internal fun toggleChip(chip: HubChip) {
        val cur = _selection.value
        val next = if (chip in cur.chips) cur.chips - chip else cur.chips + chip
        setChips(next, cur.leagues)
    }

    internal fun toggleLeagueFilter(leagueKey: String, validLeagues: Set<String>) {
        val cur = _selection.value
        val active = cur.leagues.filterTo(HashSet()) { it in validLeagues }
        val next = if (leagueKey in active) active - leagueKey else active + leagueKey
        setChips(cur.chips, next)
    }

    internal fun clearLeagueFilter() {
        setChips(_selection.value.chips, emptySet())
    }

    /** Opens [leagueKey] in the Leagues tab: its sport and that league chosen, as the chips would. */
    fun chooseLeague(leagueKey: String) {
        val league = SportsCatalog.league(leagueKey) ?: return
        setChips(setOf(HubChip.One(league.sport)), setOf(leagueKey))
        tab.value = SportsTab.LEAGUES
    }

    // --- Where the section stands, kept while a match or team page is open over it ------------------

    /** The open tab. [SportsScreen] sets it back to Scores whenever the section is opened afresh. */
    val tab = MutableStateFlow(SportsTab.SCORES)

    /** The Calendar's chosen day (its month is the one shown). */
    val calendarDay = MutableStateFlow(LocalDate.now())

    /** The open league's own tab (Table, Fixtures, Results …), so Back from a match lands on it again. */
    val leagueTab = MutableStateFlow(0)

    /** The league [leagueTab] belongs to. */
    var leagueTabOf: String? = null

    // --- The Calendar tab ----------------------------------------------------------------------------

    private data class MonthAsk(val leagues: Set<String>, val month: YearMonth, val focus: LocalDate?)

    private val monthAsk = MutableStateFlow<MonthAsk?>(null)

    /** The Calendar shows [month] of [leagues]; [focus] is fetched first where the feed is per day (cricket). */
    fun showMonth(leagues: Set<String>, month: YearMonth, focus: LocalDate?) {
        monthAsk.value = MonthAsk(leagues, month, focus)
    }

    /** The shown month, while the Calendar is on screen (`Demand.Calendar` keeps today and tomorrow live). */
    val calendarMonth: StateFlow<CalendarMonth?> = monthAsk.flatMapLatest { a ->
        if (a == null) flowOf(null)
        else combine(calendar.month(a.leagues, a.month, a.focus), repository.observe(Demand.Calendar)) { m, _ -> m }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // --- The Home row --------------------------------------------------------------------------------

    /**
     * The Home "Live sports" row: followed matches while one is live or kicks off within the hour (core's
     * `SportsHomeRow`) — the leagues the profile chose and its teams, never "All sports"' every league.
     * No channels (found per match). Asks for scores only while collected, and only after
     * [HOME_ROW_DELAY_MS], so opening the app is never slowed by it.
     */
    val homeRow: StateFlow<List<Match>> = flow {
        delay(HOME_ROW_DELAY_MS)
        emitAll(
            // In the user's order (Settings → Sports and leagues), live first within it, then by kick-off.
            combine(repository.observe(Demand.HomeRow), config) { b, c ->
                val ranks = RankTable(c)
                SportsHomeRow.items(b, c, c.leagues.toSet(), System.currentTimeMillis())
                    .sortedWith { a, m ->
                        var cmp = ranks.compare(a.sport, a.feed, m.sport, m.feed)
                        if (cmp == 0) cmp = (!a.isLive).compareTo(!m.isLive)
                        if (cmp == 0) cmp = a.startMs.compareTo(m.startMs)
                        cmp
                    }
            },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- The match page ------------------------------------------------------------------------------

    private val openMatch = MutableStateFlow<Match?>(null)

    /** The filter while a match page is open; null = the profile's defaults (Settings → Sports). */
    private val pageFilter = MutableStateFlow<WatchFilter?>(null)

    /** Set by Find channels on the open match page; reset when another match opens. */
    private val findAsked = MutableStateFlow(false)

    /** Find channels: search this match's channels (only this match, only now). */
    fun findChannels() {
        // A fresh search starts at the first result, even after playing the remembered channel.
        playback.lastPlayedChannelId = null
        findAsked.value = true
    }

    /**
     * The open match, kept fresh while shown: its details and table come from the stored board
     * (`Demand.MatchPage` / `Demand.LeaguePage` fetch only what is live or missing). Channels are not
     * searched until Find channels; a search already made under the current guide shows at once.
     */
    val matchPage: StateFlow<MatchPageState?> = openMatch.flatMapLatest { m ->
        if (m == null) return@flatMapLatest flowOf(null)
        val leagueKey = League.keyOf(m.sport, m.leagueSlug).takeIf { SportsCatalog.league(it) != null }
        val boards = if (leagueKey == null) repository.observe(Demand.MatchPage(m))
        else combine(repository.observe(Demand.MatchPage(m)), repository.observe(Demand.LeaguePage(leagueKey))) { a, _ -> a }
        // Find channels' window is judged on the match fetched now, not the stored copy: a match can run
        // long, and a kick-off can move. Re-judged each minute while the page is open.
        val window = flow {
            emit(null)
            val fresh = repository.refetch(m) ?: m
            while (true) {
                val b = repository.board.value
                val now = System.currentTimeMillis()
                emit(WatchWindow.of(b.match(m.key) ?: fresh, b.endedAt[m.key], now))
                delay(60_000L)
            }
        }.distinctUntilChanged()
        val search = combine(config, hasPlaylist, findAsked, window) { c, has, asked, w -> listOf(c, has, asked, w) }.transformLatest { (cv, hv, av, w) ->
            val c = cv as SportsConfig
            val has = hv as Boolean
            val asked = av as Boolean
            if (!has) return@transformLatest emit(ChannelSearch.NotSearched())
            if (w == null) return@transformLatest emit(ChannelSearch.Checking)
            if (w != WatchWindow.Open) return@transformLatest emit(ChannelSearch.Closed(w as WatchWindow))
            val found = watchReader.found(m) { SportsMemory.rememberedFor(c, it) }
            when {
                found != null -> emit(ChannelSearch.Found(found))
                !asked -> emit(ChannelSearch.NotSearched(remembered(m, c)))
                else -> {
                    emit(ChannelSearch.Searching)
                    emit(ChannelSearch.Found(watchReader.watchFor(listOf(m)) { SportsMemory.rememberedFor(c, it) }[m.key].orEmpty()))
                }
            }
        }.flowOn(Dispatchers.Default)
        combine(boards, config, search, pageFilter, playlists) { b, c, s, f, lists ->
            val appLanguage = Locale.getDefault().language
            val inLanguages = playback.inWatchedLanguages(c)
            val filter = f ?: WatchFilter.from(inLanguages, appLanguage, lists.map { it.first })
            val preferred = inLanguages.preferredLanguages(appLanguage).toList()
            val opts = (s as? ChannelSearch.Found)?.options.orEmpty()
            MatchPageState(
                match = b.match(m.key) ?: m,
                summary = b.summaries[m.key],
                standings = leagueKey?.let { b.standings[it] },
                config = c,
                search = s,
                list = WatchList.of(opts, filter, preferred, alsoList = preferred.toSet()),
                filter = filter,
                playlists = lists,
                preferredLanguages = preferred,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // --- The Leagues tab ----------------------------------------------------------------------------

    private val cardsAsk = MutableStateFlow<List<String>>(emptyList())
    private val leagueAsk = MutableStateFlow<String?>(null)

    /** The Leagues tab shows a card for each of [keys] (empty: none, or one league open instead). */
    fun showCards(keys: List<String>) { cardsAsk.value = keys }

    /** The Leagues tab shows one league ([key]), or none. */
    fun showLeague(key: String?) { leagueAsk.value = key }

    /**
     * The cards: each league's leader and its next match, from the board and the calendar's current and
     * next month. `Demand.Leagues` keeps the board fresh while shown.
     */
    val leagueCards: StateFlow<LeagueCardsState?> = cardsAsk.flatMapLatest { keys ->
        if (keys.isEmpty()) return@flatMapLatest flowOf(null)
        val now = YearMonth.now()
        combine(
            repository.observe(Demand.Leagues),
            calendar.month(keys.toSet(), now),
            calendar.month(keys.toSet(), now.plusMonths(1)),
        ) { b, m1, m2 ->
            val at = System.currentTimeMillis()
            LeagueCardsState(keys.mapNotNull(SportsCatalog::league).map { LeagueCards.card(it, b, listOf(m1, m2), at) }, b)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * One league: its table or rankings and live matches from the board (`Demand.LeaguePage`), and its
     * fixtures and results from the calendar's months, last month to next.
     */
    val leagueView: StateFlow<LeagueView?> = leagueAsk.flatMapLatest { key ->
        val league = key?.let(SportsCatalog::league) ?: return@flatMapLatest flowOf(null)
        val now = YearMonth.now()
        val keys = setOf(key)
        leagueViewFlow(
            league = league,
            board = repository.observe(Demand.LeaguePage(key)),
            previousMonth = calendar.month(keys, now.minusMonths(1)),
            currentMonth = calendar.month(keys, now),
            nextMonth = calendar.month(keys, now.plusMonths(1)),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // --- The team page -------------------------------------------------------------------------------

    /**
     * [ref]'s page: its schedule (null while it loads; ESPN's, kept for the day) and the board, whose
     * table gives its place (`Demand.TeamPage` asks for it, and keeps its league's live matches fresh).
     */
    fun teamPage(ref: TeamRef): Flow<TeamPageState> = combine(
        repository.observe(Demand.TeamPage(ref.league.key)),
        flow {
            emit(null)
            emit(teams.schedule(ref.league, ref.team.id, repository.board.value))
        },
    ) { b, s -> TeamPageState(s, b) }.flowOn(Dispatchers.Default)

    /**
     * A followed team's page from Settings: the league it was followed from; for a team saved without one,
     * the followed league whose table on the board lists it, else the sport's first followed league, else
     * its first league.
     */
    suspend fun teamRefFor(team: FollowedTeam): TeamRef? {
        val c = config.first()
        val board = repository.board.value
        val leagues = c.followedLeagues().mapNotNull(SportsCatalog::league).filter { it.sport == team.sport }
        val league = team.league?.let(SportsCatalog::league)
            ?: leagues.firstOrNull { l -> board.standings[l.key]?.groups?.any { g -> g.rows.any { it.team.id == team.id } } == true }
            ?: leagues.firstOrNull() ?: SportsCatalog.leaguesOf(team.sport).firstOrNull() ?: return null
        return teamRefOf(league, Team(team.id, team.name, abbreviation = team.abbreviation))
    }

    fun open(match: Match?) {
        pageFilter.value = null
        findAsked.value = false
        openMatch.value = match
    }

    /** A change in the filter panel. With "Remember these filters" on, it is saved to Settings → Sports as well. */
    fun setFilter(filter: WatchFilter) = viewModelScope.launch {
        pageFilter.value = filter
        if (config.first().rememberFilters) saveFilter(filter, remember = true)
    }

    /** "Remember these filters for every match": on saves the current filter as the profile's default. */
    fun setRememberFilters(on: Boolean) = viewModelScope.launch {
        val filter = matchPage.value?.filter ?: return@launch
        saveFilter(filter, remember = on)
    }

    private suspend fun saveFilter(filter: WatchFilter, remember: Boolean) {
        settings.updateSportsConfig(settings.activeProfileIdNow()) { c ->
            if (!remember) c.copy(rememberFilters = false)
            else c.copy(
                rememberFilters = true,
                languages = filter.languages - WatchFilter.UNKNOWN,
                // Settings keep two-letter countries; a three-letter prefix ("USA") filters this page only.
                countries = filter.countries.filter { it.length == 2 }.toSet(),
                minQuality = filter.minQuality,
                onlyConfirmed = filter.onlyConfirmed,
                showLikely = filter.showLikely,
                strictFilter = filter.strict,
                sourceIds = filter.sourceIds,
            )
        }
    }

    /** Hold OK on a channel: "Always use for <competition>". */
    fun rememberChannel(match: Match, channel: ChannelEntity) = viewModelScope.launch {
        settings.updateSportsConfig(settings.activeProfileIdNow()) { SportsMemory.remember(it, match, channel) }
    }

    /** The match page's Following: the competition it is fetched under, in or out of the followed set. */
    fun toggleLeague(feed: String) = viewModelScope.launch {
        settings.updateSportsConfig(settings.activeProfileIdNow()) { c ->
            val now = c.leagues
            c.copy(leagues = if (feed in now) now - feed else now + feed)
        }
    }

    fun follows(config: SportsConfig, feed: String): Boolean = feed in config.followedLeagues()

    /** Follow or unfollow a team (Hold OK on a card). */
    fun toggleTeam(team: FollowedTeam) = viewModelScope.launch {
        val pid = settings.activeProfileIdNow()
        settings.updateSportsConfig(pid) { c ->
            if (c.teams.any { it.key == team.key }) c.copy(teams = c.teams.filterNot { it.key == team.key })
            else c.copy(teams = c.teams + team)
        }
    }

    /** "Remind me" on a match not started yet; the best channel's programme reminder. */
    fun remind(match: Match, channels: List<WatchOption>) = viewModelScope.launch {
        val pid = settings.activeProfileIdNow()
        alerts.remind(pid, match, channels, config.first().reminderLeadMinutes)
    }

    /**
     * A channel is played from [match]: the player then offers its other [channels] and its page,
     * and the play counts toward "Suggested from what you watch".
     */
    val lastPlayedChannelId: Long? get() = playback.lastPlayedChannelId

    fun playedFrom(match: Match, channels: List<WatchOption>, playing: ChannelEntity? = null) {
        playback.lastPlayedChannelId = playing?.id
        playback.start(match, channels)
        recordPlay(match)
    }

    private fun recordPlay(match: Match) = viewModelScope.launch {
        val pid = settings.activeProfileIdNow()
        settings.updateSportsConfig(pid) { SportsMemory.recordPlay(it, match) }
    }

    /** The sports the profile follows a league of, in chip order. */
    fun followedSports(config: SportsConfig): List<Sport> {
        val keys = config.followedLeagues()
        return config.orderSports(SportsCatalog.sports.filter { s -> keys.any { SportsCatalog.league(it)?.sport == s } })
    }

    /** The channel used last for this competition, unless the profile's own strict filter leaves it out. */
    private suspend fun remembered(match: Match, c: SportsConfig): ChannelEntity? =
        watchReader.remembered(match, WatchFilter.from(playback.inWatchedLanguages(c), Locale.getDefault().language, liveSources.value)) {
            SportsMemory.rememberedFor(c, it)
        }

    /** [match]'s channels if Find channels already ran for it (the hub's Remind me needs one); never searches. */
    suspend fun channelsFound(match: Match): List<WatchOption> {
        val c = config.first()
        val options = watchReader.found(match) { SportsMemory.rememberedFor(c, it) } ?: return emptyList()
        return WatchList.of(options, WatchFilter.from(playback.inWatchedLanguages(c), Locale.getDefault().language, liveSources.value)).shown
    }

    companion object {
        private const val HOME_ROW_DELAY_MS = 3_000L

        fun reminderKey(startMs: Long, title: String) = "$startMs|$title"
    }
}
