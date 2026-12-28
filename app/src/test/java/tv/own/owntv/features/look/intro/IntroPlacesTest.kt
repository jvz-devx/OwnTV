package tv.own.owntv.features.look.intro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.features.look.LookKey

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
