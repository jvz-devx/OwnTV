package tv.own.owntv.ui.look

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sign

/*
 * OKLab / OKLCH color recipe and 256x16 RGB10_A2 lookup table for Flow (dark and light themes).
 * Ported from the approved Flow demo, keeping OwnTV's exact theme page color at stop 0 and achromatic fallback.
 */
internal object FlowColors {
    const val TABLE_WIDTH = 256
    const val TABLE_ROWS = 16
    const val TABLE_SIZE = TABLE_WIDTH * TABLE_ROWS

    private val DARK_LIGHT = doubleArrayOf(0.0, 0.205, 0.335, 0.485, 0.63, 0.755)
    private val DARK_CHROMA = doubleArrayOf(0.0, 0.62, 0.86, 1.0, 0.88, 0.56)
    private val DARK_AT = floatArrayOf(0f, 0.13f, 0.31f, 0.52f, 0.76f, 1f)
    private const val DARK_BASE_CHROMA = 0.072
    private const val DARK_SPREAD = 7.0

    private val LIGHT_LIGHT = doubleArrayOf(0.0, 0.925, 0.83, 0.64, 0.48, 0.36)
    private val LIGHT_CHROMA = doubleArrayOf(0.0, 0.26, 0.62, 1.05, 1.12, 0.98)
    private val LIGHT_AT = floatArrayOf(0f, 0.13f, 0.30f, 0.50f, 0.74f, 1f)
    private const val LIGHT_BASE_CHROMA = 0.088
    private const val LIGHT_SPREAD = 6.0

    private val WARM_L = doubleArrayOf(0.0, 0.0, 0.005, 0.03, 0.085, 0.10)
    private val WARM_C = doubleArrayOf(1.0, 0.45, 0.48, 0.80, 1.25, 1.55)

    private fun deg(h: Double): Double = (h % 360.0 + 360.0) % 360.0
    private fun away(a: Double, b: Double): Double = abs(deg(a - b + 180.0) - 180.0)
    private fun clamp01(v: Double): Double = if (v < 0.0) 0.0 else if (v > 1.0) 1.0 else v

    private fun smoothD(a: Double, b: Double, x: Double): Double {
        val t = clamp01((x - a) / (b - a))
        return t * t * (3.0 - 2.0 * t)
    }

    private fun leaf(h: Double): Double = 15.0 * clamp01(1.0 - abs(deg(h) - 122.0) / 24.0)

    private fun warm(h: Double): Double {
        val d = deg(h)
        return smoothD(34.0, 62.0, d) * (1.0 - smoothD(128.0, 158.0, d))
    }

    private fun deepen(h: Double, l: Double, isDark: Boolean): Double {
        if (!isDark) return h
        return h + (leaf(h) - clamp01(1.0 - abs(deg(h) - 88.0) / 40.0) * 14.0) * clamp01((0.75 - l) / 0.5)
    }

    /** Keeps light blue steel-toned instead of turning lilac by leaning toward yellow or cyan. */
    private fun toLight(h: Double): Double {
        val a = deg(100.0 - h + 180.0) - 180.0
        val b = deg(222.0 - h + 180.0) - 180.0
        val n = if (abs(a) < abs(b)) a else b
        return sign(n) * minOf(1.0, abs(n) / 20.0)
    }

    private fun inkHue(h: Double, isDark: Boolean): Double =
        if (isDark) h else h - 8.0 * clamp01(1.0 - away(h, 266.0) / 26.0)

    private fun strengthLight(strength: LookStrength, isLight: Boolean): Double = when (strength) {
        LookStrength.CALM -> if (isLight) 0.60 else 0.62
        LookStrength.NORMAL -> 1.0
        LookStrength.STRONG -> if (isLight) 1.08 else 1.12
    }

    private fun strengthChroma(strength: LookStrength): Double = when (strength) {
        LookStrength.STRONG -> 1.42
        else -> 1.0
    }

