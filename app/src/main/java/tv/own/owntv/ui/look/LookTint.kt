package tv.own.owntv.ui.look

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs

/*
 * The picture behind the app in the hue of a film or a show. It is not another look: that would close the surface and make
 * every picture again. The moving picture mixes the colors it looks up (LookTintMix), and the still one is drawn
 * through a color filter (StillTint). Nothing of it is stored.
 */

/**
 * While this is composed with a [hue], the picture behind the app takes that hue, slowly, and gets its own back when this
 * leaves or the hue is null. Only the hue of the color counts. For the page of a film or a show, never while browsing.
 */
@Composable
fun LookTint(hue: Color?) {
    val tints = koinInject<LookMotion>().tints
    // One of the hues of the settings, because text is known to be readable on those.
    val near = remember(hue) { hue?.let { labOf(it.toArgb()) }?.takeIf { it.chroma >= COLORLESS }?.let { nearestHue(it.hue) } } ?: return
    DisposableEffect(tints, near) {
        val tint = LookTints.Tint(near)
        tints.all += tint
        onDispose { tints.all -= tint }
    }
}

/** The hues that are asked for now. The page that came last wins. */
internal class LookTints {
    class Tint(val hue: LookHue)

    val all = mutableStateListOf<Tint>()
    val hue: LookHue? get() = all.lastOrNull()?.hue
}

/** Under this chroma a color has no hue to speak of. */
private const val COLORLESS = 0.03

/** How long the picture takes to its new hue: longer than any movement, so it is noticed only afterwards. */
internal const val TINT_MS = 900

internal fun nearestHue(degrees: Double): LookHue =
    LookHue.entries.minBy { abs(((degrees - it.degrees) % 360 + 540) % 360 - 180) }

/** This choice in the hue of a title, as light and as strong as it was. Null for a look without color: that stays so. */
internal fun LookChoice.tinted(hue: LookHue, tokens: LookTokens): LookChoice? {
    val own = this.hue?.degrees?.toDouble() ?: labOf(tokens.accent).also { if (it.chroma < COLORLESS) return null }.hue
    // The second color stays as far away from the first as the user has put it.
    return copy(hue = hue, second = second?.let { nearestHue(it.degrees + hue.degrees - own) })
}

/**
 * The colors of the moving picture on their way from one hue to another. It has the whole table the shaders look in
 * (see [LookPaint.colors]), so it is the same for every pattern. For the thread that draws.
 */
internal class LookTintMix {
    /** The look these colors are for; nothing for another one. */
    var style: LookStyle? = null
        private set

    /** What to draw with. Null is the look's own colors. */
    var now: IntArray? = null
        private set

    /** Another number for other colors in [now]. */
    var version = 0
        private set

    private var own = IntArray(0)
    private var from = own
    private var to = own
    private var room: IntArray? = null
    private var passed = LENGTH

    val isMoving: Boolean get() = passed < LENGTH

    /** From what there is now to [colors], or back to the [own] ones of [style]. */
    fun go(style: LookStyle, own: IntArray, colors: IntArray?) {
        if (style != this.style) {
            stop()
            this.style = style
            this.own = own
            to = own
        }
        val next = colors?.takeIf { it.size == this.own.size } ?: this.own
        if (next === to) return
        // The mix is written over with the next step.
        from = now?.let { if (it === room) it.copyOf() else it } ?: this.own
        to = next
        passed = 0f
    }

    /** [ms] more. */
    fun step(ms: Float) {
        if (!isMoving) return
        passed += ms
        if (!isMoving) return stand()
        val mix = room ?: IntArray(own.size).also { room = it }
        mixColors(from, to, (smooth(0f, 1f, passed / LENGTH) * 256).roundToInt(), mix)
        now = mix
        version++
    }

    /** There at once: nobody was looking. */
    fun stand() {
        passed = LENGTH
        now = to.takeIf { it !== own }
        version++
        from = own
        room = null
    }

    /** Its own colors again. */
    private fun stop() {
        to = own
        stand()
    }

    private companion object {
        const val LENGTH = TINT_MS.toFloat()
    }
}

/** Three colors of ten bits in each number, [share] of 256 on the way from [from] to [to]. */
internal fun mixColors(from: IntArray, to: IntArray, share: Int, out: IntArray) {
    for (i in out.indices) {
        val a = from[i]
        val b = to[i]
        if (a == b) {
            out[i] = a
            continue
        }
        val high = a ushr 20
        val middle = a shr 10 and 1023
        val low = a and 1023
        out[i] = (high + (((b ushr 20) - high) * share shr 8) shl 20) or
            (middle + (((b shr 10 and 1023) - middle) * share shr 8) shl 10) or
            (low + (((b and 1023) - low) * share shr 8))
    }
}

