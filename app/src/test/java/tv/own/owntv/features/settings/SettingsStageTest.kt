package tv.own.owntv.features.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsStageTest {

    @Test
    fun `beside the column OK does what the arrows did`() {
        assertEquals(
            listOf("OK" to "change", "Back" to "Settings"),
            hintsBesideColumn(listOf(STEP_KEYS to "change", "Back" to "Settings"), "OK"),
        )
        // A stepper already has an OK of its own, which opens it.
        assertEquals(
            listOf("OK" to "open", "Back" to "Settings"),
            hintsBesideColumn(listOf("OK" to "open", STEP_KEYS to "change", "Back" to "Settings"), "OK"),
        )
    }

    private val recommended = { choice: String -> "Recommended: $choice." }

    @Test
    fun `the help does not repeat a short line`() {
        assertEquals("", helpUnderRows(null, null, recommended))
        assertEquals("", helpUnderRows(SettingHelp("DNS", "Your own server"), "Your own server", recommended))
        assertEquals("More about it", helpUnderRows(SettingHelp("DNS", "More about it"), "Your own server", recommended))
    }

    @Test
    fun `a line too long for its row is written out under the rows`() {
        val long = "word ".repeat(30)
        assertEquals(long, helpUnderRows(SettingHelp("DNS", long), long, recommended))
    }

    @Test
    fun `the recommended choice is named`() {
        val help = SettingHelp("Player", "Which player", choices = listOf("A", "B"), recommended = 1)
        assertEquals("Which player Recommended: B.", helpUnderRows(help, null, recommended))
        assertEquals("Recommended: B.", helpUnderRows(help, "Which player", recommended))
    }

    @Test
    fun `segments stand side by side only when they fit`() {
        assertTrue(segmentsFit(listOf("Dark", "Light", "System"), 570))
        assertFalse(segmentsFit(listOf("Everything the playlist has", "Only what I picked"), 570))
    }
}
