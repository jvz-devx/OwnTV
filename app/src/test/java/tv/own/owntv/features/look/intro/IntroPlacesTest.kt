package tv.own.owntv.features.look.intro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.features.look.LookKey
import tv.own.owntv.ui.look.LookPattern

class IntroPlacesTest {
    private val full = IntroTestScreen.PLACES
    private fun on(width: Float, height: Float) = IntroPlaces(full.values, full.keys, width, height)

    @Test
    fun onAFullScreenTheStripIsWhereTheDesignHasIt() {
        assertEquals(1f, full.scale)
        assertEquals(160f, full.screenX(IntroStrip.LEFT))
        assertEquals(832f, full.screenY(IntroStrip.TOP))
        assertEquals(236f, full.inStrip.x)
        assertEquals(910f, full.inStrip.y)
        assertEquals("the hint in the opening ends at 1856", 1856f, full.backAloneX + full.keys.back, 0.01f)
        assertEquals(990f, full.backAloneY, 0.01f)
    }

    @Test
    fun atEveryZoomTheStripFitsAndStandsAtTheBottom() {
        for (percent in 50..150 step 5) {
            val places = on(1920f * 90 / percent, 1080f * 90 / percent)
            val box = places.onScreen(IntroBox(IntroStrip.LEFT, IntroStrip.TOP, IntroStrip.WIDTH, IntroStrip.HEIGHT, 18f))
            assertTrue("$percent", box.x >= 0f && box.x + box.width <= places.width)
            assertEquals("$percent", places.height - 28f, box.y + box.height, 0.01f)
            assertEquals("the hint starts in the corner at $percent", places.width - 64f, places.screenX(places.backAloneX + full.keys.back), if (places.scale == 1f) 0.01f else 40f)
        }
    }

    @Test
    fun aFrontReachesEveryCorner() {
        for (x in listOf(0f, 500f, 1920f)) for (y in listOf(0f, 832f)) {
            val reach = full.reach(x, y, 0f)
            for (cornerX in listOf(0f, 1920f)) for (cornerY in listOf(0f, 1080f)) assertTrue(kotlin.math.hypot(cornerX - x, cornerY - y) < reach)
        }
    }

    @Test
    fun aFadingLightIsNeverEmptyAndNeverJumps() {
        for (key in LookKey.entries) for (at in 0..2700 step 90) {
            val screen = IntroTestScreen()
            screen.intro.begin()
            var last = 1f
            var flat = 0f
            repeat(500) { step ->
                if (step == at / 10) screen.press(key)
                screen.pass(10)
                val covers = screen.intro.covers
                val name = "$key at $at, ${step * 10}"
                assertTrue(name, covers.launchShare in 0f..1f && covers.leftShare in 0f..1f && covers.flatShare in 0f..1f)
                assertTrue("$name: from $last to ${covers.launchShare}", kotlin.math.abs(covers.launchShare - last) < 0.2f)
                assertTrue("$name: panel from $flat to ${covers.flatShare}", kotlin.math.abs(covers.flatShare - flat) < 0.2f)
                last = covers.launchShare
                flat = covers.flatShare
            }
            assertEquals("$key at $at", 0f, last)
            assertEquals("$key at $at", if (screen.intro.trial.look.pattern == LookPattern.NONE) 1f else 0f, flat)
        }
    }

    @Test
    fun withoutAFrontTheRestIsReadyBeforeTheQuestion() {
        val screen = IntroTestScreen()
        screen.intro.begin()
        assertEquals("gone in the first moments of the light", 0f, screen.pass(650).intro.covers.launchShare)
    }

    @Test
    fun theNamesOfTheMenuWaitForTheIconFromTheBottomUp() {
        val screen = IntroTestScreen().open().press(LookKey.OK)
        val came = IntArray(screen.stage.menu.size) { -1 }
        for (time in 0..900 step 10) {
            screen.stage.menu.forEachIndexed { i, name -> if (came[i] < 0 && name.alpha.value > 0f) came[i] = time }
            screen.pass(10)
        }
        assertTrue(came.toList().toString(), came.toList().zipWithNext().all { (upper, lower) -> upper >= lower })
        assertTrue("the last one is there in time", came[0] in 1..520)
    }
}
