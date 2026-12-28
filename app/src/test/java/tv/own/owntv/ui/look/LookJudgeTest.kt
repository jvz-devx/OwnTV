package tv.own.owntv.ui.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.look.LookJudge.Step

class LookJudgeTest {

    private val judge = LookJudge()

    /** One stretch in four bursts, with this share of late frames. */
    private fun stretch(lateOf100: Int, pictureMs: Float = 5f) = repeat(4) { judge.burst(frames = 50, late = lateOf100 / 2, pictureMs) }

    @Test
    fun `slow only when it moves is the movement`() {
        stretch(40)
        assertEquals(Step.COMPARE, judge.step)
        assertTrue(judge.wantsStill)
        stretch(4)
        assertEquals(Step.WATCH_AGAIN, judge.step)
        assertFalse(judge.wantsStill)
        stretch(36)
        assertEquals(Step.SLOWED, judge.step)
        assertTrue(judge.isDone)
    }

    @Test
    fun `just as slow with a still picture is not the movement`() {
        stretch(40)
        stretch(38)
        assertEquals(Step.FINE, judge.step)
    }

    @Test
    fun `a little better with a still picture proves nothing`() {
        stretch(60)
        stretch(48)
        assertEquals("12 of 100 better, but it is slow anyway", Step.FINE, judge.step)
    }

    @Test
    fun `slow only while the app was still loading is not the movement`() {
        stretch(50)
        stretch(2)
        stretch(4)
        assertEquals(Step.FINE, judge.step)
    }

    @Test
    fun `a few late frames are normal, and in the end it stops looking`() {
        repeat(LookJudge.GOOD_STRETCHES - 1) { stretch(10) }
        assertEquals(Step.WATCH, judge.step)
        stretch(10)
        assertEquals(Step.FINE, judge.step)
    }

    @Test
    fun `pictures that keep the graphics chip busy need less to look closer`() {
        stretch(14, pictureMs = 20f)
        assertEquals(Step.WATCH, judge.step)
        stretch(14, pictureMs = 40f)
        assertEquals(Step.COMPARE, judge.step)
        stretch(0)
        stretch(14)
        assertEquals(Step.SLOWED, judge.step)
    }

    @Test
    fun `heavy pictures without late frames are no reason to ask`() {
        repeat(LookJudge.GOOD_STRETCHES) { stretch(2, pictureMs = 60f) }
        assertEquals(Step.FINE, judge.step)
    }

    @Test
    fun `one or two bursts decide nothing, however bad`() {
        repeat(3) { judge.burst(frames = 60, late = 60, pictureMs = 5f) }
        assertEquals("three bursts", Step.WATCH, judge.step)
        val other = LookJudge()
        repeat(20) { other.burst(frames = 5, late = 5, pictureMs = 5f) }
        assertEquals("a hundred frames", Step.WATCH, other.step)
    }

    @Test
    fun `a burst without frames does not count`() {
        repeat(50) { judge.burst(frames = 0, late = 0, pictureMs = 0f) }
        assertEquals(Step.WATCH, judge.step)
    }

    @Test
    fun `after the answer nothing changes it`() {
        stretch(40)
        stretch(0)
        stretch(40)
        repeat(20) { stretch(0) }
        assertEquals(Step.SLOWED, judge.step)
    }
}
