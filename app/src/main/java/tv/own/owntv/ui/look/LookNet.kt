package tv.own.owntv.ui.look

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/*
 * How one picture changes its shape into another one of the same look, prepared on the processor. Nothing here knows
 * Android. tools/look/glide.mjs makes the nets and says what is in them: the same entry of a net is the same piece of
 * the band or the cloth in every picture. On the way each piece lies between its places, and the patterns are mixed
 * before they get their color, so there is one band or cloth all the time and never two over each other.
 */

/** What all screens of a look have in common. Pictures with another style never change into each other. */
internal data class LookStyle(
    val choice: LookChoice,
    val tokens: LookTokens,
    /** The column beside the menu, in 1920ths of the screen. It begins where the menu ends. */
    val columnFrom: Int,
    val columnTo: Int,
) {
    val cut = LookCut(choice.pattern, tokens.isLight)
}

/** A pattern in one of the themes. Its shapes are the same in every color. */
internal data class LookCut(val pattern: LookPattern, val isLight: Boolean)

/** The colors of a style and the noise of its grain, for the still scenes and for the way between them. */
internal class LookPaint(
    /** [LookScene.COLOR_WIDTH] wide; 256 rows, and 256 more for the column in looks that have it in a picture. */
    val colors: IntArray,
    /** Both kinds of noise next to each other, 256 x 256; only for glow. */
    val noise: ByteArray?,
    /** The color of the empty column. */
    val columnPage: Int,
) {
    val tables get() = colors.size / LookScene.COLOR_WIDTH / 256

    companion object {
        /** [plain] and, in looks that have it in a picture, [column]. */
        private class Tables(choice: LookChoice, tokens: LookTokens) {
            private val pictures = LookScreen.entries.mapNotNull { choice.pattern.spotOn(it)?.picture }
            val plain = LookTable.of(choice, tokens, pictures.first(), column = false)
            val column = pictures.firstOrNull { it.column > 0f }?.let { LookTable.of(choice, tokens, it, column = true) }
            val colors get() = LookScene.colors(listOfNotNull(plain, column))
        }

        /** Only [LookPaint.colors]. */
        fun colorsOf(choice: LookChoice, tokens: LookTokens): IntArray = Tables(choice, tokens).colors

        fun of(choice: LookChoice, tokens: LookTokens, read: (String) -> ByteArray): LookPaint {
            val tables = Tables(choice, tokens)
            val column = tables.column
            val isGlow = choice.pattern == LookPattern.GLOW
            return LookPaint(
                tables.colors,
                if (isGlow) LookScene.besideEachOther(read(LOOK_NOISE)) else null,
                column?.let { LookScene.emptyColor(it, isGlow, tokens.isLight) } ?: tokens.panel,
            )
        }
    }
}

/** Where the far picture of a pattern begins on the screen, in pixels of 1920 x 1080. */
internal class LookFarPlace(val left: Int, val top: Int)

/**
 * How much of the panel color the surface shows in the column at rest: only when the column is part of the picture. The
 * others have a [LookPanel] there or nothing at all, and a screen without a column shows the page.
 */
internal val LookSpot.columnShare: Float get() = if (picture.column > 0f) 1f else 0f

/** The panel color of something that lies over the column, and what shows of it in the column under that. */
internal fun panelOver(panel: Float, under: Float): Float = 1 - (1 - panel) * (1 - under)

/** The places the pictures of a look have on the screens that can come after each other. */
internal val LookPattern.glideSpots: List<LookSpot>
    get() = listOf(LookScreen.PROFILES, LookScreen.HOME, LookScreen.LISTS, LookScreen.DETAILS).mapNotNull(::spotOn).distinct()

/** A pattern as the graphics chip gets it: see [LookScene.pattern]. */
internal class LookTexture(val values: IntArray, val width: Int, val height: Int)

