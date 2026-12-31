package tv.own.owntv.features.sports

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.sports.CalendarMonth
import tv.own.owntv.core.sports.CalendarStatus
import tv.own.owntv.core.sports.FollowedTeam
import tv.own.owntv.core.sports.GuideSport
import tv.own.owntv.core.sports.GuideSportItem
import tv.own.owntv.core.sports.SportsBoard
import tv.own.owntv.core.sports.SportsConfig
import tv.own.owntv.core.sports.WatchOption
import tv.own.owntv.core.sports.WatchTier
import tv.own.owntv.core.sports.model.Competitor
import tv.own.owntv.core.sports.model.League
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.core.sports.model.MatchState
import tv.own.owntv.core.sports.model.Sport
import tv.own.owntv.core.sports.model.StandingsGroup
import tv.own.owntv.core.sports.model.StandingsRow
import tv.own.owntv.core.sports.model.Team

class SportsPartsTest {
    private fun match(
        id: String,
        sport: Sport = Sport.SOCCER,
        slug: String = "eng.1",
        feed: String = "${sport.path}/$slug",
        startMs: Long = 1_700_000_000_000L,
        state: MatchState = MatchState.PRE,
        teamId: String = "t$id",
    ) = Match(
        id = id,
        sport = sport,
        feed = feed,
        leagueSlug = slug,
        leagueName = slug,
        startMs = startMs,
        state = state,
        statusText = "",
        title = "Match $id",
        competitors = listOf(Competitor(Team(teamId, "Team $teamId"), home = true, winner = null, score = null)),
    )

    @Test fun smallCrestShowsTwoLetters() {
        assertEquals("AR", crestLetters("ARS", "Arsenal", 36))
        assertEquals("ARS", crestLetters("ARS", "Arsenal", 60))
        assertEquals("MAN", crestLetters("MANC", "Man City", 93))
    }

    @Test fun crestWithoutAbbreviationShowsInitials() {
        assertEquals("MV", crestLetters("", "Max Verstappen", 36))
        assertEquals("A", crestLetters(" ", "Arsenal", 60))
        assertEquals("", crestLetters("", "", 36))
    }

    @Test fun indexCountsTheHeadings() {
        val groups = listOf(listOf("a", "b"), listOf("c", "d"))
        assertEquals(1, indexUnderHeadings(groups) { it == "a" })
        assertEquals(2, indexUnderHeadings(groups) { it == "b" })
        assertEquals(5, indexUnderHeadings(groups) { it == "d" })
        assertEquals(0, indexUnderHeadings(groups) { it == "gone" })
        assertEquals(0, indexUnderHeadings(emptyList<List<String>>()) { true })
    }

    @Test fun rankTableMatchesSportsConfigRankOf() {
        val config = SportsConfig(
            leagues = listOf("soccer/ger.1", "soccer/eng.1", "basketball/nba"),
            sportOrder = listOf(Sport.BASKETBALL, Sport.SOCCER),
        )
        val table = RankTable(config)
        for (sport in listOf(Sport.BASKETBALL, Sport.SOCCER, Sport.TENNIS)) {
            for (league in listOf("soccer/ger.1", "soccer/eng.1", "basketball/nba", "unknown")) {
                val expected = config.rankOf(sport, league)
                assertEquals(expected.first, table.sportRank(sport))
                assertEquals(expected.second, table.leagueRank(league))
            }
        }
    }

