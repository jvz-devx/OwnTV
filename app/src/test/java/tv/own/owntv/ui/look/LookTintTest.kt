package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTintTest {

    @Test
    fun `a title gets the nearest hue, also around zero`() {
        for (hue in LookHue.entries) assertEquals(hue, nearestHue(hue.degrees + 5.0))
        assertEquals(LookHue.PINK, nearestHue(-3.0))
        assertEquals(LookHue.RED, nearestHue(372.0))
    }

    @Test
    fun `a look without color stays without color`() {
        assertNull(LookChoice(LookPattern.SILK).tinted(LookHue.RED, LookTokens(paletteOf(isLight = false), Color.White)))
        assertEquals(LookHue.RED, LookChoice(LookPattern.SILK).tinted(LookHue.RED, DARK)?.hue)
    }

    /** The still picture goes through a filter, the moving one has the real colors: nobody may see one become the other. */
    @Test
    fun `the filter comes close to the real colors and leaves the page alone`() {
        for (pattern in PATTERNS) for (isLight in listOf(false, true)) for (hue in LookHue.entries) {
            val tokens = tokensOf(isLight)
            val choice = LookChoice(pattern)
            val other = choice.tinted(hue, tokens)!!
            val tint = StillTint.of(choice, other, tokens)
            assertEquals("$pattern $hue", tokens.page, tint.on(Color(tokens.page)).toArgb())
            lookStops(choice, tokens).zip(lookStops(other, tokens)).forEachIndexed { i, (from, to) ->
                val wanted = Color(to.toArgb())
                val got = tint.on(Color(from.toArgb()))
                val off = maxOf(abs(wanted.red - got.red), abs(wanted.green - got.green), abs(wanted.blue - got.blue))
                assertTrue("$pattern light=$isLight $hue color $i is ${off * 255} off", off < MOST_OFF)
            }
        }
    }

    @Test
    fun `the colors go to another hue and come back to their own`() {
        val red = IntArray(1)
        val style = LookStyle(LookChoice(LookPattern.SILK), DARK, 148, 596)
        val mix = LookTintMix()
        assertTrue("another hue has to be handed over", mix.go(style, red))
        assertEquals("nothing changes before the first step", 0, mix.now)
        mix.step(TINT_MS / 2f)
        assertEquals(0.5f, mix.share, 1e-3f)
        assertTrue(mix.hasToMix && mix.now == mix.mix)
        assertEquals("three tables that are not each other", 3, setOf(mix.from, mix.to, mix.mix).size)
        val halfway = mix.now

        // Halfway it turns back, from what is there.
        assertFalse("its own colors are there already", mix.go(style, null))
        assertEquals(halfway, mix.now)
        assertEquals(halfway, mix.from)
        mix.step(1f)
        assertEquals("the mix of before is not written over", 3, setOf(mix.from, mix.to, mix.mix).size)
        repeat(3) { mix.step(TINT_MS / 2f) }
        assertEquals(0, mix.now)
        assertFalse(mix.isMoving || mix.hasToMix)

        mix.go(style, red)
        mix.step(TINT_MS * 2f)
        val there = mix.now
        assertEquals(mix.to, there)
        assertFalse("the same hue again is no change", mix.go(style, red))
        assertFalse(mix.isMoving)
        // From one title to the next: the colors on the screen stay where they are.
        assertTrue(mix.go(style, IntArray(1)))
        assertEquals(there, mix.now)
        assertNotEquals(there, mix.to)
        // Another look begins with its own colors.
        mix.go(style.copy(tokens = tokensOf(isLight = true)), null)
        assertEquals(0, mix.now)
    }

    @Test
    fun `whoever keeps changing his mind never gets a table that is in use`() {
        val style = LookStyle(LookChoice(LookPattern.GLOW), DARK, 148, 596)
        val mix = LookTintMix()
        for (i in 0 until 200) {
            val before = mix.now
            val isNew = mix.go(style, if (i % 3 == 2) null else IntArray(1))
            assertEquals(before, mix.now)
            if (isNew) assertNotEquals("the new colors go somewhere else than what is on the screen", before, mix.to)
            repeat(i % 4) { mix.step(200f) }
            if (mix.hasToMix) assertTrue(mix.mix != 0 && mix.mix != mix.from && mix.mix != mix.to)
        }
    }

    private companion object {
        /** Of 1: some steps of the screen, in the brightest thread of the pattern. */
        const val MOST_OFF = 0.08f
    }
}
