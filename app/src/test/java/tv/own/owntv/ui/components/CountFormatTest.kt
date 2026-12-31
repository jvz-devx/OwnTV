package tv.own.owntv.ui.components

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class CountFormatTest {

    private val before = Locale.getDefault()

    @After
    fun restore() = Locale.setDefault(before)

    @Test
    fun `a number follows the language, also after another one was chosen`() {
        for (tag in listOf("nl", "en", "ar", "fa", "nl")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            for (count in listOf(0, 999, 1000, 1_234_567)) {
                assertEquals(tag, NumberFormat.getIntegerInstance().format(count), formatCount(count))
            }
        }
        assertEquals("1.234.567", formatCount(1_234_567))
    }

    @Test
    fun `two threads do not get each other's digits`() {
        Locale.setDefault(Locale.US)
        val counts = List(50_000) { it * 997 }
        val format = NumberFormat.getIntegerInstance()
        val expected = counts.map { format.format(it) }
        val threads = Executors.newFixedThreadPool(2)
        try {
            val up = threads.submit(Callable { counts.map(::formatCount) })
            val down = threads.submit(Callable { counts.asReversed().map(::formatCount) })
            assertEquals(expected, up.get())
            assertEquals(expected.asReversed(), down.get())
        } finally {
            threads.shutdown()
        }
    }
}
