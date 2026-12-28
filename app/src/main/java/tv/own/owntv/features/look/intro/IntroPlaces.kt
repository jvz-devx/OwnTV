package tv.own.owntv.features.look.intro

import androidx.compose.runtime.Immutable
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A place on the screen in pixels of the design; [x] is from the side where a line of text begins. */
@Immutable
internal data class IntroBox(val x: Float, val y: Float, val width: Float, val height: Float, val corner: Float) {
    fun towards(other: IntroBox, share: Float) = IntroBox(
        mix(x, other.x, share), mix(y, other.y, share), mix(width, other.width, share), mix(height, other.height, share), mix(corner, other.corner, share),
    )
}

internal fun mix(from: Float, to: Float, share: Float) = from + (to - from) * share

/** The strip with the question, on a screen of 1920 x 1080. */
internal object IntroStrip {
    const val LEFT = 160f
    const val TOP = 832f
    const val WIDTH = 1300f
    const val HEIGHT = 220f
    const val CORNER = 18f

    /** The box the strip opens from: just around the icon. */
    const val SEED_TOP = 834f
    const val SEED = 152f

    /** Where the text begins, with the icon before it and without. */
    const val BESIDE_ICON = 312f
    const val WITHOUT_ICON = 192f
    const val ASK_TOP = 846f
    const val VALUES_TOP = 908f
    const val VALUES_HEIGHT = 64f
    const val HINTS_TOP = 988f
    const val HINTS_HEIGHT = 44f
    const val HINT_GAP = 34f

    /** Free on both sides of a value, and what a color takes. */
    const val VALUE_EDGE = 24f
    const val COLOR = 62f
    const val COLOR_EDGE = 12f

    /** Between the values and what stands beside them. */
    const val BESIDE = 22f

    /** Text ends here. */
    const val TEXT_END = 1428f
    const val BOTTOM = 28f
}

/** A size and the middle of the icon. */
internal class IntroSpot(val x: Float, val y: Float, val size: Float)

/**
 * Where everything of the introduction is on this screen, which is [width] x [height] pixels of the design: at another UI
 * zoom that is more or less than 1920 x 1080. What depends on a language is measured before and comes in here: [values]
 * are the widths of the patterns with the room around them, [keys] those of the hints.
 */
@Immutable
internal class IntroPlaces(
    val values: List<Float>,
    val keys: Keys,
    val width: Float = 1920f,
    val height: Float = 1080f,
    /** The icon in the launch image of Android. */
    val launchIcon: Float = 299f,
    /** Where each item of the menu begins, from the top. */
    val menu: List<Float> = List(8) { 128f + it * 92f },
    val menuItem: Float = 92f,
) {
    /** The hints of the question about the pattern (and those with None), of that about the color, and the one for Back. */
    class Keys(val pattern: Float, val none: Float, val color: Float, val back: Float)

    /** The strip is made smaller as a whole when it does not fit. */
    val scale = min(1f, (width - 2 * LEAST_EDGE) / IntroStrip.WIDTH)
    private val left = min(IntroStrip.LEFT, (width - IntroStrip.WIDTH * scale) / 2)

    /** From a place on the strip in the design to one on this screen. */
    fun screenX(x: Float) = left + (x - IntroStrip.LEFT) * scale
    fun screenY(y: Float) = height - IntroStrip.BOTTOM - (IntroStrip.TOP + IntroStrip.HEIGHT - y) * scale
    fun onScreen(box: IntroBox) = IntroBox(screenX(box.x), screenY(box.y), box.width * scale, box.height * scale, box.corner * scale)
    private fun onStripX(x: Float) = IntroStrip.LEFT + (x - left) / scale
    private fun onStripY(y: Float) = IntroStrip.TOP + IntroStrip.HEIGHT - (height - IntroStrip.BOTTOM - y) / scale

    val launch = IntroSpot(width / 2, height / 2, launchIcon)
    val inStrip = IntroSpot(screenX(236f), screenY(910f), 96f * scale)
    val inMenu = IntroSpot(74f, 74f, 60f)

    fun textStart(besideIcon: Boolean) = if (besideIcon) IntroStrip.BESIDE_ICON else IntroStrip.WITHOUT_ICON

    /** Where a value lies on the strip. */
    fun pattern(place: Int) = IntroBox(
        IntroStrip.BESIDE_ICON - IntroStrip.VALUE_EDGE + values.take(place).sum(), IntroStrip.VALUES_TOP, values[place], IntroStrip.VALUES_HEIGHT, 14f,
    )

    fun color(place: Int, besideIcon: Boolean) = IntroBox(
        textStart(besideIcon) - IntroStrip.COLOR_EDGE + place * IntroStrip.COLOR, IntroStrip.VALUES_TOP, IntroStrip.COLOR, IntroStrip.VALUES_HEIGHT, 14f,
    )

    /** Where the hint for Back begins on the strip: after the others. */
    fun backBesidePattern(isNone: Boolean) = IntroStrip.BESIDE_ICON + (if (isNone) keys.none else keys.pattern) + IntroStrip.HINT_GAP
    fun backBesideColor(besideIcon: Boolean) = textStart(besideIcon) + keys.color + IntroStrip.HINT_GAP

    /** The same hint in the opening, at the end of the screen. It is on the strip already, so that is what these count from. */
    val backAloneX = onStripX(width - 64f) - keys.back
    val backAloneY = onStripY(height - 90f)

    /** How far the farthest corner is from a place, with the soft edge of a front around it. */
    fun reach(x: Float, y: Float, soft: Float) = hypot(max(x, width - x), max(y, height - y)) + soft + 4f

    private companion object {
        const val LEAST_EDGE = 24f
    }
}
