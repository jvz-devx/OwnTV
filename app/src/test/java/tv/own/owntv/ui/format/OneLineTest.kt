package tv.own.owntv.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OneLineTest {
    @Test
    fun `a text that is not long stays as it is`() {
        val text = "a".repeat(600)
        assertSame(text, text.forOneLine())
        assertEquals("", "".forOneLine())
    }

    @Test
    fun `of a long text the start is left`() {
        val text = (0 until 500).joinToString(" ")
        val line = text.forOneLine()
        assertEquals(600, line.length)
        assertTrue(text.startsWith(line))
    }

    @Test
    fun `an emoji at the cut is not halved`() {
        val line = ("a".repeat(599) + "\uD83C\uDFAC" + "b".repeat(50)).forOneLine()
        assertEquals("a".repeat(599), line)
        assertFalse(line.any(Char::isSurrogate))
        assertEquals(600, ("a".repeat(598) + "\uD83C\uDFAC" + "b").forOneLine().length)
    }
}
