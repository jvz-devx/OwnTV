package tv.own.owntv.ui.stage

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusTrailTest {

    private fun row(i: Int) = Rect(0f, i * 90f, 600f, i * 90f + 84f)

    @Test
    fun `going down it still covers the end of the row above`() {
        assertEquals(Rect(0f, 42f, 600f, 84f), trailFrom(row(0), row(1), 0.5f))
        assertEquals(row(0).top, trailFrom(row(0), row(1), 1f)!!.top)
    }

    @Test
    fun `going up it still covers the start of the row below`() {
        assertEquals(Rect(0f, 90f, 600f, 132f), trailFrom(row(1), row(0), 0.5f))
    }

    @Test
    fun `from a wide row to its heart it covers no more than the heart is high`() {
        val heart = Rect(608f, 0f, 688f, 84f)
        assertEquals(Rect(516f, 0f, 600f, 84f), trailFrom(row(0), heart, 1f))
        assertEquals(Rect(608f, 0f, 688f, 84f), trailFrom(heart, row(0), 1f))
    }

    @Test
    fun `it does not fly over the screen`() {
        assertNull(trailFrom(row(0), row(3), 1f))
        assertNull(trailFrom(row(0), Rect(700f, 200f, 900f, 284f), 1f))
    }
}
