package tv.own.owntv.ui.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookChoiceTest {

    @Test
    fun `without anything stored there is no pattern`() {
        assertEquals(LookChoice(), LookChoice.of { null })
        assertEquals(LookPattern.NONE, LookChoice().pattern)
    }

    @Test
    fun `every choice comes back the way it was stored`() {
        val hues = LookHue.entries + null
        for (pattern in LookPattern.entries) for (hue in hues) for (second in hues) for (strength in LookStrength.entries) for (movement in LookMovement.entries) {
            val choice = LookChoice(pattern, hue, second, strength, movement)
            assertEquals(choice, LookChoice.of(choice.stored()::get))
        }
    }

    @Test
    fun `an unknown value only loses that one choice`() {
        val stored = LookChoice(LookPattern.SILK, LookHue.BLUE, LookHue.PINK, LookStrength.STRONG).stored()
        fun with(key: String, value: String) = LookChoice.of((stored + (key to value))::get)

        assertEquals(LookChoice(LookPattern.NONE, LookHue.BLUE, LookHue.PINK, LookStrength.STRONG), with("pattern", "MARBLE"))
        assertEquals(LookChoice(LookPattern.SILK, null, LookHue.PINK, LookStrength.STRONG), with("hue", "blue"))
        assertEquals(LookChoice(LookPattern.SILK, LookHue.BLUE, null, LookStrength.STRONG), with("second", ""))
        assertEquals(LookChoice(LookPattern.SILK, LookHue.BLUE, LookHue.PINK, LookStrength.NORMAL), with("strength", "7"))
        assertEquals(LookMovement.MOVING, with("movement", "FAST").movement)
    }

    @Test
    fun `a new pattern moves, no pattern never does`() {
        assertTrue(LookChoice(LookPattern.SILK).moves)
        assertFalse(LookChoice(LookPattern.SILK, movement = LookMovement.STILL).moves)
        assertFalse(LookChoice().moves)
    }

    @Test
    fun `no pattern has no picture and no colors on any screen`() {
        for (screen in LookScreen.entries) {
            assertNull(LookPattern.NONE.spotOn(screen))
            assertFalse(LookPattern.NONE.coversColumn(screen))
        }
        assertTrue(lookColors(LookChoice(hue = LookHue.RED), DARK).isEmpty())
    }

    @Test
    fun `every other pattern has a picture for every screen`() {
        for (pattern in LookPattern.entries - LookPattern.NONE) {
            // The ribs are only in the menu on a page with a list, and the programmes have no menu.
            val screens = if (pattern == LookPattern.RIBBED) LookScreen.entries - LookScreen.PROGRAMMES else LookScreen.entries
            for (screen in screens) assertNotNull("$pattern $screen", pattern.spotOn(screen))
        }
    }
}
