package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import org.junit.Assert.assertEquals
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

    private companion object {
        /** Of 1: some steps of the screen, in the brightest thread of the pattern. */
        const val MOST_OFF = 0.08f
    }
}
