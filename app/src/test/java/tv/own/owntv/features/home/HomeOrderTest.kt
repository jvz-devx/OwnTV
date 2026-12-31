package tv.own.owntv.features.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.HomeConfig
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.live.LiveRailItem

class HomeOrderTest {

    @Test
    fun zappingDoesNotPushTheFilmOutOfKeepWatching() {
        val channel = { it: String -> it.startsWith("ch") }
        assertEquals(listOf("ch1", "film", "series"), keepWatching(listOf("ch1", "ch2", "ch3", "film", "ch4", "series"), channel))
        assertEquals(listOf("film", "ch1"), keepWatching(listOf("film", "ch1", "ch2"), channel))
        assertEquals(listOf("film"), keepWatching(listOf("film"), channel))
    }

    @Test
    fun keepWatchingOpensHomeAndTrendingComesAfterFilmsAndSeries() {
        val rows = homeRowOrder(HomeConfig(hidden = emptySet()))
        assertEquals(HomeRow.HERO, rows.first())
        assertEquals(HomeRow.FAVORITE_CHANNELS, rows[1])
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
    fun theFirstFavouriteGroupComesBeforeTheUsersLanguage() {
        val rail = listOf(
            LiveRailItem(LiveKey.All),
            group(5, GroupSection.Favourites, sealed = true),
            group(9, GroupSection.Favourites),
            group(1, GroupSection.Favourites),
            group(3, GroupSection.Language("nl")),
        )
        assertEquals(LiveKey.Folder(9), homeGroup(rail)?.key)
    }

    @Test
    fun withoutAFavouriteGroupTheUsersLanguageIsShown() {
        val rail = listOf(
            LiveRailItem(LiveKey.All),
            group(2, GroupSection.Language("nl"), sealed = true),
            group(3, GroupSection.Language("nl")),
            group(4, GroupSection.Language("en")),
        )
        assertEquals(LiveKey.Folder(3), homeGroup(rail)?.key)
        assertNull(homeGroup(listOf(LiveRailItem(LiveKey.All), group(4, GroupSection.General), group(5, GroupSection.OtherLanguage("ar")))))
    }

    @Test
    fun aCategoryOfTheirOwnCountsWhenItIsAFavourite() {
        val own = LiveKey.Custom("mine")
        fun rail(section: GroupSection) = listOf(LiveRailItem(own, title = "Mine", section = section), group(3, GroupSection.Language("nl")))
        assertEquals(own, homeGroup(rail(GroupSection.Favourites))?.key)
        assertEquals(LiveKey.Folder(3), homeGroup(rail(GroupSection.Own))?.key)
    }

    @Test
    fun channelsWithAProgrammeGoFirst() {
        assertEquals(listOf(2, 4, 6, 1, 3, 5), onNowFirst((1..6).toList()) { it % 2 == 0 })
    }

    @Test
    fun channelsOfTheRowAboveAreNotShownAgain() {
        val group = (1L..9L).toList()
        assertEquals(listOf(2L, 4L, 5L), besideFavourites(group, setOf(1, 3), 3) { it })
        assertEquals(emptyList<Long>(), besideFavourites(group, group.toSet(), 3) { it })
    }

    private fun channel(id: Long) = ChannelEntity(id = id, sourceId = 1, remoteId = "$id", name = "Channel $id", streamUrl = "http://example.invalid/$id")

    private fun firstRow(favourites: List<Long>, group: List<Long>): List<HomeSection> {
        val channels = group.map(::channel)
        return homeSections(
            HomeUiState(isLoading = false), favourites.map(::channel), HomeGroupChannels(LiveKey.Folder(1), channels, channels), emptyList(), emptySet(),
        )
    }

    @Test
    fun theGroupRowGoesWhenEveryChannelIsAFavourite() {
        val shown = firstRow(favourites = listOf(1, 2), group = listOf(1, 2, 3)).filterIsInstance<HomeSection.Group>().single()
        assertEquals(listOf(3L), shown.channels.map { it.id })
        assertEquals(listOf(1L, 2L, 3L), shown.shown.all.map { it.id })
        assertTrue(firstRow(favourites = listOf(1, 2), group = listOf(1, 2)).none { it is HomeSection.Group })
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

    private val films = listOf("a", "b", "c")
    private fun toContinue(rows: List<HomeRow>, kept: Set<String>) = beyondKeepWatching(rows, HomeRow.CONTINUE_MOVIES, films, kept) { it }

    @Test
    fun whatKeepWatchingShowsAboveIsNotShownAgain() {
        val rows = listOf(HomeRow.HERO, HomeRow.FAVORITE_CHANNELS, HomeRow.CONTINUE_MOVIES)
        assertEquals(listOf("b"), toContinue(rows, setOf("a", "c")))
        assertEquals(emptyList<String>(), toContinue(rows, films.toSet()))
        assertEquals(films, toContinue(rows, emptySet()))
    }

    @Test
    fun aRowAboveKeepWatchingOrWithoutItStaysWhole() {
        assertEquals(films, toContinue(listOf(HomeRow.CONTINUE_MOVIES, HomeRow.HERO), films.toSet()))
        assertEquals(films, toContinue(listOf(HomeRow.CONTINUE_MOVIES), films.toSet()))
    }

    @Test
    fun favouritesStandInTheOrderOfTheFavouritesList() {
        assertEquals(listOf(3L, 1L, 2L), inOrderOf(listOf(1L, 2L, 3L), listOf(3, 9, 1, 2)) { it })
        assertEquals(listOf(3L, 1L, 2L), inOrderOf(listOf(1L, 2L, 3L), listOf(3)) { it })
    }

    @Test
    fun aLockedFolderLeavesTheChannelsOfAGroup() {
        val locked = channel(1).copy(categoryId = 7)
        val shown = HomeGroupChannels(LiveKey.Custom("mine"), listOf(channel(2), locked), listOf(locked, channel(2)))
        val left = shown.without(setOf(7))
        assertEquals(listOf(2L), left.channels.map { it.id })
        assertEquals(listOf(2L), left.all.map { it.id })
        assertEquals(shown, shown.without(setOf(8)))
    }

    @Test
    fun unchangedHomeSectionsKeepTheirPreviousInstance() {
        val fav = HomeSection.Channels(HomeRow.FAVORITE_CHANNELS, listOf(channel(1), channel(2)), withProgramme = true)
        val recentOld = HomeSection.Channels(HomeRow.RECENT_CHANNELS, listOf(channel(3)), withProgramme = true)
        val favNew = HomeSection.Channels(HomeRow.FAVORITE_CHANNELS, listOf(channel(1), channel(2)), withProgramme = true)
        val recentNew = HomeSection.Channels(HomeRow.RECENT_CHANNELS, listOf(channel(3), channel(4)), withProgramme = true)
        val kept = reuseEqualSections(listOf(fav, recentOld), listOf(favNew, recentNew))
        assertTrue(kept[0] === fav)
        assertTrue(kept[1] === recentNew)
    }

    @Test
    fun onlyLiveAndClockSectionsNeedChannelFacts() {
        val ch = channel(1)
        val group = HomeGroupChannels(LiveKey.All, listOf(ch), listOf(ch))
        assertTrue(HomeSection.Channels(HomeRow.FAVORITE_CHANNELS, listOf(ch), withProgramme = true).usesFacts)
        assertTrue(HomeSection.Group(group, listOf(ch)).usesFacts)
        assertTrue(HomeSection.KeepWatching(emptyList()).usesFacts)
        assertTrue(HomeSection.Sports(emptyList()).usesFacts)

        assertFalse(HomeSection.Welcome().usesFacts)
        assertFalse(HomeSection.NewEpisodes(emptyList()).usesFacts)
        assertFalse(HomeSection.Continue(HomeRow.CONTINUE_MOVIES, emptyList()).usesFacts)
        assertFalse(HomeSection.Movies(emptyList()).usesFacts)
        assertFalse(HomeSection.Series(emptyList(), emptyMap()).usesFacts)
        assertFalse(HomeSection.Titles(HomeRow.TRENDING, emptyList()).usesFacts)
    }
}