    @Test fun buildHubListsRanksLiveAndSoonAndCountsToday() {
        val zone = ZoneOffset.UTC
        val day = LocalDate.of(2026, 10, 24)
        val nowMs = day.atTime(15, 0).toInstant(zone).toEpochMilli()
        val config = SportsConfig(
            leagues = listOf("soccer/ger.1", "soccer/eng.1", "basketball/nba"),
            sportOrder = listOf(Sport.BASKETBALL, Sport.SOCCER),
            teams = listOf(FollowedTeam(Sport.SOCCER, "mine", "My Club")),
        )
        val filter = ChipFilter(config, emptySet(), emptySet())
        val liveNba = match("nba1", Sport.BASKETBALL, "nba", startMs = nowMs - 10_000, state = MatchState.IN)
        val liveOther = match("eng1", Sport.SOCCER, "eng.1", startMs = nowMs - 20_000, state = MatchState.IN, teamId = "other")
        val liveMine = match("eng2", Sport.SOCCER, "eng.1", startMs = nowMs - 5_000, state = MatchState.IN, teamId = "mine")
        val soonLate = match("soon2", Sport.SOCCER, "eng.1", startMs = nowMs + 7_200_000, state = MatchState.PRE)
        val soonEarly = match("soon1", Sport.SOCCER, "ger.1", startMs = nowMs + 3_600_000, state = MatchState.PRE)
        val yesterdayPre = match("old", Sport.SOCCER, "eng.1", startMs = nowMs - 86_400_000, state = MatchState.PRE)
        val board = SportsBoard(
            today = mapOf(
                "basketball/nba" to listOf(liveNba),
                "soccer/eng.1" to listOf(liveOther, liveMine, liveMine, soonLate, yesterdayPre),
                "soccer/ger.1" to listOf(soonEarly),
            ),
        )
        val lists = buildHubLists(board, filter, nowMs, zone)
        // Basketball ranks ahead of soccer; within soccer/eng.1 the followed team ranks first.
        assertEquals(listOf(liveNba.key, liveMine.key, liveOther.key), lists.live.map { it.key })
        assertEquals(listOf(soonEarly.key, soonLate.key), lists.soon.map { it.key })
        assertEquals(3, lists.liveCount)
        assertEquals(5, lists.todayCount) // liveNba, liveOther, liveMine, soonLate, soonEarly (duplicate & yesterday excluded)
        assertEquals((lists.live + lists.soon).map { it.key }.toSet(), lists.cardKeys)
    }

    @Test fun leagueViewCachesSortedListsLazily() {
        val league = League(Sport.SOCCER, "eng.1", "Premier League")
        val mPost1 = match("p1", startMs = 1_000, state = MatchState.POST)
        val mPost2 = match("p2", startMs = 2_000, state = MatchState.POST)
        val mPre2 = match("f2", startMs = 4_000, state = MatchState.PRE)
        val mPre1 = match("f1", startMs = 3_000, state = MatchState.PRE)
        val month = CalendarMonth(
            month = YearMonth.of(2026, 10),
            days = mapOf(LocalDate.of(2026, 10, 24) to listOf(mPost1, mPre2, mPost2, mPre1)),
            seasonStart = null,
            status = CalendarStatus.Ready,
        )
        val board = SportsBoard(today = mapOf(league.key to listOf(mPre2, mPre1)))
        val view = LeagueView(league, board, listOf(month))

        val fixtures1 = view.fixtures
        val results1 = view.results
        val onBoard1 = view.onBoard
        assertSame(fixtures1, view.fixtures)
        assertSame(results1, view.results)
        assertSame(onBoard1, view.onBoard)
        assertEquals(listOf(mPre1.key, mPre2.key), fixtures1.map { it.key })
        assertEquals(listOf(mPost2.key, mPost1.key), results1.map { it.key })
        assertEquals(listOf(mPre1.key, mPre2.key), onBoard1.map { it.key })
        assertTrue(mPost1.key in view.matchKeys && mPre2.key in view.matchKeys)
    }

    @Test fun dateFormatterCacheReusesOneFormatterPerPatternAndLocale() {
        val a = sportsDateFormatter("EEE", Locale.US, literal = true)
        val b = sportsDateFormatter("EEE", Locale.US, literal = true)
        val c = sportsDateFormatter("EEE", Locale.GERMANY, literal = true)
        assertSame(a, b)
        assertNotSame(a, c)
    }

