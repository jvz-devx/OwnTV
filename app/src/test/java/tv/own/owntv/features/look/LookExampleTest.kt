package tv.own.owntv.features.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.R
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.showsSecond
import java.io.File

class LookExampleTest {
    @Test
    fun aDrawingIsMadeInItsOwnShape() {
        val names = R.drawable::class.java.fields.associate { it.getInt(null) to it.name }
        val drawings = LookExample.entries.flatMap(ExampleDrawings::of).toSet()
        assertTrue(drawings.size > 15)
        drawings.forEach { drawing ->
            val name = names.getValue(drawing.id)
            val xml = File("src/main/res/drawable/$name.xml").readText()
            fun side(of: String) = Regex("""android:viewport$of="([\d.]+)"""").find(xml)!!.groupValues[1].toFloat()
            assertEquals(name, side("Width") / side("Height"), drawing.shape, 0.02f)
        }
    }

    @Test
    fun theExamplesFollowEachOtherAndStop() {
        assertNull(LookExample.HOME.next(-1))
        assertEquals(LookExample.LIVE, LookExample.HOME.next(1))
        assertNull(LookExample.PROFILES.next(1))
    }

    /** Only the menu has ribs on a page with a list, and those do not have the second color. */
    @Test
    fun theSecondColorOfRibbedGlassIsNotOnEveryExample() {
        val without = LookExample.entries.filter { !LookPattern.RIBBED.showsSecond(it.screen) }
        assertEquals(listOf(LookExample.HOME, LookExample.LIVE), without)
        for (pattern in listOf(LookPattern.SILK, LookPattern.GLOW)) assertTrue("$pattern", LookExample.entries.all { pattern.showsSecond(it.screen) })
        assertFalse(LookPattern.NONE.showsSecond(LookExample.HOME.screen))
    }
}
