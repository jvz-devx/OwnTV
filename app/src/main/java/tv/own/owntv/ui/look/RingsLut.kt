package tv.own.owntv.ui.look

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure OKLab color tables and 4-slot LUT manager for the Rings background.
 * Ported directly from the approved Rings demo (rings-core.js) with zero per-frame heap allocations.
 */

internal class RingsPigments {
    /** Three pigments (primary, middle, second) x 5 tone stops x 3 OKLab channels (L, a, b). */
    val stops = DoubleArray(45)

    /** Smoothstep half-width between middle and second pigment (0.07 for far hue pairs, 0.38 otherwise). */
    var join = 0.38
}

internal object RingsLut {
    const val WIDTH = 256
    const val HEIGHT = 64
    const val SLOTS = 4
    const val TEX_HEIGHT = HEIGHT * SLOTS
    const val SLOT_SIZE = WIDTH * HEIGHT

    private const val RAD = PI / 180.0
    private val TONES = doubleArrayOf(0.0, 0.24, 0.6, 0.8, 1.0)

    private val NEXT_H = doubleArrayOf(25.0, 50.0, 85.0, 120.0, 150.0, 180.0, 210.0, 235.0, 262.0, 295.0, 325.0, 355.0, 385.0)
    private val NEXT_O = doubleArrayOf(-45.0, -28.0, -35.0, 45.0, 50.0, 62.0, 55.0, 52.0, 42.0, 40.0, -38.0, -55.0, -45.0)

    private val GAM = FloatArray(4097) { i ->
        val c = (i / 4096.0).let { it * it }
        toGamma(c).toFloat()
    }

    internal fun strengthScale(strength: LookStrength, isLight: Boolean): Double = when (strength) {
        LookStrength.CALM -> if (isLight) 0.60 else 0.62
        LookStrength.NORMAL -> 1.0
        LookStrength.STRONG -> if (isLight) 1.04 else 1.10
    }

    internal fun strengthFull(strength: LookStrength): Double = when (strength) {
        LookStrength.CALM -> 1.0
        LookStrength.NORMAL -> 1.0
        LookStrength.STRONG -> 1.15
    }

    internal fun strengthFine(strength: LookStrength): Double = when (strength) {
        LookStrength.CALM -> 0.62
        LookStrength.NORMAL -> 1.0
        LookStrength.STRONG -> 1.20
    }

    private fun toLinear(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun toGamma(c: Double): Double = if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1.0 / 2.4) - 0.055
    private fun clamp(x: Double, a: Double = 0.0, b: Double = 1.0): Double = min(b, max(a, x))
    private fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t
    private fun sm(a: Double, b: Double, x: Double): Double {
        val t = clamp((x - a) / (b - a))
        return t * t * (3.0 - 2.0 * t)
    }

    internal fun deg(h: Double): Double = ((h % 360.0) + 360.0) % 360.0
    internal fun way(to: Double, h: Double): Double = deg(to - h + 180.0) - 180.0

    /** Yellow and orange lean toward red as they darken so they never turn muddy. */
    private fun yellow(h: Double): Double = clamp(1.0 - abs(way(92.0, h)) / 42.0)

    /** Automatic neighbour hue that stays clean when deep (never brown or maroon). */
    internal fun autoSecond(hueDeg: Double): Double {
        var h = deg(hueDeg)
        if (h < 25.0) h += 360.0
        var i = 0
        while (i < NEXT_H.size - 2 && h >= NEXT_H[i + 1]) i++
        val a = NEXT_H[i]
        val b = NEXT_H[i + 1]
        val o = mix(NEXT_O[i], NEXT_O[i + 1], clamp((h - a) / (b - a)))
        val adj = if (abs(o) < 24.0) 24.0 * (if (o < 0.0) -1.0 else 1.0) else o
        return deg(h + adj)
    }

    /** Resolves primary hue (degrees) and whether the choice is achromatic (white/grey accent). */
    internal fun hueAndGrey(choice: LookChoice, tokens: LookTokens): Pair<Double, Boolean> {
        choice.hue?.let { return deg(it.degrees.toDouble()) to false }
        val q = labOfArgb(tokens.accent)
        val c = hypot(q[1], q[2])
        return deg(atan2(q[2], q[1]) / RAD) to (c < 0.03)
    }

