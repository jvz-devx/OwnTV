package tv.own.owntv.features.customize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomizeFocusTest {

    @Test
    fun `filtering to Visible keeps a surviving selection and updates its index`() {
        val cursor = CustomizeFocusCursor().apply {
            key = "cat-visible-2"
            lastIndex = 3
        }
        // Filtered from ALL [v0, h1, v1, v2, h2] to VISIBLE [v0, v1, v2].
        val visibleRows = listOf("cat-visible-0", "cat-visible-1", "cat-visible-2")
        val outcome = reconcileCustomizeFocus(cursor, visibleRows, pageFocused = true, selectedCategoryOpen = false) { it }

        assertEquals(CustomizeFocusOutcome.Kept(2), outcome)
        assertEquals("cat-visible-2", cursor.key)
        assertEquals(2, cursor.lastIndex)
        assertFalse(isCustomizeRowCurrent(cursor.key, "cat-visible-0", index = 0))
        assertTrue(isCustomizeRowCurrent(cursor.key, "cat-visible-2", index = 2))
    }

    @Test
    fun `filtering to Hidden replaces a disappeared selection with the row at lastIndex when page focused`() {
        val cursor = CustomizeFocusCursor().apply {
            key = "cat-visible-2"
            lastIndex = 3
        }
        val hiddenRows = listOf("cat-hidden-0", "cat-hidden-1")
        val outcome = reconcileCustomizeFocus(cursor, hiddenRows, pageFocused = true, selectedCategoryOpen = false) { it }

        assertEquals(CustomizeFocusOutcome.Replaced("cat-hidden-1"), outcome)
        assertEquals("cat-hidden-1", cursor.key)
        assertTrue(isCustomizeRowCurrent(cursor.key, "cat-hidden-1", index = 1))
    }

    @Test
    fun `disappeared selection clears when unfocused or when filtered list is empty`() {
        val cursor = CustomizeFocusCursor().apply {
            key = "cat-visible-2"
            lastIndex = 2
        }
        val emptyOutcome = reconcileCustomizeFocus(cursor, emptyList<String>(), pageFocused = true, selectedCategoryOpen = false) { it }
        assertEquals(CustomizeFocusOutcome.Replaced(null), emptyOutcome)
        assertNull(cursor.key)

        cursor.key = "cat-visible-2"
        val unfocusedOutcome = reconcileCustomizeFocus(cursor, listOf("cat-hidden-0"), pageFocused = false, selectedCategoryOpen = false) { it }
        assertEquals(CustomizeFocusOutcome.Cleared, unfocusedOutcome)
        assertNull(cursor.key)
        assertTrue(isCustomizeRowCurrent(cursor.key, "cat-hidden-0", index = 0))
    }

    @Test
    fun `absent cursor returns immediately without reading row keys`() {
        val cursor = CustomizeFocusCursor()
        var reads = 0
        val outcome = reconcileCustomizeFocus(cursor, listOf("a", "b", "c"), pageFocused = true, selectedCategoryOpen = false) {
            reads++
            it
        }
        assertEquals(CustomizeFocusOutcome.None, outcome)
        assertEquals(0, reads)
    }
}
