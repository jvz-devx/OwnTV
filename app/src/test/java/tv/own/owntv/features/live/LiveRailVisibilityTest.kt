package tv.own.owntv.features.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import tv.own.owntv.core.live.LiveBuiltIns
import tv.own.owntv.core.live.LiveKey

class LiveRailVisibilityTest {

    private fun keys(showAll: Boolean = true, showCatchup: Boolean = true) = LiveViewModel.builtInLists(LiveBuiltIns(showAll, showCatchup)).map { it.key }

    @Test
    fun `the app's own lists, without one for what can go back`() {
        assertSame(LiveViewModel.defaultRail, LiveViewModel.builtInLists())
        assertEquals(listOf(LiveKey.Favorites, LiveKey.History, LiveKey.All), keys())
        // Switched on or off in an older version: that list is gone either way.
        assertEquals(keys(), keys(showCatchup = false))
    }

    @Test
    fun `showAll false drops All only`() = assertEquals(listOf(LiveKey.Favorites, LiveKey.History), keys(showAll = false))

    @Test
    fun `fallbackKey follows the rail as shown`() {
        val open = LiveRailItem(LiveKey.Folder(2), title = "B")
        assertEquals(LiveKey.All, LiveViewModel.fallbackKey(LiveViewModel.builtInLists() + open))
        assertEquals(LiveKey.Folder(2), LiveViewModel.fallbackKey(LiveViewModel.builtInLists(LiveBuiltIns(showAll = false)) + open))
    }
}
