package tv.own.owntv.ui.look

import androidx.compose.ui.unit.IntRect
import java.io.IOException
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LookSceneTest {

    private fun requestOf(pattern: LookPattern, screen: LookScreen, isLight: Boolean): LookRequest {
        val spot = pattern.spotOn(screen)!!
        val (from, to) = if (spot.picture.column > 0) 148 to 596 else 0 to 0
        return LookRequest(spot.picture, LookChoice(pattern), tokensOf(isLight), from, to, spot.lower)
    }

    private fun everyScene(isSmall: Boolean = false, check: (LookScene, LookScreen, String) -> Unit) {
        for (pattern in ASSET_PATTERNS) for (screen in LookScreen.entries.filter { it.canMove }) for (isLight in listOf(false, true)) {
            val request = requestOf(pattern, screen, isLight)
            check(LookScene.make(request, isSmall, ::asset) {}!!, screen, "$pattern $screen light=$isLight small=$isSmall")
        }
    }

    /**
     * What the graphics chip makes of a scene at its start, worked out here for some of the pixels: the same picture as
     * the still one. So nobody sees the moment the one takes over from the other.
     */
    @Test
    fun `the start of the movement is the still picture`() {
        for (isSmall in listOf(false, true)) everyScene(isSmall) { scene, screen, name ->
            val picture = scene.request.picture
            val isHalf = isSmall && scene.isGlow
            val still = painted(scene.request.choice, scene.request.tokens, screen, isHalf)
            val stillWidth = (picture.width * sqrt(still.size.toDouble() / (picture.width * picture.height))).roundToInt()
            val toStill = stillWidth.toFloat() / picture.width
            val used = usedCells(scene)
            var sum = 0.0
            var count = 0
            for (y in scene.top until scene.top + scene.height step 7) for (x in scene.left until scene.left + scene.width step 5) {
                val atX = (x * toStill).toInt()
                val atY = (y * toStill).toInt()
                val there = still[atY * stillWidth + atX]
                // The middle of that pixel of the still picture, as a place in the picture.
                val here = if (cellOf(x, y) in used) scene.colorAt((atX + if (isHalf) 0.25f else 0.5f) / toStill, (atY + if (isHalf) 0.25f else 0.5f) / toStill)
                else intArrayOf(16, 8, 0).map { ((if (x in scene.columnFrom until scene.columnTo) scene.columnPage else scene.page) shr it and 255).toFloat() }
                for ((i, shift) in intArrayOf(16, 8, 0).withIndex()) sum += here[i] - (there shr shift and 255)
                count += 3
            }
            assertTrue("$name: ${sum / count}", abs(sum / count) < 0.25)
        }
    }

    /** Ribs are read at every pixel across but only every eighth one down, and nobody may see that. */
    @Test
    fun `ribbed glass takes little memory and still looks like the still picture`() = everyScene { scene, screen, name ->
        if (scene.request.choice.pattern != LookPattern.RIBBED) return@everyScene
        val kit = LookKit.make(LookStyle(scene.request.choice, scene.request.tokens, LOOK_MENU, 596), scene.paint, ::asset) {}
        val bytes = 4 * (scene.pattern.size + kit.textures.sumOf { it.values.size })
        assertTrue("$name: $bytes bytes", bytes < 3_200_000)

        val still = painted(scene.request.choice, scene.request.tokens, screen)
        val used = usedCells(scene)
        val off = ArrayList<Float>()
        for (y in 0 until 1080 step 3) for (x in 0 until 1920 step 5) {
            if (cellOf(x, y) !in used) continue
            val there = still[y * 1920 + x]
            val here = scene.colorAt(x + 0.5f, y + 0.5f)
            off += intArrayOf(16, 8, 0).withIndex().maxOf { (i, shift) -> abs(here[i] - (there shr shift and 255)) }
        }
        off.sort()
        assertTrue("$name: ${off.average()} on average", off.average() < 0.7)
        assertTrue("$name: ${off[off.size * 99 / 100]} for one in a hundred", off[off.size * 99 / 100] < 2f)
    }

    @Test
    fun `nothing of a pattern can move out of what is drawn`() = everyScene { scene, _, name ->
        val used = usedCells(scene)
        val look = scene.request.choice.pattern
        val pageShade = LookTable.pageAt(scene.request.tokens.isLight) * 4
        for (row in 0 until scene.patternHeight step 3) for (column in 0 until scene.patternWidth step 3) {
            val value = scene.pattern[row * scene.patternWidth + column] and 1023
            if (if (scene.isGlow) value == 0 else abs(value - pageShade) <= 1) continue
            val x = (((column + 0.5f) / scene.patternWidth - scene.toPattern[2]) / scene.toPattern[0]).toInt()
            val y = (((row + 0.5f) / scene.patternHeight - scene.toPattern[3]) / scene.toPattern[1]).toInt()
            for (dx in listOf(-look.reachX, look.reachX)) for (dy in listOf(-look.reachY, look.reachY)) {
                val toX = (x + dx).toInt().coerceIn(0, scene.left + scene.width - 1)
                val toY = (y + dy).toInt().coerceIn(0, scene.request.picture.height - 1)
                if (x < scene.left + scene.width) assertTrue("$name: $x,$y to $toX,$toY", cellOf(toX, toY) in used)
            }
        }
    }

    @Test
    fun `the menu and the corner are at their own places with bare page between them`() {
        for (isLight in listOf(false, true)) for (menu in listOf(LOOK_MENU, 99, 240)) {
            val both = LookScene.pattern(RIBBED_BOTH, isLight, ::asset, menu)
            val (strip, foot) = RIBBED_BOTH.pieces.map { LookScene.pattern(it, isLight, ::asset) }
            fun LookScene.Companion.Pattern.at(x: Float, y: Float) =
                readTexture(texture.values, texture.width, texture.height, x * toPattern[0] + toPattern[2], y * toPattern[1] + toPattern[3])
            val page = LookTable.pageAt(isLight) * 4f
            for (y in 2 until 1078 step 9) {
                // In the middle of a pixel of the menu, so also when that is wider or smaller than its picture.
                for (x in 0 until menu step 5) {
                    val there = strip.at((x + 0.5f) * LOOK_MENU / menu, y.toFloat())
                    both.at(x + 0.5f, y.toFloat()).zip(there) { one, other -> assertEquals("light=$isLight menu=$menu $x,$y", other, one, 1f) }
                }
                for (x in LookRecipes.ribbedFoot.left until 1920 step 7) {
                    val top = LookRecipes.ribbedFoot.top
                    val here = both.at(x + 0.5f, y.toFloat())
                    if (y > top + 4) here.zip(foot.at(x + 0.5f - LookRecipes.ribbedFoot.left, y - top.toFloat())) { one, other -> assertEquals("light=$isLight $x,$y", other, one, 1f) }
                    // Between the last row of page and the first of the corner a line is drawn.
                    if (y <= top - both.pixelsDown) assertEquals("light=$isLight $x,$y", page, here[0], 0f)
                }
                for (x in menu + 1 until LookRecipes.ribbedFoot.left step 31) assertEquals("light=$isLight $x,$y", page, both.at(x + 0.5f, y.toFloat())[0], 0f)
            }
        }
    }

    @Test
    fun `the surface is small and only filled where there is a pattern`() = everyScene { scene, screen, name ->
        assertEquals("$name width", 0, scene.width % scene.stepX)
        assertEquals("$name height", 0, scene.height % scene.stepY)
        assertTrue(name, scene.left >= 0 && scene.left + scene.width <= scene.request.picture.width)
        assertTrue(name, scene.top >= 0 && scene.top + scene.height <= scene.request.picture.height)
        var drawn = 0f
        for (i in scene.triangles.indices step 3) {
            fun x(k: Int) = scene.points[scene.triangles[i + k] * 3]
            fun y(k: Int) = scene.points[scene.triangles[i + k] * 3 + 1]
            drawn += abs((x(1) - x(0)) * (y(2) - y(0)) - (x(2) - x(0)) * (y(1) - y(0))) / 2
        }
        val pixels = drawn / scene.stepX / scene.stepY
        // Grain needs every pixel of the screen. Of everything else a quarter of a full screen is the most.
        assertTrue("$name $screen: $pixels", pixels <= if (scene.isGlow) 1_150_000f else 520_000f)
    }

    @Test
    fun `the surface has one size for all pictures of a look, and grain goes to half size with the still picture`() {
        fun sizeOf(pattern: LookPattern, isSmall: Boolean) = pattern.bufferWidth(isSmall) to pattern.bufferHeight(isSmall)
        assertEquals(1920 to 1080, sizeOf(LookPattern.GLOW, isSmall = false))
        assertEquals(960 to 540, sizeOf(LookPattern.GLOW, isSmall = true))
        assertEquals(1920 to 1080, sizeOf(LookPattern.FLOW, isSmall = false))
        assertEquals(960 to 540, sizeOf(LookPattern.FLOW, isSmall = true))
        for (isSmall in listOf(false, true)) {
            assertEquals(960 to 540, sizeOf(LookPattern.SILK, isSmall))
            assertEquals(1920 to 270, sizeOf(LookPattern.RIBBED, isSmall))
        }
    }

    @Test
    fun `the ribs never move, and no pattern needs more waves than there are`() {
        assertEquals(0f, LookPattern.RIBBED.reachX)
        for (pattern in ASSET_PATTERNS) {
            assertTrue("$pattern", pattern.waves.size in 1..3)
            for (wave in pattern.waves) assertTrue("$pattern", abs(wave.seconds) in 10f..20f)
        }
    }

    @Test
    fun `a damaged file is an IOException`() {
        val request = requestOf(LookPattern.GLOW, LookScreen.HOME, isLight = false)
        assertThrows(IOException::class.java) { LookScene.make(request, false, { asset(it).copyOf(100) }) {} }
        assertThrows(IOException::class.java) {
            LookScene.make(request, false, { if (it == LOOK_NOISE) ByteArray(9) else asset(it) }) {}
        }
    }

    @Test
    fun `the surface covers the whole screen, and ends where the screen ends`() {
        assertEquals(IntRect(0, 0, 1280, 720), lookSurface(1280f, 720f))
        assertEquals(IntRect(0, 0, 3840, 2160), lookSurface(3840f, 2160f))
        assertEquals(IntRect(0, -780, 1920, 300), lookSurface(1920f, 300f))
    }

    @Test
    fun `the movement starts at nothing, goes slowly and comes to rest`() {
        val tempo = LookTempo()
        assertEquals(0f, tempo.share)
        assertFalse(tempo.isMoving(go = false))
        assertTrue(tempo.isMoving(go = true))
        repeat(15) { tempo.step(1 / 15f, go = true) }
        assertTrue("after a second it is still slow", tempo.seconds < 0.3)
        repeat(15 * 20) { tempo.step(1 / 15f, go = true) }
        assertEquals(1f, tempo.share)

        val before = tempo.seconds
        var steps = 0
        while (tempo.isMoving(go = false)) {
            tempo.step(1 / 15f, go = false)
            steps++
        }
        assertTrue("it stops within half a second: $steps", steps in 4..8)
        assertTrue("and goes little further", tempo.seconds - before in 0.05..0.4)
        val rest = tempo.seconds
        tempo.step(1f, go = false)
        assertEquals(rest, tempo.seconds, 0.0)
    }

    @Test
    fun `from one picture to the next it moves about a pixel`() {
        for (pattern in ASSET_PATTERNS) {
            val tempo = LookTempo()
            repeat(15 * 30) { tempo.step(1 / 15f, go = true) }
            val before = pattern.waves.map(tempo::angle)
            tempo.step(1 / 15f, go = true)
            val most = pattern.waves.mapIndexed { i, wave ->
                val turn = abs(tempo.angle(wave) - before[i]).let { if (it > 3f) (2 * Math.PI).toFloat() - it else it }
                turn * maxOf(wave.reachX, wave.reachY)
            }.sum()
            assertTrue("$pattern: $most", most < 2f)
        }
    }

    /** What a movement costs the processor, once. Not a limit: every machine is another. */
    @Test
    fun `time per scene`() {
        for (pattern in ASSET_PATTERNS) {
            val request = requestOf(pattern, LookScreen.PROFILES, isLight = false)
            val times = List(4) {
                val start = System.nanoTime()
                LookScene.make(request, false, ::asset) {}
                (System.nanoTime() - start) / 1_000_000
            }
            println("$pattern: first ${times.first()} ms, later ${times.last()} ms")
        }
    }

    private fun usedCells(scene: LookScene): Set<Int> = scene.triangles.toList().chunked(3).map { corners ->
        cellOf(corners.sumOf { scene.points[it * 3].toDouble() }.toInt() / 3, corners.sumOf { scene.points[it * 3 + 1].toDouble() }.toInt() / 3)
    }.toSet()

    private fun cellOf(x: Int, y: Int) = y / LookScene.CELL * 1000 + x / LookScene.CELL

    /** look_shaded.frag and look_glow.frag, without the dither: red, green and blue in steps of the screen. */
    private fun LookScene.colorAt(x: Float, y: Float): List<Float> {
        val u = x * toPattern[0] + toPattern[2]
        val v = y * toPattern[1] + toPattern[3]
        val (first, second, third) = readTexture(pattern, patternWidth, patternHeight, u, v)
        val tables = colors.size / LookScene.COLOR_WIDTH / 256
        val table = if (x.toInt() in columnFrom until columnTo) 1 else 0
        val height = 256 * tables
        val mixed = if (isGlow) {
            // The grain belongs to the screen.
            val across = floor(x).toInt() + request.picture.left
            val down = floor(y).toInt() + request.picture.top + request.lower
            val at = ((down and 255) * 256 + (across + (down shr 8) * 97 and 255)) * 2
            fun grain(i: Int) = noise!![at + i].toInt() and 255
            val place = first / 1020 + second / 1020 * LookScene.GRAIN_ROOM * (grain(0) - 128) / 128
            readTexture(colors, LookScene.COLOR_WIDTH, height, (grain(1) + 0.5f) / LookScene.COLOR_WIDTH, ((place - 0.5f / 255).coerceIn(0f, 1f) * 255 + 0.5f + 256 * table) / height)
        } else {
            val row = (first / 4 + 0.5f + 256 * table) / height
            val full = readTexture(colors, LookScene.COLOR_WIDTH, height, (second / 4 + 0.5f) / LookScene.COLOR_WIDTH, row)
            val bare = readTexture(colors, LookScene.COLOR_WIDTH, height, (LookScene.BARE + 1f) / LookScene.COLOR_WIDTH, row)
            List(3) { bare[it] + (full[it] - bare[it]) * (third / 1020).coerceAtMost(1f) }
        }
        // The lowest ten bits are blue, and there are four steps in one of the screen.
        return mixed.reversed().map { it / 4 }
    }
}
