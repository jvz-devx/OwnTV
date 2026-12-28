package tv.own.owntv.ui.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LookInquiryTest {
    private val silk = LookChoice(LookPattern.SILK)
    private val inquiry = LookInquiry().apply { turnTo(silk) }

    private fun stretch(late: Int) = repeat(LookJudge.BURSTS) { inquiry.burst(LookJudge.FRAMES / LookJudge.BURSTS, late, 10f) }

    /** Slow, better with the still picture, and slow again. */
    private fun findSlow() {
        stretch(late = 15)
        assertTrue(inquiry.isComparing)
        stretch(late = 0)
        assertFalse(inquiry.isComparing)
        stretch(late = 15)
        assertEquals(LookJudge.Step.SLOWED, inquiry.judge.step)
    }

    @Test
    fun theQuestionWaitsForAQuietMomentAndComesOnce() {
        findSlow()
        assertFalse(inquiry.isAsking)
        inquiry.quiet()
        assertTrue(inquiry.isAsking)
        inquiry.answered()
        inquiry.quiet()
        assertFalse(inquiry.isAsking)
    }

    @Test
    fun nobodyIsAskedAboutAPatternThatWasNotMeasured() {
        findSlow()
        inquiry.turnTo(LookChoice(LookPattern.GLOW))
        inquiry.quiet()
        assertFalse(inquiry.isAsking)
        assertEquals(LookJudge.Step.WATCH, inquiry.judge.step)
    }

    @Test
    fun anOpenQuestionGoesWithItsPattern() {
        for (other in listOf(LookChoice(LookPattern.RIBBED), silk.copy(movement = LookMovement.STILL), LookChoice())) {
            inquiry.turnTo(silk)
            findSlow()
            inquiry.quiet()
            inquiry.turnTo(other)
            assertFalse("$other", inquiry.isAsking)
        }
    }

    @Test
    fun anotherColorIsStillTheSameMovement() {
        findSlow()
        val judge = inquiry.judge
        inquiry.turnTo(silk.copy(hue = LookHue.RED, strength = LookStrength.STRONG))
        assertSame(judge, inquiry.judge)
        inquiry.quiet()
        assertTrue(inquiry.isAsking)
        inquiry.turnTo(LookChoice(LookPattern.GLOW))
        assertNotSame(judge, inquiry.judge)
    }
}
