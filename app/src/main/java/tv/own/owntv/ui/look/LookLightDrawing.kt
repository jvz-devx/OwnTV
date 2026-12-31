package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import kotlin.math.ceil
import kotlin.math.floor
import tv.own.owntv.R

/**
 * Puts the pictures of a [LookLight] on the graphics chip. For the thread that draws.
 *
 * What lies at the back is wiped and only gets its pattern where there is one. What comes in over it is drawn in the
 * circle of its front only: first its pattern and then, where that was not, its page. So every pixel of it is mixed with
 * what is there exactly once, also where the pattern ends.
 */
internal class LookLightDrawing(context: Context) {
    private val chip = LookChip(context.applicationContext)
    private val shapes = HashMap<LookCut, DrawnShape>()
    private val colors = HashMap<LookStyle, DrawnColors>()
    private val noise = IntArray(1)
    private val flat by lazy { chip.program(R.raw.look_flat_whole, R.raw.look_flat_page, hasFront = true) }

    fun hasShape(cut: LookCut) = cut in shapes
    fun has(style: LookStyle) = style.cut in shapes && style in colors

    /** What came from the files. Each of the two once per look; the rest is there. */
    fun put(kit: LookKit?, style: LookStyle, paint: LookPaint) {
        if (kit != null && style.cut !in shapes) shapes[style.cut] = DrawnShape(chip, kit)
        if (style !in colors) colors[style] = DrawnColors(chip, paint)
        paint.noise?.takeIf { noise[0] == 0 }?.let {
            GLES30.glGenTextures(1, noise, 0)
            chip.noise(noise[0], LookChip.NOISE, it)
        }
        // Now and not in the first picture: the driver only makes a program when it is needed.
        shapes[style.cut]?.let { shape -> for (hasFront in listOf(false, true)) shape.program(hasFront).use() }
        flat.use()
        LookChip.check("light")
    }

    /** Lets go of everything that is not in [styles]. */
    fun keep(styles: Collection<LookStyle>) {
        val cuts = styles.map { it.cut }.toSet()
        (colors.keys - styles.toSet()).forEach { colors.remove(it)?.release() }
        (shapes.keys - cuts).forEach { shapes.remove(it)?.release() }
    }

    // One picture, and the look in it that is being drawn. Fields, so that a picture makes nothing.
    private lateinit var tempo: LookTempo
    private lateinit var pass: LookPass
    private var side = 1f
    private var width = 0
    private var height = 0
    private val parts = LookParts()

    /** For what is at the back: the same as [LookPass.fronts] and [LookPass.crests], but everywhere already. */
    private val wholeFronts = FloatArray(4 * (LookLight.MOST_COATS + 1))
    private val wholeCrests = FloatArray(2 * (LookLight.MOST_COATS + 1))

