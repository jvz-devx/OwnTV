package tv.own.owntv.ui.look

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlowStateTest {
    @Test
    fun `critically damped springs converge smoothly to target without overshoot`() {
        val heavy = GlowHeavy(0f, 14f).apply { to = 100f }
        val soft = GlowSoft(0f, 18f).apply { to = 1f }
        repeat(180) {
            heavy.step(1f / 60f)
            soft.step(1f / 60f)
            assertTrue("heavy never overshoots", heavy.x in -0.01f..100.5f)
            assertTrue("soft never overshoots", soft.x in -0.01f..1.01f)
        }
        assertEquals(100f, heavy.x, 0.2f)
        assertEquals(1f, soft.x, 0.002f)
    }

    @Test
    fun `planet signed distance is exact inside, on, and outside the rim`() {
        val p = GlowPlanet()
        p.put(px = 1000f, py = 500f, r = 400f, thDeg = 0f, width = 0.5f, anchor = 1f)
        // Lit point is at (1000, 500), outward normal (+1, 0), center is at (600, 500).
        assertEquals(0f, p.d(1000f, 500f), 0.01f)
        assertEquals(50f, p.d(1050f, 500f), 0.01f)
        assertEquals(-50f, p.d(950f, 500f), 0.01f)
        assertEquals(-400f, p.d(600f, 500f), 0.05f)
        // Top of circle at (600, 100) lies on the rim.
        assertEquals(0f, p.d(600f, 100f), 0.05f)
    }

    @Test
    fun `menu down and menu up settle into matching rest poses`() {
        val state = GlowState()
        val home = LookPage(LookScreen.HOME, id = 1, place = 1, originY = 260f)
        val movies = LookPage(LookScreen.LISTS, id = 2, place = 5, originY = 560f)

        state.reset(LookScreen.HOME, hasColumn = false)
        state.transition(home, movies, hasColumn = true)
        assertEquals(GlowState.MODE_DOWN, state.mode)
        assertTrue(state.isChanging)
        repeat(180) { state.step(1f / 60f) }
        assertTrue("settled at rest", state.atRest)
        assertEquals(GlowState.RD[0], state.cur.lx, 30f)
        assertEquals(GlowState.RD[1], state.cur.ly, 25f)
        assertEquals(1f, state.pan.x, 0.02f)

        state.transition(movies, home, hasColumn = false)
        assertEquals(GlowState.MODE_UP, state.mode)
        repeat(180) { state.step(1f / 60f) }
        assertTrue("settled at rest after up", state.atRest)
        assertEquals(GlowState.RL[0], state.cur.lx, 30f)
        assertEquals(GlowState.RL[1], state.cur.ly, 25f)
        assertEquals(0f, state.pan.x, 0.02f)
    }

    @Test
    fun `interrupting mid-transition and rapid double-tap never jump`() {
        val state = GlowState()
        val p0 = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 260f)
        val p1 = LookPage(LookScreen.LIVE, id = 1, place = 2, originY = 340f)
        val p2 = LookPage(LookScreen.LISTS, id = 2, place = 5, originY = 560f)
        val p3 = LookPage(LookScreen.SETTINGS, id = 3, place = 9, originY = 860f)

        state.reset(LookScreen.HOME, hasColumn = false)
        state.transition(p0, p1, hasColumn = true)
        // Step partway through (about 400 ms, the new light is up), then interrupt with next step.
        repeat(24) { state.step(1f / 60f) }
        val prevLx = state.cur.lx
        val prevLy = state.cur.ly
        val prevI = state.cur.intensity.x

        state.transition(p1, p2, hasColumn = true)
        // Old planet carries the interrupted planet's exact position and fades from its exact intensity.
        assertEquals(prevLx, state.old.lx, 0.01f)
        assertEquals(prevLy, state.old.ly, 0.01f)
        assertEquals(prevI, state.old.intensity.x, 0.01f)
        assertEquals("new planet starts at zero intensity (no pop)", 0f, state.cur.intensity.x, 0.001f)

        // Rapid double-tap 1 frame later: old planet stays intact while still dominant.
        state.step(1f / 60f)
        val oldIBefore = state.old.intensity.x
        val oldLxBefore = state.old.lx
        val newIBefore = state.cur.intensity.x
        state.transition(p2, p3, hasColumn = true)
        assertEquals("dominant fading planet is not snapped off (old $oldIBefore new $newIBefore first $prevI)", oldLxBefore, state.old.lx, 0.5f)
        assertEquals(oldIBefore, state.old.intensity.x, 0.05f)

        // Film open interrupted immediately by Back reverses cleanly without swapping away the visible ring.
        repeat(120) { state.step(1f / 60f) }
        val film = LookPage(LookScreen.DETAILS, id = 10, place = 10, originY = 400f)
        state.transition(p3, film, hasColumn = false)
        repeat(8) { state.step(1f / 60f) }
        val filmX = state.cur.lx
        val filmY = state.cur.ly
        state.transition(film, p3, hasColumn = true)
        assertEquals(GlowState.MODE_FILM_BACK, state.mode)
        assertEquals("cur stays at same lit point on reversal", filmX, state.cur.lx, 1f)
        assertEquals(filmY, state.cur.ly, 1f)
    }

    @Test
    fun `clock wraps cleanly at 1000 seconds without NaN or discontinuity`() {
        val state = GlowState()
        state.reset(LookScreen.HOME, hasColumn = false)
        // Advance past the 1000 s wrap boundary.
        repeat(20_500) { state.step(0.05f) }
        assertTrue(state.t >= 0f && state.t < GlowState.TIME_WRAP)
        val xBefore = state.cur.lx
        val yBefore = state.cur.ly
        state.step(1f / 60f)
        assertFalse(state.cur.lx.isNaN())
        assertFalse(state.cur.ly.isNaN())
        assertTrue("smooth across wrap", hypot(state.cur.lx - xBefore, state.cur.ly - yBefore) < 5f)
    }

    @Test
    fun `fill populates finite uniform buffers for both levels`() {
        val state = GlowState()
        val p0 = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 260f)
        val p1 = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 500f)
        state.reset(LookScreen.HOME, hasColumn = false)
        state.transition(p0, p1, hasColumn = true)
        repeat(15) { state.step(1f / 60f) }

        for (lightLevel in listOf(false, true)) {
            state.fill(lightLevel)
            assertTrue(state.u.all { it.isFinite() })
            assertTrue(state.eA.all { it.isFinite() })
            assertTrue(state.eB.all { it.isFinite() })
            assertTrue(state.kR.all { it.isFinite() })
            assertTrue(state.z1.all { it.isFinite() })
            assertTrue(state.far.all { it.isFinite() })
            assertTrue(state.haloPos.all { it.isFinite() })
            assertTrue(state.haloRot.all { it.isFinite() })
        }
    }

    @Test
    fun `slow frames never make the light jump to extremes`() {
        val pages = listOf(LookScreen.HOME, LookScreen.LISTS, LookScreen.DETAILS, LookScreen.LISTS, LookScreen.SETTINGS, LookScreen.LIVE)
            .mapIndexed { i, screen -> LookPage(screen, id = i, place = (i * 5) % 7, originY = 200f + 120f * i) }
        // 50 ms is the longest step there is; a TV that is busy gives many of those in a row, and sometimes a normal one.
        for (dt in floatArrayOf(1f / 60f, 1f / 40f, 1f / 30f, 1f / 24f, 0.05f)) for (every in 2..12) {
            val state = GlowState()
            for (i in 0 until 60) {
                val from = pages[i % pages.size]
                val to = pages[(i + 1) % pages.size]
                state.transition(from, to, hasColumn = i % 2 == 0)
                repeat(every) { n ->
                    state.step(if (n % 5 == 4) 1f / 60f else dt)
                    for (p in arrayOf(state.cur, state.old)) {
                        val at = "dt $dt every $every change $i step $n"
                        assertTrue("$at: light ${p.intensity.x}", p.intensity.x in -0.05f..1.4f)
                        assertTrue("$at: bead ${p.bead.x}", p.bead.x in -0.05f..1.3f)
                        assertTrue("$at: radius ${p.radius}", p.radius in 4f..4000f)
                        assertTrue("$at: place ${p.lx} ${p.ly}", abs(p.lx) < 6000f && abs(p.ly) < 6000f)
                    }
                    assertTrue("fade ${state.fade.x}", state.fade.x in 0f..40f)
                    assertTrue("halo ${state.halo.x}", state.halo.x in -0.05f..0.6f)
                }
            }
        }
    }

    @Test
    fun `GlowLut produces zero at v=0 and valid light or absorption for dark and light themes`() {
        val choice = LookChoice(LookPattern.GLOW, hue = LookHue.TEAL, strength = LookStrength.NORMAL)
        val darkOut = IntArray(GlowLut.SIZE)
        val lightOut = IntArray(GlowLut.SIZE)

        GlowLut.fill(choice, tintHue = LookHue.ORANGE, tokens = DARK, out = darkOut)
        GlowLut.fill(choice, tintHue = LookHue.ORANGE, tokens = tokensOf(isLight = true), out = lightOut)

        // Column 0 must be exact zero (no additive light in dark, no absorption in light) across all 16 rows.
        for (row in 0 until GlowLut.HEIGHT) {
            val d0 = darkOut[row * GlowLut.WIDTH] and 0x3FFFFFFF
            val l0 = lightOut[row * GlowLut.WIDTH] and 0x3FFFFFFF
            assertEquals("dark col 0 row $row is black", 0, d0)
            assertEquals("light col 0 row $row has zero absorption", 0, l0)
        }

        // Bright end of row 0 (teal) and row 15 (orange tint) must be non-zero and distinct in hue.
        fun channels(packed: Int) = Triple(packed and 1023, packed shr 10 and 1023, packed shr 20 and 1023)
        val (dTr, dTg, dTb) = channels(darkOut[180])
        val (dFr, dFg, dFb) = channels(darkOut[15 * GlowLut.WIDTH + 180])
        assertTrue("dark teal is bright", dTg > 100 && dTb > 100)
        assertTrue("dark orange tint shifts red above blue", dFr > dFb && abs(dFr - dTr) > 80)

        val (lTr, lTg, lTb) = channels(lightOut[180])
        val (lFr, lFg, lFb) = channels(lightOut[15 * GlowLut.WIDTH + 180])
        assertTrue("light teal absorbs red more than cyan", lTr > lTg && lTr > 40)
        assertTrue("light orange tint absorbs blue more than red", lFb > lFr && abs(lFb - lTb) > 40)
    }
}