    /**
     * Film/show tint choice matching rings-core.js `tinted()`:
     * keeps colorless looks grey; if the film hue is within 30 deg of the user's own hue, switches the second
     * color to automatic so the film page stays distinct from the list page.
     */
    fun tinted(filmHue: LookHue, choice: LookChoice, tokens: LookTokens): LookChoice {
        val (ownHue, grey) = hueAndGrey(choice, tokens)
        if (grey) return choice
        val off = abs(((filmHue.degrees - ownHue + 540.0) % 360.0) - 180.0)
        if (off < 30.0) return choice.copy(hue = filmHue, second = null)
        val shiftedSecond = choice.second?.let { sec ->
            nearestHue(sec.degrees.toDouble() + filmHue.degrees.toDouble() - ownHue)
        }
        return choice.copy(hue = filmHue, second = shiftedSecond)
    }

    /** Computes the 3 x 5 OKLab pigment stops for [choice] in [tokens] into [out] without allocating arrays. */
    fun pigments(choice: LookChoice, tokens: LookTokens, out: RingsPigments = RingsPigments()): RingsPigments {
        val light = tokens.isLight
        val sScale = strengthScale(choice.strength, light)
        val sFull = strengthFull(choice.strength)
        val page = labOfArgb(tokens.page)
        val (h1, grey) = hueAndGrey(choice, tokens)
        val own2 = choice.second != null
        val h3 = choice.second?.degrees?.toDouble() ?: autoSecond(h1)

        val d = way(h3, h1)
        val far = sm(80.0, 110.0, abs(d))
        val h2 = if (far > 0.5) h1 else h1 + d * 0.5

        val rose = clamp(1.5 * (1.0 - abs(way(20.0, h3)) / 66.0))
        val amber = clamp(1.6 * (1.0 - abs(way(70.0, h3)) / 45.0))
        val up = max(amber * (1.0 - 0.45 * yellow(h3)), 0.55 * rose)
        val w2 = clamp(1.5 * (1.0 - abs(way(35.0, h2)) / 66.0))

        val midL: Double
        val midC: Double
        if (far > 0.5) {
            midL = if (light) mix(0.545, 0.575, w2) else mix(0.40, 0.45, w2)
            midC = mix(0.115, 0.135, w2)
        } else {
            midL = if (light) mix(0.49, 0.55, w2) else mix(0.36, 0.41, w2)
            midC = if (light) mix(0.098, 0.125, w2) else mix(0.112, 0.125, w2)
        }

        val dullDefault = if (grey) 0.16 else 1.0
        val dull3 = if (grey && own2) 1.0 else dullDefault

        if (light) {
            writePigment(out.stops, 0, page, light, sScale, sFull, h1, 0.655, 0.118, 0.83, 0.095, 1.0, dullDefault)
            writePigment(out.stops, 15, page, light, sScale, sFull, h2, midL, midC, 0.76, 0.08, 0.6, dullDefault)
            writePigment(
                out.stops, 30, page, light, sScale, sFull, h3,
                0.320 + 0.235 * up, mix(0.078, 0.13, max(rose, amber)), 0.62 + 0.17 * up, 0.09, 1.0, dull3,
            )
        } else {
            writePigment(out.stops, 0, page, light, sScale, sFull, h1, 0.555, 0.134, 0.77, 0.12, 1.0, dullDefault)
            writePigment(out.stops, 15, page, light, sScale, sFull, h2, midL, midC, 0.62, 0.09, 0.5, dullDefault)
            writePigment(
                out.stops, 30, page, light, sScale, sFull, h3,
                0.345 + 0.13 * up, mix(0.108, 0.134, max(rose, amber)), 0.60 + 0.12 * up, 0.112, 1.0, dull3,
            )
        }
        out.join = if (far > 0.5) 0.07 else 0.38
        return out
    }

