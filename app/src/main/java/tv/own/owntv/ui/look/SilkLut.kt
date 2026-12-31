package tv.own.owntv.ui.look

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow

/*
 * Builds the 256x2 RGB10_A2 color lookup table and derived accent colors for the live Silk renderer from OwnTV's
 * LookColors recipe.
 *
 * Row 0 (v = 0.25) holds the user's chosen Silk hue/second/strength; row 1 (v = 0.75) holds the active film/show
 * tint (or warm amber-orange on the details page).
 *
 * Dark theme stores direct luminous sRGB values (matching grain-lut-teal / grain-lut-film in the Silk demo).
 * Light theme stores normalized absorption values for GL_ZERO, GL_ONE_MINUS_SRC_COLOR so every Silk pass (cloth,
 * lit edge, bloom, spark, Live TV haze) tints the light paper page cleanly with zero extra shader branches.
 */
internal object SilkLut {
    const val WIDTH = 256
    const val HEIGHT = 2
    const val SIZE = WIDTH * HEIGHT

    /** Output color bundle updated in place whenever style or film tint changes (zero allocation at draw time). */
    class Palette {
        val texels = IntArray(SIZE)
        val baseHalo = FloatArray(3)
        val tintHalo = FloatArray(3)
        val baseSpark = FloatArray(3)
        val tintSpark = FloatArray(3)
        val hazeColor = FloatArray(3)
        val flashColor = FloatArray(3)
        val coreColor = FloatArray(3)
        val glintColor = FloatArray(3)
    }

    /** Populates [out] for [choice], optional [tintHue], and [tokens]. */
    fun fill(choice: LookChoice, tintHue: LookHue?, tokens: LookTokens, out: Palette) {
        // Silk's monotonic luminous curve matches Glow's stop ramp (page -> saturated midtones -> cream highlight),
        // while still honoring the user's chosen hue, second color, and strength.
        val baseChoice = choice.copy(pattern = LookPattern.GLOW, movement = LookMovement.MOVING)
        val tintChoice = (tintHue ?: LookHue.ORANGE).let { hue ->
            baseChoice.tinted(hue, tokens) ?: baseChoice
        }
        val baseRgb = curveOf(baseChoice, tokens)
        val tintRgb = curveOf(tintChoice, tokens)

        val pageR = (tokens.page shr 16 and 255) / 255f
        val pageG = (tokens.page shr 8 and 255) / 255f
        val pageB = (tokens.page and 255) / 255f
        val isLight = tokens.isLight

        for (col in 0 until WIDTH) {
            val t = col / (WIDTH - 1f)
            val bR = baseRgb[col * 3]
            val bG = baseRgb[col * 3 + 1]
            val bB = baseRgb[col * 3 + 2]
            val fR = tintRgb[col * 3]
            val fG = tintRgb[col * 3 + 1]
            val fB = tintRgb[col * 3 + 2]

            if (isLight) {
                val sm = smooth(0f, 0.05f, t)
                // Amplify subtle light-theme curve slightly so the thin cloth folds read clearly against light paper,
                // while keeping contrast safe under dark text.
                val boost = 1.45f * sm
                out.texels[col] = packRgb10A2(
                    (((pageR - bR) / max(pageR, 0.01f)) * boost).coerceIn(0f, 0.72f),
                    (((pageG - bG) / max(pageG, 0.01f)) * boost).coerceIn(0f, 0.72f),
                    (((pageB - bB) / max(pageB, 0.01f)) * boost).coerceIn(0f, 0.72f),
                )
                out.texels[WIDTH + col] = packRgb10A2(
                    (((pageR - fR) / max(pageR, 0.01f)) * boost).coerceIn(0f, 0.72f),
                    (((pageG - fG) / max(pageG, 0.01f)) * boost).coerceIn(0f, 0.72f),
                    (((pageB - fB) / max(pageB, 0.01f)) * boost).coerceIn(0f, 0.72f),
                )
            } else {
                out.texels[col] = packRgb10A2(bR, bG, bB)
                out.texels[WIDTH + col] = packRgb10A2(fR, fG, fB)
            }
        }

        // Derive halo, spark, and haze colors directly from the LUT so every user hue and theme stays cohesive.
        sampleTexel(out.texels, 0, 0.72f, out.baseHalo)
        sampleTexel(out.texels, 1, 0.72f, out.tintHalo)
        sampleTexel(out.texels, 0, 0.90f, out.baseSpark)
        sampleTexel(out.texels, 1, 0.90f, out.tintSpark)
        sampleTexel(out.texels, 0, 0.78f, out.hazeColor)

        if (isLight) {
            // Subtle warm absorption for transition flash, crisp deep tip core on light paper.
            out.flashColor[0] = 0.16f; out.flashColor[1] = 0.22f; out.flashColor[2] = 0.32f
            out.coreColor[0] = 0.34f; out.coreColor[1] = 0.30f; out.coreColor[2] = 0.26f
            out.glintColor[0] = 0.18f; out.glintColor[1] = 0.16f; out.glintColor[2] = 0.14f
        } else {
            // Exact warm gold transition flash and cream-white tip core from look-silk.js.
            out.flashColor[0] = 1.00f; out.flashColor[1] = 0.82f; out.flashColor[2] = 0.56f
            out.coreColor[0] = 0.75f; out.coreColor[1] = 0.72f; out.coreColor[2] = 0.62f
            out.glintColor[0] = 0.30f; out.glintColor[1] = 0.30f; out.glintColor[2] = 0.26f
            // Boost halo saturation slightly like look-silk.js (.22,.80,.72) / (.95,.50,.16).
            for (c in 0 until 3) {
                out.baseHalo[c] = (out.baseHalo[c] * 1.15f).coerceIn(0f, 1f)
                out.tintHalo[c] = (out.tintHalo[c] * 1.15f).coerceIn(0f, 1f)
                out.baseSpark[c] = (out.baseSpark[c] * 1.12f).coerceIn(0f, 1f)
                out.tintSpark[c] = (out.tintSpark[c] * 1.12f).coerceIn(0f, 1f)
            }
        }
    }

    private fun sampleTexel(texels: IntArray, row: Int, t: Float, out: FloatArray) {
        val pos = (t * (WIDTH - 1)).coerceIn(0f, (WIDTH - 1).toFloat())
        val i0 = floor(pos).toInt().coerceIn(0, WIDTH - 2)
        val frac = pos - i0
        val p0 = texels[row * WIDTH + i0]
        val p1 = texels[row * WIDTH + i0 + 1]
        for (c in 0 until 3) {
            val shift = c * 10
            val a = (p0 ushr shift and 1023) / 1023f
            val b = (p1 ushr shift and 1023) / 1023f
            out[c] = a + (b - a) * frac
        }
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
