package tv.own.owntv.ui.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookStrideTest {
    /** A change of so many pictures. */
    private fun LookStride.change(ms: Float, pictures: Int = 34): Boolean {
        val way = isHalf
        repeat(pictures) {
            took(ms)
            assertEquals("never in the middle of a change", way, isHalf)
        }
        return decide()
    }

    @Test
    fun `a device that is known to be slow begins with every second picture`() {
        assertTrue(LookStride(14f).isHalf)
        assertFalse(LookStride(7f).isHalf)
        assertFalse("nothing is known", LookStride().isHalf)
    }

    @Test
    fun `it turns only after a change`() {
        val stride = LookStride(9f)
        assertTrue(stride.change(16f))
        assertTrue(stride.isHalf)
        assertFalse(stride.change(16f))
    }

    @Test
    fun `between the two limits everything stays as it is`() {
        val fast = LookStride(10f)
        assertFalse(fast.change(10.5f))
        assertFalse(fast.isHalf)
        val slow = LookStride(12f)
        assertFalse(slow.change(8.5f))
        assertTrue(slow.isHalf)
        assertTrue(slow.change(5f))
        assertFalse(slow.isHalf)
    }

    @Test
    fun `one slow picture says nothing`() {
        val stride = LookStride(6f)
        stride.took(40f)
        assertFalse(stride.change(6f, pictures = 3))
        assertFalse(stride.isHalf)
    }
}