    /** Six OKLab stops for Flow: stop 0 is always [LookTokens.page], achromatic when accent has no color. */
    fun stops(choice: LookChoice, tokens: LookTokens): List<Lab> {
        val isDark = !tokens.isLight
        val page = labOf(tokens.page)
        val accentLab = labOf(tokens.accent)
        val colorless = choice.hue == null && accentLab.chroma < 0.03
        val h1 = inkHue(choice.hue?.degrees?.toDouble() ?: accentLab.hue, isDark)
        val chromaScale = if (colorless) accentLab.chroma / (if (isDark) DARK_BASE_CHROMA else LIGHT_BASE_CHROMA) else 1.0
        return stopsForHue(h1, choice.strength, tokens.isLight, page, chromaScale)
    }

    private fun stopsForHue(
        h: Double,
        strength: LookStrength,
        isLight: Boolean,
        page: Lab,
        chromaScale: Double,
    ): List<Lab> {
        val isDark = !isLight
        val lights = if (isDark) DARK_LIGHT else LIGHT_LIGHT
        val chromas = if (isDark) DARK_CHROMA else LIGHT_CHROMA
        val baseC = (if (isDark) DARK_BASE_CHROMA else LIGHT_BASE_CHROMA) * chromaScale
        val sL = strengthLight(strength, isLight)
        val sC = strengthChroma(strength)
        val vivid = 1.0 + (if (isDark) 0.50 else 0.22) * smoothD(14.0, 70.0, away(h, 255.0))
        val w = if (isDark) warm(h) else 0.0

        return List(6) { i ->
            if (i == 0) {
                page
            } else {
                val l0 = lights[i] + if (isDark) w * WARM_L[i] else 0.0
                val l = page.light + (l0 - page.light) * sL
                val c = baseC * chromas[i] * sC * vivid * mix(1.0, WARM_C[i], w)
                val hh = deepen(h + if (isDark) toLight(h) * 8.0 * (1.0 - w) * (i - 1.4) / 3.0 else 0.0, l0, isDark)
                colorOf(l, c, hh)
            }
        }
    }

    /**
     * Fills [out] (256 * 16 = 4096 ints) with packed GL_UNSIGNED_INT_2_10_10_10_REV (R low, G mid, B high, A=3)
     * matching one half of Flow's 256x32 RGB10_A2 color table.
     */
    fun packTable(choice: LookChoice, tintHue: LookHue?, tokens: LookTokens, out: IntArray) {
        val isDark = !tokens.isLight
        val page = labOf(tokens.page)
        val accentLab = labOf(tokens.accent)
        val effHue = tintHue ?: choice.hue
        val effSecond = if (tintHue != null) null else choice.second
        val colorless = effHue == null && accentLab.chroma < 0.03
        val rawH1 = effHue?.degrees?.toDouble() ?: deg(atan2(accentLab.b, accentLab.a) * 180.0 / PI)
        val h1 = inkHue(rawH1, isDark)
        val h2 = effSecond?.let { inkHue(it.degrees.toDouble(), isDark) }
        val baseC = if (isDark) DARK_BASE_CHROMA else LIGHT_BASE_CHROMA
        val chromaScale = if (colorless) accentLab.chroma / baseC else 1.0
        val at = if (isDark) DARK_AT else LIGHT_AT
        val spread = if (isDark) DARK_SPREAD else LIGHT_SPREAD

        val lArr = DoubleArray(6)
        val aArr = DoubleArray(6)
        val bArr = DoubleArray(6)

        for (row in 0 until TABLE_ROWS) {
            val m = row / (TABLE_ROWS - 1.0) * 2.0 - 1.0
            val rowHue = if (h2 == null) {
                h1 + (m * 0.5 + 0.5) * 9.0 * toLight(h1)
            } else {
                (if (m < 0.0) h1 else h2) + (if (m < 0.0) m + 0.5 else m - 0.5) * spread
            }
            val stops = stopsForHue(rowHue, choice.strength, tokens.isLight, page, chromaScale)
            for (k in 0 until 6) {
                lArr[k] = stops[k].light
                aArr[k] = stops[k].a
                bArr[k] = stops[k].b
            }
            val cl = smoothLine(lArr, at, TABLE_WIDTH)
            val ca = smoothLine(aArr, at, TABLE_WIDTH)
            val cb = smoothLine(bArr, at, TABLE_WIDTH)

            val base = row * TABLE_WIDTH
            for (col in 0 until TABLE_WIDTH) {
                if (col == 0) {
                    val pr = (tokens.page shr 16 and 255) / 255f
                    val pg = (tokens.page shr 8 and 255) / 255f
                    val pb = (tokens.page and 255) / 255f
                    out[base] = GlowLut.packRgb10A2(pr, pg, pb)
                } else {
                    val lv = cl[col]
                    val av = ca[col]
                    val bv = cb[col]
                    val l3 = (lv + 0.3963377774f * av + 0.2158037573f * bv).let { it * it * it }
                    val m3 = (lv - 0.1055613458f * av - 0.0638541728f * bv).let { it * it * it }
                    val s3 = (lv - 0.0894841775f * av - 1.291485548f * bv).let { it * it * it }
                    val r = toSrgb(4.0767416621f * l3 - 3.3077115913f * m3 + 0.2309699292f * s3)
                    val g = toSrgb(-1.2684380046f * l3 + 2.6097574011f * m3 - 0.3413193965f * s3)
                    val b = toSrgb(-0.0041960863f * l3 - 0.7034186147f * m3 + 1.707614701f * s3)
                    out[base + col] = GlowLut.packRgb10A2(r, g, b)
                }
            }
        }
    }