    @Test fun chipFilterMatchesFollowedTeamsWithoutCrossSportLeakage() {
        val config = SportsConfig(
            leagues = listOf("soccer/eng.1", "soccer/ger.1", "basketball/nba"),
            teams = listOf(FollowedTeam(Sport.SOCCER, "10", "Arsenal")),
        )
        val filter = ChipFilter(config, setOf(HubChip.MyTeams), emptySet())
        assertTrue(filter.isMine(match("1", Sport.SOCCER, "eng.1", teamId = "10")))
        assertFalse(filter.isMine(match("2", Sport.BASKETBALL, "nba", teamId = "10")))
        assertTrue(filter.passes(match("1", Sport.SOCCER, "eng.1", teamId = "10")))
        assertFalse(filter.passes(match("2", Sport.BASKETBALL, "nba", teamId = "10")))
    }

    @Test fun chipFilterCacheReusesFilterAndMatchesCachedBoardImmediatelyOnSelectionChange() {
        val zone = ZoneOffset.UTC
        val day = LocalDate.of(2026, 10, 24)
        val nowMs = day.atTime(18, 0).toInstant(zone).toEpochMilli()
        val config = SportsConfig(leagues = listOf("soccer/eng.1", "basketball/nba"))
        val soccerMatch = match("s1", Sport.SOCCER, "eng.1", startMs = nowMs - 1_000, state = MatchState.IN)
        val nbaMatch = match("b1", Sport.BASKETBALL, "nba", startMs = nowMs - 1_000, state = MatchState.IN)
        val cachedBoard = SportsBoard(
            today = mapOf("soccer/eng.1" to listOf(soccerMatch), "basketball/nba" to listOf(nbaMatch)),
        )
        val cache = ChipFilterCache()
        val soccerSel = ChipSelection(chips = setOf(HubChip.One(Sport.SOCCER)))
        val nbaSel = ChipSelection(chips = setOf(HubChip.One(Sport.BASKETBALL)))

        val filter1 = cache.get(config, soccerSel)
        val filter2 = cache.get(config, soccerSel)
        assertSame(filter1, filter2)

        // Switching tabs and returning with a new selection filters the cached board immediately with real counts.
        val listsSoccer = buildHubLists(cachedBoard, filter1, nowMs, zone)
        assertEquals(1, listsSoccer.liveCount)
        assertEquals(1, listsSoccer.todayCount)
        assertEquals(listOf(soccerMatch.key), listsSoccer.live.map { it.key })

        val nbaFilter = cache.get(config, nbaSel)
        assertNotSame(filter1, nbaFilter)
        val listsNba = buildHubLists(cachedBoard, nbaFilter, nowMs, zone)
        assertEquals(1, listsNba.liveCount)
        assertEquals(1, listsNba.todayCount)
        assertEquals(listOf(nbaMatch.key), listsNba.live.map { it.key })
    }

    @Test fun startingSoonAndReminderCutoffUseLiveWallTimeBetweenMinuteTicks() {
        val zone = ZoneOffset.UTC
        val day = LocalDate.of(2026, 10, 24)
        val at1800 = day.atTime(18, 0, 0).toInstant(zone).toEpochMilli()
        val at180030 = day.atTime(18, 0, 30).toInstant(zone).toEpochMilli()
        val at180045 = day.atTime(18, 0, 45).toInstant(zone).toEpochMilli()

        val config = SportsConfig(leagues = listOf("soccer/eng.1"))
        val filter = ChipFilter(config, ChipSelection())
        val mSoon = match("m1", startMs = at180030, state = MatchState.PRE)
        val mLater = match("m2", startMs = at180045 + 60_000L, state = MatchState.PRE)
        val board = SportsBoard(today = mapOf("soccer/eng.1" to listOf(mSoon, mLater)))

        assertEquals(listOf(mSoon.key, mLater.key), buildHubLists(board, filter, at1800, zone).soon.map { it.key })
        assertEquals(listOf(mLater.key), buildHubLists(board, filter, at180045, zone).soon.map { it.key })

        val ch = WatchOption(
            channel = ChannelEntity(id = 1L, sourceId = 1L, name = "Sports 1", streamUrl = "http://x"),
            tier = WatchTier.GUIDE,
        )
        assertTrue(canRemind(mSoon, listOf(ch), at1800))
        assertFalse(canRemind(mSoon, listOf(ch), at180045))
    }

