package tv.own.owntv.features.multiview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.features.live.LiveRailItem

class MultiviewPickerTest {
    private val news = LiveRailItem(LiveKey.Folder(1), title = "News")
    private val sport = LiveRailItem(LiveKey.Folder(2), title = "Sport")
    private val locked = LiveRailItem(LiveKey.Folder(3), title = "Locked", locked = true, sealed = true)
    private val favorites = LiveRailItem(LiveKey.Favorites)
    private val history = LiveRailItem(LiveKey.History)
    private val labels = mapOf(LiveKey.Favorites to "Favorites", LiveKey.History to "Recently watched", news.key to "News", sport.key to "Sport")

    private fun channel(id: Long) = ChannelEntity(id = id, sourceId = 1, name = "Channel $id", streamUrl = "")

    private fun ids(channels: List<ChannelEntity>) = channels.map { it.id }

    @Test
    fun favoritesStandOnTopAndALockedGroupIsLeftOut() {
        val shown = pickerGroups(listOf(history, favorites, news, locked, sport), labels, "")
        assertEquals(listOf(favorites, history, news, sport), shown)
    }

    @Test
    fun namesComeFromTheAppFirstAndOnlyGroupsLoseTheirTags() {
        val tagged = LiveRailItem(LiveKey.Folder(4), title = "Cinema HD")
        val all = LiveRailItem(LiveKey.All, title = "Everything HD")
        val own = mapOf(LiveKey.Favorites to "Favorites", LiveKey.History to "Recently watched")
        assertEquals(
            mapOf(
                LiveKey.Favorites to "Favorites", LiveKey.History to "Recently watched",
                tagged.key to ProviderTags.parse("Cinema HD").name, LiveKey.All to "Everything HD",
            ),
            pickerLabels(listOf(favorites, history, tagged, all), own),
        )
    }

    @Test
    fun searchingLooksAtTheNamesOnScreen() {
        assertEquals(listOf(sport), pickerGroups(listOf(favorites, news, sport), labels, " spo "))
        assertEquals(listOf(history), pickerGroups(listOf(favorites, history, news), labels, "recent"))
    }

    @Test
    fun itOpensOnTheFavoritesWhenThereAreAny() {
        assertEquals(LiveKey.Favorites, openingGroup(listOf(favorites, history, news, sport), hasFavorites = true, channelGroup = 2))
    }

    @Test
    fun withoutFavoritesItOpensOnTheGroupOfTheTile() {
        assertEquals(sport.key, openingGroup(listOf(favorites, history, news, sport), hasFavorites = false, channelGroup = 2))
    }

    @Test
    fun anUnknownGroupFallsBackToTheFirstThatHasChannels() {
        val groups = listOf(favorites, history, news, sport)
        assertEquals(news.key, openingGroup(groups, hasFavorites = false, channelGroup = 99))
        assertEquals(news.key, openingGroup(groups, hasFavorites = false, channelGroup = null))
        assertEquals(LiveKey.Favorites, openingGroup(listOf(favorites, history), hasFavorites = false, channelGroup = null))
        assertNull(openingGroup(emptyList(), hasFavorites = true, channelGroup = null))
    }

    @Test
    fun aGroupShowsItsFavoritesFirstAndKeepsBothOrders() {
        val list = (1L..5L).map(::channel)
        assertEquals(listOf(2L, 4L, 1L, 3L, 5L), ids(favoritesFirst(list, setOf(4, 2), news.key)))
        assertEquals(ids(list), ids(favoritesFirst(list, setOf(99), news.key)))
    }

    @Test
    fun favoritesAndHistoryKeepTheirOwnOrder() {
        val list = listOf(channel(3), channel(1), channel(2))
        assertEquals(listOf(3L, 1L, 2L), ids(favoritesFirst(list, setOf(1, 2), LiveKey.Favorites)))
        assertEquals(listOf(3L, 1L, 2L), ids(favoritesFirst(list, setOf(2), LiveKey.History)))
    }

    @Test
    fun nearRowsStaysBoundedAroundViewport() {
        assertEquals(IntRange.EMPTY, pickerRowsNear(0, 0))
        assertEquals(0..59, pickerRowsNear(0, 2_000))
        assertEquals(0..59, pickerRowsNear(29, 2_000))
        assertEquals(0..89, pickerRowsNear(30, 2_000))
        assertEquals(60..149, pickerRowsNear(100, 2_000))
        assertEquals(1_950..1_999, pickerRowsNear(1_995, 2_000))
        assertEquals(0..14, pickerRowsNear(5, 15))
    }

    @Test
    fun ownNamesResolveOnlyUnnamedBuiltIns() {
        val catchup = LiveRailItem(LiveKey.Catchup)
        val all = LiveRailItem(LiveKey.All)
        val own = pickerOwnNames(
            rail = listOf(favorites, history, catchup, all, news, sport),
            favorites = "Favorites",
            history = "Recently watched",
            catchup = "Catch-up",
            all = "All channels",
        )
        assertEquals(
            mapOf(
                LiveKey.Favorites to "Favorites",
                LiveKey.History to "Recently watched",
                LiveKey.Catchup to "Catch-up",
                LiveKey.All to "All channels",
            ),
            own,
        )
    }
}
