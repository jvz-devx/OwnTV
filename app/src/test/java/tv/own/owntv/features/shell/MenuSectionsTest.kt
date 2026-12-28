package tv.own.owntv.features.shell

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.nav.MainSection

class MenuSectionsTest {

    @Test
    fun `everything shows by default`() = assertEquals(MainSection.allBrowse, menuSections(emptySet()))

    @Test
    fun `sports can be hidden`() = assertEquals(MainSection.allBrowse - MainSection.SPORTS, menuSections(setOf("SPORTS")))

    @Test
    fun `what an older version hid is shown again`() {
        assertEquals(MainSection.allBrowse, menuSections(setOf("MOVIES", "EPG", "SOMETHING_ELSE")))
        assertEquals(MainSection.allBrowse - MainSection.SPORTS, menuSections(setOf("MOVIES", "SPORTS")))
    }
}
