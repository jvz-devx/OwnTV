package tv.own.owntv.features.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import tv.own.owntv.core.model.HomeConfig
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.model.mergeOrder
import tv.own.owntv.features.home.homeRowOrder

class HomeSettingsRowsTest {

    @Test
    fun theRowsStandAsHomeShowsThem() {
        val config = HomeConfig()
        assertEquals(homeRowOrder(config), homeSettingsRows(config).filterNot { it in config.hidden })
        assertEquals(HomeRow.entries.toSet(), homeSettingsRows(config).toSet())
    }

    @Test
    fun theFirstMoveStartsFromWhatIsOnTheScreen() {
        val before = homeSettingsRows(HomeConfig())
        val after = homeSettingsRows(moveHomeRow(HomeConfig(), HomeRow.HERO, up = true))
        assertEquals(listOf(HomeRow.HERO, HomeRow.FAVORITE_CHANNELS), after.take(2))
        assertEquals(before.drop(2), after.drop(2))
    }

    @Test
    fun aMoveSurvivesBeingStored() {
        val moved = moveHomeRow(HomeConfig(), HomeRow.CONTINUE_SERIES, up = true)
        assertEquals(moved.order, mergeOrder(moved.order))
        assertEquals(homeSettingsRows(moved), homeSettingsRows(moved.copy(order = mergeOrder(moved.order))))
    }

    @Test
    fun aRowPassesTrendingInOneStep() {
        val moved = homeSettingsRows(moveHomeRow(HomeConfig(), HomeRow.FAVORITE_SERIES, up = false))
        assertEquals(listOf(HomeRow.TRENDING, HomeRow.TMDB_POPULAR, HomeRow.FAVORITE_SERIES), moved.subList(7, 10))
    }

    @Test
    fun theEndsAndTrendingStayPut() {
        val config = HomeConfig()
        assertSame(config, moveHomeRow(config, HomeRow.FAVORITE_CHANNELS, up = true))
        assertSame(config, moveHomeRow(config, HomeRow.TMDB_NEW, up = false))
        assertSame(config, moveHomeRow(config, HomeRow.TRENDING, up = true))
    }
}