    private fun writePigment(
        dst: DoubleArray,
        baseOffset: Int,
        page: DoubleArray,
        light: Boolean,
        sScale: Double,
        sFull: Double,
        h: Double,
        baseL: Double,
        baseC: Double,
        litL: Double,
        litC: Double,
        own: Double,
        dull: Double,
    ) {
        val y = yellow(h)
        val hd = h - y * own * (if (light) 6.0 else 22.0) - (if (light) 6.0 * clamp(1.0 - abs(way(50.0, h)) / 25.0) else 0.0)
        val l = baseL + y * own * (if (light) 0.13 else 0.10) * (1.0 + if (baseL < 0.5) 0.6 else 0.0)
        val chromaScale = min(1.0, 0.4 + 0.6 * sScale)

        fun putAt(slot: Int, targetL: Double, targetC: Double, targetH: Double) {
            val fittedC = fitChroma(targetL, targetC * sFull * dull, targetH)
            val a = fittedC * cos(targetH * RAD)
            val b = fittedC * sin(targetH * RAD)
            val o = baseOffset + slot * 3
            dst[o] = mix(page[0], targetL, sScale)
            dst[o + 1] = a * chromaScale
            dst[o + 2] = b * chromaScale
        }

        // Stop 0: exact page color.
        dst[baseOffset] = page[0]
        dst[baseOffset + 1] = page[1]
        dst[baseOffset + 2] = page[2]

        // Stop 1: wash.
        if (light) {
            putAt(1, mix(page[0], l, 0.30), baseC * 0.50, hd)
        } else {
            putAt(1, mix(page[0], l, 0.42), baseC * 0.62, hd - y * 8.0)
        }
        // Stop 2: full pigment.
        putAt(2, l, baseC, hd)
        // Stop 3: lit.
        val w75 = way(75.0, h)
        putAt(3, max(litL, l + 0.12), litC, h + w75 * (if (abs(w75) < 70.0) 0.12 else 0.0))
        // Stop 4: white hot.
        val w85 = way(85.0, h)
        val hotH = mix(h, h + w85, if (abs(w85) < 70.0) 0.6 else 0.0)
        putAt(4, if (light) 0.985 else 0.955, if (light) 0.022 else 0.04, hotH)
    }

    /**
     * Fills rows [rowFrom] until [rowTo] of a 256x64 LUT into [bitsOut] (GL_UNSIGNED_INT_2_10_10_10_REV)
     * and/or [floatsOut] (interleaved sRGB 0..1). Tone 0 is always exact [pageArgb]. Allocates nothing.
     */
    fun fillRows(
        pigments: RingsPigments,
        pageArgb: Int,
        bitsOut: IntArray?,
        floatsOut: FloatArray?,
        rowFrom: Int,
        rowTo: Int,
        sv: DoubleArray = DoubleArray(15),
        smArr: DoubleArray = DoubleArray(15),
    ) {
        val pgR = (pageArgb shr 16 and 255) / 255f
        val pgG = (pageArgb shr 8 and 255) / 255f
        val pgB = (pageArgb and 255) / 255f
        val stops = pigments.stops
        val join2 = pigments.join

        for (y in rowFrom until rowTo) {
            val q = y.toDouble() / (HEIGHT - 1) * 2.0
            val offA = if (q < 1.0) 0 else 15
            val offB = if (q < 1.0) 15 else 30
            val j = if (q < 1.0) 0.38 else join2
            val t = sm(0.5 - j, 0.5 + j, if (q < 1.0) q else q - 1.0)

            for (i in 0 until 5) {
                val e = i * 3
                sv[e] = mix(stops[offA + e], stops[offB + e], t)
                sv[e + 1] = mix(stops[offA + e + 1], stops[offB + e + 1], t)
                sv[e + 2] = mix(stops[offA + e + 2], stops[offB + e + 2], t)
            }
            for (k in 0 until 3) {
                smArr[k] = 0.0
                smArr[12 + k] = 0.0
                for (i in 1..3) {
                    val u = (sv[i * 3 + k] - sv[i * 3 - 3 + k]) / (TONES[i] - TONES[i - 1])
                    val v = (sv[i * 3 + 3 + k] - sv[i * 3 + k]) / (TONES[i + 1] - TONES[i])
                    smArr[i * 3 + k] = if (u * v <= 0.0) 0.0 else 2.0 / (1.0 / u + 1.0 / v)
                }
            }

            var seg = 0
            val rowOff = y * WIDTH
            for (x in 0 until WIDTH) {
                val o = rowOff + x
                val r: Float
                val g: Float
                val bl: Float
                if (x == 0) {
                    r = pgR
                    g = pgG
                    bl = pgB
                } else {
                    val xf = x.toDouble() / (WIDTH - 1)
                    while (seg < 3 && xf > TONES[seg + 1]) seg++
                    val w = TONES[seg + 1] - TONES[seg]
                    val u = (xf - TONES[seg]) / w
                    val u2 = u * u
                    val u3 = u2 * u
                    val c0 = 2.0 * u3 - 3.0 * u2 + 1.0
                    val c1 = (u3 - 2.0 * u2 + u) * w
                    val c2 = 3.0 * u2 - 2.0 * u3
                    val c3 = (u3 - u2) * w
                    val e = seg * 3
                    val lv = c0 * sv[e] + c1 * smArr[e] + c2 * sv[e + 3] + c3 * smArr[e + 3]
                    val mv = c0 * sv[e + 1] + c1 * smArr[e + 1] + c2 * sv[e + 4] + c3 * smArr[e + 4]
                    val nv = c0 * sv[e + 2] + c1 * smArr[e + 2] + c2 * sv[e + 5] + c3 * smArr[e + 5]
                    var l = lv + 0.3963377774 * mv + 0.2158037573 * nv
                    var m = lv - 0.1055613458 * mv - 0.0638541728 * nv
                    var s = lv - 0.0894841775 * mv - 1.291485548 * nv
                    l *= l * l
                    m *= m * m
                    s *= s * s
                    val lr = clamp(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s)
                    val lg = clamp(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s)
                    val lb = clamp(-0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s)
                    r = GAM[(sqrt(lr) * 4096.0 + 0.5).toInt().coerceIn(0, 4096)]
                    g = GAM[(sqrt(lg) * 4096.0 + 0.5).toInt().coerceIn(0, 4096)]
                    bl = GAM[(sqrt(lb) * 4096.0 + 0.5).toInt().coerceIn(0, 4096)]
                }
                if (floatsOut != null) {
                    floatsOut[o * 3] = r
                    floatsOut[o * 3 + 1] = g
                    floatsOut[o * 3 + 2] = bl
                }
                if (bitsOut != null) {
                    val ri = (r * 1023f + 0.5f).toInt().coerceIn(0, 1023)
                    val gi = (g * 1023f + 0.5f).toInt().coerceIn(0, 1023)
                    val bi = (bl * 1023f + 0.5f).toInt().coerceIn(0, 1023)
                    bitsOut[o] = (3 shl 30) or (bi shl 20) or (gi shl 10) or ri
                }
            }
        }
    }

