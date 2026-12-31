package tv.own.owntv.ui.stage

import androidx.compose.foundation.gestures.Orientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTurnsTest {

    private var hasItems = true

    private fun list(first: Int = 200, step: Int = 50) = ListTurnPart(first, step, Orientation.Vertical, isDone = false) { hasItems }

    /** The list is measured as high as it may be now, with [each] nanoseconds for a pixel that is new. */
    private fun ListTurnPart.measure(full: Int = 1_000, each: Long = 1_000) {
        val before = seen[this] ?: 0
        val size = shown.coerceAtMost(full)
        measured(size, full, (size - before) * each)
        if (hasItems) seen[this] = size
    }

    private val seen = HashMap<ListTurnPart, Int>()

    @Test
    fun `a list gets as much in a frame as fits in its time`() {
        val list = list().apply { measure() }
        val turns = PageTurns(null).apply { add(list) }
        turns.give(nanos = 300_000)
        assertEquals(500, list.shown)
        list.measure()
        assertFalse(list.isDone)
        turns.give(nanos = 900_000)
        assertEquals(1_000, list.shown)
        list.measure()
        assertTrue(list.isDone)
    }

    @Test
    fun `on a slow device every frame still gets one row further, with one list at a time`() {
        val lists = List(2) { list().apply { measure(each = 1_000_000) } }
        val turns = PageTurns(null).apply { lists.forEach(::add) }
        turns.give(nanos = 5_000_000)
        assertEquals(listOf(250, 200), lists.map { it.shown })
        turns.give(nanos = 5_000_000)
        assertEquals(listOf(250, 250), lists.map { it.shown })
    }

    @Test
    fun `an empty list keeps waiting for its rows, however long that takes`() {
        hasItems = false
        val list = list().apply { measure() }
        val turns = PageTurns(null).apply { add(list) }
        repeat(100) { turns.give() }
        assertEquals(200, list.shown)
        hasItems = true
        list.measure()
        turns.give(nanos = 100_000)
        assertEquals(300, list.shown)
    }

    @Test
    fun `a part that is no list gets a frame for itself`() {
        val list = list().apply { measure() }
        val part = WholeTurnPart(isDone = false)
        val turns = PageTurns(null).apply { add(list); add(part) }
        turns.give(nanos = 1_000_000)
        assertFalse(part.isShown)
        turns.give(nanos = 1_000_000)
        assertTrue(part.isShown)
    }

    @Test
    fun `a key finds everything there`() {
        val list = list().apply { measure() }
        val part = WholeTurnPart(isDone = false)
        PageTurns(null).apply { add(list); add(part) }.finish()
        assertTrue(list.isDone && part.isDone && part.isShown)
        assertEquals(Int.MAX_VALUE, list.shown)
    }

    @Test
    fun `a list that is not on the screen any more does not go on for ever`() {
        val list = list().apply { measure() }
        val turns = PageTurns(null).apply { add(list) }
        repeat(100) { turns.give() }
        assertTrue(list.isDone)
    }

    @Test
    fun `each page is remembered once it has been opened`() {
        val turns = PageTurns(null)
        assertFalse(turns.hasSeen("settings"))
        assertFalse(turns.hasSeen("search"))
        turns.markSeen("settings")
        assertTrue(turns.hasSeen("settings"))
        assertFalse(turns.hasSeen("search"))
    }

    @Test
    fun `a counted column grows by one step per frame until all rows are shown`() {
        val part = CountTurnPart(first = 3, step = 4, isDone = false).apply { target(9) }
        val turns = PageTurns(null).apply { add(part) }
        assertEquals(3, part.shown)
        turns.give()
        assertEquals(7, part.shown)
        assertFalse(part.isDone)
        turns.give()
        assertEquals(Int.MAX_VALUE, part.shown)
        assertTrue(part.isDone)
    }

    @Test
    fun `a key shows every row of a counted column at once`() {
        val part = CountTurnPart(first = 3, step = 4, isDone = false).apply { target(9) }
        PageTurns(null).apply { add(part) }.finish()
        assertEquals(Int.MAX_VALUE, part.shown)
        assertTrue(part.isDone)
    }
}