    @Test fun guideProgressUpdatesWithinAMinuteWhenGuideMetadataChangesWithSameEndpoints() {
        val zone = ZoneOffset.UTC
        val day = LocalDate.of(2026, 10, 24)
        val start = day.atTime(18, 0, 0).toInstant(zone).toEpochMilli()
        val stop = day.atTime(18, 5, 0).toInstant(zone).toEpochMilli()
        val at45s = day.atTime(18, 0, 45).toInstant(zone).toEpochMilli()
        val ch1 = ChannelEntity(id = 1L, sourceId = 1L, name = "Sports 1", streamUrl = "http://1")
        val ch2 = ChannelEntity(id = 2L, sourceId = 1L, name = "Sports 2", streamUrl = "http://2")

        val initialOnNow = mapOf(GuideSport.FOOTBALL to listOf(GuideSportItem(GuideSport.FOOTBALL, "Match A", start, stop, listOf(ch1))))
        val renamedOnNow = mapOf(GuideSport.FOOTBALL to listOf(GuideSportItem(GuideSport.FOOTBALL, "Match A (HD)", start, stop, listOf(ch1))))
        val moreChannelsOnNow = mapOf(GuideSport.FOOTBALL to listOf(GuideSportItem(GuideSport.FOOTBALL, "Match A", start, stop, listOf(ch1, ch2))))

        // Changing title or channels invalidates the onNow remember key even with identical start/stop endpoints.
        assertFalse(initialOnNow == renamedOnNow)
        assertFalse(initialOnNow == moreChannelsOnNow)
        assertEquals(0f, programmeProgress(start, stop, start), 0.0001f)
        assertEquals(0.15f, programmeProgress(start, stop, at45s), 0.0001f)
        assertEquals(1f, programmeProgress(start, stop, stop + 1_000L), 0.0001f)
    }

    @Test fun leagueRoundGroupingRowDatesAndKickoffClocksAgreeAcrossTimeZoneChanges() {
        val utc = ZoneOffset.UTC
        val west = ZoneOffset.ofHours(-5)
        // 00:30 UTC Monday -> Sunday 19:30 in UTC-5.
        val justAfterMidnightUtc = LocalDate.of(2026, 10, 26).atTime(0, 30).toInstant(utc).toEpochMilli()
        // 20:00 UTC Tuesday -> Tuesday 15:00 in UTC-5 (gap from Sunday is 2 days, splitting into two rounds).
        val tuesdayEveningUtc = LocalDate.of(2026, 10, 27).atTime(20, 0).toInstant(utc).toEpochMilli()
        val m1 = match("m1", startMs = justAfterMidnightUtc)
        val m2 = match("m2", startMs = tuesdayEveningUtc)

        val utcRounds = groupRounds(listOf(m1, m2), utc)
        assertEquals(1, utcRounds.size)
        assertEquals(LocalDate.of(2026, 10, 26) to LocalDate.of(2026, 10, 27), roundDaySpan(utcRounds[0], utc))
        assertEquals(LocalDate.of(2026, 10, 26), localDate(m1.startMs, utc))
        assertEquals("00:30", formatTimeInZone(m1.startMs, Locale.US, utc, is24Hour = true) { java.text.SimpleDateFormat("HH:mm", Locale.US) })

        val westRounds = groupRounds(listOf(m1, m2), west)
        assertEquals(2, westRounds.size)
        assertEquals(LocalDate.of(2026, 10, 25) to LocalDate.of(2026, 10, 25), roundDaySpan(westRounds[0], west))
        assertEquals(LocalDate.of(2026, 10, 25), localDate(m1.startMs, west))
        // Both date and kickoff clock shift together to Sunday 19:30 (not Sunday 00:30).
        assertEquals("19:30", formatTimeInZone(m1.startMs, Locale.US, west, is24Hour = true) { java.text.SimpleDateFormat("HH:mm", Locale.US) })
        assertEquals("7:30 PM", formatTimeInZone(m1.startMs, Locale.US, west, is24Hour = false) { java.text.SimpleDateFormat("h:mm a", Locale.US) })
        assertEquals(LocalDate.of(2026, 10, 27) to LocalDate.of(2026, 10, 27), roundDaySpan(westRounds[1], west))
        assertEquals(LocalDate.of(2026, 10, 27), localDate(m2.startMs, west))
        assertEquals("15:00", formatTimeInZone(m2.startMs, Locale.US, west, is24Hour = true) { java.text.SimpleDateFormat("HH:mm", Locale.US) })
    }

