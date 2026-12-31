package tv.own.owntv.ui.look

import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The light of the introduction: what is on the screen in every picture of it. */
class LookLightTest {
    private val middle = Offset(960f, 540f)
    private val silk = LookChoice(LookPattern.SILK)
    private val glow = LookChoice(LookPattern.GLOW)
    private val ribbed = LookChoice(LookPattern.RIBBED)
    private val none = LookChoice(LookPattern.NONE)

    private fun light(choice: LookChoice = silk, screen: LookScreen = LookScreen.DETAILS, isLight: Boolean = false, fromLaunch: Boolean = false, pace: LookPace = LookPace.WHOLE) =
        LookLight(LookLightColors(tokensOf(isLight), if (isLight) tokensOf(false) else null, LAUNCH, 148, 596), choice, screen, fromLaunch).also { it.pace = pace }

    /** Every picture of the next [ms], at the pace of a screen. */
    private fun LookLight.film(ms: Int): List<List<LookPass>> = List(ms / 16) { step(16f).map { it.copy() } }

    /** The next step writes over what the last one gave. */
    private fun LookPass.copy() = LookPass(page, panelColor, panelTo).also {
        it.style = style
        shares.copyInto(it.shares)
        it.open = open
        it.column = column
        it.panel = panel
        it.panelFrom = panelFrom
        it.coats += coats
        fronts.copyInto(it.fronts)
        crests.copyInto(it.crests)
        it.much = much
        it.edge = edge
        it.isWhole = isWhole
    }

    private fun LookLight.settle(): List<LookPass> = film(4000).last().also { assertFalse(isMoving) }

    /** How far the front of a look has come. */
    private val LookPass.radius get() = fronts[2]

    @Test
    fun `a number goes to its goal and stays there`() {
        val value = LookValue(0f)
        value.go(10f, 100f, LinearEasing)
        value.step(50f)
        assertEquals(5f, value.now, 0.01f)
        value.step(80f)
        assertEquals(10f, value.now, 0f)
        assertFalse(value.isMoving)
    }

    @Test
    fun `a number that waits begins from where it is by then`() {
        val value = LookValue(1f)
        value.go(0f, 100f, LinearEasing, wait = 50f)
        value.step(40f)
        assertEquals(1f, value.now, 0f)
        value.step(60f)
        assertEquals(0.5f, value.now, 0.01f)
    }

    @Test
    fun `a number that turns back goes on from where it is`() {
        val value = LookValue(0f)
        value.go(10f, 100f, LinearEasing)
        value.step(60f)
        value.go(0f, 100f, LinearEasing)
        assertEquals(6f, value.now, 0.01f)
        value.hurry(20f)
        assertEquals(6f, value.now, 0.01f)
        value.step(20f)
        assertEquals(0f, value.now, 0f)
    }

    @Test
    fun `it begins in the color of the launch image`() {
        val pass = light(fromLaunch = true).step(16f).single()
        assertNull(pass.style)
        assertEquals(LAUNCH, pass.page)
        assertTrue(pass.isWhole)
    }

    @Test
    fun `the opening ends as the still picture of the screen`() {
        for (isLight in listOf(false, true)) for (pace in LookPace.entries) for (choice in listOf(silk, glow, ribbed, none)) {
            val light = light(choice, isLight = isLight, fromLaunch = true, pace = pace)
            light.open(middle)
            light.film(1020)
            light.travel(LookScreen.DETAILS, 1300)
            assertSamePicture(light(choice, isLight = isLight).step(0f), light.settle())
        }
    }

    @Test
    fun `the light theme begins as in the evening and the day comes over it`() {
        val light = light(isLight = true, fromLaunch = true)
        light.open(middle)
        val passes = light.film(500).last()
        assertEquals(listOf(null, false, true), passes.map { it.style?.tokens?.isLight })
        assertTrue(light.used.any { !it.tokens.isLight })
        light.settle()
        assertTrue(light.used.all { it.tokens.isLight })
    }

    @Test
    fun `another pattern comes over the one that is there and ends alone`() {
        val light = light()
        light.show(glow, Offset(530f, 832f))
        val first = light.step(16f)
        assertEquals(listOf(LookPattern.SILK, LookPattern.GLOW), first.map { it.style?.choice?.pattern })
        assertEquals(530f, first.last().fronts[0], 0.5f)
        val last = light.settle()
        assertSamePicture(light(glow).step(0f), last)
    }

    @Test
    fun `without a pattern the last one goes back into the word`() {
        val light = light()
        light.show(none, Offset(290f, 832f))
        val film = light.film(700)
        val radii = film.mapNotNull { passes -> passes.firstOrNull { it.style != null }?.radius }
        assertTrue(radii.isNotEmpty())
        assertTrue(radii.zipWithNext().all { (a, b) -> b <= a })
        assertNull(film.last().single().style)
    }

