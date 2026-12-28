package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupLanguagesPreviewTest {
    private val groups = listOf(
        NamedGroup("NL| General", 40), NamedGroup("NL| Sport", 20), NamedGroup("NL| Kids", 10), NamedGroup("NL| Music", 5),
        NamedGroup("UK| News", 30), NamedGroup("24/7", 99),
        NamedGroup("NL| Sport"), NamedGroup("DE| Filme"),
    )
    private val found = languagesFound(groups)

    @Test
    fun `each language has its groups, its channels and its first group names`() {
        assertEquals(LanguageFound("nl", 5, 75, listOf("General", "Sport", "Kids")), found.first())
        assertEquals(setOf("nl", "en", "de"), found.map { it.code }.toSet())
        assertEquals(0, found.single { it.code == "de" }.channels)
    }

    @Test
    fun `the preview follows the order of picking`() {
        assertEquals(listOf("en", "nl"), groupListPreview(listOf("en", "nl"), found).shown.map { it.code })
        assertEquals(3, groupListPreview(listOf("en", "nl"), found).shown.last().examples.size)
    }

    @Test
    fun `three languages show fewer groups each, and later ones only their name`() {
        val preview = groupListPreview(listOf("nl", "en", "de", "fr"), found + LanguageFound("fr", 2))
        assertEquals(listOf("General", "Sport"), preview.shown.first().examples)
        assertEquals(3, preview.shown.size)
        assertEquals(listOf("fr"), preview.rest)
    }

    @Test
    fun `the first time the app's language is picked when the playlist has it`() {
        val asked = GroupLanguagesState(1L, found, answered = false)
        assertEquals(listOf("nl"), languagesPicked(asked, "nl"))
        assertEquals(emptyList<String>(), languagesPicked(asked, "fr"))
        assertEquals(listOf("de"), languagesPicked(asked.copy(chosen = listOf("de"), answered = true), "nl"))
    }
}
