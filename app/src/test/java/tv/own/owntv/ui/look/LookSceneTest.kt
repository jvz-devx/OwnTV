package tv.own.owntv.ui.look

import androidx.compose.ui.unit.IntRect
import java.io.IOException
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LookSceneTest {

    @Test
    fun `the menu and the corner are at their own places with bare page between them`() {
        for (isLight in listOf(false, true)) for (menu in listOf(LOOK_MENU, 99, 240)) {
            val both = LookScene.pattern(RIBBED_BOTH, isLight, ::asset, menu)
            val (strip, foot) = RIBBED_BOTH.pieces.map { LookScene.pattern(it, isLight, ::asset) }
            fun LookScene.Pattern.at(x: Float, y: Float) =
                readTexture(texture.values, texture.width, texture.height, x * toPattern[0] + toPattern[2], y * toPattern[1] + toPattern[3])
            val page = LookTable.pageAt(isLight) * 4f
            for (y in 2 until 1078 step 9) {
                // In the middle of a pixel of the menu, so also when that is wider or smaller than its picture.
                for (x in 0 until menu step 5) {
                    val there = strip.at((x + 0.5f) * LOOK_MENU / menu, y.toFloat())
                    both.at(x + 0.5f, y.toFloat()).zip(there) { one, other -> assertEquals("light=$isLight menu=$menu $x,$y", other, one, 1f) }
                }
                for (x in LookRecipes.ribbedFoot.left until 1920 step 7) {
                    val top = LookRecipes.ribbedFoot.top
                    val here = both.at(x + 0.5f, y.toFloat())
                    if (y > top + 4) here.zip(foot.at(x + 0.5f - LookRecipes.ribbedFoot.left, y - top.toFloat())) { one, other -> assertEquals("light=$isLight $x,$y", other, one, 1f) }
                    // Between the last row of page and the first of the corner a line is drawn.
                    if (y <= top - both.pixelsDown) assertEquals("light=$isLight $x,$y", page, here[0], 0f)
                }
                for (x in menu + 1 until LookRecipes.ribbedFoot.left step 31) assertEquals("light=$isLight $x,$y", page, both.at(x + 0.5f, y.toFloat())[0], 0f)
            }
        }
    }

    @Test
    fun `the ribs never move, and no pattern needs more waves than there are`() {
        assertEquals(0f, LookPattern.RIBBED.reachX)
        for (pattern in ASSET_PATTERNS) {
            assertTrue("$pattern", pattern.waves.size in 1..3)
            for (wave in pattern.waves) assertTrue("$pattern", abs(wave.seconds) in 10f..20f)
        }
    }

    @Test
    fun `a damaged file is an IOException`() {
        val picture = LookPattern.GLOW.spotOn(LookScreen.HOME)!!.picture
        assertThrows(IOException::class.java) { LookScene.pattern(picture, isLight = false, { asset(it).copyOf(100) }) }
        assertThrows(IOException::class.java) { LookScene.besideEachOther(ByteArray(9)) }
    }

    @Test
    fun `the surface covers the whole screen, and ends where the screen ends`() {
        assertEquals(IntRect(0, 0, 1280, 720), lookSurface(1280f, 720f))
        assertEquals(IntRect(0, 0, 3840, 2160), lookSurface(3840f, 2160f))
        assertEquals(IntRect(0, -780, 1920, 300), lookSurface(1920f, 300f))
    }

    @Test
    fun `the movement starts at nothing, goes slowly and comes to rest`() {
        val tempo = LookTempo()
        assertEquals(0f, tempo.share)
        assertFalse(tempo.isMoving(go = false))
        assertTrue(tempo.isMoving(go = true))
        repeat(15) { tempo.step(1 / 15f, go = true) }
        assertTrue("after a second it is still slow", tempo.seconds < 0.3)
        repeat(15 * 20) { tempo.step(1 / 15f, go = true) }
        assertEquals(1f, tempo.share)

        val before = tempo.seconds
        var steps = 0
        while (tempo.isMoving(go = false)) {
            tempo.step(1 / 15f, go = false)
            steps++
        }
        assertTrue("it stops within half a second: $steps", steps in 4..8)
        assertTrue("and goes little further", tempo.seconds - before in 0.05..0.4)
        val rest = tempo.seconds
        tempo.step(1f, go = false)
        assertEquals(rest, tempo.seconds, 0.0)
    }

    @Test
    fun `from one picture to the next it moves about a pixel`() {
        for (pattern in ASSET_PATTERNS) {
            val tempo = LookTempo()
            repeat(15 * 30) { tempo.step(1 / 15f, go = true) }
            val before = pattern.waves.map(tempo::angle)
            tempo.step(1 / 15f, go = true)
            val most = pattern.waves.mapIndexed { i, wave ->
                val turn = abs(tempo.angle(wave) - before[i]).let { if (it > 3f) (2 * Math.PI).toFloat() - it else it }
                turn * maxOf(wave.reachX, wave.reachY)
            }.sum()
            assertTrue("$pattern: $most", most < 2f)
        }
    }
}
