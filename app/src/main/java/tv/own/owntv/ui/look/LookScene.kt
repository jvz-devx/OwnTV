package tv.own.owntv.ui.look

import java.io.IOException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

/*
 * A moving picture, prepared on the processor: everything the renderer hands to the graphics chip once. Nothing here
 * knows Android. The picture itself is the same pattern file and the same color table as the still one; what moves is
 * only the place where the pattern is read, so at the start of a movement both are the same picture.
 */

/**
 * One slow wave that pushes the place where the pattern is read. [across] and [down] are how many waves fit in the
 * width and the height of a screen, [seconds] is how long one takes (below zero it runs the other way), and it never
 * pushes further than [reachX] and [reachY] pixels of a 1920 x 1080 screen.
 */
internal class LookWave(val across: Float, val down: Float, val seconds: Float, val reachX: Float, val reachY: Float)

// Long waves only: the cloth bends as a whole, and a fold never crosses another one.
private val SILK_WAVES = listOf(
    LookWave(across = 0.7f, down = 0.35f, seconds = 16f, reachX = 14f, reachY = 24f),
    LookWave(across = 1.5f, down = -0.4f, seconds = -11f, reachX = 8f, reachY = 12f),
    LookWave(across = 0.4f, down = 1.1f, seconds = 14f, reachX = 14f, reachY = 0f),
)
private val GLOW_WAVES = listOf(
    LookWave(across = 0.9f, down = 0.1f, seconds = 13f, reachX = 16f, reachY = 26f),
    LookWave(across = 2.1f, down = 0f, seconds = -10f, reachX = 0f, reachY = 10f),
)
// Only up and down: the ribs stand in the pattern itself, and this way they stay where they are.
private val RIBBED_WAVES = listOf(
    LookWave(across = 1.1f, down = 0.3f, seconds = 15f, reachX = 0f, reachY = 40f),
    LookWave(across = 2.3f, down = -0.4f, seconds = -11f, reachX = 0f, reachY = 18f),
)

/**
 * A soft light that goes through the picture, over the whole screen. Where it is not, the pattern is up to [DIM] closer
 * to the page: never brighter than the still picture, so what can be read there can be read here.
 */
internal val GLEAM = LookWave(across = 0.95f, down = -0.3f, seconds = -12f, reachX = 0f, reachY = 0f)
internal const val DIM = 0.28f

/** At most three: that is what look_place.vert has room for. */
internal val LookPattern.waves: List<LookWave>
    get() = when (this) {
        LookPattern.NONE, LookPattern.FLOW -> emptyList()
        LookPattern.SILK -> SILK_WAVES
        LookPattern.GLOW -> GLOW_WAVES
        LookPattern.RIBBED -> RIBBED_WAVES
        LookPattern.RINGS -> emptyList()
    }

internal val LookPattern.reachX: Float get() = waves.sumOf { it.reachX.toDouble() }.toFloat()
internal val LookPattern.reachY: Float get() = waves.sumOf { it.reachY.toDouble() }.toFloat()

/** A place on the screen, in pixels of 1920 x 1080, where the picture stays as it is. */
private class LookPin(val left: Int, val top: Int, val right: Int, val bottom: Int)

/*
 * Text that stands so close to a bright part that the movement would push that under it. LookColorsTest finds these:
 * it checks every text with everything the movement can bring there.
 */
private val PINS: Map<LookPicture, List<LookPin>> = mapOf(
    LookRecipes.grainStart to listOf(LookPin(1220, 990, 1380, 1034)),
    LookRecipes.grainLow to listOf(LookPin(1610, 890, 1810, 945)),
    // Lists go on over the corner: its bright ribs stand still, and only the light goes through them.
    RIBBED_BOTH to listOf(LookPin(1640, 840, 1920, 980)),
)

private const val PIN_SOFT = 180f

