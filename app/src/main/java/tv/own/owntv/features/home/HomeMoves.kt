package tv.own.owntv.features.home

import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the D-pad is on Home. [place] and [index] say where it goes when the section or the item is gone. */
internal data class HomeSpot(val section: String, val place: Int, val key: String, val index: Int)

/**
 * One section as the D-pad sees it, in design pixels: a row that scrolls sideways ([columns] 0) or a grid.
 * [height] is what the section takes with its heading; it is only used until the section has been drawn once.
 */
internal data class HomeShape(
    val id: String,
    val keys: List<String>,
    val width: Float,
    val gap: Float,
    val height: Float,
    val columns: Int = 0,
    /** Where the first item starts. */
    val lead: Float = 0f,
) {
    /** The middle of item [index] on screen, with the row scrolled by [scroll]. */
    fun middle(index: Int, scroll: Float): Float =
        lead + (if (columns > 0) index % columns else index) * (width + gap) + width / 2f - scroll
}

/** What Up or Down does. */
internal sealed interface HomeStep {
    /** To another item of the same section (a grid). */
    data class Inside(val index: Int) : HomeStep
    data class Section(val section: Int) : HomeStep

    /** There is nothing further that way. */
    data object Edge : HomeStep
}

internal fun homeStep(shapes: List<HomeShape>, section: Int, index: Int, down: Boolean): HomeStep {
    val shape = shapes[section]
    if (shape.columns > 0) {
        val row = index / shape.columns
        val last = shape.keys.lastIndex
        if (down && row < last / shape.columns) return HomeStep.Inside((index + shape.columns).coerceAtMost(last))
        if (!down && row > 0) return HomeStep.Inside(index - shape.columns)
    }
    val next = section + if (down) 1 else -1
    return if (next in shapes.indices) HomeStep.Section(next) else HomeStep.Edge
}

/** The item of [shape] nearest to [x], coming from above ([down]) or below, with the row scrolled by [scroll]. */
internal fun landing(shape: HomeShape, x: Float, down: Boolean, scroll: Float): Int {
    val last = shape.keys.lastIndex.coerceAtLeast(0)
    if (shape.columns == 0) return ((x + scroll - shape.lead - shape.width / 2f) / (shape.width + shape.gap)).roundToInt().coerceIn(0, last)
    val column = (0 until shape.columns).minBy { abs(shape.middle(it, 0f) - x) }
    val row = if (down) 0 else last / shape.columns
    return (row * shape.columns + column).coerceAtMost(last)
}

/**
 * The section to show at the top so that section [target] is on screen whole, heading included. The page only
 * ever stops at a heading, so it never shows half a row above the focus. It moves as little as it can.
 */
internal fun snapTop(top: Int, target: Int, room: Int, height: (Int) -> Int): Int {
    if (target <= top) return target
    var first = top
    while (first < target && (first..target).sumOf(height) > room) first++
    return first
}

/** The section and item [spot] is now, or where to go instead of it. Null when Home has nothing to focus. */
internal fun locate(shapes: List<HomeShape>, spot: HomeSpot?): Pair<Int, Int>? {
    if (shapes.isEmpty()) return null
    if (spot == null) return 0 to 0
    val section = shapes.indexOfFirst { it.id == spot.section }
    if (section < 0) return spot.place.coerceIn(shapes.indices) to 0
    val keys = shapes[section].keys
    val index = keys.indexOf(spot.key).takeIf { it >= 0 } ?: spot.index.coerceIn(0, keys.lastIndex.coerceAtLeast(0))
    return section to index
}