/** One picture at its place, as something to come from and to go to. */
internal class LookPlace(
    val spot: LookSpot,
    /** Which of [LookKit.textures] it reads. */
    val texture: Int,
    /** From a pixel of the screen to a place 0..1 in that texture: times the first two, then plus the last two. */
    val toPattern: FloatArray,
    /** Per entry of the net: x and y on the screen, whether it is on the screen there, and how free it is to move. */
    val corners: FloatArray,
    /** Per cell of the net whether there is anything in it here. */
    val isFilled: BooleanArray,
) {
    /** Writes where its picture is and how it is read as number [i] of what a shader gets, four numbers each. */
    fun put(i: Int, pictures: FloatArray, toPatterns: FloatArray) {
        pictures[i * 4] = spot.picture.left.toFloat()
        pictures[i * 4 + 1] = spot.top.toFloat()
        pictures[i * 4 + 2] = spot.picture.width.toFloat()
        pictures[i * 4 + 3] = spot.picture.height.toFloat()
        toPattern.copyInto(toPatterns, i * 4)
    }
}

/** How many entries the nets of a look have across and down; none for ribbed glass, which stays where it is. */
internal class LookNet(val columns: Int, val rows: Int) {
    /** The cells that have something in them in one of [places], as triangles. */
    fun triangles(places: List<LookPlace>): ShortArray {
        val cells = (rows - 1) * (columns - 1)
        var filled = 0
        for (cell in 0 until cells) if (isFilled(places, cell)) filled++
        val out = ShortArray(filled * 6)
        var next = 0
        for (cell in 0 until cells) if (isFilled(places, cell)) {
            next = out.cell(next, cell / (columns - 1) * columns + cell % (columns - 1), columns)
        }
        return out
    }

    private fun isFilled(places: List<LookPlace>, cell: Int): Boolean {
        for (i in places.indices) if (places[i].isFilled[cell]) return true
        return false
    }
}

/** The two triangles of the cell with its first corner at [corner], with [row] corners in a row. Where the next one goes. */
internal fun ShortArray.cell(at: Int, corner: Int, row: Int): Int {
    this[at] = corner.toShort()
    this[at + 1] = (corner + row).toShort()
    this[at + 2] = (corner + 1).toShort()
    this[at + 3] = (corner + 1).toShort()
    this[at + 4] = (corner + row).toShort()
    this[at + 5] = (corner + row + 1).toShort()
    return at + 6
}