/** How free the picture is to move at a place of its own: 0 where it is pinned, 1 at some distance. */
internal fun LookPicture.freedom(x: Float, y: Float): Float = PINS[this].orEmpty().minOfOrNull { pin ->
    val far = hypot(
        maxOf(pin.left - left - x, x - (pin.right - left), 0f),
        maxOf(pin.top - top - y, y - (pin.bottom - top), 0f),
    )
    // The freedom counts at the corners of the cells, so the ones around the text have to hold still as well.
    smooth(0f, PIN_SOFT, far - LookScene.CELL * 1.5f)
} ?: 1f

/**
 * How many pixels of the picture one pixel of the moving one covers, across and down. Silk is stored at half size and
 * has no fine lines. A rib has a sharp edge across and nothing fine down. Grain is as fine as the screen, so glow needs
 * every pixel, except on a device where the still picture is at half size too.
 */
internal fun LookPattern.steps(isSmall: Boolean): Pair<Int, Int> = when (this) {
    LookPattern.RIBBED -> 1 to 4
    LookPattern.GLOW, LookPattern.FLOW, LookPattern.RINGS -> if (isSmall) 2 to 2 else 1 to 1
    else -> 2 to 2
}

/** The moving picture, ready for the renderer. Places are pixels of the picture, as in [LookPicture]. */
internal class LookScene(
    val request: LookRequest,
    /** The part that has something in it. The rest is page. */
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val stepX: Int,
    val stepY: Int,
    /** Ten bits for each of three values, the first one lowest. Glow: place in the list, reach of the grain. */
    val pattern: IntArray,
    val patternWidth: Int,
    val patternHeight: Int,
    /** From a pixel of the picture to a place 0..1 in the pattern: times the first two, then plus the last two. */
    val toPattern: FloatArray,
    /** [COLOR_WIDTH] wide; 256 rows, and 256 more for the column when that is in the picture. */
    val colors: IntArray,
    /** Both kinds of noise next to each other, 256 x 256; only for glow. */
    val noise: ByteArray?,
    /** Corners of the cells: x, y and how free they are to move. Three per triangle: the plain ones first, then the column. */
    val points: FloatArray,
    val triangles: ShortArray,
    val plainCorners: Int,
    val page: Int,
    /** The color of the empty column, and where it is; the same as [page] when it is not in the picture. */
    val columnPage: Int,
    val columnFrom: Int,
    val columnTo: Int,
    val paint: LookPaint,
) {
    val hasColumn get() = columnTo > columnFrom
    val isGlow get() = noise != null

    companion object {
        const val COLOR_WIDTH = 258

        /** Where in a row of [colors] the color without chroma is: twice, so nothing next to it mixes in. */
        const val BARE = 256
        const val CELL = 40

        /** The largest reach of the grain that fits in the pattern. */
        const val GRAIN_ROOM = 0.5f

        /**
         * @throws IOException when a file is damaged. Null when there is nothing in the picture to move.
         */
        fun make(
            request: LookRequest, isSmall: Boolean, read: (String) -> ByteArray,
            paint: LookPaint = LookPaint.of(request.choice, request.tokens, read), check: () -> Unit,
        ): LookScene? {
            val picture = request.picture
            val look = request.choice.pattern
            val isLight = request.tokens.isLight
            val grain = if (isLight) picture.lightGrain else picture.darkGrain
            val pattern = pattern(picture, isLight, read, request.menu)
            val (values, columns, rows) = pattern.texture.run { Triple(values, width, height) }
            check()

            // Something is there when it is further from the page than this.
            val page = if (grain != null) 0 else LookTable.pageAt(isLight) * 4
            val mesh = LookMesh.around(
                picture.width, picture.height, look.reachX, look.reachY, request.columnFrom, request.columnTo,
                pattern, page, room = if (grain != null) 0 else 1,
            ) ?: return null
            check()

            val (stepX, stepY) = look.steps(isSmall)
            return LookScene(
                request, mesh.left, mesh.top, mesh.right - mesh.left, mesh.bottom - mesh.top, stepX, stepY,
                pattern = values, patternWidth = columns, patternHeight = rows,
                toPattern = pattern.toPattern,
                colors = paint.colors,
                noise = paint.noise,
                points = corners(mesh.points, picture), triangles = mesh.triangles, plainCorners = mesh.plainCorners,
                page = request.tokens.page,
                columnPage = if (request.columnTo > request.columnFrom) paint.columnPage else request.tokens.page,
                columnFrom = request.columnFrom, columnTo = request.columnTo, paint = paint,
            )
        }

        /** A pattern ready to be read by the graphics chip, and how a place in the picture becomes one in it. */
        class Pattern(val texture: LookTexture, val toPattern: FloatArray, val pixelsAcross: Int, val pixelsDown: Int)

        /** [menu]: how wide the menu is on the screen, for a picture that has a piece behind it. */
        fun pattern(picture: LookPicture, isLight: Boolean, read: (String) -> ByteArray, menu: Int = LOOK_MENU): Pattern {
            if (picture.pieces.size > 1) return together(picture, picture.pieces.map { pattern(it, isLight, read) }, menu, LookTable.pageAt(isLight) * 4)
            val shape = LookShape.read(read(if (isLight) picture.light else picture.dark))
            val across = shape.planes.minOf { it.across }
            // Only ribs are stored at every pixel across. Down they are so smooth that every other row is enough, and half
            // of the memory: the largest part of such a picture is bare page.
            val thinner = if (across == 0) 1 else 0
            val down = shape.planes.minOf { it.down } + thinner
            val columns = shape.planes.maxOf { it.columns }
            val rows = (shape.planes.maxOf { it.rows } - 1 shr thinner) + 1
            // Some pictures are stored at half size: a pixel of the picture is half a pixel of the file.
            val scale = picture.width / shape.width
            val values = packed(shape, columns, rows, across, down, if (isLight) picture.lightGrain else picture.darkGrain)
            // Values lie in the middle of a pixel, in the file and on the graphics chip.
            val toPattern = floatArrayOf(
                1f / (scale shl across) / columns, 1f / (scale shl down) / rows,
                (0.5f - 0.5f / (1 shl across)) / columns, (0.5f - 0.5f / (1 shl down)) / rows,
            )
            return Pattern(LookTexture(values, columns, rows), toPattern, scale shl across, scale shl down)
        }

        /** The [patterns] of the pieces in one, each at its place on the screen. They all have the same steps, and no grain. */
        private fun together(picture: LookPicture, patterns: List<Pattern>, menu: Int, page: Int): Pattern {
            val first = patterns.first()
            val columns = (picture.width - 2) / first.pixelsAcross + 2
            val rows = (picture.height - 2) / first.pixelsDown + 2
            val values = IntArray(columns * rows) { page }
            picture.pieces.zip(patterns) { piece, pattern ->
                val from = pattern.texture
                val left = piece.left / pattern.pixelsAcross
                val top = piece.top / pattern.pixelsDown
                val width = if (piece.fillsMenu) menu / pattern.pixelsAcross else from.width
                for (row in 0 until minOf(from.height, rows - top)) for (column in 0 until minOf(width, columns - left)) {
                    values[(top + row) * columns + left + column] = from.at((column + 0.5f) * from.width / width - 0.5f, row)
                }
            }
            val (timesX, timesY, plusX, plusY) = first.toPattern
            val across = first.texture.width.toFloat() / columns
            val down = first.texture.height.toFloat() / rows
            return Pattern(LookTexture(values, columns, rows), floatArrayOf(timesX * across, timesY * down, plusX * across, plusY * down), first.pixelsAcross, first.pixelsDown)
        }

        /** What is at [x] in a row, in a straight line between two values. */
        private fun LookTexture.at(x: Float, row: Int): Int {
            val left = x.toInt().coerceIn(0, width - 1)
            val share = (x - left).coerceIn(0f, 1f)
            val one = values[row * width + left]
            if (share == 0f) return one
            val other = values[row * width + minOf(left + 1, width - 1)]
            fun part(shift: Int) = (one shr shift and 1023).let { (it + ((other shr shift and 1023) - it) * share).roundToInt() } shl shift
            return part(0) or part(10) or part(20)
        }

        private fun corners(points: FloatArray, picture: LookPicture): FloatArray {
            val out = FloatArray(points.size / 2 * 3)
            for (i in 0 until points.size / 2) {
                out[i * 3] = points[i * 2]
                out[i * 3 + 1] = points[i * 2 + 1]
                out[i * 3 + 2] = picture.freedom(points[i * 2], points[i * 2 + 1])
            }
            return out
        }

        /** The planes at the size of the finest one, in one number per place. */
        fun packed(shape: LookShape, columns: Int, rows: Int, across: Int, down: Int, grain: LookGrain?): IntArray {
            val out = IntArray(columns * rows)
            val width = (columns - 1 shl across) + 1
            val lines = Array(shape.planes.size) { IntArray(width) }
            val gain = grain?.let(LookPainter::gainOf)
            for (row in 0 until rows) {
                shape.planes.forEachIndexed { i, plane -> plane.row(row shl down, lines[i], width) }
                for (i in 0 until columns) {
                    val x = i shl across
                    // A value is 256 for every step of the table, and there are four steps of ten bits in one of those.
                    val first = lines[0][x] + 32 shr 6
                    out[row * columns + i] = if (gain != null) {
                        val place = lines[0][x]
                        val reach = gain[place shr 8].toLong() * lines[1][x] / 65280
                        first or ((reach * 1020 / (GRAIN_ROOM * 65280)).toInt().coerceAtMost(1023) shl 10)
                    } else {
                        first or (lines[1][x] + 32 shr 6 shl 10) or (lines[2][x] + 32 shr 6 shl 20)
                    }
                }
            }
            return out
        }

        fun colors(tables: List<LookTable>): IntArray {
            val out = IntArray(COLOR_WIDTH * 256 * tables.size)
            tables.forEachIndexed { i, table ->
                for (row in 0..255) {
                    val at = (i * 256 + row) * COLOR_WIDTH
                    table.full.copyInto(out, at, row shl 8, (row shl 8) + 256)
                    out.fill(table.bare[row], at + BARE, at + COLOR_WIDTH)
                }
            }
            return out
        }

        fun emptyColor(table: LookTable, isGlow: Boolean, isLight: Boolean): Int {
            val color = if (isGlow) table.full[128] else table.bare[LookTable.pageAt(isLight)]
            fun part(shift: Int) = ((color shr shift and 1023) + 2) / 4
            return (0xFF shl 24) or (part(20) shl 16) or (part(10) shl 8) or part(0)
        }

        fun besideEachOther(tile: ByteArray): ByteArray {
            if (tile.size != LOOK_NOISE_BYTES) throw IOException("damaged noise")
            val half = tile.size / 2
            return ByteArray(tile.size) { if (it and 1 == 0) tile[it shr 1] else tile[half + (it shr 1)] }
        }
    }
}

