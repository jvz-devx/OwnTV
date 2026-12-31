package tv.own.owntv.features.shell.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import tv.own.owntv.core.settings.SettingsPinLock
import tv.own.owntv.features.look.LOOK_SEARCH_NAMES
import tv.own.owntv.features.look.LookOption
import tv.own.owntv.features.look.labelRes
import tv.own.owntv.features.settings.lock.opensAtOnce
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.look.LookMovement
import tv.own.owntv.ui.look.LookPattern

class SettingsUiTest {

    @Test
    fun `back goes from a page to its row, to the column, to the menu`() {
        val ui = SettingsUi()
        ui.openGroup(SettingsGroup.APPEARANCE)
        assertEquals(SettingsFocus.Rows, ui.focus)
        ui.open(SettingsTab.WEATHER)
        ui.closeTab()
        assertEquals(SettingsTab.ROOT, ui.tab)
        assertEquals("tab_WEATHER", (ui.focus as SettingsFocus.Row).key)
        ui.backFromRows()
        assertEquals(SettingsFocus.Column, ui.focus)
        assertFalse("nothing left here: the menu", ui.backFromColumn())
    }

    @Test
    fun `the first visit comes bit by bit, and what the focus goes to is always there`() {
        assertTrue(SettingsUi().columnInTurns)
        assertTrue(SettingsUi().quickInTurns)

        SettingsGroup.entries.forEach { group ->
            val back = SettingsUi.at(SettingsUi(group).placeOf("a_row"))
            assertEquals("$group", group.ordinal < 4, back.columnInTurns)
            assertFalse("$group", back.quickInTurns)
        }

        val page = SettingsUi(tab = SettingsTab.LANGUAGE)
        assertFalse("the page is there again after another language was chosen", page.columnInTurns)

        val pin = SettingsUi()
        pin.openVideoRow(SettingsGroup.PICTURE, "vp_zoom", fromPin = true)
        pin.backFromRows()
        assertFalse("back on the pin", pin.quickInTurns)

        val tab = SettingsUi()
        tab.open(SettingsTab.HOME)
        tab.closeTab()
        assertFalse("back from a page", tab.quickInTurns)

        val search = SettingsUi()
        search.typing = true
        search.type("d")
        search.type("")
        assertFalse("the last letter was deleted", search.quickInTurns)
        search.typing = false
        search.type("d")
        search.backFromColumn()
        assertFalse("the search was cleared with Back", search.quickInTurns)
    }

    @Test
    fun `a page opened from a pin on Quick returns to the pin`() {
        val ui = SettingsUi()
        ui.open(SettingsTab.HOME)
        ui.closeTab()
        assertEquals(SettingsGroup.QUICK, ui.group)
        assertEquals("tab_HOME", (ui.focus as SettingsFocus.Row).key)
    }

    @Test
    fun `a pin that jumps to a video row brings back to Quick`() {
        val ui = SettingsUi()
        ui.openVideoRow(SettingsGroup.PICTURE, "vp_zoom", fromPin = true)
        assertEquals(SettingsGroup.PICTURE, ui.group)
        assertEquals("vp_zoom", ui.videoRowKey)
        ui.backFromRows()
        assertEquals(SettingsGroup.QUICK, ui.group)
        assertEquals(SettingsFocus.Row("vp_zoom"), ui.focus)
        ui.backFromRows()
        assertEquals("once is enough", SettingsFocus.Column, ui.focus)
    }

    @Test
    fun `a page opened from a search result returns to that result`() {
        val ui = SettingsUi()
        ui.type("dns")
        ui.pressResult(2)
        ui.open(SettingsTab.DNS)
        assertEquals("the column shows where the page lives", SettingsGroup.APP, ui.markedGroup)
        ui.closeTab()
        assertTrue(ui.searching)
        assertNull(ui.markedGroup)
        assertEquals(resultKey(2), (ui.focus as SettingsFocus.Row).key)
        ui.backFromRows()
        assertEquals(SettingsFocus.Search, ui.focus)
        assertTrue("the first Back clears the text", ui.backFromColumn())
        assertFalse(ui.searching)
        assertFalse(ui.backFromColumn())
    }

