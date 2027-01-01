package tv.own.owntv.ui.look

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LookPainterTest {

    @Test
    fun `every picture in the recipes is in the assets and fits its place`() {
        for (picture in pictures()) for (name in listOf(picture.dark, picture.light)) {
            val shape = LookShape.read(asset(name))
            val scale = picture.width / shape.width
            assertTrue(name, scale in 1..2)
            assertEquals(name, picture.width to picture.height, shape.width * scale to shape.height * scale)
        }
        assertEquals(2 * 65536, asset("grain.tile").size)
    }

    @Test
    fun `where the pattern is empty the page is exactly the page`() {
        // The pieces of ribbed glass lie where it is not empty.
        for (pattern in listOf(LookPattern.SILK, LookPattern.GLOW)) for (isLight in listOf(false, true)) {
            val tokens = tokensOf(isLight)
            for (strength in LookStrength.entries) {
                val pixels = painted(LookChoice(pattern, strength = strength), tokens, LookScreen.LISTS)
                assertTrue("$pattern light=$isLight $strength", pixels.count { it == tokens.page } > pixels.size / 3)
            }
        }
    }

    @Test
    fun `every pixel is opaque`() {
        for (pattern in ASSET_PATTERNS) {
            assertTrue(painted(LookChoice(pattern), DARK, LookScreen.HOME).all { it ushr 24 == 255 })
        }
    }

    @Test
    fun `half size is the same picture`() {
        for (pattern in ASSET_PATTERNS) {
            val whole = painted(LookChoice(pattern), DARK, LookScreen.DETAILS)
            val half = painted(LookChoice(pattern), DARK, LookScreen.DETAILS, half = true)
            assertEquals(whole.size / 4, half.size)
            fun mean(pixels: IntArray) = pixels.sumOf { (it shr 8 and 255).toLong() } / pixels.size.toDouble()
            assertEquals("$pattern", mean(whole), mean(half), 0.3)
        }
    }

    @Test
    fun `a preview has one pixel for every step of the screen, also of a pattern stored at half size`() {
        for (step in listOf(2, 4)) for (stored in listOf(1920, 960)) {
            assertEquals("$stored by $step", 1920 / step, stored shr previewShift(1920, stored, step))
        }
    }

    @Test
    fun `painting stops when it is no longer wanted`() {
        val picture = LookPattern.SILK.spotOn(LookScreen.LISTS)!!.picture
        val request = LookRequest(picture, LookChoice(LookPattern.SILK), DARK, 0, 0)
        val shape = LookShape.read(asset(picture.dark))
        var blocks = 0
        assertThrows(InterruptedException::class.java) {
            LookPainter().paint(shape, lookParts(request, shape.width), null, null, false, check = { if (blocks == 2) throw InterruptedException() }) { _, _, _ -> blocks++ }
        }
        assertEquals(2, blocks)
    }

    @Test
    fun `a damaged file is an IOException and nothing else`() {
        val good = asset(LookRecipes.silkQuiet.dark)
        for (size in listOf(0, 3, 4, 13, 14, 20, 40, good.size / 2, good.size - 200)) {
            assertThrows("$size bytes", IOException::class.java) { LookShape.read(good.copyOf(size)) }
        }
        val random = java.util.Random(1)
        repeat(300) {
            val bad = good.copyOf().also { file -> repeat(3) { file[random.nextInt(if (random.nextBoolean()) 40 else file.size)] = random.nextInt().toByte() } }
            try {
                LookShape.read(bad)
            } catch (_: IOException) {
                // The only thing it may throw.
            }
        }
    }

    /** What the app does for one picture, to see what a change costs. Not a limit: every machine is another. */
    @Test
    fun `time per picture`() {
        for (pattern in ASSET_PATTERNS) {
            val picture = pattern.spotOn(LookScreen.HOME)!!.picture
            repeat(4) { round ->
                val start = System.nanoTime()
                val shapes = picture.pieces.map { LookShape.read(asset(it.dark)) }
                val read = System.nanoTime()
                lookParts(LookRequest(picture, LookChoice(pattern), DARK, 148, 596), shapes.first().width)
                val tables = System.nanoTime()
                painted(LookChoice(pattern), DARK, LookScreen.HOME)
                val all = System.nanoTime()
                fun ms(from: Long, to: Long) = (to - from) / 1_000_000
                if (round == 0 || round == 3) println("$pattern round $round: file ${ms(start, read)} ms, colors ${ms(read, tables)} ms, everything ${ms(tables, all)} ms")
            }
        }
    }

    private fun pictures() = ASSET_PATTERNS.flatMap { pattern -> LookScreen.entries.mapNotNull { pattern.spotOn(it)?.picture } }.flatMap { it.pieces }.distinct()
}
