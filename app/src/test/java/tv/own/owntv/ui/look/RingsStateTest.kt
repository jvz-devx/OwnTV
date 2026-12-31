package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val V_STRIDE = 9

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

    @Test
    fun `resting rings stay out of text zones and stay visible across all screens and all 201 seeds`() {
        // Sanity check that the shared text zone table covers the critical UI controls named across screens.
        fun containsPoint(zones: List<RingsZone>, x: Int, y: Int): Boolean =
            zones.any { x in it.left..it.right && y in it.top..it.bottom }

        assertTrue("Settings values at right edge", containsPoint(RingsScenes.textZonesFor(LookScreen.SETTINGS), 1870, 500))
        assertTrue("Settings help line", containsPoint(RingsScenes.textZonesFor(LookScreen.SETTINGS), 1200, 910))
        assertTrue("Settings hints", containsPoint(RingsScenes.textZonesFor(LookScreen.SETTINGS), 800, 1010))
        assertTrue("Library hearts", containsPoint(RingsScenes.textZonesFor(LookScreen.LISTS), 1820, 400))
        assertTrue("Live preview pane", containsPoint(RingsScenes.textZonesFor(LookScreen.LIVE), 1700, 600))
        assertTrue("Home hero text", containsPoint(RingsScenes.textZonesFor(LookScreen.HOME), 900, 300))
        assertTrue("Home rows", containsPoint(RingsScenes.textZonesFor(LookScreen.HOME), 1200, 700))
        assertTrue("Home hints", containsPoint(RingsScenes.textZonesFor(LookScreen.HOME), 800, 1010))
        assertTrue("Home clock", containsPoint(RingsScenes.textZonesFor(LookScreen.HOME), 1800, 70))

        val state = RingsState()
        val scratch = MeshScratch()
        val screensToCheck: List<Triple<String, LookPage, LookScreen>> =
            LookScreen.entries.map { Triple(it.name, LookPage(it), it) } +
                Triple("LIVE_GUIDE", LookPage(LookScreen.LIVE, isGuide = true), LookScreen.LISTS)

        for ((label, page, zoneScreen) in screensToCheck) {
            val scene = RingsScenes.sceneFor(page)
            val zones = RingsScenes.textZonesFor(zoneScreen)
            val vpTop = RingsScenes.viewportTopFor(zoneScreen)
            val hasColumn = scene.hasRail && page.screen != LookScreen.LISTS && !page.isGuide

            for (isLight in listOf(false, true)) {
                state.stand(page, isLight = isLight, strength = LookStrength.STRONG, hasColumn = hasColumn, slot = 0, moving = true)
                for (seed in 0..RingsScenes.SEEDS) {
                    if (seed > 0) {
                        state.main.aim(scene, seed, isLight, LookStrength.STRONG, swap = false)
                        state.main.rest()
                    }
                    // Peak resting glint and slow-life breath maximize hot/track/glint reach.
                    state.main.glintTime = RingsDisc.GLINT_DUR * 0.5
                    state.main.slowPhase.fill(PI * 0.5)

                    // Level 1 coarse mesh (NG = 72) is worst-case for vertex-interpolated mask bleed.
                    state.fillDiscUniforms(state.main, dev = 2f, cover = 0.42f, isRtl = false)
                    val l1 = evaluateLiveMesh(state, zones, vpTop, ng = 72, isRtl = false, scratch = scratch)
                    assertTrue(
                        "$label seed=$seed light=$isLight L1 LTR leaked alpha=${l1.maxZoneAlpha} into ${l1.worstZone}",
                        l1.maxZoneAlpha <= 0.01,
                    )
                    assertTrue(
                        "$label seed=$seed light=$isLight ring disappeared (visArea=${l1.visibleArea})",
                        l1.visibleArea >= 8_000.0,
                    )

                    // Verify opposite slow-life breath extreme and Level 0 full mesh (NG = 112).
                    if (seed % 5 == 0) {
                        state.main.slowPhase.fill(PI * 1.5)
                        state.fillDiscUniforms(state.main, dev = 1f, cover = 0.42f, isRtl = false)
                        val l0 = evaluateLiveMesh(state, zones, vpTop, ng = 112, isRtl = false, scratch = scratch)
                        assertTrue(
                            "$label seed=$seed light=$isLight L0 LTR leaked alpha=${l0.maxZoneAlpha} into ${l0.worstZone}",
                            l0.maxZoneAlpha <= 0.01,
                        )
                    }

                    // Verify RTL horizontal mirror keeps every mirrored text zone clear on all 201 seeds.
                    if (isLight) {
                        state.main.slowPhase.fill(PI * 0.5)
                        state.fillDiscUniforms(state.main, dev = 2f, cover = 0.42f, isRtl = true)
                        val rtl = evaluateLiveMesh(state, zones, vpTop, ng = 72, isRtl = true, scratch = scratch)
                        assertTrue(
                            "$label seed=$seed light=true L1 RTL leaked alpha=${rtl.maxZoneAlpha} into ${rtl.worstZone}",
                            rtl.maxZoneAlpha <= 0.01,
                        )
                        assertTrue(
                            "$label seed=$seed light=true RTL ring disappeared (visArea=${rtl.visibleArea})",
                            rtl.visibleArea >= 8_000.0,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `RingsStill keeps all text zones clean, stays visible, and fits inside its picture box on every screen`() {
        val disc0 = RingsTextures.bakeDisc()
        val paper = RingsTextures.bakePaper()
        val still = RingsStill()
        val choice = LookChoice(LookPattern.RINGS, hue = LookHue.TEAL, second = LookHue.ORANGE, strength = LookStrength.STRONG)

        assertTrue("Details spot covers left column behind poster", LookPattern.RINGS.coversColumn(LookScreen.DETAILS))

        for (screen in LookScreen.entries) {
            val spot = LookPattern.RINGS.spotOn(screen)!!
            val pic = spot.picture
            val vpTop = RingsScenes.viewportTopFor(screen)
            assertEquals("$screen left multiple of 4", 0, pic.left % 4)
            assertEquals("$screen top multiple of 4", 0, pic.top % 4)
            assertEquals("$screen width multiple of 4", 0, pic.width % 4)
            assertEquals("$screen height multiple of 4", 0, pic.height % 4)
            assertTrue("$screen box in horizontal bounds", pic.left >= 0 && pic.left + pic.width <= 1920)
            assertTrue("$screen box in vertical viewport", pic.top >= vpTop && pic.top + pic.height <= 1080)

            val zones = RingsScenes.textZonesFor(screen)
            val rtlZones = zones.map { RingsZone(1920 - it.right, it.top, 1920 - it.left, it.bottom, it.label) }
            val scene = RingsScenes.sceneFor(screen)
            val half = pic.width * pic.height > 130_000
            val step = if (half) 2 else 1
            val outW = pic.width / step
            val outH = pic.height / step
            val pixels = IntArray(outW * outH)

            for (isLight in listOf(false, true)) {
                val tokens = tokensOf(isLight)
                val pageArgb = tokens.page or (0xFF shl 24)
                still.paintToPixels(
                    scene = scene,
                    choice = choice,
                    tokens = tokens,
                    left = pic.left,
                    top = pic.top,
                    width = pic.width,
                    height = pic.height,
                    half = half,
                    disc0 = disc0,
                    paper = paper,
                    outPixels = pixels,
                )

                var maxZoneDiff = 0
                var maxRtlZoneDiff = 0
                var maxBorderDiff = 0
                var visibleArea = 0

                for (sy in 0 until outH) {
                    val py = pic.top + (sy + 0.5) * step
                    val onTopBorder = sy == 0 && pic.top > vpTop
                    val onBottomBorder = sy == outH - 1 && pic.top + pic.height < 1080
                    val rowOff = sy * outW
                    for (sx in 0 until outW) {
                        val px = pic.left + (sx + 0.5) * step
                        val pxArgb = pixels[rowOff + sx]
                        val diff = maxChannelDiff(pxArgb, pageArgb)
                        if (diff == 0) continue

                        if (zones.any { px >= it.left && px <= it.right && py >= it.top && py <= it.bottom }) {
                            if (diff > maxZoneDiff) maxZoneDiff = diff
                        }
                        val rtlX = 1920.0 - px
                        if (rtlZones.any { rtlX >= it.left && rtlX <= it.right && py >= it.top && py <= it.bottom }) {
                            if (diff > maxRtlZoneDiff) maxRtlZoneDiff = diff
                        }
                        val onLeftBorder = sx == 0 && pic.left > 0
                        val onRightBorder = sx == outW - 1 && pic.left + pic.width < 1920
                        if (onLeftBorder || onRightBorder || onTopBorder || onBottomBorder) {
                            if (diff > maxBorderDiff) maxBorderDiff = diff
                        }
                        if (diff >= 12) visibleArea += step * step
                    }
                }

                assertEquals("$screen light=$isLight LTR RingsStill painted over text zone", 0, maxZoneDiff)
                assertEquals("$screen light=$isLight RTL RingsStill painted over mirrored text zone", 0, maxRtlZoneDiff)
                assertEquals("$screen light=$isLight RingsStill clipped at inner picture box edge", 0, maxBorderDiff)
                assertTrue("$screen light=$isLight RingsStill ring too faint (visArea=$visibleArea)", visibleArea >= 5_000)
            }
        }
    }

    @Test
    fun `stand and settled go produce the same kind of resting pose and stay clear of text on every screen`() {
        val state = RingsState()
        val scratch = MeshScratch()
        val expected = DoubleArray(RingsIdx.N)
        val standBox = IntArray(4)
        val goBox = IntArray(4)

        val cases: List<Triple<LookPage, LookPage, LookScreen>> = listOf(
            Triple(LookPage(LookScreen.SETTINGS, id = 10, place = 7, originY = 720f), LookPage(LookScreen.HOME, id = 1, place = 1, originY = 240f), LookScreen.HOME),
            Triple(LookPage(LookScreen.PROFILES, id = 11, place = 0, originY = 540f), LookPage(LookScreen.HOME, id = 12, place = 1, originY = 240f), LookScreen.HOME),
            Triple(LookPage(LookScreen.HOME, id = 20, place = 1, originY = 240f), LookPage(LookScreen.LIVE, id = 21, place = 2, originY = 340f), LookScreen.LIVE),
            Triple(LookPage(LookScreen.PLAYER, id = 22, place = 2, originY = 240f), LookPage(LookScreen.LIVE, id = 23, place = 2, originY = 340f), LookScreen.LIVE),
            Triple(LookPage(LookScreen.LIVE, id = 30, place = 2, originY = 340f), LookPage(LookScreen.LIVE, id = 31, place = 3, originY = 420f, isGuide = true), LookScreen.LISTS),
            Triple(LookPage(LookScreen.HOME, id = 40, place = 1, originY = 240f), LookPage(LookScreen.LISTS, id = 41, place = 4, originY = 480f), LookScreen.LISTS),
            Triple(LookPage(LookScreen.DETAILS, id = 42, place = 4, originY = 400f), LookPage(LookScreen.LISTS, id = 43, place = 4, originY = 480f), LookScreen.LISTS),
            Triple(LookPage(LookScreen.HOME, id = 50, place = 1, originY = 240f), LookPage(LookScreen.SETTINGS, id = 51, place = 7, originY = 780f), LookScreen.SETTINGS),
            Triple(LookPage(LookScreen.LIVE, id = 60, place = 2, originY = 340f), LookPage(LookScreen.PROGRAMMES, id = 61, place = 5, originY = 540f), LookScreen.PROGRAMMES),
            Triple(LookPage(LookScreen.LISTS, id = 70, place = 4, originY = 480f), LookPage(LookScreen.DETAILS, id = 71, place = 4, originY = 400f), LookScreen.DETAILS),
            Triple(LookPage(LookScreen.HOME, id = 80, place = 1, originY = 240f), LookPage(LookScreen.PROFILES, id = 81, place = 0, originY = 540f), LookScreen.PROFILES),
            Triple(LookPage(LookScreen.LIVE, id = 90, place = 2, originY = 340f), LookPage(LookScreen.PLAYER, id = 91, place = 2, originY = 240f), LookScreen.PLAYER),
        )

        for ((from, to, zoneScreen) in cases) {
            val targetScene = RingsScenes.sceneFor(to)
            val zones = RingsScenes.textZonesFor(zoneScreen)
            val vpTop = RingsScenes.viewportTopFor(zoneScreen)
            val fromCol = RingsScenes.sceneFor(from).hasRail && from.screen != LookScreen.LISTS && !from.isGuide
            val toCol = targetScene.hasRail && to.screen != LookScreen.LISTS && !to.isGuide

            for (isLight in listOf(false, true)) {
                state.stand(to, isLight = isLight, strength = LookStrength.STRONG, hasColumn = toCol, slot = 0, moving = true)
                assertTrue("${to.screen} stand boundingBox", state.boundingBox(standBox))
                state.fillDiscUniforms(state.main, dev = 2f, cover = 0.42f, isRtl = false)
                val standEval = evaluateLiveMesh(state, zones, vpTop, ng = 72, isRtl = false, scratch = scratch)
                assertTrue("${to.screen} light=$isLight stand clear of text", standEval.maxZoneAlpha <= 0.01)
                assertTrue(
                    "${to.screen} light=$isLight stand in resting region (${standEval.centroidX}, ${standEval.centroidY})",
                    inRestingRegion(targetScene, standEval.centroidX, standEval.centroidY),
                )

                // Visit every view of this target scene via go() and confirm it settles into the same pose family.
                val views = RingsScenes.viewCount(targetScene)
                for (visitIdx in 0 until views) {
                    state.stand(from, isLight = isLight, strength = LookStrength.STRONG, hasColumn = fromCol, slot = 0, moving = true)
                    state.go(from, to, isLight = isLight, strength = LookStrength.STRONG, hasColumn = toCol, targetSlot = 0)
                    repeat(120) { state.step(1f / 60f, moving = true) }

                    assertTrue("${from.screen}->${to.screen} visit=$visitIdx settled atRest", state.atRest)
                    assertTrue("${from.screen}->${to.screen} main settled", state.main.settled)
                    assertEquals("${from.screen}->${to.screen} main side", 1, state.main.side)
                    assertFalse("${from.screen}->${to.screen} old off", state.old.on)
                    assertFalse("${from.screen}->${to.screen} older off", state.older.on)
                    assertEquals(0.0, state.main.glintOn, 1e-6)
                    assertEquals(0.0, state.main.ember, 1e-6)
                    assertEquals(0.0, state.main.bed, 1e-6)
                    assertEquals(0.0, state.main.cut, 1e-6)
                    assertEquals(targetScene, state.scene)

                    RingsScenes.compile(expected, targetScene, isLight, state.seed, LookStrength.STRONG)
                    for (i in 0 until RingsIdx.N) {
                        assertEquals("${to.screen} param[$i] matches compiled rest", expected[i], state.main.x[i], 1e-9)
                    }

                    assertTrue("${to.screen} go boundingBox", state.boundingBox(goBox))
                    val overlaps = min(standBox[2], goBox[2]) > max(standBox[0], goBox[0]) &&
                        min(standBox[3], goBox[3]) > max(standBox[1], goBox[1])
                    assertTrue("${to.screen} visit=$visitIdx settled go overlaps stand region", overlaps)

                    for (isRtl in listOf(false, true)) {
                        state.fillDiscUniforms(state.main, dev = 2f, cover = 0.42f, isRtl = isRtl)
                        val goEval = evaluateLiveMesh(state, zones, vpTop, ng = 72, isRtl = isRtl, scratch = scratch)
                        assertTrue(
                            "${from.screen}->${to.screen} light=$isLight rtl=$isRtl seed=${state.seed} leaked ${goEval.maxZoneAlpha} into ${goEval.worstZone}",
                            goEval.maxZoneAlpha <= 0.01,
                        )
                        assertTrue(
                            "${from.screen}->${to.screen} light=$isLight rtl=$isRtl seed=${state.seed} visible (${goEval.visibleArea})",
                            goEval.visibleArea >= 8_000.0,
                        )
                        if (!isRtl) {
                            assertTrue(
                                "${from.screen}->${to.screen} seed=${state.seed} in same resting region (${goEval.centroidX}, ${goEval.centroidY})",
                                inRestingRegion(targetScene, goEval.centroidX, goEval.centroidY),
                            )
                        }
                    }
                }
            }
        }

        // Changing theme in place on Settings (Dark -> Light) must also drift cleanly and stay out of text zones.
        val settingsPage = LookPage(LookScreen.SETTINGS, id = 99, place = 7, originY = 780f)
        state.stand(settingsPage, isLight = false, strength = LookStrength.STRONG, hasColumn = true, slot = 0, moving = true)
        state.changeStyle(isLight = true, strength = LookStrength.STRONG, slot = 1)
        repeat(180) { state.step(1f / 60f, moving = true) }
        assertTrue("Settings changeStyle settled", state.atRest)
        state.fillDiscUniforms(state.main, dev = 2f, cover = 0.42f, isRtl = false)
        val afterTheme = evaluateLiveMesh(state, RingsScenes.textZonesFor(LookScreen.SETTINGS), 0, ng = 72, isRtl = false, scratch = scratch)
        assertTrue("Settings after theme switch stays clear of text", afterTheme.maxZoneAlpha <= 0.01)
        assertTrue("Settings after theme switch stays visible", afterTheme.visibleArea >= 8_000.0)
    }

    private class MeshEval(
        val maxZoneAlpha: Double,
        val worstZone: String,
        val visibleArea: Double,
        val centroidX: Double,
        val centroidY: Double,
    )

    private class MeshScratch {
        val verts = DoubleArray(3 * 113 * V_STRIDE)
        val polyA = DoubleArray(10 * V_STRIDE)
        val polyB = DoubleArray(10 * V_STRIDE)
    }

    private fun evaluateLiveMesh(
        state: RingsState,
        zones: List<RingsZone>,
        viewportTop: Int,
        ng: Int,
        isRtl: Boolean,
        scratch: MeshScratch,
    ): MeshEval {
        val nf = 2
        val cols = ng + 1
        val verts = scratch.verts
        val polyA = scratch.polyA
        val polyB = scratch.polyB

        val standX = state.uStand[0].toDouble()
        val standY = state.uStand[1].toDouble()
        val rSigned = state.uStand[2].toDouble()
        val squash = state.uStand[3].toDouble()

        val cosRoll = state.uPose[0].toDouble()
        val sinRoll = state.uPose[1].toDouble()
        val dir = state.uPose[2].toDouble()
        val th0 = state.uPose[3].toDouble()
        val exDir = cos(dir) * rSigned
        val eyDir = sin(dir) * squash * rSigned

        val invBefore = state.uReach[0].toDouble()
        val invAfter = state.uReach[1].toDouble()
        val floorVal = state.uReach[2].toDouble()
        val thSpan = state.uReach[3].toDouble()

        val hotVal = state.uHot[0].toDouble()
        val invHB = state.uHot[1].toDouble()
        val invHA = state.uHot[2].toDouble()
        val tracks = state.uHot[3].toDouble()

        val calmX = state.uCalm[0].toDouble()
        val calmY = state.uCalm[1].toDouble()
        val calmX2 = calmX + state.uCalm[2].toDouble()
        val calmY2 = calmY + state.uCalm[3].toDouble()

        val calmAmt = state.uCalmBy[0].toDouble()
        val invCalmFall = 1.0 / max(1.0, state.uCalmBy[1].toDouble())
        val railTo = state.uCalmBy[3].toDouble()

        val glintOn = state.uGlint[3].toDouble()

        val footX = state.uFoot[0].toDouble()
        val footAmt = state.uFoot[1].toDouble()
        val railAmt = state.uFoot[2].toDouble()
        val trail = state.uFoot[3].toDouble()

        val viewSide = state.uView[0].toDouble()
        val clockAmt = state.uView[3].toDouble()
        val turnW = state.uTurn[3].toDouble()

        val bite = state.uFilm[0].toDouble()
        val soft = state.uFilm[1].toDouble()
        val body = state.uFilm[2].toDouble()
        val lit = state.uFilm[3].toDouble()
        val shine = state.uFine[3].toDouble()
        val invCover = state.uCover[0].toDouble()
        val coverMuch = state.uCover[1].toDouble()

        val checkZones = if (isRtl) {
            zones.map { RingsZone(1920 - it.right, it.top, 1920 - it.left, it.bottom, it.label) }
        } else {
            zones
        }

        var maxAlpha = 0.0
        var worstZone = ""
        var visibleArea = 0.0
        var sumCx = 0.0
        var sumCy = 0.0

        for (band in 0 until RingsIdx.BANDS) {
            val bo = band * 4
            val rStart = state.uB0[bo].toDouble()
            val bw = state.uB0[bo + 1].toDouble()
            val much = state.uB1[bo].toDouble()
            if (bw <= 0.5 || much <= 0.004) continue

            val invIn = state.uB1[bo + 1].toDouble()
            val invOut = state.uB1[bo + 2].toDouble()
            val askew = state.uB1[bo + 3].toDouble()
            val askPhase = state.uB2[bo + 3].toDouble()
            val fLag = band * 0.4 + 0.2 - floor(band * 0.4 + 0.2)
            val lagBase = 1.0 + 0.16 * (fLag * 2.0 - 1.0)

            for (fi in 0..nf) {
                val atY = fi.toDouble() / nf
                val r = rStart + bw * atY
                val lag = lagBase + 0.05 * atY
                for (gi in 0..ng) {
                    val atZ = gi.toDouble() / ng
                    val th = th0 + thSpan * atZ
                    val along = (th - dir) * rSigned
                    val late = along + trail * (band + atY - 1.0)
                    val rr = r + askew * cos(th - askPhase)
                    val ex = cos(th) * rr - exDir
                    val ey = sin(th) * squash * rr - eyDir
                    val px = standX + (ex * cosRoll - ey * sinRoll)
                    val py = standY + (ex * sinRoll + ey * cosRoll)

                    var still = 1.0
                    if (calmAmt > 0.0) {
                        val qx = max(max(calmX - px, px - calmX2), 0.0)
                        val qy = max(max(calmY - py, py - calmY2), 0.0)
                        still *= 1.0 - calmAmt * (1.0 - smooth01(hypot(qx, qy) * invCalmFall))
                    }
                    if (clockAmt > 0.0) {
                        val qx = max(max(1672.0 - px, px - 1900.0), 0.0)
                        val qy = max(max(26.0 - py, py - 126.0), 0.0)
                        still *= 1.0 - clockAmt * (1.0 - smooth01(hypot(qx, qy) / 64.0))
                    }
                    if (footAmt > 0.0) {
                        val qx = max(max(600.0 - px, px - footX), 0.0)
                        val qy = max(max(976.0 - py, py - 1080.0), 0.0)
                        still *= 1.0 - footAmt * (1.0 - smooth01(hypot(qx, qy) * invCalmFall))
                    }
                    if (railAmt > 0.0) {
                        still *= 1.0 - railAmt * (1.0 - smooth01((px - railTo) * invCalmFall))
                    }
                    if (turnW > 0.0) {
                        still *= 1.0 - turnW * (1.0 - smooth01((1.0 - atZ) / 0.22))
                    }

                    val s = (if (late < 0.0) -late * invBefore else late * invAfter) * lag
                    val env = floorVal + (1.0 - floorVal) * fall01(s)
                    val h = if (hotVal >= 0.001) fall01(if (late < 0.0) -late * invHB else late * invHA) else 0.0
                    val out1 = 1.0 - env
                    val trim = out1 * out1 * 0.14 * bw
                    val still2 = still * still

                    val vOff = (fi * cols + gi) * V_STRIDE
                    verts[vOff] = if (viewSide < 0.0) 1920.0 - px else px
                    verts[vOff + 1] = py
                    verts[vOff + 2] = much * still
                    verts[vOff + 3] = (bw * atY - trim) * invIn
                    verts[vOff + 4] = (bw * (1.0 - atY) - trim) * invOut
                    verts[vOff + 5] = h * hotVal * still2
                    verts[vOff + 6] = tracks * sqrt(max(env, 0.0)) * still2
                    verts[vOff + 7] = glintOn * still2
                    verts[vOff + 8] = env
                }
            }

            for (fi in 0 until nf) {
                for (gi in 0 until ng) {
                    val i00 = (fi * cols + gi) * V_STRIDE
                    val i10 = ((fi + 1) * cols + gi) * V_STRIDE
                    val i01 = (fi * cols + gi + 1) * V_STRIDE
                    val i11 = ((fi + 1) * cols + gi + 1) * V_STRIDE
                    for (t in 0..1) {
                        val aIdx = if (t == 0) i00 else i10
                        val bIdx = if (t == 0) i10 else i11
                        val cIdx = i01

                        if (verts[aIdx + 2] <= 1e-7 && verts[bIdx + 2] <= 1e-7 && verts[cIdx + 2] <= 1e-7 &&
                            verts[aIdx + 5] <= 1e-7 && verts[bIdx + 5] <= 1e-7 && verts[cIdx + 5] <= 1e-7 &&
                            verts[aIdx + 6] <= 1e-7 && verts[bIdx + 6] <= 1e-7 && verts[cIdx + 6] <= 1e-7 &&
                            verts[aIdx + 7] <= 1e-7 && verts[bIdx + 7] <= 1e-7 && verts[cIdx + 7] <= 1e-7
                        ) {
                            continue
                        }

                        val tx0 = min(verts[aIdx], min(verts[bIdx], verts[cIdx]))
                        val tx1 = max(verts[aIdx], max(verts[bIdx], verts[cIdx]))
                        val ty0 = min(verts[aIdx + 1], min(verts[bIdx + 1], verts[cIdx + 1]))
                        val ty1 = max(verts[aIdx + 1], max(verts[bIdx + 1], verts[cIdx + 1]))

                        for (zone in checkZones) {
                            if (tx1 <= zone.left || tx0 >= zone.right || ty1 <= zone.top || ty0 >= zone.bottom) continue
                            val n = clipTriToRect(
                                verts, aIdx, bIdx, cIdx,
                                zone.left.toDouble(), zone.top.toDouble(), zone.right.toDouble(), zone.bottom.toDouble(),
                                polyA, polyB,
                            )
                            if (n < 3 || polyArea(polyA, n) <= 1e-3) continue
                            var mx = 0.0
                            var my = Double.NEGATIVE_INFINITY
                            var mz = Double.NEGATIVE_INFINITY
                            var nz = 0.0
                            var nw = 0.0
                            var kz = 0.0
                            var kw = 0.0
                            for (p in 0 until n) {
                                val po = p * V_STRIDE
                                if (polyA[po + 2] > mx) mx = polyA[po + 2]
                                if (polyA[po + 3] > my) my = polyA[po + 3]
                                if (polyA[po + 4] > mz) mz = polyA[po + 4]
                                if (polyA[po + 5] > nz) nz = polyA[po + 5]
                                if (polyA[po + 6] > nw) nw = polyA[po + 6]
                                if (polyA[po + 7] > kz) kz = polyA[po + 7]
                                if (polyA[po + 8] > kw) kw = polyA[po + 8]
                            }
                            val alpha = fragUpperAlpha(mx, my, mz, nz, nw, kz, kw, bite, soft, body, lit, shine, invCover, coverMuch)
                            if (alpha > maxAlpha) {
                                maxAlpha = alpha
                                worstZone = zone.label
                            }
                        }

                        if (tx1 > 0.0 && tx0 < 1920.0 && ty1 > viewportTop && ty0 < 1080.0) {
                            val n = clipTriToRect(
                                verts, aIdx, bIdx, cIdx,
                                0.0, viewportTop.toDouble(), 1920.0, 1080.0,
                                polyA, polyB,
                            )
                            if (n >= 3) {
                                val area = polyArea(polyA, n)
                                if (area > 1e-3) {
                                    var mxSum = 0.0
                                    var kwSum = 0.0
                                    var cxSum = 0.0
                                    var cySum = 0.0
                                    for (p in 0 until n) {
                                        val po = p * V_STRIDE
                                        cxSum += polyA[po]
                                        cySum += polyA[po + 1]
                                        mxSum += polyA[po + 2]
                                        kwSum += polyA[po + 8]
                                    }
                                    val invN = 1.0 / n
                                    if (mxSum * invN * kwSum * invN > 0.15) {
                                        visibleArea += area
                                        sumCx += cxSum * invN * area
                                        sumCy += cySum * invN * area
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val cx = if (visibleArea > 0.0) sumCx / visibleArea else 0.0
        val cy = if (visibleArea > 0.0) sumCy / visibleArea else 0.0
        return MeshEval(maxAlpha, worstZone, visibleArea, cx, cy)
    }

    private fun clipTriToRect(
        verts: DoubleArray,
        aIdx: Int,
        bIdx: Int,
        cIdx: Int,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        polyA: DoubleArray,
        polyB: DoubleArray,
    ): Int {
        for (k in 0 until V_STRIDE) {
            polyA[k] = verts[aIdx + k]
            polyA[V_STRIDE + k] = verts[bIdx + k]
            polyA[2 * V_STRIDE + k] = verts[cIdx + k]
        }
        var n = clipEdge(polyA, 3, polyB, 0, left, keepGreaterOrEqual = true)
        n = clipEdge(polyB, n, polyA, 0, right, keepGreaterOrEqual = false)
        n = clipEdge(polyA, n, polyB, 1, top, keepGreaterOrEqual = true)
        return clipEdge(polyB, n, polyA, 1, bottom, keepGreaterOrEqual = false)
    }

    private fun clipEdge(
        src: DoubleArray,
        srcCount: Int,
        dst: DoubleArray,
        coordOffset: Int,
        limit: Double,
        keepGreaterOrEqual: Boolean,
    ): Int {
        if (srcCount == 0) return 0
        var dstCount = 0
        var prevIdx = srcCount - 1
        var prevVal = src[prevIdx * V_STRIDE + coordOffset]
        var prevIn = if (keepGreaterOrEqual) prevVal >= limit else prevVal <= limit
        for (curIdx in 0 until srcCount) {
            val curVal = src[curIdx * V_STRIDE + coordOffset]
            val curIn = if (keepGreaterOrEqual) curVal >= limit else curVal <= limit
            if (curIn) {
                if (!prevIn) {
                    val denom = curVal - prevVal
                    val f = if (abs(denom) > 1e-12) ((limit - prevVal) / denom).coerceIn(0.0, 1.0) else 0.0
                    val pBase = prevIdx * V_STRIDE
                    val cBase = curIdx * V_STRIDE
                    val dBase = dstCount * V_STRIDE
                    for (k in 0 until V_STRIDE) {
                        dst[dBase + k] = src[pBase + k] + (src[cBase + k] - src[pBase + k]) * f
                    }
                    dstCount++
                }
                val cBase = curIdx * V_STRIDE
                val dBase = dstCount * V_STRIDE
                for (k in 0 until V_STRIDE) dst[dBase + k] = src[cBase + k]
                dstCount++
            } else if (prevIn) {
                val denom = curVal - prevVal
                val f = if (abs(denom) > 1e-12) ((limit - prevVal) / denom).coerceIn(0.0, 1.0) else 0.0
                val pBase = prevIdx * V_STRIDE
                val cBase = curIdx * V_STRIDE
                val dBase = dstCount * V_STRIDE
                for (k in 0 until V_STRIDE) {
                    dst[dBase + k] = src[pBase + k] + (src[cBase + k] - src[pBase + k]) * f
                }
                dstCount++
            }
            prevIdx = curIdx
            prevVal = curVal
            prevIn = curIn
        }
        return dstCount
    }

    private fun polyArea(poly: DoubleArray, count: Int): Double {
        var s = 0.0
        for (i in 0 until count) {
            val a = i * V_STRIDE
            val b = ((i + 1) % count) * V_STRIDE
            s += poly[a] * poly[b + 1] - poly[b] * poly[a + 1]
        }
        return abs(s) * 0.5
    }

    private fun fragUpperAlpha(
        mx: Double,
        my: Double,
        mz: Double,
        nz: Double,
        nw: Double,
        kz: Double,
        kw: Double,
        bite: Double,
        soft: Double,
        body: Double,
        lit: Double,
        shine: Double,
        invCover: Double,
        coverMuch: Double,
    ): Double {
        val a1 = my.coerceIn(0.0, 1.0)
        val a2 = mz.coerceIn(0.0, 1.0)
        val e = a1 * (2.0 - a1) * a2 * (2.0 - a2)
        if (e <= 1e-6) return 0.0
        val q = mx * e * 1.10 * (kw * 1.26).coerceIn(0.0, 1.0)
        val full = min(1.0, q * 1.12)
        val dryT = smooth01((q * (1.0 + soft) + soft * 0.5) / max(1e-6, 2.0 * soft))
        val dry = dryT * min(1.0, q * 14.0)
        val loadDry = full + (dry * (0.46 + 0.54 * full) - full) * bite * (1.0 - 0.88 * full * full)
        val load = max(full, loadDry)
        var tone = load * (body + 0.0575) + lit * load * load * 0.36
        val hair = (shine + 1.0) * nw * min(1.0, e * 3.0) * (0.30 + 0.70 * min(1.0, q * 3.0))
        val hotv = nz * e * 2.14
        val glint = kz * min(1.0, e * 4.0)
        tone += (1.0 - tone) * min((hair + hotv + glint) * 1.12, 1.0)
        val a = min(1.0, tone * invCover)
        return a * a * (3.0 - 2.0 * a) * coverMuch
    }

    private fun inRestingRegion(scene: RingsSceneId, cx: Double, cy: Double): Boolean = when (scene) {
        RingsSceneId.HOME -> cx > 1404.0 && cy < 540.0
        RingsSceneId.LIVE -> cx > 1612.0 && cy > 980.0
        RingsSceneId.LIST -> cx > 1860.0
        RingsSceneId.SETTINGS -> cx > 1500.0 && cy > 980.0
        RingsSceneId.PROGRAMMES -> cx > 1860.0
        RingsSceneId.FILM, RingsSceneId.SERIES -> cx < 560.0
        RingsSceneId.PROFILES -> cy > 840.0
        RingsSceneId.PLAYER -> cx > 1460.0 && cy > 976.0
        RingsSceneId.ROWS, RingsSceneId.WHEEL -> true
    }

    private fun maxChannelDiff(a: Int, b: Int): Int {
        val dr = abs((a shr 16 and 255) - (b shr 16 and 255))
        val dg = abs((a shr 8 and 255) - (b shr 8 and 255))
        val db = abs((a and 255) - (b and 255))
        return max(dr, max(dg, db))
    }

    private fun smooth01(t: Double): Double {
        val c = t.coerceIn(0.0, 1.0)
        return c * c * (3.0 - 2.0 * c)
    }

    private fun fall01(s: Double): Double {
        val c = s.coerceIn(0.0, 1.0)
        return 1.0 - c * c * (3.0 - 2.0 * c)
    }
}
