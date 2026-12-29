package tv.own.owntv.features.episodes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeNewsTest {

    private var ids = 0L

    /** Episodes [numbers] of [season]. [remote] and [title] name them for the provider, or null when it does not. */
    private fun season(
        season: Int,
        numbers: IntRange,
        touched: Set<Int> = emptySet(),
        remote: ((Int) -> String?) = { null },
        title: ((Int) -> String) = { "Episode $it" },
    ) = numbers.map { ListedEpisode(++ids, episodeMark("The Harbor", season, it, remote(it), title(it)), it in touched) }

    private fun knowing(episodes: List<ListedEpisode>) = lookedAt(null, episodes)
    private fun newsOf(before: List<ListedEpisode>, now: List<ListedEpisode>) = readEpisodes(knowing(before), now).news

    @Test
    fun theFirstTimeNothingIsNew() {
        val reading = readEpisodes(null, season(1, 1..8))
        assertNull(reading.news)
        assertEquals(8, reading.known.present.size)
    }

    @Test
    fun anEpisodeThatCameIsNew() {
        assertNull(newsOf(season(1, 1..8), season(1, 1..8)))
        assertEquals(EpisodeNews(1, 1, 9), newsOf(season(1, 1..8), season(1, 1..9)))
        assertEquals(EpisodeNews(3, 1, 9), newsOf(season(1, 1..8), season(1, 1..11)))
        assertEquals(EpisodeNews(4, 1, 9), newsOf(season(1, 1..8), season(1, 1..10) + season(2, 1..2)))
        assertEquals(EpisodeNews(1, 2, 1), newsOf(season(1, 1..8), season(1, 1..8) + season(2, 1..1)))
    }

    @Test
    fun theOrderOfTheListDoesNotMatter() {
        assertEquals(EpisodeNews(2, 1, 9), newsOf(season(1, 1..8).reversed(), season(1, 1..10).reversed()))
    }

    @Test
    fun whatTheUserWatchedIsNotNew() {
        val before = season(1, 1..8)
        assertEquals(EpisodeNews(1, 1, 10), newsOf(before, season(1, 1..10, touched = setOf(9))))
        assertNull(newsOf(before, season(1, 1..9, touched = setOf(9))))
        // An episode they went past is not new either.
        assertNull(newsOf(before, season(1, 1..10, touched = setOf(10))))
        assertEquals(EpisodeNews(1, 1, 9), newsOf(before, season(1, 1..9, touched = setOf(3))))
    }

    @Test
    fun whatWasPassedStaysKnownWithoutItsHistory() {
        val reading = readEpisodes(knowing(season(1, 1..8)), season(1, 1..10, touched = setOf(9)))
        assertEquals(EpisodeNews(1, 1, 10), readEpisodes(reading.known, season(1, 1..10)).news)
    }

    @Test
    fun newsStaysUntilTheUserLooks() {
        val first = readEpisodes(knowing(season(1, 1..8)), season(1, 1..9))
        val second = readEpisodes(first.known, season(1, 1..10))
        assertEquals(EpisodeNews(2, 1, 9), second.news)
        val looked = lookedAt(second.known, season(1, 1..10))
        assertNull(readEpisodes(looked, season(1, 1..10)).news)
        assertEquals(EpisodeNews(1, 1, 11), readEpisodes(looked, season(1, 1..11)).news)
    }

    @Test
    fun anOlderEpisodeThatIsFilledInIsNotNewAfterWatchingFurther() {
        val before = season(1, 1..3) + season(1, 5..8)
        assertNull(newsOf(before, season(1, 1..8, touched = setOf(6))))
    }

    @Test
    fun theSameEpisodesUnderOtherIdsAreNotNew() {
        assertNull(newsOf(season(1, 1..8, remote = { "a$it" }), season(1, 1..8, remote = { "b$it" })))
        assertEquals(EpisodeNews(1, 1, 9), newsOf(season(1, 1..8, remote = { "a$it" }), season(1, 1..9, remote = { "b$it" })))
    }

    @Test
    fun otherNumbersWithTheSameIdsAreNotNew() {
        val before = season(1, 1..8, remote = { "a$it" })
        assertNull(newsOf(before, season(1, 101..108, remote = { "a${it - 100}" })))
        assertEquals(EpisodeNews(1, 1, 109), newsOf(before, season(1, 101..109, remote = { "a${it - 100}" })))
    }

    @Test
    fun otherNumbersWithTheSameTitlesAreNotNew() {
        val names = listOf("The Lighthouse", "Low Water", "The Letter", "Storm Warning", "Fog on the Pier", "The Auction", "A Long Night")
        val before = season(1, 1..3, title = { names[it - 1] }) + season(2, 1..3, title = { names[it + 2] })
        assertNull(newsOf(before, season(1, 1..6, title = { names[it - 1] })))
        assertEquals(EpisodeNews(1, 1, 7), newsOf(before, season(1, 1..7, title = { names[it - 1] })))
    }

    @Test
    fun numbersThatGoOnThroughTheSeasonsAreNotNew() {
        // Nothing but the numbers, and the second season is counted on from the first.
        val before = season(1, 1..10) + season(2, 1..10)
        assertNull(newsOf(before, season(1, 1..20)))
        assertEquals(EpisodeNews(1, 1, 21), newsOf(before, season(1, 1..21)))
        assertNull(newsOf(before, season(1, 1..10) + season(2, 11..20)))
        // The first season is put into the second.
        assertNull(newsOf(before, season(2, 1..20)))
    }

    @Test
    fun aListMadeAgainStartsAgain() {
        val reading = readEpisodes(knowing(season(1, 1..8)), season(2024, 1..30))
        assertNull(reading.news)
        assertEquals(EpisodeNews(1, 2024, 31), readEpisodes(reading.known, season(2024, 1..31)).news)
    }

    @Test
    fun aDailyShowThatDropsItsOldestStillHasNews() {
        assertEquals(EpisodeNews(1, 1, 109), newsOf(season(1, 100..108), season(1, 101..109)))
        assertEquals(EpisodeNews(2, 1, 109), newsOf(season(1, 100..108), season(1, 104..110)))
        // A whole old season goes and one episode comes.
        assertEquals(EpisodeNews(1, 3, 1), newsOf(season(1, 1..10) + season(2, 1..10), season(2, 1..10) + season(3, 1..1)))
    }

    @Test
    fun anEpisodeTakenAwayAndPutBackIsNotNew() {
        val all = season(1, 1..8)
        // While the user did not look, and when they looked at the list without it.
        assertNull(readEpisodes(readEpisodes(knowing(all), season(1, 1..6)).known, all).news)
        val looked = lookedAt(knowing(all), season(1, 1..6))
        assertEquals(listOf(7, 8), looked.gone.map { it.number })
        assertNull(readEpisodes(looked, all).news)
        assertEquals(EpisodeNews(1, 1, 9), readEpisodes(looked, season(1, 1..9)).news)
    }

    @Test
    fun anOldNumberIsFreeForARealEpisode() {
        // Counted on from the first season, and later the second season really comes.
        val looked = lookedAt(knowing(season(1, 1..5) + season(2, 1..5)), season(1, 1..10))
        assertTrue(looked.gone.isEmpty())
        assertEquals(EpisodeNews(1, 2, 1), readEpisodes(looked, season(1, 1..10) + season(2, 1..1)).news)
    }

    @Test
    fun anotherQualityOfAnEpisodeIsNotNew() {
        fun title(number: Int) = listOf("The Lighthouse", "Low Water", "The Letter", "The Letter 4K", "The Letter [HEVC]")[number - 1]
        assertNull(newsOf(season(1, 1..3, title = ::title), season(1, 1..5, title = ::title)))
        // The number in the name says which one it is.
        val before = season(1, 1..3, title = { "The Harbor S01E0$it" })
        assertNull(newsOf(before, before + season(1, 4..6, title = { "The Harbor S01E0${it - 3} FHD" })))
        // The same number twice.
        assertNull(newsOf(season(1, 1..3), season(1, 1..3) + season(1, 3..3, title = { "Episode 3 4K" })))
    }

    @Test
    fun aNewEpisodeInTwoQualitiesCountsOnce() {
        assertEquals(EpisodeNews(1, 1, 4), newsOf(season(1, 1..3), season(1, 1..4) + season(1, 4..4)))
        val twice = season(1, 4..5, title = { if (it == 4) "Storm Warning" else "Storm Warning UHD" })
        assertEquals(EpisodeNews(1, 1, 4), newsOf(season(1, 1..3), season(1, 1..3) + twice))
    }

    @Test
    fun watchingOneQualityIsWatchingTheEpisode() {
        val now = season(1, 1..4) + season(1, 4..4, touched = setOf(4))
        assertNull(newsOf(season(1, 1..3), now))
    }

    @Test
    fun aTitleEveryEpisodeHasSaysNothing() {
        val before = season(1, 1..8, title = { "Talk of the town" })
        assertEquals(1, newsOf(before, season(1, 1..9, title = { "Talk of the town" }))?.count)
        // Three came, and it is not one episode in three qualities.
        assertEquals(EpisodeNews(3, 1, 9), newsOf(before, season(1, 1..11, title = { "Talk of the town" })))
        // Nor does it hide that the second season is counted on from the first.
        val seasons = before + season(2, 1..8, title = { "Talk of the town" })
        assertNull(newsOf(seasons, season(1, 1..16, title = { "Talk of the town" })))
    }

    @Test
    fun theNameOfTheShowInEveryEpisodeHidesNothing() {
        fun listed(numbers: IntRange) = numbers.map {
            ListedEpisode(++ids, episodeMark("The Harbor (2024)", 1, it, null, "NL - The Harbor (2024) - S01E%02d".format(it)))
        }
        assertEquals(EpisodeNews(1, 1, 2), newsOf(listed(1..1), listed(1..2)))
        assertEquals(EpisodeNews(3, 1, 9), newsOf(listed(1..8), listed(1..11)))
    }

    @Test
    fun specialsAreNoNews() {
        val before = season(1, 1..8)
        assertNull(newsOf(before, before + season(0, 1..3)))
        assertEquals(EpisodeNews(1, 1, 9), newsOf(before, season(1, 1..9, touched = setOf(8)) + season(0, 1..3, touched = setOf(2))))
        // Unless there is nothing else.
        assertEquals(EpisodeNews(1, 0, 4), newsOf(season(0, 1..3), season(0, 1..4)))
    }

    @Test
    fun removingAnEpisodeIsNoNews() {
        assertNull(newsOf(season(1, 1..8), season(1, 1..5) + season(1, 7..8)))
        assertNull(newsOf(season(1, 1..8), season(1, 1..7)))
    }
}