/**
 * What turns the still picture of one look into that of another hue: three rows of three factors and something to add, for
 * colors from 0 to 1. The picture itself is not made again, so it costs no memory and no waiting.
 */
internal class StillTint(val rows: FloatArray) {
    val filter: ColorFilter by lazy {
        ColorFilter.colorMatrix(ColorMatrix(FloatArray(20) { i ->
            when (val column = i % 5) {
                3 -> if (i == 18) 1f else 0f
                4 -> if (i < 15) rows[i / 5 * 4 + 3] * 255 else 0f
                else -> if (i < 15) rows[i / 5 * 4 + column] else 0f
            }
        }))
    }

    /** The same for a color that is drawn beside the picture. */
    fun on(color: Color): Color {
        fun part(row: Int) = (color.red * rows[row] + color.green * rows[row + 1] + color.blue * rows[row + 2] + rows[row + 3]).coerceIn(0f, 1f)
        return Color(part(0), part(4), part(8), color.alpha)
    }

    fun towards(other: StillTint, share: Float) = StillTint(FloatArray(12) { rows[it] + (other.rows[it] - rows[it]) * share })

    companion object {
        val NONE = StillTint(FloatArray(12) { if (it % 5 == 0) 1f else 0f })

        /** So close that no step can be seen, and not a new picture of the page for every frame. */
        const val STEPS = 27

        /**
         * The one that comes closest to turning the colors of [choice] into those of [other]. Gray stays gray, because a
         * pattern also has its colors mixed with that, and the page stays exactly the page.
         */
        fun of(choice: LookChoice, other: LookChoice, tokens: LookTokens): StillTint {
            fun parts(argb: Int) = DoubleArray(3) { (argb shr (16 - it * 8) and 255) / 255.0 }
            val page = parts(tokens.page)
            val pairs = lookStops(choice, tokens).zip(lookStops(other, tokens)).drop(1).flatMap { (from, to) ->
                val gray = parts(Lab(from.light, 0.0, 0.0).toArgb())
                listOf(Triple(parts(from.toArgb()), parts(to.toArgb()), 1.0), Triple(gray, gray, 0.15))
            }
            // The least squares, held a little towards changing nothing for what these colors do not say.
            val sums = Array(3) { row -> DoubleArray(3) { if (it == row) HOLD else 0.0 } }
            val wants = Array(3) { row -> DoubleArray(3) { if (it == row) HOLD else 0.0 } }
            for ((from, to, counts) in pairs) for (row in 0..2) for (column in 0..2) {
                sums[row][column] += counts * (from[row] - page[row]) * (from[column] - page[column])
                wants[row][column] += counts * (from[row] - page[row]) * (to[column] - page[column])
            }
            val factors = solve(sums, wants)
            return StillTint(FloatArray(12) { i ->
                val out = i / 4
                val column = i % 4
                if (column < 3) factors[column][out].toFloat() else (page[out] - (0..2).sumOf { factors[it][out] * page[it] }).toFloat()
            })
        }

        private const val HOLD = 0.0003

        /** [sums] times what comes back is [wants]. It has no zeros on its diagonal: [HOLD] sees to that. */
        private fun solve(sums: Array<DoubleArray>, wants: Array<DoubleArray>): Array<DoubleArray> {
            for (at in 0..2) for (row in 0..2) {
                if (row == at) continue
                val times = sums[row][at] / sums[at][at]
                for (column in 0..2) {
                    sums[row][column] -= times * sums[at][column]
                    wants[row][column] -= times * wants[at][column]
                }
            }
            return Array(3) { row -> DoubleArray(3) { wants[row][it] / sums[row][row] } }
        }
    }
}

/** The tint of a still picture in [choice] at this moment. It follows [LookTint] slowly; null while there is none. */
@Composable
internal fun stillTint(choice: LookChoice, tokens: LookTokens): () -> StillTint? {
    val hue = koinInject<LookMotion>().tints.hue
    val ms = pageMotionMs(TINT_MS)
    val tint = remember { StillTintNow() }
    LaunchedEffect(choice, tokens, hue) {
        if (hue == null && tint.now == null) return@LaunchedEffect
        val to = withContext(Dispatchers.Default) { hue?.let { choice.tinted(it, tokens) }?.let { StillTint.of(choice, it, tokens) } }
        val from = tint.now ?: StillTint.NONE
        var last = 0
        glide(ms, ease = { smooth(0f, 1f, it) }) {
            val step = (it * StillTint.STEPS).roundToInt()
            if (step != last) tint.now = if (step == StillTint.STEPS) to else from.towards(to ?: StillTint.NONE, step / StillTint.STEPS.toFloat())
            last = step
        }
    }
    return tint.read
}

private class StillTintNow {
    var now by mutableStateOf<StillTint?>(null)
    val read = { now }
}
