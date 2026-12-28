package tv.own.owntv.ui.look

import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookSharesTest {
    private val frame = 1000f / 60

    private fun at(place: Int, column: Float = 0f) = LookShares().apply { stand(place, column) }

    /** Steps until it is there, and gives how long that took. */
    private fun LookShares.finish(step: Float = frame): Float {
        var ms = 0f
        while (isGliding) {
            step(step)
            ms += step
            assertEquals("together it is always one picture", 1f, now.sum(), 1e-5f)
            assertTrue(now.all { it in -1e-6f..1.000001f })
        }
        return ms
    }

    @Test
    fun `it begins as the one picture and ends as the other, exactly`() {
        val shares = at(1, column = 1f)
        shares.go(3, 0f)
        assertArrayEquals(floatArrayOf(0f, 1f, 0f, 0f), shares.now, 0f)
        assertEquals(1f, shares.column)
        val ms = shares.finish()
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f), shares.now, 0f)
        assertEquals(0f, shares.column)
        assertTrue("$ms", ms in 450f..600f)
    }

    @Test
    fun `it starts fast and ends softly`() {
        val shares = at(0)
        shares.go(1, 0f)
        val steps = ArrayList<Float>()
        while (shares.isGliding) {
            val before = shares.now[1]
            shares.step(frame)
            steps += shares.now[1] - before
        }
        assertTrue("every step is smaller than the one before", steps.zipWithNext().all { (a, b) -> b <= a + 1e-4f })
        assertTrue("half of it in the first quarter", steps.take(steps.size / 4).sum() > 0.5f)
        assertTrue("and the end is hardly seen: ${steps.last()}", steps.last() < 0.001f)
    }

    @Test
    fun `another page halfway goes on from the shape on the screen`() {
        for (third in listOf(0, 2)) for (steps in 1..30) {
            val shares = at(0, column = 1f)
            shares.go(1, 0f)
            repeat(steps) { shares.step(frame) }
            val before = shares.now.copyOf()
            val column = shares.column
            shares.go(third, 1f)
            assertArrayEquals("nothing jumps", before, shares.now, 0f)
            assertEquals(column, shares.column)
            shares.step(1f)
            for (i in before.indices) assertTrue("and it leaves slowly enough", abs(before[i] - shares.now[i]) < 0.01f)
            val ms = shares.finish()
            assertTrue("$ms", ms in 430f..600f)
            assertEquals(1f, shares.now[third])
            assertEquals(1f, shares.column)
        }
    }

    @Test
    fun `the panel a screen painted itself is where the column begins`() {
        val shares = at(0, column = 0f)
        shares.go(1, 1f)
        repeat(3) { shares.step(frame) }
        assertTrue(shares.column < 1f)
        shares.go(2, 0f, shown = 1f)
        assertEquals(1f, shares.column)
        shares.finish()
        assertEquals(0f, shares.column)
    }

    @Test
    fun `the panel of the last screen goes away, also when the picture stays the same`() {
        val shares = at(2, column = 0f)
        shares.go(2, 0f, shown = 1f)
        assertTrue(shares.isGliding)
        assertEquals(1f, shares.column)
        shares.finish()
        assertEquals(0f, shares.column)
    }

    @Test
    fun `the column does not jump when a screen with its own panel comes or goes`() {
        // From a picture with the column in it to a screen with a panel of its own, and back again halfway.
        for (steps in 0..40) {
            val shares = at(0, column = 1f)
            val panel = LookPanel().apply { begin() }
            shares.go(1, 0f, panelOver(0f, shares.column))
            repeat(steps) {
                shares.step(frame)
                panel.step(frame)
                assertTrue("there is always about one panel", panelOver(panel.share, shares.column) > 0.85f)
            }
            val before = panelOver(panel.share, shares.column)
            shares.go(0, 1f, panelOver(panel.share, shares.column))
            assertEquals(before, shares.column, 1e-6f)
            shares.finish()
            assertEquals(1f, shares.column)
        }
    }

    @Test
    fun `the panel of a screen comes up in a quarter of a second and does not jump after a slow moment`() {
        val panel = LookPanel()
        assertEquals("without a change it is there at once", 1f, panel.share)
        panel.begin()
        assertEquals(0f, panel.share)
        panel.step(900f)
        assertTrue("${panel.share}", panel.share in 0.3f..0.6f)
        var ms = LookShares.LONGEST_STEP_MS
        while (panel.share < 1f) {
            panel.step(frame)
            ms += frame
        }
        assertTrue("$ms", ms in 180f..260f)
    }

    @Test
    fun `turning back takes less time than going all the way`() {
        val shares = at(0)
        shares.go(1, 0f)
        shares.step(frame)
        shares.go(0, 0f)
        val back = shares.finish()
        shares.go(1, 0f)
        assertTrue(back < shares.finish())
    }

    @Test
    fun `the picture that is there already is no change`() {
        val shares = at(2, column = 1f)
        shares.go(2, 1f)
        assertFalse(shares.isGliding)
        // Asked twice for the same page on the way: it does not start over.
        shares.go(0, 0f)
        repeat(10) { shares.step(frame) }
        val before = shares.now.copyOf()
        shares.go(0, 0f)
        shares.step(0f)
        assertArrayEquals(before, shares.now, 0f)
    }

    @Test
    fun `after a slow moment it goes on where it was`() {
        val shares = at(0)
        shares.go(1, 0f)
        shares.step(frame)
        val before = shares.now[1]
        shares.step(900f)
        assertTrue("${shares.now[1] - before}", shares.isGliding && shares.now[1] - before < 0.3f)
    }

    @Test
    fun `the column goes from the one color to the other and never beyond`() {
        val page = 0xFF101418.toInt()
        val panel = 0xFF1C2430.toInt()
        assertEquals(page, between(page, panel, 0f))
        assertEquals(panel, between(page, panel, 1f))
        for (i in 0..20) for (shift in listOf(0, 8, 16, 24)) {
            val part = between(page, panel, i / 20f) ushr shift and 255
            assertTrue(part in (page ushr shift and 255)..(panel ushr shift and 255))
        }
    }
}
