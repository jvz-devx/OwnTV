package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel

/** Which list a section opens on for someone with no category to go back to. */
class GroupLandingTest {

    private val favourite = LiveRailItem(LiveKey.Folder(1), title = "NL | Sport", section = GroupSection.Favourites)
    private val dutch = LiveRailItem(LiveKey.Folder(2), title = "NL | Nederland", section = GroupSection.Language("nl"))
    private val english = LiveRailItem(LiveKey.Folder(3), title = "UK | News", section = GroupSection.Language("en"))
    private val other = LiveRailItem(LiveKey.Folder(4), title = "AR | Sport", section = GroupSection.OtherLanguage("ar"))

    private fun rail(vararg groups: LiveRailItem) = LiveViewModel.defaultRail + groups

    @Test
    fun `favourites open first once there are any`() {
        assertEquals(LiveKey.Favorites, preferredLanding(rail(favourite, dutch, other), hasFavourites = true))
        assertEquals(favourite.key, preferredLanding(rail(favourite, dutch, other), hasFavourites = false))
    }

    @Test
    fun `without favourites it is the first group in the first language`() {
        assertEquals(dutch.key, preferredLanding(rail(dutch, english, other), hasFavourites = false))
    }

    @Test
    fun `a locked group is skipped`() {
        val locked = dutch.copy(locked = true, sealed = true)
        assertEquals(english.key, preferredLanding(rail(locked, english, other), hasFavourites = false))
    }

    @Test
    fun `nothing chosen leaves the section where it was`() {
        assertNull(preferredLanding(rail(other), hasFavourites = false))
        assertNull(preferredLanding(rail(), hasFavourites = false))
    }
}