    /** Sample an ARGB int from a packed 256x16 table produced by [packTable], for tests and simple lookups. */
    fun sampleArgb(table: IntArray, u01: Float, v01: Float): Int {
        val col = (u01.coerceIn(0f, 1f) * (TABLE_WIDTH - 1) + 0.5f).toInt()
        val row = (v01.coerceIn(0f, 1f) * (TABLE_ROWS - 1) + 0.5f).toInt()
        val p = table[row * TABLE_WIDTH + col]
        val r = ((p and 1023) * 255 + 511) / 1023
        val g = ((p shr 10 and 1023) * 255 + 511) / 1023
        val b = ((p shr 20 and 1023) * 255 + 511) / 1023
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Bilinear sRGB [0..1] lookup from a packed 256x16 RGB10_A2 table produced by [packTable], matching
     * `textureLod(colors, at, 0.0)` in the Flow shaders with zero allocations.
     */
    fun sampleRgb(table: IntArray, u01: Float, v01: Float, out: FloatArray) {
        val fx = u01.coerceIn(0f, 1f) * (TABLE_WIDTH - 1)
        val fy = v01.coerceIn(0f, 1f) * (TABLE_ROWS - 1)
        val x0 = fx.toInt().coerceIn(0, TABLE_WIDTH - 2)
        val y0 = fy.toInt().coerceIn(0, TABLE_ROWS - 2)
        val tx = fx - x0
        val ty = fy - y0
        val w00 = (1f - tx) * (1f - ty)
        val w10 = tx * (1f - ty)
        val w01 = (1f - tx) * ty
        val w11 = tx * ty
        val row0 = y0 * TABLE_WIDTH
        val row1 = row0 + TABLE_WIDTH
        val p00 = table[row0 + x0]
        val p10 = table[row0 + x0 + 1]
        val p01 = table[row1 + x0]
        val p11 = table[row1 + x0 + 1]
        val inv = 1f / 1023f
        out[0] = ((p00 and 1023) * w00 + (p10 and 1023) * w10 + (p01 and 1023) * w01 + (p11 and 1023) * w11) * inv
        out[1] = ((p00 ushr 10 and 1023) * w00 + (p10 ushr 10 and 1023) * w10 + (p01 ushr 10 and 1023) * w01 + (p11 ushr 10 and 1023) * w11) * inv
        out[2] = ((p00 ushr 20 and 1023) * w00 + (p10 ushr 20 and 1023) * w10 + (p01 ushr 20 and 1023) * w01 + (p11 ushr 20 and 1023) * w11) * inv
    }

    private fun toSrgb(linear: Float): Float {
        val c = linear.coerceIn(0f, 1f)
        return if (c <= 0.0031308f) c * 12.92f else (1.055 * c.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()
    }
}