    fun draw(passes: List<LookPass>, tempo: LookTempo, side: Float, width: Int, height: Int) {
        this.tempo = tempo
        this.side = side
        this.width = width
        this.height = height
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        if (passes.size > 1 || !passes[0].isWhole) {
            GLES30.glClearStencil(0)
            GLES30.glClear(GLES30.GL_STENCIL_BUFFER_BIT)
        }
        for (i in passes.indices) {
            pass = passes[i]
            parts.cut(pass)
            if (i == 0) bottom() else over(i)
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }

    /** Only [part] can be drawn on, and with [inFront] only what is in the circle of the front. False when that is nothing. */
    private fun open(part: Int, inFront: Boolean): Boolean {
        val scale = width.toFloat() / SCREEN_WIDTH
        var left = parts.left(part)
        var right = parts.right(part)
        var top = 0f
        var bottom = SCREEN_HEIGHT.toFloat()
        if (inFront) {
            val x = pass.fronts[0]
            val y = pass.fronts[1]
            val reach = pass.fronts[2] + pass.crests[1]
            left = maxOf(left, x - reach)
            right = minOf(right, x + reach)
            top = maxOf(top, y - reach)
            bottom = minOf(bottom, y + reach)
        }
        if (left >= right || top >= bottom) return false
        // The edges of a panel lie on whole pixels, as those the interface draws.
        val from = if (left > parts.left(part)) floor(left * scale).toInt() else (left * scale).toInt()
        val to = if (right < parts.right(part)) ceil(right * scale).toInt() else (right * scale).toInt()
        val low = floor((SCREEN_HEIGHT - bottom) * scale).toInt()
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glScissor(if (side > 0) from else width - to, low, to - from, ceil((SCREEN_HEIGHT - top) * scale).toInt() - low)
        return to > from
    }

    private fun bottom() {
        val style = pass.style
        val paint = if (style == null) null else colors[style]
        for (part in 0 until parts.count) {
            if (!open(part, inFront = false)) continue
            val panel = parts.panel(part)
            clear(between(between(pass.page, paint?.columnPage ?: pass.page, parts.column(part)), pass.panelColor, panel))
            // Under a whole panel nothing can be seen.
            if (paint == null || panel >= 1f) continue
            pattern(part, hasFront = pass.coats.isNotEmpty() || pass.open > 0f && style?.cut?.pattern == LookPattern.RIBBED || panel > 0f)
        }
    }

    private fun over(at: Int) {
        if (pass.fronts[2] + pass.crests[1] <= 0f || pass.much <= 0f) return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_STENCIL_TEST)
        GLES30.glStencilFunc(GLES30.GL_NOTEQUAL, at, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_REPLACE)
        for (part in 0 until parts.count) if (parts.panel(part) < 1f && open(part, inFront = true)) pattern(part, hasFront = true)
        flat.use()
        GLES30.glUniform1f(flat.side, side)
        chip.dither(flat, width, height)
        front(flat)
        val style = pass.style
        val columnPage = (if (style == null) null else colors[style])?.columnPage ?: pass.page
        for (part in 0 until parts.count) {
            if (!open(part, inFront = true)) continue
            val page = between(pass.page, columnPage, parts.column(part))
            GLES30.glUniform3f(flat.page, red(page), green(page), blue(page))
            panel(flat, parts.panel(part))
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
    }

    private fun pattern(part: Int, hasFront: Boolean) {
        val style = pass.style ?: return
        val shape = shapes[style.cut] ?: return
        val paint = colors[style] ?: return
        val program = shape.program(hasFront)
        program.use()
        LookChip.select(paint.texture, LookChip.COLORS)
        for (i in pass.coats.indices) LookChip.select(colors[pass.coats[i]]?.texture ?: paint.texture, LookChip.COLORS + 1 + i)
        if (shape.isGlow) LookChip.select(noise[0], LookChip.NOISE)
        val frame = shape.frameOf(style, tempo, side, width, height)
        chip.surface(program, frame)
        chip.waves(program, frame)
        val times = LookChip.timesOf(paint.tables, shape.isGlow)
        GLES30.glUniform4f(program.rows, times, LookChip.plusOf(paint.tables, 0), times, LookChip.plusOf(paint.tables, paint.tables - 1))
        GLES30.glUniform1f(program.column, parts.column(part))
        if (hasFront) front(program)
        panel(program, parts.panel(part))
        shape.draw(program, pass)
    }

    private fun front(program: LookProgram) {
        val count = pass.coats.size + 1
        var fronts = pass.fronts
        var crests = pass.crests
        // What is at the back is everywhere already.
        if (pass.isWhole) {
            fronts = fronts.copyInto(wholeFronts)
            crests = crests.copyInto(wholeCrests)
            fronts[2] = EVERYWHERE
            fronts[3] = 1f
            crests[0] = 0f
            crests[1] = 0f
        }
        GLES30.glUniform4fv(program.fronts, count, fronts, 0)
        GLES30.glUniform2fv(program.crests, count, crests, 0)
        GLES30.glUniform1i(program.coats, pass.coats.size)
        GLES30.glUniform1f(program.much, pass.much)
        GLES30.glUniform4f(program.dawn, red(pass.edge), green(pass.edge), blue(pass.edge), if (pass.edge == 0) 0f else 1f)
    }

    private fun panel(program: LookProgram, much: Float) =
        GLES30.glUniform4f(program.panel, red(pass.panelColor), green(pass.panelColor), blue(pass.panelColor), much)

    private fun clear(argb: Int) {
        GLES30.glClearColor(red(argb), green(argb), blue(argb), 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    /** How long [passes] take on a surface of this size, in ms: the best of a few, because a chip has to get going. */
    fun time(passes: List<LookPass>, tempo: LookTempo, width: Int, height: Int): Float =
        chip.time(width, height, TIMES, hasMask = true) { draw(passes, tempo, 1f, width, height) }

    fun deviceOf(width: Int, height: Int) = chip.deviceOf(width, height)

    /** Draws all of [pictures] small and where nobody sees it. */
    fun rehearse(pictures: List<List<LookPass>>, tempo: LookTempo) = chip.unseen(SMALL_WIDTH, SMALL_HEIGHT, hasMask = true) {
        pictures.forEach { draw(it, tempo, 1f, SMALL_WIDTH, SMALL_HEIGHT) }
        GLES30.glFinish()
    }

    private companion object {
        const val EVERYWHERE = 1e5f
        const val TIMES = 4
        const val SMALL_WIDTH = 192
        const val SMALL_HEIGHT = 108

        fun red(argb: Int) = (argb shr 16 and 255) / 255f
        fun green(argb: Int) = (argb shr 8 and 255) / 255f
        fun blue(argb: Int) = (argb and 255) / 255f
    }
}

/** The parts of the screen that have a panel of their own, from left to right: four at most. */
internal class LookParts {
    /** Where one ends and the next begins. */
    private val cuts = FloatArray(5)
    private val columns = FloatArray(4)
    private val panels = FloatArray(4)
    var count = 0
        private set

    fun left(part: Int) = cuts[part]
    fun right(part: Int) = cuts[part + 1]
    fun column(part: Int) = columns[part]
    fun panel(part: Int) = panels[part]

    fun cut(pass: LookPass) {
        val hasPanel = pass.panel > 0f
        val from = pass.style?.columnFrom?.toFloat() ?: 0f
        val to = pass.panelTo.toFloat()
        cuts[0] = 0f
        count = 0
        if (hasPanel) add(pass.panelFrom)
        if (hasPanel || pass.column > 0f) {
            add(from)
            add(to)
        }
        add(SCREEN_WIDTH.toFloat())
        for (i in 0 until count) {
            columns[i] = if (cuts[i] >= from && cuts[i + 1] <= to) pass.column else 0f
            panels[i] = if (hasPanel && cuts[i] >= pass.panelFrom && cuts[i + 1] <= to) pass.panel else 0f
        }
    }

    /** One more cut at [x], at its place between the others. */
    private fun add(x: Float) {
        var at = count + 1
        while (cuts[at - 1] > x) at--
        if (cuts[at - 1] == x) return
        for (i in count downTo at) cuts[i + 1] = cuts[i]
        cuts[at] = x
        count++
    }
}

/** The colors of one look on the graphics chip. */
private class DrawnColors(chip: LookChip, paint: LookPaint) {
    val tables = paint.tables
    val columnPage = paint.columnPage
    private val name = IntArray(1)
    val texture get() = name[0]

    init {
        GLES30.glGenTextures(1, name, 0)
        LookChip.select(texture, 0, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        chip.tenBits(LookScene.COLOR_WIDTH, 256 * tables)
        chip.fill(paint.colors, LookScene.COLOR_WIDTH, 256 * tables)
    }

    fun release() = GLES30.glDeleteTextures(1, name, 0)
}

/** All pictures of a pattern on the graphics chip, in any color. As [DrawnKit], but it can also be large. */
private class DrawnShape(private val chip: LookChip, kit: LookKit) {
    private val pattern = kit.style.choice.pattern
    val isGlow = pattern == LookPattern.GLOW
    private val isRibbed = pattern == LookPattern.RIBBED
    private val places = kit.places
    private val net = kit.net
    private val columnFrom = kit.style.columnFrom
    private val textures = IntArray(kit.textures.size)
    private val corners = IntArray(if (isRibbed) 1 else places.size)
    private val page = (if (isGlow) 0 else LookTable.pageAt(kit.style.tokens.isLight) * 4) / 1023f

    /** The triangles for some of the places, with those places in the order of the shader. */
    private class Mesh(val list: Int, val triangles: Int, val count: Int, val used: Int, val slots: IntArray, val pictures: FloatArray, val toPatterns: FloatArray)

    /** One bit of the index for each place. */
    private val meshes = arrayOfNulls<Mesh>(1 shl places.size)

    // The place with ribs in the menu and in the corner; the other ones have them everywhere.
    private val menu = places.indexOfFirst { it.spot.picture.pieces.size > 1 }
    private val plain = programOf(hasFront = false)
    private val fronted = programOf(hasFront = true)
    private var frame: LookFrame? = null

    init {
        GLES30.glGenTextures(textures.size, textures, 0)
        kit.textures.forEachIndexed { i, texture ->
            LookChip.select(textures[i], 0, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
            chip.tenBits(texture.width, texture.height)
            chip.fill(texture.values, texture.width, texture.height)
        }
        GLES30.glGenBuffers(corners.size, corners, 0)
        if (!isRibbed) places.forEachIndexed { i, place -> chip.corners(corners[i], place.corners) }
    }

    fun program(hasFront: Boolean) = if (hasFront) fronted else plain

    private fun programOf(hasFront: Boolean) = when {
        isRibbed -> chip.program(R.raw.look_glide_ribs, R.raw.look_glide_ribbed, hasFront)
        else -> chip.program(R.raw.look_glide, if (isGlow) R.raw.look_glide_glow else R.raw.look_glide_silk, hasFront)
    }

    fun draw(program: LookProgram, pass: LookPass) {
        GLES30.glUniform4f(program.area, 0f, 0f, SCREEN_WIDTH.toFloat(), SCREEN_HEIGHT.toFloat())
        GLES30.glUniform1f(program.page, page)
        val mesh = if (isRibbed) ribbed(program, pass) else glides(program, pass)
        GLES30.glBindVertexArray(mesh.list)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.count, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
    }

    /** Every color of this pattern has the same waves, so there is one for all. */
    fun frameOf(style: LookStyle, tempo: LookTempo, side: Float, width: Int, height: Int): LookFrame {
        frame?.let { if (it.tempo === tempo && it.side == side && it.width == width && it.height == height) return it }
        return LookFrame(style, tempo, side, width, height).also { frame = it }
    }

    private fun glides(program: LookProgram, pass: LookPass): Mesh {
        var used = 0
        for (i in places.indices) if (pass.shares[i] > 0f) used = used or (1 shl i)
        // The shader has room for four. A fifth is only there for whoever turned back three times: the smallest goes.
        while (used.countOneBits() > LookShares.MOST) used = used and (1 shl smallest(pass.shares)).inv()
        val mesh = meshes[used] ?: mesh(used)
        var all = 0.0
        for (i in 0 until mesh.used) all += pass.shares[mesh.slots[i]]
        for (i in mesh.slots.indices) LookChip.select(textures[places[mesh.slots[i]].texture], i)
        GLES30.glUniform4f(
            program.shares, share(pass, mesh, 0, all.toFloat()), share(pass, mesh, 1, all.toFloat()),
            share(pass, mesh, 2, all.toFloat()), share(pass, mesh, 3, all.toFloat()),
        )
        places(program, mesh, LookShares.MOST)
        // Silk hangs in from the side of the screen, but not when it is large: then it lies across it, as the glow does.
        if (isGlow || pass.open > 0f) GLES30.glUniform2f(program.edge, -9000f, -8000f) else GLES30.glUniform2f(program.edge, 750f, 1450f)
        return mesh
    }

    private fun share(pass: LookPass, mesh: Mesh, i: Int, all: Float) = if (i < mesh.used) pass.shares[mesh.slots[i]] / all else 0f

    private fun smallest(shares: FloatArray): Int {
        var at = -1
        for (i in places.indices) if (shares[i] > 0f && (at < 0 || shares[i] <= shares[at])) at = i
        return at
    }

    private fun ribbed(program: LookProgram, pass: LookPass): Mesh {
        val mesh = meshes[0] ?: ribs()
        for (i in 0 until 2) LookChip.select(textures[places[mesh.slots[i]].texture], i)
        var share = 0.0
        for (i in places.indices) if (i != menu) share += pass.shares[i]
        GLES30.glUniform1f(program.share, share.toFloat())
        GLES30.glUniform1f(program.lift, LIFT * pass.shares[places.lastIndex])
        GLES30.glUniform1f(program.across, 1f)
        places(program, mesh, 2)
        return mesh
    }

    private fun places(program: LookProgram, mesh: Mesh, count: Int) {
        GLES30.glUniform4fv(program.pictures, count, mesh.pictures, 0)
        GLES30.glUniform4fv(program.toPatterns, count, mesh.toPatterns, 0)
    }

    private fun ribs(): Mesh {
        val whole = places.indexOfFirst { it.spot.picture.pieces.size == 1 }
        val (points, triangles) = wholeScreen(columnFrom, places[menu].spot.picture)
        chip.corners(corners[0], points)
        return mesh(0, triangles, 0, intArrayOf(menu, whole)) { GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0) }
    }

    private fun mesh(set: Int): Mesh {
        val used = places.indices.filter { set and (1 shl it) != 0 }
        val slots = IntArray(LookShares.MOST) { used.getOrElse(it) { used[0] } }
        return mesh(set, net.triangles(used.map(places::get)), used.size, slots) {
            slots.forEachIndexed { i, place ->
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, corners[place])
                GLES30.glEnableVertexAttribArray(i)
                GLES30.glVertexAttribPointer(i, 4, GLES30.GL_FLOAT, false, 0, 0)
            }
        }
    }

    private inline fun mesh(set: Int, triangles: ShortArray, used: Int, slots: IntArray, bind: () -> Unit): Mesh {
        val names = IntArray(2)
        GLES30.glGenVertexArrays(1, names, 0)
        GLES30.glGenBuffers(1, names, 1)
        GLES30.glBindVertexArray(names[0])
        if (isRibbed) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, corners[0])
            GLES30.glEnableVertexAttribArray(0)
        }
        bind()
        chip.triangles(names[1], triangles)
        GLES30.glBindVertexArray(0)
        val pictures = FloatArray(slots.size * 4)
        val toPatterns = FloatArray(slots.size * 4)
        for (i in slots.indices) places[slots[i]].put(i, pictures, toPatterns)
        return Mesh(names[0], names[1], triangles.size, used, slots, pictures, toPatterns).also { meshes[set] = it }
    }

    fun release() {
        GLES30.glDeleteTextures(textures.size, textures, 0)
        GLES30.glDeleteBuffers(corners.size, corners, 0)
        for (mesh in meshes) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(mesh?.list ?: continue), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(mesh.triangles), 0)
        }
    }

    private companion object {
        /** So much higher stands the light behind the glass at the top of the screen when it is large. */
        const val LIFT = 260f
    }
}
