package tv.own.owntv.features.sports

import org.junit.Assert.assertEquals
import org.junit.Test

class SportsPartsTest {
    @Test fun smallCrestShowsTwoLetters() {
        assertEquals("AR", crestLetters("ARS", "Arsenal", 36))
        assertEquals("ARS", crestLetters("ARS", "Arsenal", 60))
        assertEquals("MAN", crestLetters("MANC", "Man City", 93))
    }

    @Test fun crestWithoutAbbreviationShowsInitials() {
        assertEquals("MV", crestLetters("", "Max Verstappen", 36))
        assertEquals("A", crestLetters(" ", "Arsenal", 60))
        assertEquals("", crestLetters("", "", 36))
    }

    @Test fun indexCountsTheHeadings() {
        val groups = listOf(listOf("a", "b"), listOf("c", "d"))
        assertEquals(1, indexUnderHeadings(groups) { it == "a" })
        assertEquals(2, indexUnderHeadings(groups) { it == "b" })
        assertEquals(5, indexUnderHeadings(groups) { it == "d" })
        assertEquals(0, indexUnderHeadings(groups) { it == "gone" })
        assertEquals(0, indexUnderHeadings(emptyList<List<String>>()) { true })
    }
}
