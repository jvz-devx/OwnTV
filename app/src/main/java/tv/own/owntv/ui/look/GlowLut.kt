package tv.own.owntv.ui.look

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * Builds the 256x16 RGB10_A2 lookup table for the moving Glow shaders from OwnTV's LookColors recipe.
 *
 * Row 0 holds the user's chosen Glow hue/second/strength; row 15 holds the active film/show tint (or warm fire
 * accent during a film-details sweep), with the white-gold front flash in the middle rows.
 *
 * Dark theme stores additive-screen light (blended with GL_ONE, GL_ONE_MINUS_SRC_COLOR).
 * Light theme stores normalized absorption (blended with GL_ZERO, GL_ONE_MINUS_SRC_COLOR) so the exact same
 * shaders darken and tint the light page and column panel with zero extra shader branches.
 */
internal object GlowLut {
    const val WIDTH = 256
    const val HEIGHT = 16
    const val SIZE = WIDTH * HEIGHT

    /**
     * Fills [out] (length [SIZE]) with packed GL_UNSIGNED_INT_2_10_10_10_REV (R in bits 0..9, G in 10..19,
     * B in 20..29, A=3 in 30..31) ready for upload into an RGB10_A2 texture read via `.rgb`.
     */
    fun fill(choice: LookChoice, tintHue: LookHue?, tokens: LookTokens, out: IntArray) {
        val baseChoice = choice.copy(pattern = LookPattern.GLOW, movement = LookMovement.MOVING)
        // Row 15: explicit film tint when active, otherwise a warm amber-orange sweep for film details.
        val fireChoice = (tintHue ?: LookHue.ORANGE).let { hue ->
            baseChoice.tinted(hue, tokens) ?: baseChoice
        }
        val baseRgb = curveOf(baseChoice, tokens)
        val fireRgb = curveOf(fireChoice, tokens)

        val pageR = (tokens.page shr 16 and 255) / 255f
        val pageG = (tokens.page shr 8 and 255) / 255f
        val pageB = (tokens.page and 255) / 255f
        val isLight = tokens.isLight

        for (row in 0 until HEIGHT) {
            val h = row / (HEIGHT - 1f)
            val flash = 4f * h * (1f - h)
            val flashMix = if (isLight) flash * 0.22f else flash * 0.8f

            val zR = sampleAt(baseRgb, fireRgb, 0f, h, flashMix, 0, isLight)
            val zG = sampleAt(baseRgb, fireRgb, 0f, h, flashMix, 1, isLight)
            val zB = sampleAt(baseRgb, fireRgb, 0f, h, flashMix, 2, isLight)

            val rowOff = row * WIDTH
            for (col in 0 until WIDTH) {
                val sx = (col + 0.5f) / WIDTH
                val x = if (col == 0) 0f else min(1f - exp(-4.5f * (sx - 0.5f / WIDTH)), 0.95f)
                val rAt = sampleAt(baseRgb, fireRgb, x, h, flashMix, 0, isLight)
                val gAt = sampleAt(baseRgb, fireRgb, x, h, flashMix, 1, isLight)
                val bAt = sampleAt(baseRgb, fireRgb, x, h, flashMix, 2, isLight)

                val rOut: Float
                val gOut: Float
                val bOut: Float
                if (isLight) {
                    // dst * (1 - src) = target => src = (page - target) / page. At col 0, target == page -> src == 0.
                    val sm = smooth(0f, 0.04f, x)
                    rOut = (((pageR - rAt) / max(pageR, 0.01f)) * sm).coerceIn(0f, 1f)
                    gOut = (((pageG - gAt) / max(pageG, 0.01f)) * sm).coerceIn(0f, 1f)
                    bOut = (((pageB - bAt) / max(pageB, 0.01f)) * sm).coerceIn(0f, 1f)
                } else {
                    val sm = smooth(0f, 0.06f, x)
                    rOut = max(rAt - max(zR, pageR * sm), 0f).coerceIn(0f, 1f)
                    gOut = max(gAt - max(zG, pageG * sm), 0f).coerceIn(0f, 1f)
                    bOut = max(bAt - max(zB, pageB * sm), 0f).coerceIn(0f, 1f)
                }
                out[rowOff + col] = packRgb10A2(rOut, gOut, bOut)
            }
        }
    }