    @Test
    fun `another color is the same shape drawn once`() {
        val light = light(screen = LookScreen.HOME)
        val hues = LookHue.entries
        light.show(silk.copy(hue = hues[1]), middle)
        light.step(16f)
        light.film(100)
        light.show(silk.copy(hue = hues[2]), middle)
        val pass = light.step(16f).single()
        assertEquals(listOf(hues[1], hues[2]), pass.coats.map { it.choice.hue })
        assertEquals(12, pass.fronts.size)
        val last = light.settle().single()
        assertEquals(hues[2], last.style?.choice?.hue)
        assertTrue(last.coats.isEmpty())
    }

    @Test
    fun `there are never more looks than the device can draw`() {
        val all = listOf(silk, glow, ribbed, none) + LookHue.entries.take(4).map { silk.copy(hue = it) }
        for (pace in LookPace.entries) {
            val light = light(pace = pace)
            var next = 7
            repeat(300) {
                // Always the same row, without a pattern in it.
                next = (next * 31 + 11) % 101
                light.show(all[next % all.size], Offset(next * 19f, 832f))
                for (passes in light.film(16 * (1 + next % 12))) {
                    assertTrue(passes.count { it.style != null } <= pace.most)
                    assertTrue(passes.all { it.coats.size <= LookLight.MOST_COATS })
                    assertTrue(passes.isNotEmpty())
                }
            }
            assertSamePicture(light(light.choice).step(0f), light.settle())
        }
    }

    @Test
    fun `nothing jumps when keys come quickly`() {
        val looks = listOf(glow, ribbed, silk, none, glow, none, ribbed, silk)
        val light = light()
        for ((i, look) in looks.withIndex()) {
            var before = light.step(0f).map { it.copy() }
            light.show(look, Offset(300f + 90 * i, 832f))
            if (i % 3 == 1) light.travel(if (i % 2 == 0) LookScreen.HOME else LookScreen.DETAILS)
            for (passes in light.film(130)) {
                for (pass in passes) {
                    val old = before.lastOrNull { it.style != null && it.style == pass.style } ?: continue
                    // One that begins or goes away as another layer of the same look is not the same thing.
                    if (abs(old.fronts[0] - pass.fronts[0]) > 0.5f) continue
                    for (at in pass.shares.indices) assertEquals(old.shares[at], pass.shares[at], 0.2f)
                    assertEquals(old.panel, pass.panel, 0.2f)
                }
                before = passes
            }
        }
    }

    @Test
    fun `the places of a picture always add up`() {
        val light = light()
        for (screen in listOf(LookScreen.HOME, LookScreen.DETAILS, LookScreen.LIVE, LookScreen.HOME, LookScreen.DETAILS)) {
            light.travel(screen)
            for (passes in light.film(150)) assertEquals(1f, passes.single().shares.sum(), 0.001f)
        }
    }

    @Test
    fun `cut short it is at its place in that time`() {
        val light = light(fromLaunch = true)
        light.open(middle)
        light.film(400)
        light.travel(LookScreen.DETAILS, 240)
        light.hurry(240)
        light.film(260)
        assertSamePicture(light().step(0f), light.step(0f))
        assertFalse(light.isMoving)
    }

    @Test
    fun `skipped in the opening it ends as the look of before on Home`() {
        for (isLight in listOf(false, true)) for (after in listOf(none, glow)) {
            val light = light(isLight = isLight, fromLaunch = true)
            light.open(middle)
            light.film(500)
            light.show(after, middle)
            light.travel(LookScreen.HOME)
            assertSamePicture(light(after, LookScreen.HOME, isLight).step(0f), light.settle())
        }
    }

    @Test
    fun `a look that is not ready comes as soon as it is`() {
        val light = light()
        var isThere = false
        light.has = { it.choice.pattern != LookPattern.GLOW || isThere }
        light.show(glow, middle)
        assertEquals(1, light.film(300).last().size)
        assertEquals(LookPattern.GLOW, light.wished?.choice?.pattern)
        isThere = true
        assertEquals(2, light.step(16f).size)
        assertNull(light.wished)
    }

    @Test
    fun `the real page goes on with it only when it has the same look`() {
        val light = light(screen = LookScreen.HOME)
        val style = light.styleOf(silk)!!
        val spot = LookPattern.SILK.spotOn(LookScreen.HOME)!!
        assertTrue(light.goOn(style, spot))
        assertFalse(light.canGoOn(light.styleOf(glow)!!, LookPattern.GLOW.spotOn(LookScreen.HOME)!!))
        assertFalse(light.canGoOn(style.copy(columnTo = 500), spot))
        // The page has its own panel, so in the end there is none in the light.
        assertEquals(0f, light.settle().single().panel, 0f)
        light.show(none, middle)
        assertFalse(light.canGoOn(style, spot))
        light.film(16)
        assertFalse(light.canGoOn(style, spot))
    }

