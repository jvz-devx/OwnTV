package tv.own.owntv.ui.look

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import tv.own.owntv.ui.theme.StagePalette

/*
 * The colors of a look, calculated from the tokens of the theme. tools/look/color.mjs has the same maths for the
 * tool that makes the patterns. All of it is in OKLab and OKLCH, where a change of hue leaves the lightness alone.
 */

/** The text colors that stay readable on the pictures of [pattern]. LookColorsTest counts on these. */
internal fun StagePalette.on(pattern: LookPattern): StagePalette = when {
    pattern == LookPattern.NONE -> this
    else -> copy(
        dim = if (isLight) muted else dim,
        navText = if (pattern == LookPattern.RIBBED) body else navText,
    )
}

/** The tokens a look is calculated from, as ARGB. */
@Immutable
data class LookTokens(val isLight: Boolean, val page: Int, val panel: Int, val cream: Int, val accent: Int) {
    constructor(palette: StagePalette, accent: Color) :
        this(palette.isLight, palette.page.toArgb(), palette.panel.toArgb(), palette.focusFill.toArgb(), accent.toArgb())
}

internal class Lab(val light: Double, val a: Double, val b: Double) {
    val chroma get() = hypot(a, b)
    val hue get() = degrees(atan2(b, a) * 180 / PI)

    fun towards(other: Lab, share: Double) =
        Lab(mix(light, other.light, share), mix(a, other.a, share), mix(b, other.b, share))
}

