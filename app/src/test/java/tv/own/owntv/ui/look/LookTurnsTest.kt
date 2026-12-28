package tv.own.owntv.ui.look

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTurnsTest {
    @Test
    fun `a surface that goes before its turn is never used and nobody waits for it`() {
        val turns = LookTurns()
        val turn = turns.next()
        assertFalse(turns.end())
        assertTrue(turns.isGone(turn))
        assertFalse(turns.use(turn))
    }

    @Test
    fun `a surface in use has to be let go first`() {
        val turns = LookTurns()
        val turn = turns.next()
        assertTrue(turns.use(turn))
        assertFalse(turns.isGone(turn))
        assertTrue(turns.end())
        assertTrue(turns.isGone(turn))
        assertFalse("once is enough", turns.end())
    }

    @Test
    fun `work for the last surface does not touch the next one`() {
        val turns = LookTurns()
        val first = turns.next()
        turns.end()
        val second = turns.next()
        assertFalse(turns.use(first))
        assertTrue(turns.use(second))
        assertFalse(turns.isGone(second))
    }

    @Test
    fun `without a surface there is nothing to wait for`() = assertFalse(LookTurns().end())
}