    @Test fun calendarMonthFlowRestartsGroupingWhenTimeZoneChanges() = runBlocking {
        val utc = ZoneOffset.UTC
        val west = ZoneOffset.ofHours(-5)
        val month = YearMonth.of(2026, 10)
        val midnightMatch = match("m1", startMs = LocalDate.of(2026, 10, 26).atTime(0, 30).toInstant(utc).toEpochMilli())

        val asks = MutableStateFlow<MonthAsk?>(MonthAsk(setOf("soccer/eng.1"), month, null, utc))
        var requests = 0
        val collected = ArrayList<CalendarMonth?>()
        withTimeout(2_000L) {
            calendarMonthFlow(asks) { ask ->
                requests++
                val day = localDate(midnightMatch.startMs, ask.zone)
                flowOf(CalendarMonth(ask.month, mapOf(day to listOf(midnightMatch)), null, CalendarStatus.Ready))
            }.take(2).collect { cal ->
                collected.add(cal)
                if (collected.size == 1) {
                    // Same zone is a no-op; switching to UTC-5 restarts flatMapLatest in the active collector.
                    asks.value = MonthAsk(setOf("soccer/eng.1"), month, null, utc)
                    asks.value = MonthAsk(setOf("soccer/eng.1"), month, null, west)
                }
            }
        }

        assertEquals(2, requests)
        assertEquals(setOf(LocalDate.of(2026, 10, 26)), collected[0]!!.days.keys)
        assertEquals(setOf(LocalDate.of(2026, 10, 25)), collected[1]!!.days.keys)
    }

