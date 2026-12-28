package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.sync.ImportStage
import tv.own.owntv.core.sync.SyncActivityTracker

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

    @Test
    fun `a language that was shown keeps its place while the playlist comes in`() {
        val now = listOf(LanguageFound("ar", 90), LanguageFound("nl", 40), LanguageFound("en", 30))
        assertEquals(listOf("nl", "en", "ar"), steadyOrder(listOf("nl", "en"), now).map { it.code })
        assertEquals(listOf("ar", "nl", "en"), steadyOrder(emptyList(), now).map { it.code })
        assertEquals(listOf("en"), steadyOrder(listOf("nl", "en"), listOf(LanguageFound("en", 1))).map { it.code })
    }

    @Test
    fun `the question waits for the channels and not for the films`() {
        fun sync(stage: ImportStage?) = SyncActivityTracker.ActiveSync(1L, "Test", stage)
        assertTrue(sync(null).channelsComing)
        assertTrue(sync(ImportStage(liveProcessed = 10, liveActive = true)).channelsComing)
        assertFalse(sync(ImportStage(liveProcessed = 10, moviesProcessed = 5, moviesActive = true)).channelsComing)
    }
}
