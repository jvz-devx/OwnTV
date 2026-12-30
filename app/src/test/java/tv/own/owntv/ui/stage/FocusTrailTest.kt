package tv.own.owntv.ui.stage

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `outer bounds always contain the new item at every step`() {
        val out = FloatArray(4)
        val target = Rect(12.3f, 90.7f, 612.9f, 174.1f)
        val from = Rect(12.3f, 42.1f, 612.9f, 84.5f)
        for (step in 0..10) {
            writeTrailOuter(from, target, step / 10f, out)
            assertTrue(out[0] <= target.left)
            assertTrue(out[1] <= target.top)
            assertTrue(out[2] >= target.right)
            assertTrue(out[3] >= target.bottom)
        }
        writeTrailOuter(from, target, 0f, out)
        assertEquals(from.top, out[1], 0.0001f)
        assertEquals(target.bottom, out[3], 0.0001f)
        writeTrailOuter(from, target, 1f, out)
        assertEquals(target.left, out[0], 0.0001f)
        assertEquals(target.top, out[1], 0.0001f)
        assertEquals(target.right, out[2], 0.0001f)
        assertEquals(target.bottom, out[3], 0.0001f)
    }
}
