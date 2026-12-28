package tv.own.owntv.ui.look

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LookNetTest {

    private fun kitOf(pattern: LookPattern, isLight: Boolean): LookKit {
        val style = LookStyle(LookChoice(pattern), tokensOf(isLight), 148, 596)
        return LookKit.make(style, LookPaint.of(style.choice, style.tokens, ::asset), ::asset) {}
    }

    private fun everyKit(patterns: List<LookPattern> = PATTERNS, check: (LookKit, LookPattern, Boolean, String) -> Unit) {
        for (pattern in patterns) for (isLight in listOf(false, true)) check(kitOf(pattern, isLight), pattern, isLight, "$pattern light=$isLight")
    }

    private val withNets = listOf(LookPattern.SILK, LookPattern.GLOW)

    /** Calls back with every tenth pixel of the screen that lies in a triangle, with the corners in [points]. */
    private fun covered(triangles: ShortArray, points: (Int) -> Pair<Float, Float>): BooleanArray {
        val out = BooleanArray(ACROSS * DOWN)
        for (i in triangles.indices step 3) {
            val (a, b, c) = List(3) { points(triangles[i + it].toInt()) }
            val area = (b.first - a.first) * (c.second - a.second) - (c.first - a.first) * (b.second - a.second)
            if (area == 0f) continue
            val left = ceil(minOf(a.first, b.first, c.first) / GRID).toInt().coerceAtLeast(0)
            val right = floor(maxOf(a.first, b.first, c.first) / GRID).toInt().coerceAtMost(ACROSS - 1)
            val top = ceil(minOf(a.second, b.second, c.second) / GRID).toInt().coerceAtLeast(0)
            val bottom = floor(maxOf(a.second, b.second, c.second) / GRID).toInt().coerceAtMost(DOWN - 1)
            for (y in top..bottom) for (x in left..right) {
                val px = x * GRID.toFloat()
                val py = y * GRID.toFloat()
                fun side(p: Pair<Float, Float>, q: Pair<Float, Float>) = ((q.first - p.first) * (py - p.second) - (px - p.first) * (q.second - p.second)) / area
                if (side(a, b) >= -1e-4f && side(b, c) >= -1e-4f && side(c, a) >= -1e-4f) out[y * ACROSS + x] = true
            }
        }
        return out
    }

    @Test
    fun `every screen that can come after another has a place in the kit`() = everyKit { kit, pattern, _, name ->
        // The programmes of a channel are a window of their own, and the player has only its panel.
        for (screen in LookScreen.entries - LookScreen.PLAYER - LookScreen.PROGRAMMES) assertTrue("$name $screen", kit.places.any { it.spot === pattern.spotOn(screen) })
        assertTrue(name, kit.places.size <= LookShares.MOST)
        for (place in kit.places) assertTrue(name, place.texture in kit.textures.indices)
        assertEquals("a corner has to fit in a short", true, kit.net.columns * kit.net.rows < Short.MAX_VALUE)
        for (place in kit.places) assertEquals(name, kit.net.columns * kit.net.rows * 4, place.corners.size)
    }

    /** Where the way begins and ends it must be the picture that stands there, or the change would show. */
    @Test
    fun `at rest it reads the same pattern as the still picture`() = everyKit { kit, pattern, isLight, name ->
        for (place in kit.places) {
            val picture = place.spot.picture
            val rest = LookScene.pattern(picture, isLight, ::asset)
            val glide = kit.textures[place.texture]
            val across = if (place.spot.area == LookArea.MENU) picture.width / 148f else 1f
            var sum = 0.0
            var count = 0
            var most = 0f
            for (y in place.spot.top until minOf(place.spot.top + picture.height, 1080) step 9) for (x in 0 until picture.width step 11) {
                val screenX = picture.left + x / across
                val still = readTexture(rest.texture.values, rest.texture.width, rest.texture.height, x * rest.toPattern[0] + rest.toPattern[2], (y - place.spot.top) * rest.toPattern[1] + rest.toPattern[3])
                val here = readTexture(glide.values, glide.width, glide.height, screenX * place.toPattern[0] + place.toPattern[2], (if (pattern == LookPattern.RIBBED) y - place.spot.top else y) * place.toPattern[1] + place.toPattern[3])
                val off = abs(still[0] - here[0]) / 4
                sum += off
                most = maxOf(most, off)
                count++
            }
            assertTrue("$name ${place.spot.picture.dark}: ${sum / count} of 255 on average, $most at most", sum / count < 0.25 && most < 12f)
        }
    }

    @Test
    fun `at rest nothing of a picture is left out`() = everyKit(withNets) { kit, pattern, isLight, name ->
        val page = if (pattern == LookPattern.GLOW) 0 else LookTable.pageAt(isLight) * 4
        for (place in kit.places) {
            val drawn = covered(kit.net.triangles(listOf(place))) { place.corners[it * 4] to place.corners[it * 4 + 1] }
            val texture = kit.textures[place.texture]
            for (y in 0 until DOWN) for (x in 0 until ACROSS) {
                if (drawn[y * ACROSS + x]) continue
                val value = readTexture(texture.values, texture.width, texture.height, x * GRID * place.toPattern[0] + place.toPattern[2], y * GRID * place.toPattern[1] + place.toPattern[3])[0]
                assertTrue("$name ${place.spot.picture.dark} at ${x * GRID}, ${y * GRID}: $value", abs(value - page) <= 4)
            }
        }
    }

    @Test
    fun `a band never folds over itself on the way`() = everyKit(listOf(LookPattern.GLOW)) { kit, _, _, name ->
        for (from in kit.places) for (to in kit.places) {
            if (from === to) continue
            val triangles = kit.net.triangles(listOf(from, to))
            for (share in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) for (i in triangles.indices step 3) {
                fun point(k: Int, axis: Int) = triangles[i + k].let { from.corners[it * 4 + axis] * (1 - share) + to.corners[it * 4 + axis] * share }
                val area = (point(1, 0) - point(0, 0)) * (point(2, 1) - point(0, 1)) - (point(2, 0) - point(0, 0)) * (point(1, 1) - point(0, 1))
                assertTrue("$name at $share: $area", area < 0)
            }
        }
    }

    /** The surface has to be equal to the still picture, also under a screen that has no column of its own. */
    @Test
    fun `at rest the surface shows a panel only where the picture has one`() {
        for (pattern in PATTERNS) for (screen in LookScreen.entries) {
            val spot = pattern.spotOn(screen) ?: continue
            val expected = if (screen == LookScreen.HOME && pattern != LookPattern.RIBBED) 1f else 0f
            assertEquals("$pattern $screen", expected, spot.columnShare)
            assertEquals("$pattern $screen", expected, spot.picture.column)
        }
    }

    @Test
    fun `the grain is one material in every glow picture`() {
        val spots = LookPattern.GLOW.glideSpots
        for (spot in spots) {
            for ((one, other) in listOf(spot.picture.darkGrain to spots[0].picture.darkGrain, spot.picture.lightGrain to spots[0].picture.lightGrain)) {
                assertEquals(listOf(other!!.amount, other.dark, other.full, other.hue), one!!.run { listOf(amount, dark, full, hue) })
            }
        }
    }

    @Test
    fun `the still scene and the way share their colors`() {
        val style = LookStyle(LookChoice(LookPattern.GLOW), DARK, 148, 596)
        val paint = LookPaint.of(style.choice, style.tokens, ::asset)
        val spot = LookPattern.GLOW.spotOn(LookScreen.HOME)!!
        val scene = LookScene.make(LookRequest(spot.picture, style.choice, style.tokens, 148, 596), false, ::asset, paint) {}!!
        assertSame(paint, scene.paint)
        assertSame(paint, LookKit.make(style, paint, ::asset) {}.paint)
    }

    /** How much of the screen a change draws, next to what a picture draws that only moves. Not a limit. */
    @Test
    fun `size of a change`() = everyKit(withNets) { kit, pattern, isLight, name ->
        if (isLight) return@everyKit
        fun share(places: List<LookPlace>, at: (Int, Int) -> Float) = covered(kit.net.triangles(places)) { at(it, 0) to at(it, 1) }.count { it } * 100 / (ACROSS * DOWN)
        for (from in kit.places) for (to in kit.places) {
            if (from === to) continue
            val rest = listOf(from, to).map { place -> share(listOf(place)) { i, axis -> place.corners[i * 4 + axis] } }
            val way = (1..7).map { step -> share(listOf(from, to)) { i, axis -> from.corners[i * 4 + axis] * (1 - step / 8f) + to.corners[i * 4 + axis] * step / 8f } }
            println("$name ${from.spot.picture.dark}+${from.spot.lower} to ${to.spot.picture.dark}+${to.spot.lower}: at rest $rest % of the screen, on the way at most ${way.max()} %, on average ${way.average().toInt()} % ($pattern)")
        }
    }

    private companion object {
        const val GRID = 10
        const val ACROSS = 193
        const val DOWN = 109
    }
}
