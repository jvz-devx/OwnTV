package tv.own.owntv.features.sports

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.sports.CalendarMonth
import tv.own.owntv.core.sports.CalendarStatus
import tv.own.owntv.core.sports.FollowedTeam
import tv.own.owntv.core.sports.SportsBoard
import tv.own.owntv.core.sports.SportsConfig
import tv.own.owntv.core.sports.model.Competitor
import tv.own.owntv.core.sports.model.League
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.core.sports.model.MatchState
import tv.own.owntv.core.sports.model.Sport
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
}
