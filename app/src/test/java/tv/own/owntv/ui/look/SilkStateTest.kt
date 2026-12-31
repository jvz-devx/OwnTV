package tv.own.owntv.ui.look

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilkStateTest {

    @Test
    fun `spline samples endpoints smoothly and never produces NaN`() {
        val tx = FloatArray(1400)
        val ty = FloatArray(1400)
        val cx = floatArrayOf(138f, 300f, 900f, 1800f, 1880f)
        val cy = floatArrayOf(542f, 396f, 136f, 200f, 900f)
        val line = SilkLine().make(cx, cy, 5, 20, tx, ty)
        assertTrue(line.length > 1500f)
        assertTrue(line.n in 50..SilkLine.PT)

        line.at(0f)
        assertEquals(cx[0], line.gx, 1f)
        assertEquals(cy[0], line.gy, 1f)
        line.at(line.length)
        // The points stand one step apart, so the last one is at most a step before the end.
        assertEquals(cx[4], line.gx, SilkLine.QS)
        assertEquals(cy[4], line.gy, SilkLine.QS)

        for (i in 0..20) {
            line.at(line.length * i / 20f)
            assertTrue(line.gx.isFinite() && line.gy.isFinite())
        }
        assertTrue(line.slope(line.length * 0.5f).isFinite())
    }

    @Test
    fun `menu down and menu up settle into their destination rest poses`() {
        val state = SilkState()
        val home = LookPage(LookScreen.HOME, id = 0, place = 1, originY = 260f)
        val movies = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 542f)
        val live = LookPage(LookScreen.LIVE, id = 2, place = 2, originY = 358f)

        state.reset(home, hasColumn = true)
        assertTrue(state.isLying())

        state.transition(home, movies, hasColumn = true)
        assertEquals(SilkState.EVENT_PAGE, state.eventType)
        assertEquals(1, state.eventDir)
        assertTrue(state.isChanging)
        repeat(180) { state.step(1f / 60f) }
        assertTrue("settled at rest on Movies", state.isLying())
        assertEquals(state.restList.x[0], state.cur.x[0], 45f)
        assertEquals(state.restList.y[0], state.cur.y[0], 45f)
        assertEquals(1f, state.columnAlpha, 0.02f)

        state.transition(movies, live, hasColumn = true)
        assertEquals(-1, state.eventDir)
        // Check repaired 7.35 s Live TV rising reflection bridges up to underside of first row (y=218) at q=0.24 s.
        repeat(14) { state.step(1f / 60f) }
        assertTrue("rising Live TV haze is active around q=0.23 s", state.hazeActive && state.hazeAlpha > 0.04f)
        val hazeTop = state.hazeY - state.hazeRy
        assertTrue("haze reaches up to underside of first Live TV row (y=218): top=$hazeTop", hazeTop <= 218f)

        repeat(180) { state.step(1f / 60f) }
        assertTrue("settled at rest on Live TV", state.isLying())
        assertEquals(state.restLive.x[0], state.cur.x[0], 45f)
        assertEquals(state.restLive.y[0], state.cur.y[0], 45f)
    }

    @Test
    fun `film open burns to tint hue and film back reverses continuously without swapping away`() {
        val state = SilkState()
        val movies = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 542f)
        val film = LookPage(LookScreen.DETAILS, id = 10, place = 10, originY = 330f)

        state.reset(movies, hasColumn = true)
        state.transition(movies, film, hasColumn = false)
        assertEquals(SilkState.EVENT_FILM, state.eventType)
        repeat(150) { state.step(1f / 60f) }
        assertTrue(state.isLying())
        assertEquals(0f, state.columnAlpha, 0.02f)
        val filmRibbon = state.cur
        assertTrue("film cloth is tinted", filmRibbon.hue(filmRibbon.s) > 0.9f)

        val tipBeforeX = filmRibbon.x[SilkState.N - 1]
        val tipBeforeY = filmRibbon.y[SilkState.N - 1]
        state.transition(film, movies, hasColumn = true)
        assertEquals(SilkState.EVENT_FILM_BACK, state.eventType)
        assertEquals("reuses the same ribbon in goHome mode", filmRibbon, state.cur)
        assertEquals(SilkRibbon.MODE_HOME, state.cur.mode)
        // Reversed chain starts from the exact prior upper end without jumping.
        assertEquals(tipBeforeX, state.cur.x[0], 0.5f)
        assertEquals(tipBeforeY, state.cur.y[0], 0.5f)

        repeat(180) { state.step(1f / 60f) }
        assertTrue(state.isLying())
        assertEquals(1f, state.columnAlpha, 0.02f)
        assertTrue("film return cools back to user hue", state.cur.hue(state.cur.s) < 0.05f)

        // Explicit film tint smoothly shifts tintMix up and back down.
        state.setTint(true)
        assertTrue(state.isChanging)
        repeat(90) { state.step(1f / 60f) }
        assertTrue(state.tintMix > 0.95f)
        state.setTint(false)
        repeat(90) { state.step(1f / 60f) }
        assertTrue(state.tintMix < 0.05f)
    }

    @Test
    fun `interrupting mid-flight and frantic taps keep all ribbons finite and bounded`() {
        val state = SilkState()
        val pages = listOf(
            LookPage(LookScreen.HOME, id = 0, place = 1, originY = 256f),
            LookPage(LookScreen.LIVE, id = 1, place = 2, originY = 332f),
            LookPage(LookScreen.LISTS, id = 2, place = 4, originY = 484f),
            LookPage(LookScreen.SETTINGS, id = 3, place = 8, originY = 788f),
        )
        state.reset(pages[0], hasColumn = true)

        // Rapid interrupts across all directions and destinations.
        for (i in 1..12) {
            val from = pages[(i - 1) % pages.size]
            val to = pages[i % pages.size]
            val prevCur = state.cur
            val prevLight = prevCur.light
            state.transition(from, to, hasColumn = to.screen != LookScreen.SETTINGS)
            // Previous ribbon fades smoothly instead of snapping off.
            assertTrue(prevCur.gone || prevCur === state.cur)
            if (prevCur !== state.cur && prevLight > 0.02f) {
                assertEquals(prevLight, prevCur.light, 0.01f)
            }
            repeat(6) {
                state.step(1f / 30f) // Verify stability even at 30 Hz step sizes.
                state.pack()
                assertTrue(state.ribbonData.all { it.isFinite() })
                assertTrue(state.bloomSpans.all { it.isFinite() })
                val activeCount = state.ribbonDrawn.count { it }
                assertTrue("capped at ${SilkState.MAX_ACTIVE_RIBBONS} active ribbons", activeCount <= SilkState.MAX_ACTIVE_RIBBONS)
            }
        }
        // Bloom spans always stay within [0, 1920] with lo <= hi.
        for (j in 0 until SilkState.BLOOM_ROWS) {
            val lo = state.bloomSpans[2 * j]
            val hi = state.bloomSpans[2 * j + 1]
            assertTrue(lo in 0f..1920f && hi in 0f..1920f && lo <= hi)
        }
    }

    @Test
    fun `clock wraps cleanly at TIME_WRAP without NaN or jump`() {
        val state = SilkState()
        state.reset(LookPage(LookScreen.HOME), hasColumn = true)
        repeat(126_000) { state.step(0.05f) }
        assertTrue(state.time >= 0f && state.time < SilkState.TIME_WRAP)
        val x0 = state.cur.x[0]
        val y0 = state.cur.y[0]
        state.step(1f / 60f)
        assertFalse(state.cur.x[0].isNaN())
        assertFalse(state.cur.y[0].isNaN())
        assertTrue(hypot(state.cur.x[0] - x0, state.cur.y[0] - y0) < 10f)
    }

    @Test
    fun `SilkLut builds valid dark luminous ramps and light absorption ramps for hues and tints`() {
        val choice = LookChoice(LookPattern.SILK, hue = LookHue.TEAL, strength = LookStrength.NORMAL)
        val darkPal = SilkLut.Palette()
        val lightPal = SilkLut.Palette()

        SilkLut.fill(choice, tintHue = LookHue.ORANGE, tokens = DARK, out = darkPal)
        SilkLut.fill(choice, tintHue = LookHue.ORANGE, tokens = tokensOf(isLight = true), out = lightPal)

        fun channels(packed: Int) = Triple(packed and 1023, packed shr 10 and 1023, packed shr 20 and 1023)

        // Light theme col 0 has zero absorption across both rows (exact light paper page).
        assertEquals(0, lightPal.texels[0] and 0x3FFFFFFF)
        assertEquals(0, lightPal.texels[SilkLut.WIDTH] and 0x3FFFFFFF)

        // Dark theme bright end of row 0 (teal) vs row 1 (orange tint).
        val (dTr, dTg, dTb) = channels(darkPal.texels[200])
        val (dFr, dFg, dFb) = channels(darkPal.texels[SilkLut.WIDTH + 200])
        assertTrue("dark teal is luminous cyan-green", dTg > 300 && dTb > 300)
        assertTrue("dark orange tint shifts red above blue", dFr > dFb && abs(dFr - dTr) > 150)

        // Light theme absorbs red for teal and absorbs blue for orange tint.
        val (lTr, lTg, lTb) = channels(lightPal.texels[200])
        val (lFr, lFg, lFb) = channels(lightPal.texels[SilkLut.WIDTH + 200])
        assertTrue("light teal absorbs red more than green/blue", lTr > lTg && lTr > 80)
        assertTrue("light orange tint absorbs blue more than red", lFb > lFr && abs(lFb - lTb) > 80)
    }
}
