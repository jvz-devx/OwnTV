package tv.own.owntv.ui.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RibbedStateTest {

    @Test
    fun `reset sets corner rest pose and hides menu strip on non-menu screens`() {
        val state = RibbedState()
        state.reset(LookPage(LookScreen.HOME, id = 0, place = 1), hasColumn = true)
        assertTrue(state.atRest)
        assertFalse(state.isChanging)
        assertEquals(1f, state.stripAlpha, 1e-4f)
        assertEquals(1f, state.menuThere, 1e-4f)
        assertTrue(state.panelUniform)
        assertEquals(1f, state.pap[0], 1e-4f)

        state.fillGrid(allLit = false)
        assertTrue("resting corner culls left slats: litK0=${state.litK0}", state.litK0 >= 15)
        assertTrue("resting corner culls upper rows: litY0=${state.litY0}", state.litY0 >= 650f)

        for (screen in listOf(LookScreen.DETAILS, LookScreen.PROFILES, LookScreen.PROGRAMMES, LookScreen.PLAYER)) {
            state.reset(LookPage(screen), hasColumn = false)
            assertEquals("no menu strip on $screen", 0f, state.stripAlpha, 1e-4f)
            assertEquals("menuThere zero on $screen", 0f, state.menuThere, 1e-4f)
            assertEquals("column hidden on $screen", 0f, state.pap[0], 1e-4f)
        }
    }

    @Test
    fun `menu down rolls light drop with splitting lines and settles back to rest`() {
        val state = RibbedState()
        val home = LookPage(LookScreen.HOME, id = 0, place = 1, originY = 260f)
        val lists = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 542f)

        state.reset(home, hasColumn = true)
        state.transition(home, lists, hasColumn = true)
        assertEquals(RibbedState.TYPE_DOWN, state.type)
        assertTrue(state.linesActive)
        assertTrue(state.isChanging)
        assertEquals(RibbedState.FIELD_DISC, state.fieldVariant())

        repeat(15) { state.step(1f / 60f) }
        state.prepareEdges()
        assertEquals(0f, state.sd[0], 1e-3f)
        assertEquals(RibbedState.W, state.sd[25], 1e-3f)
        for (i in 1..25) {
            assertTrue("sd monotonic at $i", state.sd[i] >= state.sd[i - 1])
        }

        repeat(150) { state.step(1f / 60f) }
        assertTrue("menu down settles at rest", state.atRest)
        assertFalse(state.linesActive)
        assertEquals(1f, state.stripAlpha, 0.02f)
        assertTrue(state.panelUniform)
        assertEquals(1f, state.pap[0], 0.02f)

        state.fillGrid(allLit = false)
        assertTrue("settled corner stays tightly culled", state.litK0 >= 15 && state.litY0 >= 650f)
    }

    @Test
    fun `menu up to Live TV runs falling blade and dims inner end first to avoid split corners`() {
        val state = RibbedState()
        val lists = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 542f)
        val live = LookPage(LookScreen.LIVE, id = 2, place = 1, originY = 264f)

        state.reset(lists, hasColumn = true)
        state.transition(lists, live, hasColumn = true)
        assertEquals(RibbedState.TYPE_UP, state.type)
        assertTrue(state.linesActive)

        // Early blade (e ~ 0.15 s): blade active, inner fade not started yet.
        repeat(9) { state.step(1f / 60f) }
        assertEquals(RibbedState.FIELD_BLADE, state.fieldVariant())
        assertTrue(state.hasFrontLight())
        assertEquals(0f, state.bladeInnerStart, 1e-3f)
        assertEquals(90f, state.bladeInnerEnd, 1e-3f)

        // Around 7.43 s in the demo (e ~ 0.30..0.37 s): inner/left end fades out first while outer tip curves into corner.
        repeat(12) { state.step(1f / 60f) } // total 21 frames = 0.35 s
        assertTrue("inner blade start advanced past 900 px: ${state.bladeInnerStart}", state.bladeInnerStart > 900f)
        assertTrue("inner blade fade window stays positive", state.bladeInnerEnd > state.bladeInnerStart)

        repeat(160) { state.step(1f / 60f) }
        assertTrue("Live TV settles at rest", state.atRest)
        assertFalse(state.hasFrontLight())
        assertEquals(1f, state.pap[0], 0.02f)
    }

    @Test
    fun `film open sweeps curtain and tint, film back closes frame and cools back`() {
        val state = RibbedState()
        val lists = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 542f)
        val film = LookPage(LookScreen.DETAILS, id = 10, place = 10, originY = 330f)

        state.reset(lists, hasColumn = true)
        state.transition(lists, film, hasColumn = false)
        assertEquals(RibbedState.TYPE_FILM, state.type)

        repeat(10) { state.step(1f / 60f) }
        assertEquals(RibbedState.FIELD_CURTAIN, state.fieldVariant())
        assertTrue(state.hasFrontLight())

        repeat(140) { state.step(1f / 60f) }
        assertTrue(state.atRest)
        assertEquals(1f, state.fire, 0.02f)
        assertTrue("left glow warm on film page", state.leftGlow > 0.8f)
        assertEquals(0f, state.stripAlpha, 0.02f)
        assertEquals(0f, state.pap[0], 0.02f)

        state.transition(film, lists, hasColumn = true)
        assertEquals(RibbedState.TYPE_FILM_BACK, state.type)
        repeat(8) { state.step(1f / 60f) }
        assertEquals(RibbedState.FIELD_BACK, state.fieldVariant())
        assertTrue(state.hasFrontLight())

        repeat(150) { state.step(1f / 60f) }
        assertTrue(state.atRest)
        assertEquals("cooled back to user hue", 0f, state.fire, 0.02f)
        assertEquals("left glow cleared", 0f, state.leftGlow, 0.02f)
        assertEquals("menu strip returned", 1f, state.stripAlpha, 0.02f)
        assertEquals("column panel returned", 1f, state.pap[0], 0.02f)

        // External tint shifts fire smoothly without resetting state.
        state.setTint(true)
        repeat(90) { state.step(1f / 60f) }
        assertTrue("external tint warmed fire: ${state.fire}", state.fire > 0.95f)
        state.setTint(false)
        repeat(90) { state.step(1f / 60f) }
        assertTrue("clearing tint cooled fire: ${state.fire}", state.fire < 0.05f)
    }

    @Test
    fun `rapid interrupts and 30 Hz stepping keep all physics and grid values finite`() {
        val state = RibbedState()
        val home = LookPage(LookScreen.HOME, id = 0, place = 1, originY = 260f)
        val lists = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 542f)
        val live = LookPage(LookScreen.LIVE, id = 2, place = 2, originY = 358f)
        val film = LookPage(LookScreen.DETAILS, id = 3, place = 9, originY = 330f)

        state.reset(home, hasColumn = true)
        val sequence = listOf(
            home to lists,
            lists to live,
            live to film,
            film to home,
            home to lists,
        )
        for ((from, to) in sequence) {
            state.transition(from, to, hasColumn = to.screen != LookScreen.DETAILS)
            repeat(8) {
                state.step(1f / 30f)
                state.fillGrid(allLit = state.hasFrontLight())
                state.prepareEdges()
            }
        }
        // Large dt spike clamped at 0.05 s must stay stable thanks to <=120 Hz substepping.
        repeat(40) { state.step(0.10f) }
        state.fillGrid(allLit = false)

        for (v in state.gridData) assertTrue("gridData finite", v.isFinite())
        for (v in state.span) assertTrue("span finite", v.isFinite())
        for (v in state.sd) assertTrue("sd finite", v.isFinite())
        for (v in state.eb) assertTrue("eb finite", v.isFinite())
        for (v in state.pap) assertTrue("pap in 0..1", v.isFinite() && v in 0f..1f)
        for (d in state.discs) {
            assertTrue(d.x.isFinite() && d.y.isFinite() && d.radius.isFinite())
        }
    }

    @Test
    fun `clock wraps cleanly at TIME_WRAP`() {
        val state = RibbedState()
        state.reset(LookPage(LookScreen.HOME), hasColumn = true)
        state.jumpClockForTest(RibbedState.TIME_WRAP - 0.1f)
        repeat(12) { state.step(1f / 60f) } // +0.2 s -> wraps cleanly past 3600 s
        assertTrue("clock wrapped into [0, TIME_WRAP): ${state.time}", state.time >= 0f && state.time < RibbedState.TIME_WRAP)
        assertTrue("clock landed near 0.1 s after wrap: ${state.time}", state.time < 1f)
        assertTrue(state.discs[0].x.isFinite() && state.discs[0].y.isFinite())
    }

    @Test
    fun `RibbedLut builds dark and light LUTs, folded light tier, edge, noise, and menu strip`() {
        val choice = LookChoice(pattern = LookPattern.RIBBED, hue = LookHue.TEAL, movement = LookMovement.MOVING)

        for (isLight in listOf(false, true)) {
            val tokens = tokensOf(isLight)
            val bundle = RibbedLut.Bundle()
            RibbedLut.fill(choice, LookHue.ORANGE, tokens, bundle)

            // Peak bright stop has non-zero color channels and valid 10-bit packing.
            val peakIdx = (0 until RibbedLut.LUT_WIDTH).maxBy { val v = bundle.lutFull[it]; (v and 1023) + (v ushr 10 and 1023) + (v ushr 20 and 1023) }
            val fullPx = bundle.lutFull[peakIdx]
            val lightPx = bundle.lutLight[peakIdx]
            val fr = fullPx and 1023
            val fg = fullPx ushr 10 and 1023
            val fb = fullPx ushr 20 and 1023
            assertTrue("non-zero peak LUT color (isLight=$isLight)", fr + fg + fb > 50)
            assertEquals("alpha bits set to 3", 3, fullPx ushr 30 and 3)

            // Level 1 folded LUT upper half is >= Level 0 upper half on every channel.
            val lr = lightPx and 1023
            val lg = lightPx ushr 10 and 1023
            val lb = lightPx ushr 20 and 1023
            assertTrue("folded light LUT r >= full", lr >= fr)
            assertTrue("folded light LUT g >= full", lg >= fg)
            assertTrue("folded light LUT b >= full", lb >= fb)

            for (c in 0 until 3) {
                assertTrue(bundle.paleBase[c].isFinite() && bundle.paleBase[c] > 0f)
                assertTrue(bundle.paleTint[c].isFinite() && bundle.paleTint[c] > 0f)
            }

            // Menu strip bakes directly from LookRecipes.ribbedStrip with opaque alpha and ribbed variation.
            val strip = ByteArray(RibbedLut.STRIP_WIDTH * RibbedLut.STRIP_HEIGHT * 4)
            RibbedLut.bakeMenuStrip(choice, tokens, ::asset, strip)
            var minLum = 255
            var maxLum = 0
            for (i in 0 until RibbedLut.STRIP_WIDTH * RibbedLut.STRIP_HEIGHT) {
                val r = strip[i * 4].toInt() and 255
                val g = strip[i * 4 + 1].toInt() and 255
                val b = strip[i * 4 + 2].toInt() and 255
                val a = strip[i * 4 + 3].toInt() and 255
                assertEquals(255, a)
                val lum = (r * 3 + g * 6 + b) / 10
                if (lum < minLum) minLum = lum
                if (lum > maxLum) maxLum = lum
            }
            assertTrue("menu strip shows visible rib contrast (isLight=$isLight): $minLum..$maxLum", maxLum - minLum > 8)
        }

        val edge = IntArray(RibbedLut.EDGE_WIDTH)
        RibbedLut.fillEdge(edge)
        val e0 = edge[0] and 1023
        val eLast = edge[RibbedLut.EDGE_WIDTH - 1] and 1023
        assertTrue("edge glint decays from slat border ($e0 -> $eLast)", e0 > 700 && eLast < 5)

        val noise = ByteArray(RibbedLut.NOISE_SIZE * RibbedLut.NOISE_SIZE * 2)
        RibbedLut.fillNoise(noise)
        var nMin = 255
        var nMax = 0
        for (b in noise) {
            val v = b.toInt() and 255
            if (v < nMin) nMin = v
            if (v > nMax) nMax = v
        }
        assertTrue("noise spans broad range: $nMin..$nMax", nMax - nMin > 80)
    }
}
