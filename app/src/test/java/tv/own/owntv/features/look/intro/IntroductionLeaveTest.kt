package tv.own.owntv.features.look.intro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.features.look.LookKey

/** A link from the home screen of the television while the introduction is open. */
class IntroductionLeaveTest {
    @Test
    fun atEveryMomentTheAppIsThereAndNothingIsStored() {
        for (keys in listOf(emptyList(), listOf(LookKey.END), listOf(LookKey.OK), listOf(LookKey.OK, LookKey.END))) for (at in 0..2500 step 50) {
            val screen = IntroTestScreen()
            screen.intro.begin()
            keys.forEach { screen.pass(1200).press(it) }
            screen.pass(at)
            screen.intro.leave()
            val name = "$keys and $at"
            assertTrue(name, screen.intro.isGone)
            assertFalse(name, screen.intro.hasKeys)
            assertTrue(name, screen.intro.isAppWanted && screen.intro.hasLetGo)
            assertEquals(name, 1f, screen.stage.app.value)
            assertEquals("$name: it comes back at the next start", 0, screen.seen)
            screen.pass(5000)
            assertEquals(name, Introduction.Mode.OVER, screen.intro.mode)
        }
    }

    @Test
    fun beforeItBeganItDoesNotBeginAnymore() {
        val screen = IntroTestScreen()
        screen.intro.leave()
        screen.intro.begin()
        assertTrue(screen.pass(3000).intro.isGone)
        assertEquals(1f, screen.stage.app.value)
    }
}
