package tv.own.owntv.ui.look

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Builds lookup tables and procedural static textures for the live Ribbed glass renderer from OwnTV's LookColors:
 * - 256x32 RGB10_A2 dual LUT (rows 0..15 sharp glass colors across user hue -> film tint; rows 16..31 soft room glow).
 *   For Level 1, 0.55x of the lower half is folded into the upper half so the fragment shader reads once per light.
 * - 1024x1 RGB10_A2 EDGE table (edge glint, vertical slat line, line haze by pixel distance).
 * - 128x128 RG8 seamless 3-octave value noise for the light field.
 * - 148x270 RGBA8 menu strip baked from LookRecipes.ribbedStrip so the breathing menu ribs match the still picture.
 *
 * Dark theme stores additive light (blended with GL_ONE, GL_ONE).
 * Light theme stores normalized absorption (blended with GL_ZERO, GL_ONE_MINUS_SRC_COLOR) so the exact same shaders
 * render crisp colored glass refraction on the light paper page with zero extra shader branches.
 */
internal object RibbedLut {
    const val LUT_WIDTH = 256
    const val LUT_HEIGHT = 32
    const val LUT_SIZE = LUT_WIDTH * LUT_HEIGHT
    const val EDGE_WIDTH = 1024
    const val NOISE_SIZE = 128
    const val STRIP_WIDTH = 148
    const val STRIP_HEIGHT = 270

    class Bundle {
        val lutFull = IntArray(LUT_SIZE)
        val lutLight = IntArray(LUT_SIZE)
        val paleBase = FloatArray(3)
        val paleTint = FloatArray(3)
    }

    /** Populates both Level 0 and Level 1 LUTs plus edge highlight colors for [choice], [tintHue], and [tokens]. */
    fun fill(choice: LookChoice, tintHue: LookHue?, tokens: LookTokens, out: Bundle) {
        val baseChoice = choice.copy(pattern = LookPattern.RIBBED, movement = LookMovement.MOVING)
        val tintChoice = (tintHue ?: LookHue.ORANGE).let { hue ->
            baseChoice.tinted(hue, tokens) ?: baseChoice
        }
        val baseRaw = curveOf(baseChoice, tokens)
        val tintRaw = curveOf(tintChoice, tokens)
        val basePal = smoothPalette(baseRaw)
        val tintPal = smoothPalette(tintRaw)

        val pageR = (tokens.page shr 16 and 255) / 255f
        val pageG = (tokens.page shr 8 and 255) / 255f
        val pageB = (tokens.page and 255) / 255f
        val isLight = tokens.isLight

        if (isLight) {
            for (c in 0 until 3) {
                val pageC = if (c == 0) pageR else if (c == 1) pageG else pageB
                // Peak color absorption near p = 0.50 (primary rib) for crisp edge highlights on light paper.
                val bAt = samplePal(basePal, 0.50f, c)
                val tAt = samplePal(tintPal, 0.50f, c)
                out.paleBase[c] = (((pageC - bAt) / max(pageC, 0.01f)) * 1.45f).coerceIn(0f, 0.68f)
                out.paleTint[c] = (((pageC - tAt) / max(pageC, 0.01f)) * 1.45f).coerceIn(0f, 0.68f)
            }
        } else {
            for (c in 0 until 3) {
                out.paleBase[c] = (samplePal(basePal, 0.585f, c) * 1.25f + 0.06f).coerceIn(0f, 1.35f)
                out.paleTint[c] = (samplePal(tintPal, 0.585f, c) * 1.25f + 0.06f).coerceIn(0f, 1.35f)
            }
        }

        val paleFlashR = if (isLight) 0.90f else 1.18f
        val paleFlashG = if (isLight) 0.98f else 1.00f
        val paleFlashB = if (isLight) 1.15f else 0.80f
        val rBuf = FloatArray(3)
        val lumaW = floatArrayOf(0.3f, 0.6f, 0.1f)

        for (y in 0 until 16) {
            val f = y / 15f
            val flash = 4f * f * (1f - f) * (if (isLight) 0.35f else 0.85f)
            for (x in 0 until LUT_WIDTH) {
                val p = x / (LUT_WIDTH - 1f)
                for (half in 0 until 2) {
                    var lum = 0f
                    for (c in 0 until 3) {
                        val pageC = if (c == 0) pageR else if (c == 1) pageG else pageB
                        val g0: Float
                        val g1: Float
                        if (isLight) {
                            val sp = if (half == 1) 0.45f else p
                            g0 = max(0f, (pageC - samplePal(basePal, sp, c)) / max(pageC, 0.01f)) * 1.45f
                            g1 = max(0f, (pageC - samplePal(tintPal, sp, c)) / max(pageC, 0.01f)) * 1.45f
                        } else {
                            val sp = if (half == 1) 0.45f else p
                            g0 = max(0f, samplePal(basePal, sp, c) - samplePal(basePal, 0f, c))
                            g1 = max(0f, samplePal(tintPal, sp, c) - samplePal(tintPal, 0f, c))
                        }
                        val v = g0 + (g1 - g0) * f
                        rBuf[c] = v
                        lum += v * lumaW[c]
                    }
                    val scale = if (half == 1) {
                        val d = (p - 0.56f) / 0.24f
                        (if (isLight) 0.18f else 0.22f) * exp(-d * d)
                    } else {
                        val d = (p - 0.59f) / 0.05f
                        val gain = if (isLight) 1.05f else 1.18f
                        val peak = if (isLight) 0.28f else 0.42f
                        gain * (1f + peak * exp(-d * d))
                    }
                    val maxCh = if (isLight) 0.72f else 1f
                    val r0 = ((rBuf[0] + (paleFlashR * lum - rBuf[0]) * flash) * scale).coerceIn(0f, maxCh)
                    val r1 = ((rBuf[1] + (paleFlashG * lum - rBuf[1]) * flash) * scale).coerceIn(0f, maxCh)
                    val r2 = ((rBuf[2] + (paleFlashB * lum - rBuf[2]) * flash) * scale).coerceIn(0f, maxCh)
                    out.lutFull[(y + half * 16) * LUT_WIDTH + x] = packRgb10A2(r0, r1, r2)
                }
            }
        }

        // Level 1 LUT folds 0.55x of the soft lower half into the upper half for single-read shading.
        out.lutFull.copyInto(out.lutLight)
        val halfCount = LUT_WIDTH * 16
        for (i in 0 until halfCount) {
            val a = out.lutFull[i]
            val b = out.lutFull[i + halfCount]
            val r = min(1023, (a and 1023) + ((b and 1023) * 0.55f).toInt())
            val g = min(1023, (a ushr 10 and 1023) + ((b ushr 10 and 1023) * 0.55f).toInt())
            val bl = min(1023, (a ushr 20 and 1023) + ((b ushr 20 and 1023) * 0.55f).toInt())
            out.lutLight[i] = r or (g shl 10) or (bl shl 20) or (3 shl 30)
        }
    }