    /** Packs normalized RGB [0..1] in GL_UNSIGNED_INT_2_10_10_10_REV channel order (R low, G mid, B high, A=3). */
    internal fun packRgb10A2(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 1023f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 1023f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 1023f + 0.5f).toInt()
        return ri or (gi shl 10) or (bi shl 20) or (3 shl 30)
    }

    private fun sampleAt(
        baseRgb: FloatArray,
        fireRgb: FloatArray,
        x: Float,
        h: Float,
        flashMix: Float,
        channel: Int,
        isLight: Boolean,
    ): Float {
        val pos = (x * 255f).coerceIn(0f, 255f)
        val i0 = floor(pos).toInt().coerceIn(0, 254)
        val frac = pos - i0
        val i1 = i0 + 1

        val aR = baseRgb[i0 * 3] + (baseRgb[i1 * 3] - baseRgb[i0 * 3]) * frac
        val aG = baseRgb[i0 * 3 + 1] + (baseRgb[i1 * 3 + 1] - baseRgb[i0 * 3 + 1]) * frac
        val aB = baseRgb[i0 * 3 + 2] + (baseRgb[i1 * 3 + 2] - baseRgb[i0 * 3 + 2]) * frac

        val fR = fireRgb[i0 * 3] + (fireRgb[i1 * 3] - fireRgb[i0 * 3]) * frac
        val fG = fireRgb[i0 * 3 + 1] + (fireRgb[i1 * 3 + 1] - fireRgb[i0 * 3 + 1]) * frac
        val fB = fireRgb[i0 * 3 + 2] + (fireRgb[i1 * 3 + 2] - fireRgb[i0 * 3 + 2]) * frac

        val lR = aR + (fR - aR) * h
        val lG = aG + (fG - aG) * h
        val lB = aB + (fB - aB) * h

        if (flashMix <= 0f) {
            return when (channel) {
                0 -> lR
                1 -> lG
                else -> lB
            }
        }
        val lum = lR * 0.36f + lG * 0.4f + lB * 0.24f
        return if (isLight) {
            // Subtle warm golden tint on light theme without clipping above page white.
            when (channel) {
                0 -> lR + (min(lum * 1.04f, 1f) - lR) * flashMix
                1 -> lG + (lum * 0.96f - lG) * flashMix
                else -> lB + (lum * 0.80f - lB) * flashMix
            }
        } else {
            when (channel) {
                0 -> lR + (lum * 1.32f - lR) * flashMix
                1 -> lG + (lum * 1.05f - lG) * flashMix
                else -> lB + (lum * 0.72f - lB) * flashMix
            }
        }
    }

    /** Evaluates the 256-entry smooth OKLab color curve of [choice] into interleaved sRGB [0..1] triples. */
    private fun curveOf(choice: LookChoice, tokens: LookTokens): FloatArray {
        val list = choice.pattern.list(tokens.isLight)
        val stops = lookStops(choice, tokens)
        val light = smoothLine(DoubleArray(stops.size) { stops[it].light }, list.places, WIDTH)
        val a = smoothLine(DoubleArray(stops.size) { stops[it].a }, list.places, WIDTH)
        val b = smoothLine(DoubleArray(stops.size) { stops[it].b }, list.places, WIDTH)
        val rgb = FloatArray(WIDTH * 3)
        for (i in 0 until WIDTH) {
            val l = (light[i] + 0.3963377774f * a[i] + 0.2158037573f * b[i]).let { it * it * it }
            val m = (light[i] - 0.1055613458f * a[i] - 0.0638541728f * b[i]).let { it * it * it }
            val s = (light[i] - 0.0894841775f * a[i] - 1.291485548f * b[i]).let { it * it * it }
            rgb[i * 3] = toSrgb(4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s)
            rgb[i * 3 + 1] = toSrgb(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s)
            rgb[i * 3 + 2] = toSrgb(-0.0041960863f * l - 0.7034186147f * m + 1.707614701f * s)
        }
        // Index 0 is always the exact page color.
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