    /** Samples one sRGB color (0..1) from the pigment table for the transition spark dot. */
    fun ink(
        choice: LookChoice,
        tokens: LookTokens,
        tone: Float,
        place: Float,
        outRgb: FloatArray,
        scratchPigments: RingsPigments = RingsPigments(),
        scratchRow: IntArray = IntArray(WIDTH),
        sv: DoubleArray = DoubleArray(15),
        smArr: DoubleArray = DoubleArray(15),
    ) {
        pigments(choice, tokens, scratchPigments)
        val y = (place * (HEIGHT - 1)).roundToInt().coerceIn(0, HEIGHT - 1)
        val x = (tone * (WIDTH - 1)).roundToInt().coerceIn(0, WIDTH - 1)
        // Compute only the single needed row into a row-offset-zero slice.
        fillSingleRow(scratchPigments, tokens.page, y, scratchRow, sv, smArr)
        val packed = scratchRow[x]
        outRgb[0] = (packed and 1023) / 1023f
        outRgb[1] = (packed shr 10 and 1023) / 1023f
        outRgb[2] = (packed shr 20 and 1023) / 1023f
    }

    private fun fillSingleRow(
        pigments: RingsPigments,
        pageArgb: Int,
        y: Int,
        rowOut: IntArray,
        sv: DoubleArray,
        smArr: DoubleArray,
    ) {
        val pgR = (pageArgb shr 16 and 255) / 255f
        val pgG = (pageArgb shr 8 and 255) / 255f
        val pgB = (pageArgb and 255) / 255f
        val stops = pigments.stops
        val q = y.toDouble() / (HEIGHT - 1) * 2.0
        val offA = if (q < 1.0) 0 else 15
        val offB = if (q < 1.0) 15 else 30
        val j = if (q < 1.0) 0.38 else pigments.join
        val t = sm(0.5 - j, 0.5 + j, if (q < 1.0) q else q - 1.0)
        for (i in 0 until 5) {
            val e = i * 3
            sv[e] = mix(stops[offA + e], stops[offB + e], t)
            sv[e + 1] = mix(stops[offA + e + 1], stops[offB + e + 1], t)
            sv[e + 2] = mix(stops[offA + e + 2], stops[offB + e + 2], t)
        }
        for (k in 0 until 3) {
            smArr[k] = 0.0
            smArr[12 + k] = 0.0
            for (i in 1..3) {
                val u = (sv[i * 3 + k] - sv[i * 3 - 3 + k]) / (TONES[i] - TONES[i - 1])
                val v = (sv[i * 3 + 3 + k] - sv[i * 3 + k]) / (TONES[i + 1] - TONES[i])
                smArr[i * 3 + k] = if (u * v <= 0.0) 0.0 else 2.0 / (1.0 / u + 1.0 / v)
            }
        }
        var seg = 0
        for (x in 0 until WIDTH) {
            val r: Float
            val g: Float
            val bl: Float
            if (x == 0) {
                r = pgR; g = pgG; bl = pgB
            } else {
                val xf = x.toDouble() / (WIDTH - 1)
                while (seg < 3 && xf > TONES[seg + 1]) seg++
                val w = TONES[seg + 1] - TONES[seg]
                val u = (xf - TONES[seg]) / w
                val u2 = u * u
                val u3 = u2 * u
                val c0 = 2.0 * u3 - 3.0 * u2 + 1.0
                val c1 = (u3 - 2.0 * u2 + u) * w
                val c2 = 3.0 * u2 - 2.0 * u3
                val c3 = (u3 - u2) * w
                val e = seg * 3
                val lv = c0 * sv[e] + c1 * smArr[e] + c2 * sv[e + 3] + c3 * smArr[e + 3]
                val mv = c0 * sv[e + 1] + c1 * smArr[e + 1] + c2 * sv[e + 4] + c3 * smArr[e + 4]
                val nv = c0 * sv[e + 2] + c1 * smArr[e + 2] + c2 * sv[e + 5] + c3 * smArr[e + 5]
                var l = lv + 0.3963377774 * mv + 0.2158037573 * nv
                var m = lv - 0.1055613458 * mv - 0.0638541728 * nv
                var s = lv - 0.0894841775 * mv - 1.291485548 * nv
                l *= l * l; m *= m * m; s *= s * s
                r = GAM[(sqrt(clamp(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s)) * 4096.0 + 0.5).toInt().coerceIn(0, 4096)]
                g = GAM[(sqrt(clamp(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s)) * 4096.0 + 0.5).toInt().coerceIn(0, 4096)]
                bl = GAM[(sqrt(clamp(-0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s)) * 4096.0 + 0.5).toInt().coerceIn(0, 4096)]
            }
            val ri = (r * 1023f + 0.5f).toInt().coerceIn(0, 1023)
            val gi = (g * 1023f + 0.5f).toInt().coerceIn(0, 1023)
            val bi = (bl * 1023f + 0.5f).toInt().coerceIn(0, 1023)
            rowOut[x] = (3 shl 30) or (bi shl 20) or (gi shl 10) or ri
        }
    }