    /** Builds the 1024x1 RGB10_A2 slat edge profile (glint, bright line, line haze). */
    fun fillEdge(out: IntArray) {
        for (i in 0 until EDGE_WIDTH) {
            val d = (i + 0.5) / 4.0
            val a = (2.0.pow(-d * 0.96) * 0.5 + 2.0.pow(-d * 0.16) * 0.1) / 0.6
            val b = (1.15 * 2.0.pow(-d * d * 0.85) + 0.15 / (1.0 + d * d * 0.033)) / 1.3
            val c = (0.10 * 2.0.pow(-d * 0.036) + 0.03 * 2.0.pow(-d * 0.0096)) / 0.13
            out[i] = packRgb10A2(a.toFloat(), b.toFloat(), c.toFloat())
        }
    }

    /** Builds a 128x128 RG8 seamless 3-octave value noise tile for the light field. */
    fun fillNoise(out: ByteArray) {
        val n = NOISE_SIZE
        fun h(x: Int, y: Int, s: Int, m: Int): Float {
            val xm = ((x % m) + m) % m
            val ym = ((y % m) + m) % m
            val v = sin(xm * 17.3 + ym * 91.7 + s * 311.1 + 11.7) * 43758.5453
            return (v - floor(v)).toFloat()
        }
        fun vNoise(x: Float, y: Float, m: Int, s: Int): Float {
            val i = floor(x).toInt()
            val j = floor(y).toInt()
            val fx = x - i
            val fy = y - j
            val u = fx * fx * fx * (fx * (fx * 6f - 15f) + 10f)
            val w = fy * fy * fy * (fy * (fy * 6f - 15f) + 10f)
            val a = h(i, j, s, m)
            val b = h(i + 1, j, s, m)
            val c = h(i, j + 1, s, m)
            val d = h(i + 1, j + 1, s, m)
            val ab = a + (b - a) * u
            val cd = c + (d - c) * u
            return ab + (cd - ab) * w
        }
        for (y in 0 until n) {
            for (x in 0 until n) {
                val base = (y * n + x) * 2
                for (c in 0 until 2) {
                    var sum = 0f
                    var weight = 0.58f
                    for (o in 0 until 3) {
                        val m = 4 shl o
                        sum += weight * vNoise(x.toFloat() / n * m, y.toFloat() / n * m, m, c * 7 + o)
                        weight *= 0.48f
                    }
                    out[base + c] = (sum.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
                }
            }
        }
    }

    /**
     * Bakes the 148x270 RGBA8 resting menu strip directly from [LookRecipes.ribbedStrip] in [choice] and [tokens],
     * so the breathing menu ribs match the still picture identically in both dark and light themes.
     */
    fun bakeMenuStrip(choice: LookChoice, tokens: LookTokens, readAsset: (String) -> ByteArray, outRgba: ByteArray) {
        val pic = LookRecipes.ribbedStrip
        val shape = LookShape.read(readAsset(if (tokens.isLight) pic.light else pic.dark))
        val table = LookTable.of(choice.copy(pattern = LookPattern.RIBBED), tokens, pic, column = false)
        val w = STRIP_WIDTH
        val h = STRIP_HEIGHT
        val lines = Array(shape.planes.size) { IntArray(shape.width) }
        val stepY = shape.height.toFloat() / h
        for (y in 0 until h) {
            val sy = (y * stepY).toInt().coerceIn(0, shape.height - 1)
            for (p in shape.planes.indices) shape.planes[p].row(sy, lines[p], shape.width)
            for (x in 0 until w) {
                val sx = (x * shape.width / w).coerceIn(0, shape.width - 1)
                val shade = (lines[0][sx] + 128 ushr 8).coerceIn(0, 255)
                val place = (lines[1][sx] + 128 ushr 8).coerceIn(0, 255)
                val share = (lines[2][sx] + 128 ushr 8).coerceIn(0, 255)
                val full = table.full[(shade shl 8) or place]
                val bare = table.bare[shade]
                val r10 = (bare ushr 20 and 1023) + (((full ushr 20 and 1023) - (bare ushr 20 and 1023)) * share) / 255
                val g10 = (bare ushr 10 and 1023) + (((full ushr 10 and 1023) - (bare ushr 10 and 1023)) * share) / 255
                val b10 = (bare and 1023) + (((full and 1023) - (bare and 1023)) * share) / 255
                val dst = (y * w + x) * 4
                outRgba[dst] = ((r10 + 2) ushr 2).coerceIn(0, 255).toByte()
                outRgba[dst + 1] = ((g10 + 2) ushr 2).coerceIn(0, 255).toByte()
                outRgba[dst + 2] = ((b10 + 2) ushr 2).coerceIn(0, 255).toByte()
                outRgba[dst + 3] = 255.toByte()
            }
        }
    }

    private fun smoothPalette(raw: FloatArray): FloatArray {
        val out = FloatArray(LUT_WIDTH * 3)
        for (i in 0 until LUT_WIDTH) {
            for (c in 0 until 3) {
                var sum = 0f
                var weight = 0f
                for (d in -3..3) {
                    val g = exp(-(d * d) / 4f)
                    sum += raw[(i + d).coerceIn(0, LUT_WIDTH - 1) * 3 + c] * g
                    weight += g
                }
                out[i * 3 + c] = sum / weight
            }
        }
        return out
    }

    private fun samplePal(pal: FloatArray, p: Float, channel: Int): Float {
        val x = (p * (LUT_WIDTH - 1)).coerceIn(0f, (LUT_WIDTH - 1).toFloat())
        val i = min(LUT_WIDTH - 2, floor(x).toInt())
        val frac = x - i
        return pal[i * 3 + channel] + (pal[(i + 1) * 3 + channel] - pal[i * 3 + channel]) * frac
    }

    internal fun packRgb10A2(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 1023f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 1023f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 1023f + 0.5f).toInt()
        return ri or (gi shl 10) or (bi shl 20) or (3 shl 30)
    }