    @Test
    fun `typing puts the results in place of an open page`() {
        val ui = SettingsUi()
        ui.open(SettingsTab.EPG)
        ui.type("e")
        assertEquals(SettingsTab.ROOT, ui.tab)
    }

    @Test
    fun `a popup returns to what opened it`() {
        val ui = SettingsUi()
        ui.open(SettingsDialog.THEME, "theme")
        ui.dialog = null
        ui.returnToOpener()
        assertEquals("theme", (ui.focus as SettingsFocus.Row).key)
        ui.focus = null
        ui.returnToOpener()
        assertNull("only once", ui.focus)

        ui.type("theme")
        ui.pressResult(0)
        ui.open(SettingsDialog.THEME, "theme")
        ui.returnToOpener()
        assertEquals(resultKey(0), (ui.focus as SettingsFocus.Row).key)

        // The same list opened from the row on Live TV.
        val live = SettingsUi()
        live.openGroup(SettingsGroup.LIVE)
        live.open(SettingsDialog.LANGUAGES, LANGUAGES_ROW)
        live.returnToOpener()
        assertEquals(LANGUAGES_ROW, (live.focus as SettingsFocus.Row).key)

        // Languages stands in the column, also while the main part shows results.
        ui.open(SettingsDialog.LANGUAGES, LANGUAGES_ITEM)
        ui.returnToOpener()
        assertEquals(LANGUAGES_ITEM, (ui.focus as SettingsFocus.Row).key)
    }

    @Test
    fun `the column is entered on the open group`() {
        val ui = SettingsUi()
        ui.openGroup(SettingsGroup.LIVE)
        assertSame(ui.rowFocus(SettingsGroup.LIVE.itemKey), ui.columnFocus)
        ui.type("x")
        assertSame(ui.searchField, ui.columnFocus)
    }

    @Test
    fun `a page from outside stands in its group`() {
        val ui = SettingsUi()
        ui.openFromOutside(SettingsTab.EPG)
        assertEquals(SettingsGroup.SOURCES, ui.group)
        assertEquals(SettingsTab.EPG, ui.tab)
        ui.closeTab()
        assertEquals("tab_EPG", (ui.focus as SettingsFocus.Row).key)
    }

    @Test
    fun `pins of removed settings go, pins of rows that are away for now stay`() {
        assertEquals(
            listOf("theme", "catchup_sources"),
            keptPins(listOf("theme", "tab_GLASS_EFFECT", "catchup_sources", "navigation"), setOf("theme", "accent")),
        )
    }

    @Test
    fun `a setting is found by its own names, once`() {
        fun entry(title: String, group: String = "App", other: String? = null) = SettingsSearchEntry(group, title, OwnTVIcon.INFO, otherTitle = other) {}
        val all = listOf(entry("DNS"), entry("Proxy"), entry("DNS"), entry("Languages", other = "Which languages do you watch?"))
        assertEquals(listOf("DNS"), matchSettings(all, " dns ").map { it.title })
        assertEquals(listOf("Languages"), matchSettings(all, "watch").map { it.title })
        assertEquals(emptyList<String>(), matchSettings(all, "app").map { it.title })
    }

    @Test
    fun `a setting with other words is found from the start of one`() {
        val languages = SettingsSearchEntry("Live TV", "Languages", OwnTVIcon.LANGUAGE, words = listOf("taal", "talen", "Dutch")) {}
        for (typed in listOf("taal", "tal", "dutch")) assertEquals(typed, 1, matchSettings(listOf(languages), typed).size)
        assertEquals("only from the start", 0, matchSettings(listOf(languages), "utch").size)
    }

