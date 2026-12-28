package tv.own.owntv.ui.look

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

    private fun requestOf(pattern: LookPattern, screen: LookScreen, isLight: Boolean): Pair<LookRequest, Int> {
        val spot = pattern.spotOn(screen)!!
        val (from, to) = if (spot.picture.column > 0) 148 to 596 else 0 to 0
        val fit = LookFit(spot, menu = 148f, side = 596f, screenWidth = 1920)
        return LookRequest(spot.picture, LookChoice(pattern), tokensOf(isLight), from, to) to fit.visibleWidth
    }

    private fun everyScene(isSmall: Boolean = false, check: (LookScene, LookScreen, String) -> Unit) {
        for (pattern in PATTERNS) for (screen in LookScreen.entries - LookScreen.PLAYER) for (isLight in listOf(false, true)) {
            val (request, visible) = requestOf(pattern, screen, isLight)
            check(LookScene.make(request, visible, isSmall, ::asset) {}!!, screen, "$pattern $screen light=$isLight small=$isSmall")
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
    fun `grain goes to half size with the still picture`() {
        val (request, visible) = requestOf(LookPattern.GLOW, LookScreen.DETAILS, isLight = false)
        val whole = LookScene.make(request, visible, isSmall = false, ::asset) {}!!
        val half = LookScene.make(request, visible, isSmall = true, ::asset) {}!!
        assertEquals(whole.bufferWidth / 2 to whole.bufferHeight / 2, half.bufferWidth to half.bufferHeight)
    }

    @Test
    fun `the ribs never move, and no pattern needs more waves than there are`() {
        assertEquals(0f, LookPattern.RIBBED.reachX)
        for (pattern in PATTERNS) {
            assertTrue("$pattern", pattern.waves.size in 1..3)
            for (wave in pattern.waves) assertTrue("$pattern", abs(wave.seconds) in 10f..20f)
        }
    }

    @Test
    fun `a damaged file is an IOException`() {
        val (request, visible) = requestOf(LookPattern.GLOW, LookScreen.HOME, isLight = false)
        assertThrows(IOException::class.java) { LookScene.make(request, visible, false, { asset(it).copyOf(100) }) {} }
        assertThrows(IOException::class.java) {
            LookScene.make(request, visible, false, { if (it == LOOK_NOISE) ByteArray(9) else asset(it) }) {}
        }
    }

    @Test
    fun `the picture takes the place it has on the screen`() {
        val low = LookPattern.GLOW.spotOn(LookScreen.LISTS)!!
        val (request, visible) = requestOf(LookPattern.GLOW, LookScreen.LISTS, isLight = false)
        val scene = LookScene.make(request, visible, false, ::asset) {}!!
        val box = LookFit(low, 148f, 596f, 1280).boxOf(scene, 1280f, 720f)
        assertEquals(((low.picture.top + scene.top) * 2 / 3f).toInt(), box.top)
        assertEquals(720, box.bottom)
        assertEquals(0 to 1280, box.left to box.right)
        // The menu of ribbed glass is as wide as the menu is now.
        val menu = LookPattern.RIBBED.spotOn(LookScreen.HOME)!!
        val (strip, width) = requestOf(LookPattern.RIBBED, LookScreen.HOME, isLight = false)
        assertEquals(120, LookFit(menu, 120f, 480f, 1920).boxOf(LookScene.make(strip, width, false, ::asset) {}!!, 1920f, 1080f).right)
        // Beside the menu and the column it stops where the column stops.
        assertEquals(480, LookFit(LookPattern.RIBBED.spotOn(LookScreen.DETAILS)!!, 120f, 480f, 1920).visibleWidth)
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
        for (pattern in PATTERNS) {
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
        for (pattern in PATTERNS) {
            val (request, visible) = requestOf(pattern, LookScreen.DETAILS, isLight = false)
            val times = List(4) {
                val start = System.nanoTime()
                LookScene.make(request, visible, false, ::asset) {}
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
        val (first, second, third) = read(pattern, patternWidth, patternHeight, u, v)
        val tables = colors.size / LookScene.COLOR_WIDTH / 256
        val table = if (x.toInt() in columnFrom until columnTo) 1 else 0
        val height = 256 * tables
        val mixed = if (isGlow) {
            val tileX = floor(x).toInt() + floor(y / 256).toInt() * 97 and 255
            val at = ((floor(y).toInt() and 255) * 256 + tileX) * 2
            fun grain(i: Int) = noise!![at + i].toInt() and 255
            val place = first / 1020 + second / 1020 * LookScene.GRAIN_ROOM * (grain(0) - 128) / 128
            read(colors, LookScene.COLOR_WIDTH, height, (grain(1) + 0.5f) / LookScene.COLOR_WIDTH, ((place - 0.5f / 255).coerceIn(0f, 1f) * 255 + 0.5f + 256 * table) / height)
        } else {
            val row = (first / 4 + 0.5f + 256 * table) / height
            val full = read(colors, LookScene.COLOR_WIDTH, height, (second / 4 + 0.5f) / LookScene.COLOR_WIDTH, row)
            val bare = read(colors, LookScene.COLOR_WIDTH, height, (LookScene.BARE + 1f) / LookScene.COLOR_WIDTH, row)
            List(3) { bare[it] + (full[it] - bare[it]) * (third / 1020).coerceAtMost(1f) }
        }
        // The lowest ten bits are blue, and there are four steps in one of the screen.
        return mixed.reversed().map { it / 4 }
    }

    /** A texture with a straight line between its pixels, the way the graphics chip reads it. */
    private fun read(texture: IntArray, width: Int, height: Int, u: Float, v: Float): List<Float> {
        val x = u * width - 0.5f
        val y = v * height - 0.5f
        val left = floor(x).toInt()
        val top = floor(y).toInt()
        fun at(column: Int, row: Int, shift: Int) = (texture[row.coerceIn(0, height - 1) * width + column.coerceIn(0, width - 1)] shr shift and 1023).toFloat()
        fun mix(a: Float, b: Float, share: Float) = a + (b - a) * share
        return listOf(0, 10, 20).map { shift ->
            mix(mix(at(left, top, shift), at(left + 1, top, shift), x - left), mix(at(left, top + 1, shift), at(left + 1, top + 1, shift), x - left), y - top)
        }
    }
}