/**
 * The part of a picture that gets drawn, in cells. A cell the pattern never reaches is left out: two thirds of most
 * pictures is empty page, and filling that costs the graphics chip nothing.
 */
internal class LookMesh private constructor(
    val left: Int, val top: Int, val right: Int, val bottom: Int,
    val points: FloatArray, val triangles: ShortArray, val plainCorners: Int,
) {
    companion object {
        private const val CELL = LookScene.CELL

        /**
         * There is something where the first value of [pattern] is more than [room] away from [page]. [reachX] and [reachY]:
         * how far that can move. Between a value and the one under it a line is drawn, so that counts as well.
         */
        fun around(
            width: Int, height: Int, reachX: Float, reachY: Float, columnFrom: Int, columnTo: Int,
            pattern: LookScene.Companion.Pattern, page: Int, room: Int,
        ): LookMesh? {
            val across = (width + CELL - 1) / CELL
            val down = (height + CELL - 1) / CELL
            val used = BooleanArray(across * down)
            val aroundX = ceil(reachX).toInt() + 4
            val aroundY = ceil(reachY).toInt() + pattern.pixelsDown
            val values = pattern.texture.values
            val size = pattern.texture.width
            // A value for every pixel or two, half a million of them: so no lists here, and a row of cells is only marked once.
            val inRow = BooleanArray(across)
            for (row in 0 until pattern.texture.height) {
                inRow.fill(false)
                var isEmpty = true
                for (x in 0 until size) {
                    if (abs((values[row * size + x] and 1023) - page) <= room) continue
                    isEmpty = false
                    val at = x * pattern.pixelsAcross
                    for (column in ((at - aroundX) / CELL).coerceAtLeast(0)..((at + aroundX) / CELL).coerceAtMost(across - 1)) inRow[column] = true
                }
                if (isEmpty) continue
                val at = row * pattern.pixelsDown
                for (to in ((at - aroundY) / CELL).coerceAtLeast(0)..((at + aroundY) / CELL).coerceAtMost(down - 1)) {
                    for (column in 0 until across) if (inRow[column]) used[to * across + column] = true
                }
            }
            val columns = (0 until across).filter { c -> (0 until down).any { used[it * across + c] } }
            val rows = (0 until down).filter { r -> (0 until across).any { used[r * across + it] } }
            if (columns.isEmpty()) return null

            // The column has other colors, so a line of the mesh runs along each of its sides.
            val linesX = ((0 until across).map { it * CELL } + width + listOf(columnFrom, columnTo).filter { columnTo > columnFrom && it in 1 until width }).distinct().sorted()
            val linesY = (0 until down).map { it * CELL } + height
            val points = FloatArray(linesX.size * linesY.size * 2)
            for ((r, y) in linesY.withIndex()) for ((c, x) in linesX.withIndex()) {
                points[(r * linesX.size + c) * 2] = x.toFloat()
                points[(r * linesX.size + c) * 2 + 1] = y.toFloat()
            }
            fun isUsed(row: Int, line: Int) = used[row * across + linesX[line] / CELL]
            var cells = 0
            for (r in 0 until down) for (c in 0 until linesX.size - 1) if (isUsed(r, c)) cells++
            val triangles = ShortArray(cells * 6)
            var next = 0
            var plain = 0
            for (inColumn in 0..1) {
                for (r in 0 until down) for (c in 0 until linesX.size - 1) {
                    if ((linesX[c] in columnFrom until columnTo) != (inColumn == 1) || !isUsed(r, c)) continue
                    next = triangles.cell(next, r * linesX.size + c, linesX.size)
                }
                if (inColumn == 0) plain = next
            }
            return LookMesh(
                columns.first() * CELL, rows.first() * CELL,
                minOf((columns.last() + 1) * CELL, width), minOf((rows.last() + 1) * CELL, height),
                points, triangles, plain,
            )
        }
    }
}

/**
 * How far the movement is. It starts and stops slowly, and it begins at the still picture: the waves grow from nothing
 * in the first seconds.
 */
internal class LookTempo {
    /** Seconds of movement so far, the slow start and stop worked in. */
    var seconds = 0.0
        private set
    private var speed = 0f

    /** True as long as something has to be drawn. */
    fun isMoving(go: Boolean) = go || speed > 0f

    fun step(passed: Float, go: Boolean) {
        speed = if (go) (speed + passed / START_SECONDS).coerceAtMost(1f) else (speed - passed / STOP_SECONDS).coerceAtLeast(0f)
        seconds += passed * smooth(0f, 1f, speed)
    }

    /** The share of its reach a wave has. */
    val share: Float get() = smooth(0f, GROW_SECONDS, seconds.toFloat())

    /** Where a wave is, as an angle. It stays small, so it is exact after a day as well. */
    fun angle(wave: LookWave): Float = (seconds / wave.seconds % 1.0 * 2 * Math.PI).toFloat()

    companion object {
        const val START_SECONDS = 2f
        const val STOP_SECONDS = 0.5f
        const val GROW_SECONDS = 8f
    }
}