internal fun mix(a: Double, b: Double, share: Double) = a + (b - a) * share
private fun degrees(hue: Double) = (hue % 360 + 360) % 360
internal fun smooth(from: Float, to: Float, x: Float): Float =
    ((x - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

private fun toLinear(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
private fun toGamma(c: Double) = if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1 / 2.4) - 0.055

internal fun labOf(argb: Int): Lab {
    val (r, g, b) = listOf(16, 8, 0).map { toLinear((argb shr it and 255) / 255.0) }
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return Lab(
        0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
    )
}

private fun linearOf(lab: Lab): DoubleArray {
    val l = (lab.light + 0.3963377774 * lab.a + 0.2158037573 * lab.b).pow(3)
    val m = (lab.light - 0.1055613458 * lab.a - 0.0638541728 * lab.b).pow(3)
    val s = (lab.light - 0.0894841775 * lab.a - 1.291485548 * lab.b).pow(3)
    return doubleArrayOf(
        4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
        -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s,
    )
}

internal fun Lab.toArgb(): Int = linearOf(this).fold(0xFF) { argb, c ->
    argb shl 8 or (toGamma(c.coerceIn(0.0, 1.0)) * 255).roundToInt()
}

/** The color with this hue, with less chroma when it does not exist on a screen. */
internal fun colorOf(light: Double, chroma: Double, hue: Double): Lab {
    val a = cos(hue * PI / 180)
    val b = sin(hue * PI / 180)
    fun fits(c: Double) = linearOf(Lab(light, c * a, c * b)).all { it in -0.0005..1.0005 }
    if (fits(chroma)) return Lab(light, chroma * a, chroma * b)
    var low = 0.0
    var high = chroma
    repeat(20) { val middle = (low + high) / 2; if (fits(middle)) low = middle else high = middle }
    return Lab(light, low * a, low * b)
}

/** Yellow and orange turn to mud when they get dark: they lean towards red on the way down. */
private fun deepen(hue: Double, light: Double, isLight: Boolean): Double {
    if (isLight) return hue
    val yellow = (1 - abs(degrees(hue) - 80) / 40).coerceIn(0.0, 1.0)
    return hue - yellow * 26 * ((0.75 - light) / 0.5).coerceIn(0.0, 1.0)
}

private fun hueColor(hue: LookHue, isLight: Boolean) = colorOf(0.7, if (isLight) 0.11 else 0.15, hue.degrees.toDouble())

/** The six colors of the look. The first is always the page itself. */
internal fun lookStops(choice: LookChoice, tokens: LookTokens): List<Lab> {
    val pattern = choice.pattern
    if (pattern == LookPattern.FLOW) return FlowColors.stops(choice, tokens)
    val isLight = tokens.isLight
    val list = pattern.list(isLight)
    val page = labOf(tokens.page)
    val main = choice.hue?.let { hueColor(it, isLight) } ?: labOf(tokens.accent)
    val second = choice.second?.degrees?.toDouble()
    val hue = main.hue
    // An accent without color, such as white, gives a look without color.
    val chroma = if (main.chroma < 0.03) main.chroma else main.chroma.coerceIn(list.leastChroma.toDouble(), list.mostChroma.toDouble())

    // Of all hues indigo and red stay clean when they get dark: silk leans to the nearest of the two.
    fun way(to: Double) = degrees(to - hue + 180) - 180
    val nearest = if (abs(way(265.0)) < abs(way(30.0))) way(265.0) else way(30.0)
    val lean = (if (nearest == 0.0) 1.0 else sign(nearest)) * (abs(nearest) * 0.6 / 30).coerceIn(0.45, 1.0)
    // Yellow and orange go to red when they get dark, every other hue goes up the wheel.
    val warm = (1 - abs(hue - 75) / 40).coerceIn(0.0, 1.0)

    return list.rows.mapIndexed { i, row ->
        if (i == 0) return@mapIndexed page
        // The second color is the deep end of the list; ribbed glass has a place of its own for it.
        val opposite = pattern == LookPattern.RIBBED && row.turn == 180f
        val isSecond = if (pattern == LookPattern.RIBBED) opposite else i <= 2
        var h = when {
            second != null && isSecond -> deepen(second, row.light.toDouble(), isLight)
            pattern == LookPattern.GLOW -> hue + list.spread * row.turn * mix(1.0, if (isLight) -0.6 else -1.7, warm)
            pattern == LookPattern.RIBBED -> deepen(hue + row.turn, row.light.toDouble(), isLight)
            else -> deepen(hue + lean * (list.turn - row.turn * list.spread), row.light.toDouble(), isLight)
        }
        var light = mix(page.light, row.light.toDouble(), choice.strength.factor(isLight).toDouble())
        val c = chroma * row.chroma * choice.strength.chroma
        if (opposite) {
            // A dark yellow is olive: it leans to the gold of the warn token and gets a little lighter.
            val yellow = (1 - abs(degrees(h) - 100) / 55).coerceIn(0.0, 1.0)
            h += ((if (isLight) 63 else 67) - degrees(h)) * yellow * 0.9
            if (row.light > 0.3f) light += yellow * if (isLight) 0.01 else 0.07
        }
        val color = colorOf(light, c, h)
        val cream = if (isLight) 0.0 else list.warm * when (i) { 5 -> 1.0; 4 -> 0.15; else -> 0.0 }
        if (cream > 0) color.towards(labOf(tokens.cream), cream) else color
    }
}

/** A few colors that show what a choice looks like, from deep to bright; none for [LookPattern.NONE]. */
fun lookColors(choice: LookChoice, tokens: LookTokens): List<Color> =
    if (choice.pattern == LookPattern.NONE) emptyList() else lookStops(choice, tokens).map { Color(it.toArgb()) }

/** The color a hue has in the list to choose from. */
fun LookHue.color(isLight: Boolean): Color = Color(hueColor(this, isLight).toArgb())

/** A smooth line through [values] at [places] that never overshoots, so there is no edge at a stop. */
internal fun smoothLine(values: DoubleArray, places: FloatArray, size: Int = 256): FloatArray {
    val last = values.size - 1
    val steps = DoubleArray(last) { (values[it + 1] - values[it]) / (places[it + 1] - places[it]) }
    val slopes = DoubleArray(values.size) {
        if (it == 0 || it == last || steps[it - 1] * steps[it] <= 0) 0.0 else 2 / (1 / steps[it - 1] + 1 / steps[it])
    }
    var i = 0
    return FloatArray(size) {
        val p = it / (size - 1.0)
        while (i < last - 1 && p > places[i + 1]) i++
        val w = (places[i + 1] - places[i]).toDouble()
        val t = ((p - places[i]) / w).coerceIn(0.0, 1.0)
        val t2 = t * t
        val t3 = t2 * t
        ((2 * t3 - 3 * t2 + 1) * values[i] + (t3 - 2 * t2 + t) * w * slopes[i] +
            (-2 * t3 + 3 * t2) * values[i + 1] + (t3 - t2) * w * slopes[i + 1]).toFloat()
    }
}

/**
 * Every color a picture can have, ready to look up: red, green and blue in ten bits each, four times as fine as the
 * screen, so the dither has something to work with.
 *
 * Silk and ribbed glass: [full] by lightness and place in the list, and [bare] is the same lightness without color;
 * the pattern says how far a pixel is between the two. Glow: [full] by place in the list and turn of the hue.
 */
internal class LookTable(private val column: Lab?) {
    val full = IntArray(65536)
    val bare = IntArray(256)

    fun put(at: Int, light: Float, a: Float, b: Float, add: Boolean) {
        full[at] = colored(light, a, b, add)
    }

    fun putBare(at: Int, light: Float, a: Float, b: Float) {
        bare[at] = colored(light, a, b, false)
    }

    private var amount = 0f
    private var page: Lab? = null

    private fun colored(light: Float, a: Float, b: Float, add: Boolean): Int {
        if (column == null) return packed(light, a, b)
        val from = page!!
        // Over glow the column is as much lighter as its panel; over silk the panel covers part of the cloth.
        return if (add) {
            packed(light + (column.light - from.light).toFloat() * amount, a + (column.a - from.a).toFloat() * amount, b + (column.b - from.b).toFloat() * amount)
        } else {
            packed(light + (column.light.toFloat() - light) * amount, a + (column.a.toFloat() - a) * amount, b + (column.b.toFloat() - b) * amount)
        }
    }

    companion object {
        /** Lightness is stored around the page, which has a whole number of its own: tools/look/pattern.mjs. */
        fun pageAt(isLight: Boolean) = if (isLight) 232 else 20
        private fun step(isLight: Boolean) = if (isLight) 0.0019f else 0.0032f

        /** The noise of the grain is stored from minus to plus this. */
        const val GRAIN_TOP = 1.6f

        /** The table of the whole picture, or with [column] of the part that has the panel in it. */
        fun of(choice: LookChoice, tokens: LookTokens, picture: LookPicture, column: Boolean): LookTable {
            val isLight = tokens.isLight
            val list = choice.pattern.list(isLight)
            val stops = lookStops(choice, tokens)
            val page = stops[0]
            val table = LookTable(if (column) labOf(tokens.panel) else null)
            table.amount = picture.column
            table.page = page
            val light = smoothLine(DoubleArray(6) { stops[it].light }, list.places)
            val a = smoothLine(DoubleArray(6) { stops[it].a }, list.places)
            val b = smoothLine(DoubleArray(6) { stops[it].b }, list.places)
            val grain = if (isLight) picture.lightGrain else picture.darkGrain
            if (grain != null) table.fillGlow(light, a, b, grain) else table.fillShaded(choice, isLight, list, page, light, a, b)
            if (!column) {
                // The bare page is exactly the page of the app.
                val exact = (tokens.page and 0xFF0000 shl 6) or (tokens.page and 0xFF00 shl 4) or (tokens.page and 0xFF shl 2)
                if (grain != null) table.full.fill(exact, 0, 256) else table.bare[pageAt(isLight)] = exact
            }
            return table
        }

        private fun LookTable.fillGlow(light: FloatArray, a: FloatArray, b: FloatArray, grain: LookGrain) {
            for (turn in 0..255) {
                val angle = (turn - 128) / 127f * GRAIN_TOP * grain.hue * PI.toFloat() / 180
                for (place in 0..255) {
                    val c = cos(angle * smooth(0f, 0.05f, place / 255f))
                    val s = sin(angle * smooth(0f, 0.05f, place / 255f))
                    put(place shl 8 or turn, light[place], c * a[place] - s * b[place], s * a[place] + c * b[place], add = true)
                }
            }
        }

        private fun LookTable.fillShaded(choice: LookChoice, isLight: Boolean, list: LookList, page: Lab, light: FloatArray, a: FloatArray, b: FloatArray) {
            // The lightness in the pattern belongs to the list of the recipe; the strength is worked in here.
            val drawn = smoothLine(DoubleArray(6) { if (it == 0) page.light else list.rows[it].light.toDouble() }, list.places)
            val from = page.light.toFloat()
            val factor = choice.strength.factor(isLight)
            for (place in 0..255) {
                val far = drawn[place] - from
                for (shade in 0..255) {
                    val d = (shade - pageAt(isLight)) * step(isLight)
                    val share = if (abs(far) < 1e-3f) 0f else (d / far).coerceIn(0f, 1f)
                    val out = from + (light[place] - from) * share + (d - share * far) * factor
                    // A dark color can hold less chroma: it keeps its share of it.
                    val fits = if (isLight) 1f else (out / max(light[place], 0.01f)).coerceIn(0f, 1.15f)
                    put(shade shl 8 or place, out, a[place] * fits, b[place] * fits, add = false)
                }
            }
            for (shade in 0..255) putBare(shade, from + (shade - pageAt(isLight)) * step(isLight) * factor, page.a.toFloat(), page.b.toFloat())
        }

        /** Linear light to ten bits of the screen, by the square root of the light, where the line is nearly straight. */
        private val gamma = FloatArray(1026) { (toGamma((it / 1024.0).pow(2)) * 1020).toFloat() }

        private fun tenBits(linear: Float): Int {
            val at = sqrt(min(max(linear, 0f), 1f)) * 1024
            val i = at.toInt()
            return (gamma[i] + (gamma[i + 1] - gamma[i]) * (at - i) + 0.5f).toInt().coerceAtMost(1020)
        }

        private fun packed(light: Float, a: Float, b: Float): Int {
            var l = light + 0.39633778f * a + 0.21580376f * b
            var m = light - 0.10556135f * a - 0.06385417f * b
            var s = light - 0.08948418f * a - 1.2914855f * b
            l *= l * l
            m *= m * m
            s *= s * s
            return (tenBits(4.0767417f * l - 3.3077116f * m + 0.23096993f * s) shl 20) or
                (tenBits(-1.268438f * l + 2.6097574f * m - 0.3413194f * s) shl 10) or
                tenBits(-0.0041960863f * l - 0.7034186f * m + 1.7076147f * s)
        }
    }
}
