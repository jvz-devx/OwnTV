package tv.own.owntv.features.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.HomeConfig
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.live.LiveRailItem

class HomeOrderTest {

    @Test
    fun favouritesOpenHomeAndTrendingComesAfterFilmsAndSeries() {
        val rows = homeRowOrder(HomeConfig(hidden = emptySet()))
        assertEquals(HomeRow.FAVORITE_CHANNELS, rows.first())
        assertEquals(HomeRow.HERO, rows[1])
        assertEquals(rows.indexOf(HomeRow.FAVORITE_SERIES) + 1, rows.indexOf(HomeRow.TRENDING))
        assertEquals(HomeRow.entries.toSet(), rows.toSet())
        assertEquals(HomeRow.entries.size, rows.size)
    }

    @Test
    fun hiddenRowsAreLeftOut() {
        val rows = homeRowOrder(HomeConfig(hidden = setOf(HomeRow.TRENDING, HomeRow.HERO)))
        assertTrue(HomeRow.TRENDING !in rows && HomeRow.HERO !in rows)
    }

    @Test
    fun anOrderTheUserMadeIsKept() {
        val rows = homeRowOrder(HomeConfig(order = listOf(HomeRow.HERO, HomeRow.FAVORITE_MOVIES, HomeRow.FAVORITE_CHANNELS), hidden = emptySet()))
        assertEquals(listOf(HomeRow.HERO, HomeRow.FAVORITE_MOVIES, HomeRow.FAVORITE_CHANNELS, HomeRow.TRENDING), rows)
    }

    @Test
    fun trendingNeverOpensHome() {
        val rows = homeRowOrder(HomeConfig(order = listOf(HomeRow.TMDB_NEW, HomeRow.HERO), hidden = emptySet()))
        assertEquals(listOf(HomeRow.TMDB_NEW, HomeRow.TRENDING, HomeRow.HERO), rows)
    }

    private fun group(id: Long, section: GroupSection?, sealed: Boolean = false) =
        LiveRailItem(LiveKey.Folder(id), title = "Group $id", sealed = sealed, section = section)

    @Test
    fun theGroupOfTheUsersLanguageComesFirst() {
        val rail = listOf(
            LiveRailItem(LiveKey.All),
            group(1, GroupSection.Favourites),
            group(2, GroupSection.Language("nl"), sealed = true),
            group(3, GroupSection.Language("nl")),
        )
        assertEquals(LiveKey.Folder(3), homeGroup(rail)?.key)
        assertEquals(LiveKey.Folder(1), homeGroup(rail.dropLast(1))?.key)
        assertNull(homeGroup(listOf(LiveRailItem(LiveKey.All), group(4, GroupSection.General))))
    }

    @Test
    fun channelsWithAProgrammeGoFirst() {
        assertEquals(listOf(2, 4, 6), pickOnNow((1..6).toList(), 3) { it % 2 == 0 })
        assertEquals(listOf(2, 1, 3), pickOnNow(listOf(1, 2, 3), 3) { it == 2 })
    }

    private fun kept(shown: List<Long>, fresh: List<Long>, removed: Set<Long>) = keepRemoved(shown, fresh, removed) { it }

    @Test
    fun aRemovedFavouriteKeepsItsPlace() {
        assertEquals(listOf(1L, 2L, 3L), kept(listOf(1, 2, 3), listOf(1, 3), setOf(2)))
        assertEquals(listOf(1L, 2L, 3L), kept(listOf(1, 2, 3), listOf(3), setOf(1, 2)))
        assertEquals(listOf(1L), kept(listOf(1), emptyList(), setOf(1)))
    }

    @Test
    fun aFavouriteThatWentElsewhereIsNotKept() {
        assertEquals(listOf(3L), kept(listOf(1, 2, 3), listOf(3), emptySet()))
        assertEquals(listOf(4L, 1L), kept(listOf(1, 2), listOf(4, 1), setOf(1)))
    }

    @Test
    fun whatIsOnNow() {
        val live = XtEpgEntry(title = "News", description = null, startMs = 100, stopMs = 200)
        assertEquals(OnNow("News", 100, 200), onNow(null, live, 150))
        assertNull(onNow(emptyList(), live, 200))
        assertEquals(0.5f, OnNow("News", 100, 200).progress(150), 0.001f)
        assertEquals(1f, OnNow("News", 100, 200).progress(900), 0.001f)
    }
}
