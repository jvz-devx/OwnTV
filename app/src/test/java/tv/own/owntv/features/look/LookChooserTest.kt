package tv.own.owntv.features.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookMovement
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookStrength

class LookChooserTest {
    private val shown = mutableListOf<LookChoice>()
    private val glow = LookChoice(LookPattern.GLOW, LookHue.GREEN)
    private fun chooser(look: LookChoice = glow) = LookChooser(look) { shown += it }
    private fun LookChooser.press(vararg keys: LookKey) = keys.forEach { press(it) }

    @Test
    fun opensOnThePatternWithHome() {
        val page = chooser()
        assertEquals(LookOption.PATTERN, page.option)
        assertEquals(LookExample.HOME, page.example)
        assertFalse(page.isFull)
        assertFalse(page.hasBar)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun aPressIsShownAtOnce() {
        val page = chooser()
        page.press(LookKey.END)
        assertEquals(listOf(glow.copy(pattern = LookPattern.RIBBED)), shown)
        page.press(LookKey.START, LookKey.START)
        assertEquals(LookPattern.SILK, shown.last().pattern)
        assertEquals(3, shown.size)
    }

    @Test
    fun aRowStopsAtBothEnds() {
        val page = chooser(LookChoice(LookPattern.entries.last()))
        page.press(LookKey.END)
        assertTrue(shown.isEmpty())
        page.press(LookKey.DOWN, LookKey.START)
        assertTrue(shown.isEmpty())
        assertEquals(null, page.look.hue)
    }

    @Test
    fun theRowsStopAtBothEndsAndChangeNothing() {
        val page = chooser()
        page.press(LookKey.UP)
        assertEquals(LookOption.PATTERN, page.option)
        repeat(9) { page.press(LookKey.DOWN) }
        assertEquals(LookOption.MOVEMENT, page.option)
        assertEquals(glow, page.look)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun everyRowChangesItsOwnChoice() {
        val page = chooser()
        page.press(LookKey.DOWN, LookKey.END)
        assertEquals(LookHue.TEAL, page.look.hue)
        page.press(LookKey.DOWN, LookKey.END)
        assertEquals(LookHue.RED, page.look.second)
        page.press(LookKey.DOWN, LookKey.END)
        assertEquals(LookStrength.STRONG, page.look.strength)
        page.press(LookKey.DOWN, LookKey.END)
        assertEquals(LookMovement.STILL, page.look.movement)
        assertEquals(page.look, shown.last())
    }

    @Test
    fun withoutAPatternTheOtherRowsAreClosedAndKeepTheirChoice() {
        val page = chooser(glow.copy(pattern = LookPattern.NONE))
        page.press(LookKey.DOWN)
        assertEquals(LookOption.PATTERN, page.option)
        page.press(LookKey.END)
        assertEquals(LookHue.GREEN, shown.single().hue)
        page.press(LookKey.DOWN)
        assertEquals(LookOption.HUE, page.option)
    }

    @Test
    fun aHeldKeyIsShownOnceWhenItRests() {
        val page = chooser(LookChoice(LookPattern.GLOW))
        page.press(LookKey.DOWN, LookKey.END)
        repeat(5) { page.press(LookKey.END, isHeld = true) }
        assertEquals(LookHue.TEAL, page.look.hue)
        assertEquals(listOf(LookHue.RED), shown.map { it.hue })
        assertTrue(page.isAhead)
        page.settle()
        page.settle()
        assertEquals(listOf(LookHue.RED, LookHue.TEAL), shown.map { it.hue })
    }

    @Test
    fun anotherKeyDoesNotLoseWhatAHeldOneChose() {
        LookKey.entries.filter { it != LookKey.START && it != LookKey.END }.forEach { key ->
            shown.clear()
            val page = chooser()
            page.press(LookKey.DOWN)
            page.press(LookKey.END, isHeld = true)
            page.press(key)
            assertEquals("$key", LookHue.TEAL, shown.single().hue)
        }
    }

    @Test
    fun okShowsTheExampleAloneAndBringsTheStripBackOnTheSameRow() {
        val page = chooser()
        page.press(LookKey.DOWN, LookKey.DOWN, LookKey.OK)
        assertTrue(page.isFull)
        assertTrue(page.hasBar)
        page.press(LookKey.END, LookKey.END)
        assertEquals(LookExample.DETAILS, page.example)
        page.press(LookKey.OK)
        assertFalse(page.isFull)
        assertFalse(page.hasBar)
        assertEquals(LookOption.SECOND, page.option)
        assertEquals(LookExample.DETAILS, page.example)
    }

    @Test
    fun theExamplesStopAtBothEnds() {
        val page = chooser()
        page.press(LookKey.OK, LookKey.START)
        assertEquals(LookExample.HOME, page.example)
        repeat(9) { page.press(LookKey.END) }
        assertEquals(LookExample.PROFILES, page.example)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun theBarGoesAndComesBackWithEveryKey() {
        val page = chooser()
        page.press(LookKey.OK)
        listOf(LookKey.UP, LookKey.DOWN, LookKey.START, LookKey.END).forEach {
            page.hideBar()
            assertFalse(page.hasBar)
            page.press(it)
            assertTrue("$it", page.hasBar)
        }
    }

    @Test
    fun backGoesOneStepAtATime() {
        val page = chooser()
        page.press(LookKey.OK, LookKey.BACK)
        assertFalse(page.isFull)
        assertFalse(page.isClosed)
        page.press(LookKey.BACK)
        assertTrue(page.isClosed)
    }

    @Test
    fun holdingOkOrBackIsOnePress() {
        val page = chooser()
        page.press(LookKey.OK)
        repeat(5) { page.press(LookKey.OK, isHeld = true) }
        assertTrue(page.isFull)
        page.press(LookKey.BACK, isHeld = true)
        assertTrue(page.isFull)
    }
}
