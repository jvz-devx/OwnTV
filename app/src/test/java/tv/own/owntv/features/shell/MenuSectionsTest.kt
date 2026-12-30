package tv.own.owntv.features.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class MenuSectionsTest {

    @Test
    fun `everything shows by default`() = assertEquals(MainSection.allBrowse, menuSections(emptySet()))

    @Test
    fun `watch back only with channels that can go back`() {
        assertEquals(false, MainSection.WATCH_BACK in menuSections(emptySet()))
        assertEquals(MainSection.allBrowse + MainSection.WATCH_BACK, menuSections(emptySet(), watchBack = true))
    }

    @Test
    fun `sports can be hidden`() = assertEquals(MainSection.allBrowse - MainSection.SPORTS, menuSections(setOf("SPORTS")))

    @Test
    fun `what an older version hid is shown again`() {
        assertEquals(MainSection.allBrowse, menuSections(setOf("MOVIES", "EPG", "SOMETHING_ELSE")))
        assertEquals(MainSection.allBrowse - MainSection.SPORTS, menuSections(setOf("MOVIES", "SPORTS")))
    }
}
