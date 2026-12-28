package tv.own.owntv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShownTitleTest {

    private val dutch = listOf("nl")

    private fun assertWhole(languages: List<String>, vararg titles: String) = titles.forEach { assertEquals(it, shownTitle(it, languages)) }

    @Test
    fun `the mark of a chosen language goes, however the provider writes it`() {
        listOf(
            "NL - Dossier Duin", "NL- Dossier Duin", "NL – Dossier Duin", "NL| Dossier Duin", "NL | Dossier Duin", "|NL| Dossier Duin",
            "┃NL┃ Dossier Duin", "[NL] Dossier Duin", "(NL) Dossier Duin", "NL: Dossier Duin", "NL ★ Dossier Duin", "NLD - Dossier Duin",
            "NL -\u00A0Dossier Duin", "\uD83C\uDDF3\uD83C\uDDF1 Dossier Duin", " NL - Dossier Duin ",
        ).forEach { assertEquals(it, "Dossier Duin", shownTitle(it, dutch)) }
        assertEquals("De Laatste Polder (2025)", shownTitle("NL - De Laatste Polder (2025)", dutch))
    }

    @Test
    fun `the mark of another language stays`() {
        assertWhole(dutch, "EN - Some Film", "|FR| Un Film", "[DE] Ein Film", "\uD83C\uDDEB\uD83C\uDDF7 Un Film", "BE - Een Film")
    }

    @Test
    fun `without a choice every mark stays`() {
        assertWhole(emptyList(), "NL - Dossier Duin", "EN| Some Film")
    }

    @Test
    fun `every chosen language counts, and so does each country that speaks it`() {
        val both = listOf("nl", "en")
        assertEquals("Some Film", shownTitle("UK - Some Film", both))
        assertEquals("Some Film", shownTitle("US| Some Film", both))
        assertEquals("Dossier Duin", shownTitle("NL - Dossier Duin", both))
    }

    @Test
    fun `a title that only begins with capitals stays whole`() {
        val many = listOf("nl", "en", "it", "no", "fr", "de")
        assertWhole(
            many, "IT", "UP", "NL", "NL Kampioen", "UP - The Balloon", "IT (2017)", "US", "NO", "IT Crowd", "DE LUXE", "UK-Pop",
            "IT: Chapter Two", "US: The Story", "VIP - Party", "4K - Some Film", "MAD MAX - Fury Road", "NLA - Launch",
        )
    }

    @Test
    fun `a title of nothing but a mark stays`() {
        assertWhole(dutch, "NL -", "NL - ", "|NL|", "NL | -", "")
    }

    @Test
    fun `only one mark goes`() {
        assertEquals("IT - Chapter Two", shownTitle("IT - IT - Chapter Two", listOf("it")))
        assertEquals("4K - Dossier Duin", shownTitle("NL - 4K - Dossier Duin", dutch))
    }

    @Test
    fun `a headline loses the marks that are no language`() {
        assertEquals("Dossier Duin", ShownTitles(dutch).headline("|MULTI| Dossier Duin"))
        assertEquals("Dossier Duin", ShownTitles(dutch).headline("NL| 4K| Dossier Duin"))
        assertEquals("EN| Some Film", ShownTitles(dutch).headline("EN| Some Film"))
        assertEquals("NL| Dossier Duin", ShownTitles(emptyList()).headline("NL| Dossier Duin"))
    }

    @Test
    fun `an episode is called by its own title`() {
        val titles = ShownTitles(dutch)
        assertEquals("Eb", titles.episode("NL - Dossier Duin - S01E03 - Eb", "NL - Dossier Duin"))
        // The playlist does not always put the mark on both.
        assertEquals("Eb", titles.episode("Dossier Duin - S01E03 - Eb", "NL - Dossier Duin"))
        assertEquals("Eb", titles.episode("NL - Eb", "NL - Dossier Duin"))
        assertNull(titles.episode("NL - Dossier Duin S01E03", "NL - Dossier Duin"))
        assertEquals("EN - Tide", titles.episode("EN - Tide", "Dossier Duin"))
    }
}