    @Test fun leagueViewMergesOnceSortsOnlyActivePaneAndKeepsBoardPriorityAndStableOrder() = runBlocking {
        val league = League(Sport.SOCCER, "eng.1", "Premier League")
        val monthCopy = match("live1", startMs = 2_000, state = MatchState.PRE)
        val boardLive = match("live1", startMs = 2_000, state = MatchState.IN)
        val boardFinished = match("live1", startMs = 2_000, state = MatchState.POST)
        val tieA = match("tieA", startMs = 1_000, state = MatchState.PRE)
        val tieB = match("tieB", startMs = 1_000, state = MatchState.PRE)
        val post1 = match("p1", startMs = 500, state = MatchState.POST)
        val post2 = match("p2", startMs = 800, state = MatchState.POST)
        val tomorrowMatch = match("t1", startMs = 3_000, state = MatchState.PRE)
        val month = CalendarMonth(
            month = YearMonth.of(2026, 10),
            days = mapOf(LocalDate.of(2026, 10, 24) to listOf(monthCopy, tieA, tieB, post1, post2)),
            seasonStart = null,
            status = CalendarStatus.Ready,
        )
        val emptyMonth = CalendarMonth(YearMonth.of(2026, 9), emptyMap(), null, CalendarStatus.Ready)
        val liveBoard = SportsBoard(
            today = mapOf(league.key to listOf(boardLive)),
            tomorrow = mapOf(league.key to listOf(tomorrowMatch)),
        )
        val finishedBoard = SportsBoard(
            today = mapOf(league.key to listOf(boardFinished)),
            tomorrow = mapOf(league.key to listOf(tomorrowMatch)),
        )

        // Table pane with a populated matchday prepares membership & onBoard without sorting fixtures or results.
        val tableView = leagueViewFlow(
            league = league,
            board = flowOf(liveBoard),
            previousMonth = flowOf(emptyMonth),
            currentMonth = flowOf(month),
            nextMonth = flowOf(emptyMonth),
            activePane = { LeaguePane.TABLE },
            dispatcher = Dispatchers.Default,
        ).first()
        assertTrue(tableView.hasMerged)
        assertFalse(tableView.hasSortedFixtures)
        assertFalse(tableView.hasSortedResults)
        assertEquals(setOf(boardLive.key, tieA.key, tieB.key, post1.key, post2.key, tomorrowMatch.key), tableView.matchKeys)
        assertEquals(listOf(boardLive.key, tomorrowMatch.key), tableView.onBoard.map { it.key })

        // Fixtures pane sorts fixtures only, keeps board copy over calendar copy and preserves stable tie order.
        val fixturesView = leagueViewFlow(
            league = league,
            board = flowOf(liveBoard),
            previousMonth = flowOf(emptyMonth),
            currentMonth = flowOf(month),
            nextMonth = flowOf(emptyMonth),
            activePane = { LeaguePane.FIXTURES },
            dispatcher = Dispatchers.Default,
        ).first()
        assertTrue(fixturesView.hasSortedFixtures)
        assertFalse(fixturesView.hasSortedResults)
        assertEquals(listOf(tieA.key, tieB.key, boardLive.key, tomorrowMatch.key), fixturesView.fixtures.map { it.key })
        assertEquals(MatchState.IN, fixturesView.fixtures.first { it.key == boardLive.key }.state)

        // Results pane sorts results only, and live->POST transition preserves key membership.
        val resultsView = leagueViewFlow(
            league = league,
            board = flowOf(finishedBoard),
            previousMonth = flowOf(emptyMonth),
            currentMonth = flowOf(month),
            nextMonth = flowOf(emptyMonth),
            activePane = { LeaguePane.RESULTS },
            dispatcher = Dispatchers.Default,
        ).first()
        assertFalse(resultsView.hasSortedFixtures)
        assertTrue(resultsView.hasSortedResults)
        assertTrue(boardFinished.key in resultsView.matchKeys)
        assertEquals(listOf(boardFinished.key, post2.key, post1.key), resultsView.results.map { it.key })
    }

    @Test fun keyFocusRetainsActiveAndPendingRequestersAndStandingTeamsWithoutCopyingMatchKeys() {
        val focus = KeyFocus()
        val reqA = focus.requester("m1")
        val reqB = focus.requester("m2")
        val reqTeam = focus.requester("team:ars")
        val reqOldTeam = focus.requester("team:old")
        val reqRestore = focus.requester("m3")
        assertEquals(5, focus.requesterCount)

        val groups = listOf(
            StandingsGroup(
                name = "Table",
                rows = listOf(
                    StandingsRow(
                        rank = 1,
                        team = Team("ars", "Arsenal"),
                        played = 10,
                        won = 8,
                        drawn = 1,
                        lost = 1,
                        scored = 22,
                        conceded = 7,
                        difference = "+15",
                        points = 25,
                    ),
                ),
            ),
        )
        val matchKeys = setOf("m1")
        focus.retainWhere(keep = "m3") { key -> key in matchKeys || isStandingTeamKey(key, groups) }
        assertEquals(3, focus.requesterCount)
        assertSame(reqA, focus.requester("m1"))
        assertSame(reqTeam, focus.requester("team:ars"))
        assertSame(reqRestore, focus.requester("m3"))
        assertNotSame(reqB, focus.requester("m2"))
        assertNotSame(reqOldTeam, focus.requester("team:old"))

        // Same key shown simultaneously in Fixtures and My teams: focus moving from left to right
        // keeps focused set even if the new row reports focus before the old row clears it.
        val leftOwner = Any()
        val rightOwner = Any()
        focus.onItemFocusChanged("m1", leftOwner, isFocused = true)
        assertEquals("m1", focus.focused)
        focus.onItemFocusChanged("m1", rightOwner, isFocused = true)
        focus.onItemFocusChanged("m1", leftOwner, isFocused = false)
        assertEquals("m1", focus.focused)
        focus.onItemFocusChanged("m1", rightOwner, isFocused = false)
        assertNull(focus.focused)
    }
}
