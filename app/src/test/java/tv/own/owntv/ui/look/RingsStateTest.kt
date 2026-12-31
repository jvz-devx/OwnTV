package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.exp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingsStateTest {

    @Test
    fun `RingsLut writes exact page color at tone 0 and distinct pigments in dark and light themes`() {
        val choice = LookChoice(LookPattern.RINGS, hue = LookHue.TEAL, second = LookHue.ORANGE, strength = LookStrength.NORMAL)
        val bits = IntArray(RingsLut.SLOT_SIZE)
        val floats = FloatArray(RingsLut.SLOT_SIZE * 3)
        val pigments = RingsPigments()

        for (isLight in listOf(false, true)) {
            val tokens = tokensOf(isLight)
            val pgR = (tokens.page shr 16 and 255) / 255f
            val pgG = (tokens.page shr 8 and 255) / 255f
            val pgB = (tokens.page and 255) / 255f
            RingsLut.pigments(choice, tokens, pigments)
            RingsLut.fillRows(pigments, tokens.page, bits, floats, 0, RingsLut.HEIGHT)

            for (row in 0 until RingsLut.HEIGHT) {
                val o = row * RingsLut.WIDTH
                assertEquals("light=$isLight row=$row tone 0 R", pgR, floats[o * 3], 1e-4f)
                assertEquals("light=$isLight row=$row tone 0 G", pgG, floats[o * 3 + 1], 1e-4f)
                assertEquals("light=$isLight row=$row tone 0 B", pgB, floats[o * 3 + 2], 1e-4f)
                assertEquals("alpha bits are 3", 3, bits[o] ushr 30)
            }

            // Primary pigment row (row 0) vs second pigment row (row 63) at mid-high tone must differ cleanly.
            val p0 = bits[160]
            val p1 = bits[(RingsLut.HEIGHT - 1) * RingsLut.WIDTH + 160]
            val r0 = p0 and 1023
            val b0 = p0 shr 20 and 1023
            val r1 = p1 and 1023
            val b1 = p1 shr 20 and 1023
            assertTrue("light=$isLight teal vs orange differ", abs(r1 - r0) + abs(b1 - b0) > 80)
        }
    }

    @Test
    fun `RingsLut tinted keeps colorless looks grey and drops second when near film hue`() {
        val greyTokens = LookTokens(paletteOf(isLight = false), Color.White)
        val greyChoice = LookChoice(LookPattern.RINGS, hue = null, second = null)
        assertEquals(greyChoice, RingsLut.tinted(LookHue.ORANGE, greyChoice, greyTokens))

        val own = LookChoice(LookPattern.RINGS, hue = LookHue.TEAL, second = LookHue.BLUE)
        val near = RingsLut.tinted(LookHue.TEAL, own, DARK)
        assertEquals(LookHue.TEAL, near.hue)
        assertEquals("near film hue falls back to automatic second", null, near.second)

        val far = RingsLut.tinted(LookHue.ORANGE, own, DARK)
        assertEquals(LookHue.ORANGE, far.hue)
        assertTrue("far film hue shifts second hue", far.second != null && far.second != LookHue.BLUE)
    }

    @Test
    fun `RingsColorSlots caches slots and builds new palettes incrementally without overwriting held slots`() {
        val slots = RingsColorSlots()
        val c0 = LookChoice(LookPattern.RINGS, hue = LookHue.TEAL)
        val c1 = LookChoice(LookPattern.RINGS, hue = LookHue.ORANGE)
        val c2 = LookChoice(LookPattern.RINGS, hue = LookHue.VIOLET)

        assertEquals(-1, slots.want(c0, DARK))
        val s0 = slots.finishNow { false }
        assertEquals(0, s0)
        assertEquals("cached hit", s0, slots.want(c0, DARK))

        // Incremental work in slices of 8 rows takes exactly 8 steps for 64 rows.
        assertEquals(-1, slots.want(c1, DARK))
        var done = -1
        for (step in 1..8) {
            done = slots.work(8) { it == s0 }
            if (step < 8) assertEquals(-1, done)
        }
        assertTrue("picked non-held slot", done in 0 until RingsLut.SLOTS && done != s0)

        // Third palette also avoids both held slots.
        assertEquals(-1, slots.want(c2, DARK))
        val s2 = slots.finishNow { it == s0 || it == done }
        assertTrue(s2 != s0 && s2 != done)
    }

    @Test
    fun `StillTint leaves page color intact for Rings in both themes`() {
        for (isLight in listOf(false, true)) {
            val tokens = tokensOf(isLight)
            val choice = LookChoice(LookPattern.RINGS)
            val other = choice.tinted(LookHue.ORANGE, tokens)!!
            val tint = StillTint.of(choice, other, tokens)
            assertEquals("light=$isLight", tokens.page, tint.on(Color(tokens.page)).toArgb())
        }
    }

    @Test
    fun `all Rings scenes and seeds compile to valid finite parameters`() {
        val out = DoubleArray(RingsIdx.N)
        val sampleSeeds = intArrayOf(0, 1, 2, 3, 7, 42, 100, 199, 200)
        for (scene in RingsSceneId.entries) {
            for (seed in sampleSeeds) {
                for (isLight in listOf(false, true)) {
                    for (strength in LookStrength.entries) {
                        RingsScenes.compile(out, scene, isLight, seed, strength)
                        assertTrue("$scene s=$seed light=$isLight $strength finite", out.all { it.isFinite() })
                        assertTrue("$scene s=$seed radius > 50", exp(out[RingsIdx.SIZE]) > 50.0)
                        assertTrue("$scene s=$seed squash in bounds", out[RingsIdx.SQUASH] in 0.18..1.0)
                        for (b in 0 until RingsIdx.BANDS) {
                            assertTrue("$scene s=$seed band $b width >= 0", out[RingsIdx.B0 + b * RingsIdx.BN] >= 0.0)
                        }
                    }
                }
            }
        }
        assertEquals(RingsSceneId.LIST, RingsScenes.sceneFor(LookPage(LookScreen.LIVE, isGuide = true)))
        assertEquals(RingsSceneId.LIVE, RingsScenes.sceneFor(LookPage(LookScreen.LIVE, isGuide = false)))
    }

    @Test
    fun `directional page transitions settle cleanly and vary seeds across visits`() {
        val state = RingsState()
        val home = LookPage(LookScreen.HOME, id = 1, place = 1, originY = 260f)
        val lists = LookPage(LookScreen.LISTS, id = 2, place = 4, originY = 480f)
        val live = LookPage(LookScreen.LIVE, id = 3, place = 2, originY = 340f)
        val film = LookPage(LookScreen.DETAILS, id = 4, place = 4, originY = 400f)
        val profiles = LookPage(LookScreen.PROFILES, id = 5, place = 0, originY = 540f)
        val player = LookPage(LookScreen.PLAYER, id = 6, place = 2, originY = 240f)

        state.stand(home, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, slot = 0, moving = true)
        assertTrue(state.atRest)
        assertEquals(1f, state.pan, 0.001f)

        // Menu down
        state.go(home, lists, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertEquals(RingsState.HOW_DOWN, state.how)
        assertTrue(state.isChanging)
        val seed1 = state.seed
        assertTrue("variation seed selected", seed1 in 1..RingsScenes.SEEDS)
        repeat(120) { state.step(1f / 60f, moving = true) }
        assertTrue("settled after menu down", state.atRest)

        // Film open (no column) and Film back (column returns)
        state.go(lists, film, isLight = false, strength = LookStrength.NORMAL, hasColumn = false, targetSlot = 1)
        assertEquals(RingsState.HOW_OPEN, state.how)
        repeat(120) { state.step(1f / 60f, moving = true) }
        assertTrue("settled after film open", state.atRest)
        assertEquals(0f, state.pan, 0.02f)

        state.go(film, lists, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertEquals(RingsState.HOW_BACK, state.how)
        assertNotEquals("revisit picks a fresh variation seed", seed1, state.seed)
        repeat(120) { state.step(1f / 60f, moving = true) }
        assertTrue("settled after film back", state.atRest)
        assertEquals(1f, state.pan, 0.02f)

        // Menu up
        state.go(lists, live, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertEquals(RingsState.HOW_UP, state.how)
        repeat(120) { state.step(1f / 60f, moving = true) }
        assertTrue("settled after menu up", state.atRest)

        // Channel watch & leave
        state.go(live, player, isLight = false, strength = LookStrength.NORMAL, hasColumn = false, targetSlot = 0)
        assertEquals(RingsState.HOW_WATCH, state.how)
        repeat(120) { state.step(1f / 60f, moving = true) }
        assertTrue("settled after watch", state.atRest)

        state.go(player, live, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertEquals(RingsState.HOW_LEAVE, state.how)
        repeat(120) { state.step(1f / 60f, moving = true) }
        assertTrue("settled after leave", state.atRest)

        // Profiles split
        state.stand(profiles, isLight = false, strength = LookStrength.NORMAL, hasColumn = false, slot = 0, moving = true)
        state.go(profiles, home, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertEquals(RingsState.HOW_SPLIT, state.how)
        assertTrue("heart disc spawned on split", state.old.on && state.old.plan == RingsDisc.PLAN_HEART)
        repeat(120) { state.step(1f / 60f, moving = true) }
        assertTrue("settled after split", state.atRest)
    }

    @Test
    fun `menu up is never empty at 100 ms after press (7_20 s weak-moment repair)`() {
        val state = RingsState()
        val lists = LookPage(LookScreen.LISTS, id = 2, place = 4, originY = 480f)
        val live = LookPage(LookScreen.LIVE, id = 3, place = 2, originY = 300f)
        val box = IntArray(4)

        state.stand(lists, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, slot = 0, moving = true)
        state.go(lists, live, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)

        // Step to 0.10 s (6 frames at 60 Hz) — the exact moment that looked empty in the demo video.
        repeat(6) { state.step(1f / 60f, moving = true) }
        assertTrue("screen has active geometry at 0.10 s", state.boundingBox(box))
        val area = (box[2] - box[0]) * (box[3] - box[1])
        assertTrue("new ring already launched with visible radius: ${state.main.rad}", state.main.much > 0.9 && state.main.rad > 110.0)
        assertTrue("new ring has cleared the column onto the main page: ${state.main.x[RingsIdx.X]}", state.main.x[RingsIdx.X] > 500.0)
        assertTrue("old disc still softly decaying at 0.10 s", state.old.on)
        assertTrue("non-empty screen coverage at 0.10 s: $area px^2", area > 100_000)
    }

    @Test
    fun `mid-transition interruptions and rapid double-taps preserve continuity`() {
        val state = RingsState()
        val p0 = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 240f)
        val p1 = LookPage(LookScreen.LIVE, id = 1, place = 2, originY = 340f)
        val p2 = LookPage(LookScreen.LISTS, id = 2, place = 4, originY = 480f)
        val p3 = LookPage(LookScreen.SETTINGS, id = 3, place = 7, originY = 780f)
        val film = LookPage(LookScreen.DETAILS, id = 10, place = 7, originY = 400f)

        state.stand(p0, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, slot = 0, moving = true)
        state.go(p0, p1, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        repeat(10) { state.step(1f / 60f, moving = true) }
        val prevMainX = state.main.x[RingsIdx.X]
        val prevMainY = state.main.x[RingsIdx.Y]

        // Interrupt partway through: old carries the interrupted main without jumping.
        state.go(p1, p2, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertEquals(prevMainX, state.old.a[RingsIdx.X], 0.01)
        assertEquals(prevMainY, state.old.a[RingsIdx.Y], 0.01)
        assertEquals("new disc starts cleanly at zero before birth", 0.0, state.main.much, 0.001)

        // Rapid double-tap 1 frame later (main still <= 0.15): old disc is NOT snapped away.
        state.step(1f / 120f, moving = true)
        val oldRef = state.old
        val oldQ = oldRef.q
        state.go(p2, p3, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertTrue("dominant old disc kept across rapid double-tap", state.old === oldRef && state.old.q >= oldQ)

        // Film open interrupted by back smoothly reverses the visible ring.
        repeat(120) { state.step(1f / 60f, moving = true) }
        state.go(p3, film, isLight = false, strength = LookStrength.NORMAL, hasColumn = false, targetSlot = 1)
        repeat(8) { state.step(1f / 60f, moving = true) }
        val filmMain = state.main
        state.go(film, p3, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        assertTrue("film reversal takes over main disc", state.main === filmMain && state.main.plan == RingsDisc.PLAN_BACK)
    }

    @Test
    fun `long uptime wraps slow phases and turns without drift or NaN, and motion off halts drift`() {
        val state = RingsState()
        val home = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 240f)
        state.stand(home, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, slot = 0, moving = true)

        // Simulate 1,000 seconds of slow motion (20,000 * 0.05 s), well past all oscillator periods (max 203 s).
        repeat(20_000) { state.step(0.05f, moving = true) }
        for (p in state.main.slowPhase) {
            assertTrue("phase wrapped in [0, TAU): $p", p.isFinite() && p >= 0.0 && p < RingsDisc.TAU)
        }
        for (turn in state.main.turns) {
            assertTrue("turn wrapped in [0, 1): $turn", turn.isFinite() && turn >= 0.0 && turn < 1.0)
        }
        assertTrue("glintTime wrapped", state.main.glintTime >= 0.0 && state.main.glintTime < RingsDisc.GLINT_EVERY)

        // Motion off brings life to 0 and stops band turns from advancing.
        repeat(180) { state.step(1f / 30f, moving = false) }
        assertEquals(0.0, state.main.life, 0.005)
        val turnsBefore = state.main.turns.copyOf()
        state.step(0.05f, moving = false)
        for (b in 0 until RingsIdx.BANDS) {
            assertEquals("band $b stands still when motion is off", turnsBefore[b], state.main.turns[b], 1e-6)
        }
    }

    @Test
    fun `uniforms, bounding box, and spark dot stay finite across levels and RTL`() {
        val state = RingsState()
        val p0 = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 260f)
        val p1 = LookPage(LookScreen.LISTS, id = 1, place = 4, originY = 500f)
        val box = IntArray(4)
        val dot = FloatArray(6)

        state.stand(p0, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, slot = 0, moving = true)
        state.go(p0, p1, isLight = false, strength = LookStrength.NORMAL, hasColumn = true, targetSlot = 0)
        repeat(4) { state.step(1f / 60f, moving = true) }

        state.sparkDot(dot)
        assertTrue("spark dot active during first 100 ms", dot[3] > 0.1f && dot.all { it.isFinite() })

        assertTrue("bounding box non-empty", state.boundingBox(box))
        assertTrue("box aligned even", (box[0] and 1) == 0 && (box[1] and 1) == 0 && (box[2] and 1) == 0 && (box[3] and 1) == 0)
        assertTrue("box in screen", box[0] >= 0 && box[1] >= 0 && box[2] <= 1920 && box[3] <= 1080)

        for (dev in floatArrayOf(1f, 2f)) {
            for (isRtl in listOf(false, true)) {
                state.fillDiscUniforms(state.main, dev, 0.42f, isRtl)
                assertEquals(if (isRtl) -1f else 1f, state.uView[0], 0f)
                assertTrue(state.uB0.all { it.isFinite() })
                assertTrue(state.uB1.all { it.isFinite() })
                assertTrue(state.uB2.all { it.isFinite() })
                assertTrue(state.uStand.all { it.isFinite() })
                assertTrue(state.uPose.all { it.isFinite() })
                assertTrue(state.uReach.all { it.isFinite() })
                assertTrue(state.uLamp.all { it.isFinite() })
                assertTrue(state.uHot.all { it.isFinite() })
                assertTrue(state.uCalm.all { it.isFinite() })
                assertTrue(state.uCalmBy.all { it.isFinite() })
                assertTrue(state.uGlint.all { it.isFinite() })
                assertTrue(state.uFilm.all { it.isFinite() })
                assertTrue(state.uFine.all { it.isFinite() })
                assertTrue(state.uTurn.all { it.isFinite() })
                assertTrue(state.uCover.all { it.isFinite() })
                assertTrue(state.uCut.all { it.isFinite() })
                assertTrue(state.uRows.all { it.isFinite() })
                assertTrue(state.uView.all { it.isFinite() })
                assertTrue(state.uFoot.all { it.isFinite() })
            }
        }

        // After 100 ms spark dot fades out completely.
        repeat(10) { state.step(1f / 60f, moving = true) }
        state.sparkDot(dot)
        assertEquals(0f, dot[3], 0.001f)
    }

    @Test
    fun `procedural textures and CPU still painter are deterministic, opaque, and match page background`() {
        val disc0 = RingsTextures.bakeDisc()
        val mips = RingsTextures.shrinkDisc(disc0)
        assertEquals(RingsTextures.DISC_W * RingsTextures.DISC_H * 4, disc0.size)
        assertEquals(11, mips.size)
        assertEquals(4, mips.last().size)
        // Check mip 1 preserves thin green tracks better than a flat box average.
        var gSum0 = 0L
        var gSum1 = 0L
        for (i in 1 until disc0.size step 4) gSum0 += disc0[i].toInt() and 0xFF
        for (i in 1 until mips[1].size step 4) gSum1 += mips[1][i].toInt() and 0xFF
        assertTrue("mip 1 boosts thin tracks above plain mean", gSum1.toDouble() / (mips[1].size / 4) >= gSum0.toDouble() / (disc0.size / 4))

        val paper = RingsTextures.bakePaper()
        assertEquals(RingsTextures.PAPER_N * RingsTextures.PAPER_N * 4, paper.size)
        var rSum = 0L
        for (i in 0 until paper.size step 4) rSum += paper[i].toInt() and 0xFF
        val rMean = rSum.toDouble() / (RingsTextures.PAPER_N * RingsTextures.PAPER_N)
        assertTrue("paper tooth is equalized around 127.5: $rMean", rMean in 120.0..135.0)

        val still = RingsStill()
        val spot = LookPattern.RINGS.spotOn(LookScreen.LIVE)!!
        val pic = spot.picture
        for (isLight in listOf(false, true)) {
            val tokens = tokensOf(isLight)
            val full = IntArray(pic.width * pic.height)
            still.paintToPixels(
                scene = RingsSceneId.LIVE,
                choice = LookChoice(LookPattern.RINGS, hue = LookHue.TEAL),
                tokens = tokens,
                left = pic.left,
                top = pic.top,
                width = pic.width,
                height = pic.height,
                half = false,
                disc0 = disc0,
                paper = paper,
                outPixels = full,
            )
            assertTrue("light=$isLight all pixels opaque", full.all { it ushr 24 == 255 })
            val pageCount = full.count { it == tokens.page }
            val paintedCount = full.size - pageCount
            assertTrue("light=$isLight has bare page pixels: $pageCount", pageCount > full.size / 10)
            assertTrue("light=$isLight draws visible rings: $paintedCount", paintedCount > full.size / 10)

            val half = IntArray((pic.width / 2) * (pic.height / 2))
            still.paintToPixels(
                scene = RingsSceneId.LIVE,
                choice = LookChoice(LookPattern.RINGS, hue = LookHue.TEAL),
                tokens = tokens,
                left = pic.left,
                top = pic.top,
                width = pic.width,
                height = pic.height,
                half = true,
                disc0 = disc0,
                paper = paper,
                outPixels = half,
            )
            val meanFull = full.sumOf { (it shr 8 and 255).toLong() } / full.size.toDouble()
            val meanHalf = half.sumOf { (it shr 8 and 255).toLong() } / half.size.toDouble()
            assertEquals("light=$isLight half-res matches mean luminance", meanFull, meanHalf, 2.5)
        }
    }
}
