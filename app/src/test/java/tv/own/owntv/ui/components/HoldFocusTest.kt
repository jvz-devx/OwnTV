package tv.own.owntv.ui.components

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldFocusTest {
    private var focused = false
    private var asked = 0
    private var frame = 0

    private fun hold(onFrame: (Int) -> Unit = {}, request: () -> Unit) = runBlocking {
        holdFocus(has = { focused }, nextFrame = { onFrame(++frame) }) { asked++; request() }
    }

    @Test
    fun `one request is enough when the focus stays`() {
        assertTrue(hold { focused = true })
        assertEquals(1, asked)
    }

    @Test
    fun `asks again when the button that went away takes the focus with it`() {
        assertTrue(hold(onFrame = { if (it == 1) focused = false }) { focused = true })
        assertEquals(2, asked)
    }

    @Test
    fun `asks again when the first request only wakes the page up`() {
        assertTrue(hold { focused = asked >= 2 })
        assertEquals(2, asked)
    }

    @Test
    fun `waits for a field that is not drawn yet`() {
        assertTrue(hold { if (frame < 2) error("not drawn yet"); focused = true })
        assertEquals(3, asked)
    }

    @Test
    fun `gives up on a field that never takes the focus`() {
        assertFalse(hold { })
        assertTrue(frame in 1..60)
    }
}
