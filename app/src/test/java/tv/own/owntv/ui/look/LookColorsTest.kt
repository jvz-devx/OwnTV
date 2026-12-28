package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookColorsTest {

    @Test
    fun `the first color is the page for every choice`() = everyChoice { choice, tokens ->
        assertEquals("$choice", tokens.page, lookStops(choice, tokens).first().toArgb())
        assertEquals("$choice", 6, lookStops(choice, tokens).size)
    }

    @Test
    fun `an accent without color gives a look without color`() {
        for (pattern in PATTERNS) for (isLight in listOf(false, true)) {
            val tokens = LookTokens(paletteOf(isLight), Color.White)
            for (stop in lookStops(LookChoice(pattern), tokens).drop(1)) assertTrue("$pattern", stop.chroma < 0.035)
        }
    }

    @Test
    fun `a color survives the way to OKLab and back`() {
        for (argb in listOf(0xFF000000, 0xFFFFFFFF, 0xFF0A0D0D, 0xFFF3F4EE, 0xFF52DBC8, 0xFFFF0000, 0xFF0000FF)) {
            assertEquals(argb.toInt(), labOf(argb.toInt()).toArgb())
        }
    }

    /**
     * Every text on every pattern, with every hue, second hue and strength, in both themes. The light theme has no dim
     * text on a pattern: screens use muted there.
     */
    @Test
    fun `text stays readable on every picture`() = everyText(moving = false)

    /** The moving picture can bring everything within its reach under a text, so all of that has to be good. */
    @Test
    fun `text stays readable wherever the movement takes the pattern`() = everyText(moving = true)

    private fun everyText(moving: Boolean) {
        val fails = ConcurrentLinkedQueue<String>()
        for (isLight in listOf(false, true)) {
            for ((place, texts) in textsOn(isLight, moving)) {
                val (pattern, spot) = place
                val picture = spot.picture
                // Text beside the picture stands on the flat page.
                val grounds = texts.map { it.above(spot) }.flatMap { if (picture.pieces.size > 1) it.inCells() else listOf(it) }.flatMap { text ->
                    val reach = if (moving) reachAt(text, pattern, picture) else 0f to 0f
                    // A piece can also move over the empty page around it, but no picture goes over its own edge.
                    val near = if (picture.pieces.size > 1) reach.second.roundToInt() else 0
                    picture.pieces.filter { text.liesOn(it, near) }.map { text to cellsUnder(text, it, isLight, reach, moving) }
                }
                val choices = choicesOf(pattern).map { it to tokensOf(isLight) } +
                    ACCENTS.drop(1).flatMap { accent -> choicesOf(pattern, listOf(null)).map { it to tokensOf(isLight, accent) } }
                choices.parallelStream().forEach { (choice, tokens) ->
                    val plain = LookTable.of(choice, tokens, picture, column = false)
                    val column = if (picture.column > 0) LookTable.of(choice, tokens, picture, column = true) else plain
                    val worst = grounds.groupBy({ it.first.token to it.first.goal }) { (text, cells) ->
                        val ink = lightOf(text.color(tokens))
                        cells.minOf { contrast(ink, it.lightIn(if (text.inColumn) column else plain)) } to text
                    }.mapValues { (_, all) -> all.minBy { it.first } }
                    for ((key, value) in worst) if (value.first < key.second) {
                        fails += "%.2f of %.1f: %s light=%s %s %s".format(value.first, key.second, choice, isLight, picture.dark, value.second)
                    }
                }
            }
        }
        assertTrue("${fails.size} below the goal\n" + fails.sorted().take(40).joinToString("\n"), fails.isEmpty())
    }

    private fun everyChoice(check: (LookChoice, LookTokens) -> Unit) {
        for (pattern in PATTERNS) for (choice in choicesOf(pattern)) for (isLight in listOf(false, true)) {
            for (accent in if (choice.hue == null) ACCENTS else ACCENTS.take(1)) check(choice, tokensOf(isLight, accent))
        }
    }

    private data class TextPlace(val token: String, val goal: Double, val box: List<Int>) {
        /** The same text on the picture at its own place, for one that is drawn lower. */
        fun above(spot: LookSpot) = copy(box = listOf(box[0], box[1] - spot.lower, box[2], box[3] - spot.lower))

        /** A place as large as a whole list, in parts: how far the picture can move differs from cell to cell. */
        fun inCells(): List<TextPlace> {
            fun parts(from: Int, to: Int) = (from / LookScene.CELL..(to - 1) / LookScene.CELL).map { maxOf(from, it * LookScene.CELL) to minOf(to, (it + 1) * LookScene.CELL) }
            return parts(box[1], box[3]).flatMap { (top, bottom) -> parts(box[0], box[2]).map { (left, right) -> copy(box = listOf(left, top, right, bottom)) } }
        }

        fun liesOn(picture: LookPicture, near: Int) = box[0] < picture.left + picture.width && box[2] > picture.left &&
            box[1] - near < picture.top + picture.height && box[3] + near > picture.top

        val inColumn get() = box[0] >= 148 && box[2] <= 596

        fun color(tokens: LookTokens): Int {
            val palette = paletteOf(tokens.isLight)
            return when (token) {
                "accent" -> Color(tokens.accent)
                "text" -> palette.text
                "muted" -> palette.muted
                "dim" -> palette.dim
                "body" -> palette.body
                "itemText" -> palette.itemText
                "navText" -> palette.navText
                "danger" -> palette.danger
                else -> error(token)
            }.toArgb()
        }
    }

    /** How far the movement can push the pattern under this text: the corners of the cells it lies in decide. */
    private fun reachAt(text: TextPlace, pattern: LookPattern, picture: LookPicture): Pair<Float, Float> {
        val (left, top, right, bottom) = text.box
        val step = LookScene.CELL
        var free = 0f
        for (y in (top - picture.top) / step..(bottom - picture.top) / step + 1) for (x in (left - picture.left) / step..(right - picture.left) / step + 1) {
            free = maxOf(free, picture.freedom(x * step.toFloat(), y * step.toFloat()))
        }
        return pattern.reachX * free to pattern.reachY * free
    }

    /** For the moving picture only the screens that can have one. */
    private fun textsOn(isLight: Boolean, moving: Boolean): Map<Pair<LookPattern, LookSpot>, List<TextPlace>> =
        javaClass.getResource("/look/texts.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(' ') }
            .filter { it[1] == (if (isLight) "light" else "dark") && !(moving && !LookScreen.valueOf(it[2]).canMove) }
            .groupBy({ LookPattern.valueOf(it[0]).let { pattern -> pattern to pattern.spotOn(LookScreen.valueOf(it[2]))!! } }) {
                TextPlace(it[3], it[4].toDouble(), it.drop(5).map(String::toInt))
            }

    /** A color of the table: where, and how far from the color without chroma (0 to 255, only for silk and ribbed). */
    private data class Cell(val at: Int, val share: Int) {
        fun lightIn(table: LookTable): Double {
            val full = table.full[at]
            if (share == 255) return lightOf(full, bits = 10)
            val bare = table.bare[at shr 8]
            fun channel(shift: Int) = (bare shr shift and 1023).let { it + ((full shr shift and 1023) - it) * share / 255 }
            return lightOf(channel(20) shl 20 or (channel(10) shl 10) or channel(0), bits = 10)
        }
    }

    /** What lies under a text. Grain counts as patches of 3 by 3 pixels: one dark pixel hides no letter. */
    private fun cellsUnder(text: TextPlace, picture: LookPicture, isLight: Boolean, reach: Pair<Float, Float>, moving: Boolean): Set<Cell> {
        val shape = shapes.getOrPut(if (isLight) picture.light else picture.dark) { LookShape.read(asset(if (isLight) picture.light else picture.dark)) }
        val gain = (if (isLight) picture.lightGrain else picture.darkGrain)?.let(LookPainter::gainOf)
        // Some pictures are stored at half size.
        val (left, top, right, bottom) = text.box.mapIndexed { i, at ->
            val far = ceil(if (i % 2 == 0) reach.first else reach.second).toInt() * if (i < 2) -1 else 1
            val most = if (i % 2 == 0) picture.width else picture.height
            ((if (i % 2 == 0) at - picture.left else at - picture.top) + far).coerceIn(0, most) * shape.width / picture.width
        }
        val cells = HashSet<Cell>()
        val lines = Array(3) { IntArray(shape.width) }
        val sums = IntArray(shape.width)
        for (y in top until bottom) {
            shape.planes.forEachIndexed { i, plane -> plane.row(y, lines[i], shape.width) }
            val end = minOf(right, shape.width)
            if (gain == null) {
                for (x in left until end) cells += Cell((lines[0][x] + 128 shr 8 shl 8) or (lines[1][x] + 128 shr 8), (lines[2][x] shr 12) * 17)
                continue
            }
            for (x in left until end) {
                val noise = (tile[(y and 255 shl 8) or (x + (y shr 8) * 97 and 255)].toInt() and 255) - 128
                val place = lines[0][x]
                sums[x] += (place + (gain[place shr 8] * (lines[1][x] shr 8) shr 8) * noise / 128).coerceIn(0, 65535)
            }
            if ((y - top) % 3 == 2) {
                for (x in left until end - 2 step 3) cells += Cell(((sums[x] + sums[x + 1] + sums[x + 2]) / 9 shr 8 shl 8) or 128, 255)
                sums.fill(0)
            }
        }
        // The light that goes through a moving picture takes the pattern a part of the way to the page, also where that
        // is pinned and stands still.
        if (moving) {
            val page = if (gain == null) LookTable.pageAt(isLight) else 0
            for (cell in cells.toList()) for (part in listOf(DIM / 2, DIM)) {
                val row = (cell.at shr 8).let { it + (page - it) * part }.roundToInt()
                cells += cell.copy(at = row shl 8 or (cell.at and 255))
            }
        }
        return cells
    }

    private val shapes = HashMap<String, LookShape>()
    private val tile by lazy { asset("grain.tile") }

    private companion object {
        fun lightOf(color: Int, bits: Int = 8): Double {
            val most = (1 shl bits) - 1
            // Ten bits are the eight of the screen times four.
            val white = if (bits == 10) 1020.0 else 255.0
            fun linear(c: Int) = (c / white).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * linear(color shr 2 * bits and most) + 0.7152 * linear(color shr bits and most) + 0.0722 * linear(color and most)
        }

        fun contrast(a: Double, b: Double) = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }
}