    /** Packs a palette lookup key into one Long with zero heap allocation. */
    fun keyOf(choice: LookChoice, tokens: LookTokens): Long {
        val isLightBit = if (tokens.isLight) 1L else 0L
        val hueCode = (choice.hue?.ordinal?.plus(1) ?: 0).toLong()
        val secCode = (choice.second?.ordinal?.plus(1) ?: 0).toLong()
        val strCode = choice.strength.ordinal.toLong()
        val pageRgb = (tokens.page and 0xFFFFFF).toLong()
        val accentRgb = if (choice.hue == null) (tokens.accent and 0xFFFFFF).toLong() else 0L
        return (isLightBit shl 58) or (hueCode shl 54) or (secCode shl 50) or (strCode shl 48) or (pageRgb shl 24) or accentRgb
    }

    private fun labOfArgb(argb: Int): DoubleArray {
        val r = toLinear((argb shr 16 and 255) / 255.0)
        val g = toLinear((argb shr 8 and 255) / 255.0)
        val b = toLinear((argb and 255) / 255.0)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
        )
    }

    private fun fitsGamut(light: Double, chroma: Double, cosH: Double, sinH: Double): Boolean {
        val a = chroma * cosH
        val b = chroma * sinH
        var l = light + 0.3963377774 * a + 0.2158037573 * b
        var m = light - 0.1055613458 * a - 0.0638541728 * b
        var s = light - 0.0894841775 * a - 1.291485548 * b
        l *= l * l
        m *= m * m
        s *= s * s
        val r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val bl = -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s
        return r in -0.0005..1.0005 && g in -0.0005..1.0005 && bl in -0.0005..1.0005
    }

    private fun fitChroma(light: Double, chroma: Double, hueDeg: Double): Double {
        val cosH = cos(hueDeg * RAD)
        val sinH = sin(hueDeg * RAD)
        if (fitsGamut(light, chroma, cosH, sinH)) return chroma
        var lo = 0.0
        var hi = chroma
        repeat(20) {
            val mid = (lo + hi) * 0.5
            if (fitsGamut(light, mid, cosH, sinH)) lo = mid else hi = mid
        }
        return lo
    }
}