    private fun curveOf(choice: LookChoice, tokens: LookTokens): FloatArray {
        val list = choice.pattern.list(tokens.isLight)
        val stops = lookStops(choice, tokens)
        val light = smoothLine(DoubleArray(stops.size) { stops[it].light }, list.places, LUT_WIDTH)
        val a = smoothLine(DoubleArray(stops.size) { stops[it].a }, list.places, LUT_WIDTH)
        val b = smoothLine(DoubleArray(stops.size) { stops[it].b }, list.places, LUT_WIDTH)
        val rgb = FloatArray(LUT_WIDTH * 3)
        for (i in 0 until LUT_WIDTH) {
            val l = (light[i] + 0.3963377774f * a[i] + 0.2158037573f * b[i]).let { it * it * it }
            val m = (light[i] - 0.1055613458f * a[i] - 0.0638541728f * b[i]).let { it * it * it }
            val s = (light[i] - 0.0894841775f * a[i] - 1.291485548f * b[i]).let { it * it * it }
            rgb[i * 3] = toSrgb(4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s)
            rgb[i * 3 + 1] = toSrgb(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s)
            rgb[i * 3 + 2] = toSrgb(-0.0041960863f * l - 0.7034186147f * m + 1.707614701f * s)
        }
        rgb[0] = (tokens.page shr 16 and 255) / 255f
        rgb[1] = (tokens.page shr 8 and 255) / 255f
        rgb[2] = (tokens.page and 255) / 255f
        return rgb
    }

    private fun toSrgb(linear: Float): Float {
        val c = linear.coerceIn(0f, 1f)
        return if (c <= 0.0031308f) c * 12.92f else (1.055 * c.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()
    }
}