/** Everything the renderer needs to go from any screen of a look to any other, without waiting for a file. */
internal class LookKit(
    val style: LookStyle,
    val paint: LookPaint,
    val textures: List<LookTexture>,
    val places: List<LookPlace>,
    val net: LookNet,
) {
    companion object {
        /** One value of a far picture for so many pixels, and how far outside the screen the net may lie. */
        const val FAR_STEP = 8
        const val NET_ROOM = 1000

        /** @throws java.io.IOException when a file is damaged. */
        fun make(
            style: LookStyle, paint: LookPaint, read: (String) -> ByteArray, spots: List<LookSpot> = style.choice.pattern.glideSpots, check: () -> Unit,
        ): LookKit {
            val pattern = style.choice.pattern
            val isLight = style.tokens.isLight
            val pictures = spots.map { it.picture }.distinct()
            if (pattern == LookPattern.RIBBED) {
                val scenes = pictures.map { picture -> check(); LookScene.pattern(picture, isLight, read, menu = style.columnFrom) }
                val places = spots.map { spot ->
                    val at = pictures.indexOf(spot.picture)
                    LookPlace(spot, at, scenes[at].toPattern, FloatArray(0), BooleanArray(0))
                }
                return LookKit(style, paint, scenes.map { it.texture }, places, LookNet(0, 0))
            }
            var columns = 0
            var rows = 0
            val textures = ArrayList<LookTexture>()
            val nets = ArrayList<LookShape>()
            for (picture in pictures) {
                check()
                val name = (if (isLight) picture.light else picture.dark).removeSuffix(LOOK_FILE)
                val far = LookShape.read(read("$name-far$LOOK_FILE"))
                textures += LookTexture(LookScene.packed(far, far.width, far.height, 0, 0, if (isLight) picture.lightGrain else picture.darkGrain), far.width, far.height)
                nets += LookShape.read(read("$name-net$LOOK_FILE")).also { columns = it.width; rows = it.height }
            }
            if (nets.any { it.width != columns || it.height != rows }) throw java.io.IOException("the nets do not belong together")
            val places = spots.map { spot ->
                check()
                val at = pictures.indexOf(spot.picture)
                val texture = textures[at]
                val far = LookRecipes.farPlaces.getValue((if (isLight) spot.picture.light else spot.picture.dark).removeSuffix(LOOK_FILE))
                val across = 1f / (texture.width * FAR_STEP)
                val down = 1f / (texture.height * FAR_STEP)
                val toPattern = floatArrayOf(across, down, -far.left * across, -(far.top + spot.lower) * down)
                val corners = corners(nets[at], spot)
                LookPlace(spot, at, toPattern, corners, filled(corners, columns, rows, texture, toPattern, pattern, isLight))
            }
            return LookKit(style, paint, textures, places, LookNet(columns, rows))
        }

        private fun corners(net: LookShape, spot: LookSpot): FloatArray {
            val (across, down) = net.planes.map { it.values }
            return FloatArray(across.size * 4).also {
                for (i in across.indices) {
                    val x = (across[i] - NET_ROOM).toFloat()
                    val y = (down[i] - NET_ROOM + spot.lower).toFloat()
                    // A cell that is partly on the screen still counts as whole, so the resting picture has no weak edge.
                    val off = hypot(maxOf(-x, x - 1920, 0f), maxOf(-y, y - 1080, 0f))
                    it[i * 4] = x
                    it[i * 4 + 1] = y
                    it[i * 4 + 2] = (1 - (off - 60) / 200).coerceIn(0f, 1f)
                    it[i * 4 + 3] = spot.picture.freedom(x - spot.picture.left, y - spot.top)
                }
            }
        }

        private fun filled(corners: FloatArray, columns: Int, rows: Int, texture: LookTexture, toPattern: FloatArray, pattern: LookPattern, isLight: Boolean): BooleanArray {
            val page = if (pattern == LookPattern.GLOW) 0 else LookTable.pageAt(isLight) * 4
            // How many values of each row are not empty up to a place: a cell then takes two reads per row.
            val sums = IntArray((texture.width + 1) * texture.height)
            for (y in 0 until texture.height) for (x in 0 until texture.width) {
                val isEmpty = abs((texture.values[y * texture.width + x] and 1023) - page) <= 1
                sums[y * (texture.width + 1) + x + 1] = sums[y * (texture.width + 1) + x] + if (isEmpty) 0 else 1
            }
            return BooleanArray((columns - 1) * (rows - 1)) { cell ->
                val at = (cell / (columns - 1) * columns + cell % (columns - 1)) * 4
                fun place(axis: Int, most: Boolean, reach: Float, size: Int): Int {
                    val one = corners[at + axis]
                    val two = corners[at + 4 + axis]
                    val three = corners[at + columns * 4 + axis]
                    val four = corners[at + columns * 4 + 4 + axis]
                    val screen = if (most) maxOf(maxOf(one, two), maxOf(three, four)) + reach + FAR_STEP else minOf(minOf(one, two), minOf(three, four)) - reach - FAR_STEP
                    return floor((screen * toPattern[axis] + toPattern[axis + 2]) * size).toInt().coerceIn(0, size - 1)
                }
                val left = place(0, false, pattern.reachX, texture.width)
                val right = place(0, true, pattern.reachX, texture.width)
                (place(1, false, pattern.reachY, texture.height)..place(1, true, pattern.reachY, texture.height)).any { y ->
                    sums[y * (texture.width + 1) + right + 1] > sums[y * (texture.width + 1) + left]
                }
            }
        }
    }
}

internal const val LOOK_FILE = ".look"

/**
 * How much there is of each picture at this moment. Only this decides what is drawn, so whoever changes his mind halfway
 * goes on from the shape that is on the screen, also to a third picture.
 */
