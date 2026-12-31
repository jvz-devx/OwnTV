package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowCoreTest {
    @Test
    fun `static line mesh is deterministic, non-empty, and properly delimited`() {
        val a = FlowCore.buildMesh(11)
        val b = FlowCore.buildMesh(11)
        assertTrue("mesh has roughly 19k points", a.points in 12_000..26_000)
        assertTrue("mesh has ~1000+ lines", a.lines in 800..1_800)
        assertEquals(a.points * 14, a.calc.size)
        assertEquals(a.points, a.show.size)
        assertEquals(a.points, b.points)
        assertTrue(a.calc.all { it.isFinite() })

        // Every line starts with bit 0 and ends with bit 1.
        var starts = 0
        var ends = 0
        for (i in 0 until a.points) {
            val f = a.show[i].toInt()
            if ((f and 1) != 0) starts++
            if ((f and 2) != 0) ends++
        }
        assertEquals(a.lines, starts)
        assertEquals(a.lines, ends)
    }

    @Test
    fun `every scene and seed keeps bends below crossing threshold and never folds`() {
        val params = FloatArray(FlowCore.NF)
        val core = FlowCore()
        val pA = FloatArray(5)
        val pB = FloatArray(5)

        for (scene in FlowScene.entries) {
            for (seed in 0..8) {
                FlowCore.numbersOf(scene, seed, isLight = false, strength = LookStrength.NORMAL, linesKnob = 1f, out = params)
                val bendSum = params[14] + params[16] + params[18]
                assertTrue("$scene seed=$seed bendSum=$bendSum", bendSum <= 0.931f)
                assertTrue("$scene seed=$seed finite", params.all { it.isFinite() })

                // Along the stream normal, lines stay strictly ordered in c (no folding/crossing).
                for (u in floatArrayOf(0.15f, 0.5f, 0.85f)) {
                    core.spot(params, u, pA, c = 0f)
                    val nx = -pA[3]
                    val ny = pA[2]
                    var prevProj = Float.NEGATIVE_INFINITY
                    for (ci in -4..4) {
                        core.spot(params, u, pB, c = ci * 0.1f)
                        val proj = (pB[0] - pA[0]) * nx + (pB[1] - pA[1]) * ny
                        assertTrue("$scene seed=$seed u=$u c=${ci * 0.1f} crossed", proj > prevProj - 1e-2f)
                        prevProj = proj
                    }
                }
            }
        }
    }

    @Test
    fun `different seeds produce distinct scene variations on each visit`() {
        val core = FlowCore()
        core.updateLook(isLight = false, strength = LookStrength.NORMAL, pageArgb = DARK.page)
        val home = LookPage(LookScreen.HOME, id = 1, place = 1, originY = 260f)
        val movies = LookPage(LookScreen.LISTS, id = 5, place = 5, originY = 560f)

        core.go(home, movies)
        val seed1 = core.seed
        val path1 = core.goal.copyOfRange(0, 8)

        core.go(movies, home)
        core.go(home, movies)
        val seed2 = core.seed
        val path2 = core.goal.copyOfRange(0, 8)

        assertNotEquals("each visit picks a fresh variation seed", seed1, seed2)
        val moved = (0 until 8).sumOf { abs(path1[it] - path2[it]).toDouble() }
        assertTrue("distinct seed alters the composition", moved > 10.0)
    }

    @Test
    fun `directional page changes settle and mid-gust interruptions stay continuous`() {
        val core = FlowCore()
        core.updateLook(isLight = false, strength = LookStrength.NORMAL, pageArgb = DARK.page)
        core.stand(FlowScene.HOME, 1)

        val home = LookPage(LookScreen.HOME, id = 1, place = 1, originY = 260f)
        val movies = LookPage(LookScreen.LISTS, id = 5, place = 5, originY = 560f)
        val live = LookPage(LookScreen.LIVE, id = 2, place = 2, originY = 340f)
        val guide = LookPage(LookScreen.LISTS, id = 3, place = 3, originY = 410f, isGuide = true)
        val film = LookPage(LookScreen.DETAILS, id = 10, place = 10, originY = 360f)

        assertEquals(FlowScene.GUIDE, FlowScene.of(guide))

        // Downward gust starts moving immediately and settles to goal.
        core.go(home, movies)
        assertEquals(FlowKind.DOWN, core.kind)
        assertTrue(core.isChanging)
        assertTrue(core.needsMoveShader)

        // Interrupt halfway with an upward gust: old captures live seen state without NaN or jump.
        repeat(10) { core.step(1f / 60f, moving = true) }
        core.prepareUniforms(moving = true)
        val midSeenX = core.seen[0]
        val midSeenY = core.seen[1]

        core.go(movies, live)
        assertEquals(FlowKind.UP, core.kind)
        assertEquals("old path starts from interrupted visible path", midSeenX, core.old[0], 2f)
        assertEquals(midSeenY, core.old[1], 2f)

        // Open film triggers OPEN gust + spark glint, then Back reverses cleanly.
        repeat(8) { core.step(1f / 60f, moving = true) }
        core.go(live, film)
        assertEquals(FlowKind.OPEN, core.kind)
        assertTrue("film opening triggers spark glint", core.sparkT >= 0f)
        repeat(6) { core.step(1f / 60f, moving = true) }
        core.go(film, live)
        assertEquals(FlowKind.BACK, core.kind)

        // Let springs settle completely back to rest.
        repeat(240) { core.step(1f / 60f, moving = true) }
        core.prepareUniforms(moving = true)
        assertFalse("settled back to rest", core.isChanging)
        assertFalse("uses lighter REST shader at rest", core.needsMoveShader)
        assertTrue(core.uni.all { it.isFinite() })
        assertTrue(core.lampH.all { it.isFinite() })
        assertTrue(core.frontU.all { it.isFinite() })
    }

    @Test
    fun `FlowColors supports dark, light, film tint, and achromatic accents`() {
        val darkTokens = DARK
        val lightTokens = tokensOf(isLight = true)
        val choice = LookChoice(LookPattern.FLOW, hue = LookHue.CYAN, second = LookHue.BLUE, strength = LookStrength.NORMAL)

        // Stop 0 matches exact page color in both themes, 6 stops total.
        val darkStops = FlowColors.stops(choice, darkTokens)
        val lightStops = FlowColors.stops(choice, lightTokens)
        assertEquals(6, darkStops.size)
        assertEquals(6, lightStops.size)
        assertEquals(darkTokens.page, darkStops.first().toArgb())
        assertEquals(lightTokens.page, lightStops.first().toArgb())
        assertTrue("dark theme brightens along stops", darkStops.last().light > darkStops.first().light)
        assertTrue("light theme darkens like ink along stops", lightStops.last().light < lightStops.first().light)

        // White accent remains achromatic (LookColorsTest contract).
        val whiteDark = FlowColors.stops(LookChoice(LookPattern.FLOW), LookTokens(paletteOf(false), Color.White))
        val whiteLight = FlowColors.stops(LookChoice(LookPattern.FLOW), LookTokens(paletteOf(true), Color.White))
        assertTrue(whiteDark.drop(1).all { it.chroma < 0.035 })
        assertTrue(whiteLight.drop(1).all { it.chroma < 0.035 })

        // Packed RGB10_A2 table starts at exact page color and shifts hue under film tint.
        val baseTable = IntArray(FlowColors.TABLE_SIZE)
        val tintTable = IntArray(FlowColors.TABLE_SIZE)
        FlowColors.packTable(choice, tintHue = null, tokens = darkTokens, out = baseTable)
        FlowColors.packTable(choice, tintHue = LookHue.ORANGE, tokens = darkTokens, out = tintTable)
        assertEquals(darkTokens.page, FlowColors.sampleArgb(baseTable, 0f, 0f))
        val baseSample = FlowColors.sampleArgb(baseTable, 0.7f, 0.5f)
        val tintSample = FlowColors.sampleArgb(tintTable, 0.7f, 0.5f)
        assertNotEquals("film tint recolors Flow table", baseSample, tintSample)
    }

    @Test
    fun `light tier density scales lines and intro handoff skips Flow on light surface`() {
        val core = FlowCore()
        core.updateLook(isLight = false, strength = LookStrength.NORMAL, pageArgb = DARK.page)
        core.stand(FlowScene.HOME, 1)
        val fullLines = core.goal[FlowCore.I_LINES]
        core.setDensity(0.72f)
        assertEquals(fullLines * 0.72f, core.goal[FlowCore.I_LINES], 1e-4f)

        val home = LookPage(LookScreen.HOME, id = 1, place = 1, originY = 260f)
        val film = LookPage(LookScreen.DETAILS, id = 2, place = 2, originY = 360f)
        core.go(home, film)
        core.prepareUniforms(moving = true)
        assertTrue("film open enables radial tide", core.tideOn)
        assertEquals("tide origin matches gust start", 1032f, core.lampH[8], 1f)
        assertEquals(360f, core.lampH[9], 1f)

        val flowChoice = LookChoice(LookPattern.FLOW)
        val light = LookLight(
            LookLightColors(DARK, null, DARK.page, 148, 596),
            flowChoice,
            LookScreen.HOME,
            fromLaunch = false,
        )
        assertNotEquals("intro benchmark never picks Flow", LookPattern.FLOW, light.sampleStyle.choice.pattern)
        assertFalse(
            "intro never hands off LookLight surface to Flow",
            light.canGoOn(light.styleOf(flowChoice)!!, LookPattern.FLOW.spotOn(LookScreen.HOME)!!),
        )
    }

    @Test
    fun `FlowStillPainter renders opaque smooth ribbons in dark and light modes on player and settings`() {
        val choice = LookChoice(
            pattern = LookPattern.FLOW,
            hue = LookHue.MAGENTA,
            second = LookHue.GREEN,
            strength = LookStrength.NORMAL,
        )
        for (isLight in listOf(false, true)) {
            val tokens = tokensOf(isLight)
            val pageOpaque = tokens.page or (0xFF shl 24)
            for (scene in listOf(FlowScene.LIST, FlowScene.PLAYER)) {
                val outW = 960
                val outH = 540
                val pixels = IntArray(outW * outH)
                FlowStillPainter.paintToPixels(
                    scene = scene,
                    choice = choice,
                    tokens = tokens,
                    left = 0,
                    top = 0,
                    width = 1920,
                    height = 1080,
                    half = true,
                    outPixels = pixels,
                )
                assertTrue("$scene light=$isLight all opaque", pixels.all { it ushr 24 == 255 })
                val pageCount = pixels.count { it == pageOpaque }
                assertTrue("$scene light=$isLight keeps open page area", pageCount > pixels.size / 3)
                assertTrue("$scene light=$isLight draws visible ribbons", pageCount < pixels.size - 500)
            }
        }
    }

    @Test
    fun `stand resets breathing phase and matches resting still seed`() {
        val core = FlowCore()
        core.updateLook(isLight = false, strength = LookStrength.NORMAL, pageArgb = DARK.page)
        core.stand(FlowScene.HOME, FlowStillPainter.REST_SEED)
        val expectedPath = core.goal.copyOfRange(0, 8)

        // Simulate rehearsal/benchmark stepping that advances breath, phase, and passAt.
        val from = LookPage(LookScreen.HOME, id = 100, place = 0, originY = 200f)
        val to = LookPage(LookScreen.LISTS, id = 101, place = 1, originY = 310f)
        core.go(from, to, explicitSeed = 5)
        repeat(20) { core.step(1f / 60f, moving = true) }
        assertTrue(core.breath > 0f)

        core.stand(FlowScene.HOME, FlowStillPainter.REST_SEED)
        core.prepareUniforms(moving = false)
        assertEquals(FlowStillPainter.REST_SEED, core.seed)
        assertEquals(0f, core.breath, 0f)
        assertEquals(FlowCore.REST_PHASE, core.phase, 0f)
        assertEquals(0f, core.passAt, 0f)
        for (i in 0 until 8) {
            assertEquals("resting pose matches still seed at index $i", expectedPath[i], core.seen[i], 1e-4f)
        }
    }
}