    @Test
    fun `a surface that comes back shows what was asked for`() {
        val light = light()
        light.show(glow, middle)
        light.travel(LookScreen.HOME)
        light.arrive()
        assertSamePicture(light(glow, LookScreen.HOME).step(0f), light.step(0f))
        assertFalse(light.isMoving)
    }

    @Test
    fun `in a language from right to left it begins at the other side`() {
        val light = light().apply { isRtl = true }
        light.show(glow, Offset(500f, 832f))
        assertEquals(1420f, light.step(0f).last().fronts[0], 0.5f)
    }

    @Test
    fun `the places are those of a screen of 1920 wide`() {
        val light = light().apply { size = androidx.compose.ui.unit.IntSize(3840, 2160) }
        light.show(glow, Offset(1000f, 1600f))
        val fronts = light.step(0f).last().fronts
        assertEquals(500f, fronts[0], 0.5f)
        assertEquals(800f, fronts[1], 0.5f)
    }

    @Test
    fun `the parts of the screen lie next to each other, each with its own panel`() {
        val parts = LookParts()
        fun of(panel: Float, from: Float, column: Float) = LookPass(0, 0, 596).run {
            style = light().styleOf(silk)
            this.panel = panel
            panelFrom = from
            this.column = column
            parts.cut(this)
            List(parts.count) { listOf(parts.left(it), parts.right(it), parts.column(it), parts.panel(it)) }
        }
        assertEquals(listOf(listOf(0f, 1920f, 0f, 0f)), of(0f, 0f, 0f))
        assertEquals(listOf(listOf(0f, 148f, 0f, 0.5f), listOf(148f, 596f, 0f, 0.5f), listOf(596f, 1920f, 0f, 0f)), of(0.5f, 0f, 0f))
        assertEquals(listOf(listOf(0f, 148f, 0f, 0f), listOf(148f, 596f, 1f, 1f), listOf(596f, 1920f, 0f, 0f)), of(1f, 148f, 1f))
        assertEquals(
            listOf(listOf(0f, 70f, 0f, 0f), listOf(70f, 148f, 0f, 1f), listOf(148f, 596f, 0f, 1f), listOf(596f, 1920f, 0f, 0f)), of(1f, 70f, 0f),
        )
    }

    @Test
    fun `every pattern has one large place besides those of the screens`() {
        for (pattern in PATTERNS) {
            val open = pattern.openSpot
            assertNotNull(open)
            assertSame(open, pattern.lightSpots.last())
            assertTrue(LookScreen.entries.none { pattern.spotOn(it) === open })
        }
    }

    @Test
    fun `what is rehearsed has the large place, the ways between screens and a second color`() {
        val light = light()
        for (choice in listOf(silk, glow, ribbed)) {
            val pictures = light.trials(light.styleOf(choice)!!)
            assertTrue(pictures.all { it.size == 2 && it[0].isWhole && it[1].coats.size == 1 })
            assertTrue(pictures.any { it[0].open > 0f && it[0].shares.count { share -> share > 0f } > 1 })
        }
        assertEquals(1, light.step(0f).size)
    }

    @Test
    fun `the time of the heaviest picture says what a device gets`() {
        assertEquals(LookPace.WHOLE, LookLightRenderer.paceOf(7f, 0f))
        assertEquals(LookPace.HALF, LookLightRenderer.paceOf(Float.MAX_VALUE, 7f))
        assertEquals(LookPace.HALF, LookLightRenderer.paceOf(25f, 7f))
        assertEquals(LookPace.CALM, LookLightRenderer.paceOf(60f, 15f))
        assertNull(LookLightRenderer.paceOf(90f, 24f))
    }

    private fun assertSamePicture(expected: List<LookPass>, actual: List<LookPass>) {
        assertEquals(expected.size, actual.size)
        for ((a, b) in expected.zip(actual)) {
            assertEquals(a.style, b.style)
            assertEquals(a.page, b.page)
            assertEquals(a.isWhole, b.isWhole)
            for (at in a.shares.indices) assertEquals(a.shares[at], b.shares[at], 0.001f)
            assertEquals(a.panel, b.panel, 0.001f)
            assertEquals(a.column, b.column, 0.001f)
            assertTrue(b.coats.isEmpty())
        }
    }

    private companion object {
        const val LAUNCH = 0xFF040E0B.toInt()
    }
}