internal class LookShares {
    private val from = FloatArray(MOST)
    val now = FloatArray(MOST)
    var target = 0
        private set

    /** How much of the panel color the column has. */
    var column = 0f
        private set
    private var columnFrom = 0f
    private var columnTo = 0f
    private var passed = 0f
    private var length = 0f

    val isGliding: Boolean get() = passed < length

    /** At rest at one picture. */
    fun stand(at: Int, column: Float) {
        target = at
        now.fill(0f)
        now[at] = 1f
        this.column = column
        length = 0f
        passed = 0f
    }

    /** [shown]: what the column has on the screen now, with what the last screen had over it. */
    fun go(to: Int, column: Float, shown: Float = this.column) {
        if (to == target && column == (if (isGliding) columnTo else this.column) && shown == this.column) return
        now.copyInto(from)
        this.column = shown
        columnFrom = shown
        columnTo = column
        target = to
        passed = 0f
        // Somebody who turns back halfway has less far to go.
        length = LEAST_MS + (MOST_MS - LEAST_MS) * (1 - now[to]).coerceIn(0f, 1f)
    }

    /** [ms] more. A picture that comes late counts for less than its time: a slow moment takes longer and does not jump. */
    fun step(ms: Float) {
        if (!isGliding) return
        passed += ms.coerceIn(0f, LONGEST_STEP_MS)
        if (!isGliding) {
            stand(target, columnTo)
            return
        }
        val share = ease(passed / length)
        for (i in now.indices) now[i] = from[i] + ((if (i == target) 1f else 0f) - from[i]) * share
        column = columnFrom + (columnTo - columnFrom) * share
    }

    companion object {
        /** So many places the shader has room for; no look has more. */
        const val MOST = 4
        const val MOST_MS = 560f
        const val LEAST_MS = 450f
        const val LONGEST_STEP_MS = 50f

        /** A fast start and a soft end. */
        fun ease(t: Float): Float = (1 - t.coerceIn(0f, 1f)).let { 1 - it * it * it }
    }
}

/**
 * The panel color a screen itself has under its column. After a change of the picture behind it, it comes up in a short
 * time: at once it would cut away a quarter of a picture that is still on its way.
 */
internal class LookPanel {
    var share by mutableFloatStateOf(1f)
        private set
    private var passed = 0f

    fun begin() {
        passed = 0f
        share = 0f
    }

    /** [ms] more. As in [LookShares] a late picture takes longer and does not jump. */
    fun step(ms: Float) {
        passed += ms.coerceIn(0f, LookShares.LONGEST_STEP_MS)
        share = if (passed < LENGTH_MS) LookShares.ease(passed / LENGTH_MS) else 1f
    }

    companion object {
        const val LENGTH_MS = 240f
    }
}

/**
 * Says which surface the renderer may touch, for the main thread and its own. Work waits its turn there, and the surface
 * it was meant for can be gone by then: that work is left out, and nobody has to wait for a surface that was never used.
 */
internal class LookTurns {
    private var last = 0
    private var used = 0

    /** Main thread: there is a new surface. Its number goes along with the work for it. */
    @Synchronized
    fun next(): Int = ++last

    /** Before the first use of a surface. False when it is gone. */
    @Synchronized
    fun use(turn: Int): Boolean {
        if (turn != last) return false
        used = turn
        return true
    }

    @Synchronized
    fun isGone(turn: Int): Boolean = turn != last

    /** Main thread: the surface goes. True when it has been used, so somebody has to let go of it first. */
    @Synchronized
    fun end(): Boolean {
        val wasUsed = last > 0 && used == last
        last++
        return wasUsed
    }
}

/** A color between two others, as the empty column has it on the way. */
internal fun between(from: Int, to: Int, share: Float): Int {
    fun part(shift: Int) = (from shr shift and 255).let { (it + ((to shr shift and 255) - it) * share).roundToInt() } shl shift
    return (0xFF shl 24) or part(16) or part(8) or part(0)
}
