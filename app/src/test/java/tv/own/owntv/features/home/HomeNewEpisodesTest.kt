package tv.own.owntv.features.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.model.HomeConfig
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.features.episodes.SeriesNews
import tv.own.owntv.features.episodes.ShownNews

class HomeNewEpisodesTest {

    private fun series(id: Long) = SeriesEntity(id = id, sourceId = 1, name = "Series $id")
    private fun news(id: Long, count: Int = 1) = SeriesNews(series(id), count, season = 1, number = 9, episodeId = id * 100)

    /** Something in Keep watching. A film or episode there needs parts of Android that a test has not. */
    private fun kept(id: Long) = HeroItem.LiveHero(ChannelEntity(id = id, sourceId = 1, name = "Channel $id", streamUrl = ""), watchedAt = 1)

    private fun sections(state: HomeUiState) = homeSections(state, emptyList(), null, emptyList(), emptySet())
    private fun state(vararg news: SeriesNews, rowOn: Boolean = true, config: HomeConfig = HomeConfig()) =
        HomeUiState(news = ShownNews(1, news.toList(), rowOn), config = config, isLoading = false)

    @Test
    fun theRowIsOnlyThereWithSomethingInIt() {
        assertTrue(sections(state()).none { it is HomeSection.NewEpisodes })
        assertTrue(sections(HomeUiState(isLoading = false)).none { it is HomeSection.NewEpisodes })
        assertTrue(sections(state(news(1), rowOn = false)).none { it is HomeSection.NewEpisodes })
        assertEquals(listOf("2", "1"), sections(state(news(2), news(1))).filterIsInstance<HomeSection.NewEpisodes>().single().keys)
        assertEquals(20, sections(state(*(1L..50L).map { news(it) }.toTypedArray())).filterIsInstance<HomeSection.NewEpisodes>().single().items.size)
    }

    @Test
    fun itStandsUnderKeepWatchingWhereverThatIs() {
        val shown = state(news(1)).copy(heroItems = listOf(kept(5)))
        val ids = sections(shown).map { it.id }
        assertEquals(ids.indexOf(HomeRow.HERO.name) + 1, ids.indexOf("NEW_EPISODES"))

        val order = listOf(HomeRow.FAVORITE_SERIES, HomeRow.HERO) + HomeConfig().order.filter { it != HomeRow.FAVORITE_SERIES && it != HomeRow.HERO }
        val moved = sections(shown.copy(config = HomeConfig(order = order), favoriteSeries = listOf(series(8)))).map { it.id }
        assertEquals(listOf(HomeRow.FAVORITE_SERIES.name, HomeRow.HERO.name, "NEW_EPISODES"), moved.take(3))

        // Keep watching is switched off, and the row stays where it was.
        val hidden = sections(shown.copy(config = HomeConfig(order = order, hidden = setOf(HomeRow.HERO)), favoriteSeries = listOf(series(8)))).map { it.id }
        assertEquals(listOf(HomeRow.FAVORITE_SERIES.name, "NEW_EPISODES"), hidden.take(2))
    }

    /** An item of Keep watching: the episode to start next, or null when it is a film or was begun already. */
    private data class Item(val name: String, val next: Long?)

    @Test
    fun anEpisodeIsNotShownTwice() {
        val items = listOf(Item("the new one", 100), Item("begun", null), Item("a series without news", 250))
        assertEquals(items.drop(1), besideNews(items, setOf(100, 300)) { it.next })
        assertEquals(items, besideNews(items, emptySet()) { it.next })
    }

    @Test
    fun theRowOfFavouritesKnowsWhatIsNew() {
        val shown = state(news(1, count = 3), rowOn = false).copy(favoriteSeries = listOf(series(1), series(2)))
        assertEquals(mapOf(1L to 3), sections(shown).filterIsInstance<HomeSection.Series>().single().fresh)
    }
}
