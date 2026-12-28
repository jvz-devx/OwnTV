package tv.own.owntv.features.look.intro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroClockTest {
    private val clock = IntroClock()
    private val x = Moving()

    private fun pass(ms: Int) = repeat(ms / 10) { clock.advance(10.0) }

    @Test
    fun anotherMovementGoesOnFromWhereItIs() {
        clock.to(x, 100f, 200, 0, IntroEase.Even)
        pass(100)
        assertEquals(50f, x.value, 0.01f)
        clock.to(x, 0f, 100, 0, IntroEase.Even)
        pass(50)
        assertEquals(25f, x.value, 0.01f)
        pass(50)
        assertEquals(0f, x.value, 0f)
        assertFalse(clock.hasMore)
    }

    @Test
    fun oneThatComesAfterWaitsForItsTurn() {
        clock.to(x, 10f, 100, 0, IntroEase.Even)
        clock.also(x, 20f, 100, 100, IntroEase.Even)
        pass(150)
        assertEquals(15f, x.value, 0.01f)
    }

    @Test
    fun aLatePictureMakesItLongerAndNotJump() {
        clock.to(x, 100f, 340, 0, IntroEase.Even)
        clock.advance(500.0)
        assertEquals(10f, x.value, 0.01f)
    }

    @Test
    fun hurriedEverythingArrivesInTimeButRealWaitsStay() {
        var called = false
        var waited = false
        clock.to(x, 100f, 1000, 500)
        clock.later(800) { called = true }
        clock.later(2000, isWait = true) { waited = true }
        clock.hurry(240)
        assertTrue(called)
        pass(240)
        assertEquals(100f, x.value, 0f)
        assertFalse(waited)
        pass(1760)
        assertTrue(waited)
    }

    @Test
    fun withoutAnimationsAMovementIsACutAndAWaitIsStillOne() {
        clock.scale = 0f
        var waited = false
        clock.to(x, 100f, 1000, 500)
        clock.later(100, isWait = true) { waited = true }
        clock.run()
        assertEquals(100f, x.value, 0f)
        assertFalse(waited)
        assertEquals(100.0, clock.quietFor!!, 0.0)
        clock.wait(1000.0)
        assertTrue(waited)
    }
}