/** Zero-allocation predicate telling [RingsColorSlots] which texture slots are still drawn by active discs. */
internal fun interface RingsSlotHold {
    fun isHeld(slot: Int): Boolean
}

/**
 * Manages the 4 stacked 256x64 color tables inside Rings' 256x256 RGB10_A2 texture so leaving discs keep
 * their own colors while a new palette or film tint is built incrementally across frames. Zero per-frame GC.
 */
internal class RingsColorSlots {
    private val keys = LongArray(RingsLut.SLOTS) { EMPTY_KEY }
    private val ages = LongArray(RingsLut.SLOTS)
    private var age = 0L

    private var jobActive = false
    private var jobKey = EMPTY_KEY
    private var jobPage = 0
    private var jobRow = 0
    private val jobPigments = RingsPigments()

    val bits = IntArray(RingsLut.SLOT_SIZE)
    private val sv = DoubleArray(15)
    private val sm = DoubleArray(15)

    fun reset() {
        keys.fill(EMPTY_KEY)
        ages.fill(0L)
        age = 0L
        jobActive = false
        jobKey = EMPTY_KEY
        jobRow = 0
    }

    /** Returns the cached slot index (0..3), or -1 after queuing incremental calculation of the table. */
    fun want(choice: LookChoice, tokens: LookTokens): Int {
        val key = RingsLut.keyOf(choice, tokens)
        for (i in 0 until RingsLut.SLOTS) {
            if (keys[i] == key) {
                ages[i] = ++age
                return i
            }
        }
        if (!jobActive || jobKey != key) {
            jobActive = true
            jobKey = key
            jobPage = tokens.page
            jobRow = 0
            RingsLut.pigments(choice, tokens, jobPigments)
        }
        return -1
    }

    /** Finishes the pending table synchronously into [bits] and returns the assigned slot index (0..3) to upload. */
    fun finishNow(isHeld: RingsSlotHold): Int {
        if (!jobActive) return 0
        if (jobRow < RingsLut.HEIGHT) {
            RingsLut.fillRows(jobPigments, jobPage, bits, null, jobRow, RingsLut.HEIGHT, sv, sm)
            jobRow = RingsLut.HEIGHT
        }
        return finish(isHeld)
    }

    /** Computes up to [rows] rows into [bits]. Returns the finished slot index (0..3) to upload, or -1 if still working. */
    fun work(rows: Int, isHeld: RingsSlotHold): Int {
        if (!jobActive) return -1
        val end = min(RingsLut.HEIGHT, jobRow + rows)
        RingsLut.fillRows(jobPigments, jobPage, bits, null, jobRow, end, sv, sm)
        jobRow = end
        return if (jobRow >= RingsLut.HEIGHT) finish(isHeld) else -1
    }

    private fun finish(isHeld: RingsSlotHold): Int {
        val slot = pickFreeSlot(isHeld)
        keys[slot] = jobKey
        ages[slot] = ++age
        jobActive = false
        return slot
    }

    private fun pickFreeSlot(isHeld: RingsSlotHold): Int {
        var best = -1
        for (i in 0 until RingsLut.SLOTS) {
            if (!isHeld.isHeld(i) && (best < 0 || ages[i] < ages[best])) best = i
        }
        return if (best < 0) 0 else best
    }

    private companion object {
        const val EMPTY_KEY = Long.MIN_VALUE
    }
}