    @Test
    fun `a language goes by its name here, in English and in itself, a country by the first two`() {
        assertEquals(listOf("Niederländisch", "Dutch", "Nederlands"), languageNames(listOf("nl"), Locale.GERMAN))
        assertEquals(listOf("Belgien", "Belgium"), languageNames(listOf("BE"), Locale.GERMAN))
    }

    @Test
    fun `the languages item shows a few codes or how many there are`() {
        assertNull(languagesValue(emptyList(), Locale.US))
        assertEquals("NL, EN", languagesValue(listOf("nl", "en"), Locale.US))
        assertEquals("4", languagesValue(listOf("nl", "en", "de", "fr"), Locale.US))
    }

    @Test
    fun aPageInThePlaceOfSettingsComesBackToItsRow() {
        val ui = SettingsUi(SettingsGroup.APPEARANCE)
        val back = SettingsUi.at(ui.placeOf("look_pattern"))
        assertEquals(SettingsGroup.APPEARANCE, back.group)
        assertEquals(SettingsTab.ROOT, back.tab)
        assertEquals(SettingsFocus.Row("look_pattern", 0), back.focus)
    }

    @Test
    fun aPageInThePlaceOfSettingsKeepsTheScrollAndTheWayBackToThePin() {
        val ui = SettingsUi(SettingsGroup.APPEARANCE, pinReturnKey = "look_pattern")
        ui.scroll.dispatchRawDelta(240f)
        assertEquals(240, ui.scroll.value)
        val back = SettingsUi.at(ui.placeOf("look_pattern"))
        assertEquals("before the first frame", 240, back.scroll.value)
        assertEquals(SettingsFocus.Row("look_pattern", 240), back.focus)
        assertEquals("look_pattern", back.pinReturnKey)
        back.backFromRows()
        assertEquals(SettingsGroup.QUICK, back.group)
        assertEquals(SettingsFocus.Row("look_pattern"), back.focus)
    }

    @Test
    fun theBackgroundIsFoundByEveryChoiceOnItsPage() {
        LookOption.entries.forEach { assertTrue("$it", it.labelRes in LOOK_SEARCH_NAMES) }
        (LookPattern.entries - LookPattern.NONE).forEach { assertTrue("$it", it.labelRes in LOOK_SEARCH_NAMES) }
        LookMovement.entries.forEach { assertTrue("$it", it.labelRes in LOOK_SEARCH_NAMES) }
        val background = SettingsSearchEntry("Weergave", "Achtergrond", OwnTVIcon.IMAGE, words = listOf("Tweede kleur", "Sterkte", "Stil")) {}
        for (typed in listOf("tweede", "sterk", "stil")) assertEquals(typed, 1, matchSettings(listOf(background), typed).size)
    }

    @Test
    fun onlyTheWayBackFromAPageOfSettingsSkipsThePin() {
        val locked = SettingsPinLock(loaded = true, profileId = 1L, pin = "salt:hash")
        assertFalse(locked.opensAtOnce(comesBack = false))
        assertTrue(locked.opensAtOnce(comesBack = true))
        assertTrue(SettingsPinLock(loaded = true, profileId = 1L).opensAtOnce(comesBack = false))
    }

    @Test
    fun aPageInThePlaceOfSettingsComesBackToItsSearchResult() {
        val ui = SettingsUi()
        ui.type("back")
        ui.pressResult(2)
        val back = SettingsUi.at(ui.placeOf("look_pattern"))
        assertEquals("back", back.query)
        assertEquals(SettingsFocus.Row(resultKey(2), 0), back.focus)
    }

    @Test
    fun `only the rows that are asked for are built, but every key is known`() {
        val filter = RowFilter(listOf("b", "gone"))
        assertFalse(filter.wants("a"))
        assertTrue(filter.wants("b"))
        assertTrue("one of a pair is enough", filter.wants("c", "b"))
        assertEquals(setOf("a", "b", "c"), filter.known)
        assertTrue("without a list everything is asked for", RowFilter().wants("a"))
    }
}
