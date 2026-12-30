package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
        val own = intArrayOf(0, 1020 shl 20 or (512 shl 10) or 4)
        val red = intArrayOf(0, 20 shl 20 or (256 shl 10) or 1004)
        val style = LookStyle(LookChoice(LookPattern.SILK), DARK, 148, 596)
        val mix = LookTintMix()
        mix.go(style, own, red)
        mix.step(TINT_MS / 2f)
        assertEquals(520 shl 20 or (384 shl 10) or 504, mix.now!![1])
        // Halfway it turns back, from what is there.
        mix.go(style, own, null)
        mix.step(1f)
        assertEquals(520.0, (mix.now!![1] ushr 20).toDouble(), 4.0)
        repeat(3) { mix.step(TINT_MS / 2f) }
        assertNull(mix.now)
        assertTrue(!mix.isMoving)

        mix.go(style, own, red)
        mix.step(TINT_MS * 2f)
        assertSame(red, mix.now)
        val version = mix.version
        mix.go(style, own, red)
        assertTrue(!mix.isMoving && mix.version == version)
        // Another look begins with its own colors.
        mix.go(style.copy(tokens = tokensOf(isLight = true)), own.copyOf(), null)
        assertNull(mix.now)
    }

    @Test
    fun `a mix has no color leaking into the next`() {
        val out = IntArray(1)
        mixColors(intArrayOf(1023 shl 10), intArrayOf(1023 shl 20 or 1023), 255, out)
        assertArrayEquals(intArrayOf(1019 shl 20 or (3 shl 10) or 1019), out)
    }

    private companion object {
        /** Of 1: some steps of the screen, in the brightest thread of the pattern. */
        const val MOST_OFF = 0.08f
    }
}
