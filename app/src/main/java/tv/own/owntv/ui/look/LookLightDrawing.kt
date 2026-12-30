package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import kotlin.math.ceil
import kotlin.math.floor
import tv.own.owntv.R

/** A pattern in one of the themes. Its shapes are the same in every color. */
internal data class LookCut(val pattern: LookPattern, val isLight: Boolean)

internal val LookStyle.cut: LookCut get() = LookCut(choice.pattern, tokens.isLight)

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
            chip.noise(noise[0], NOISE, it)
        }
        // Now and not in the first picture: the driver only makes a program when it is needed.
        shapes[style.cut]?.let { shape -> for (hasFront in listOf(false, true)) shape.program(hasFront).use() }
        flat.use()
        chip.check("light")
    }

    /** Lets go of everything that is not in [styles]. */
    fun keep(styles: Collection<LookStyle>) {
        val cuts = styles.map { it.cut }.toSet()
        (colors.keys - styles.toSet()).forEach { colors.remove(it)?.release() }
        (shapes.keys - cuts).forEach { shapes.remove(it)?.release() }
    }

    fun draw(passes: List<LookPass>, tempo: LookTempo, side: Float, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        if (passes.size > 1 || !passes[0].isWhole) {
            GLES30.glClearStencil(0)
            GLES30.glClear(GLES30.GL_STENCIL_BUFFER_BIT)
        }
        passes.forEachIndexed { i, pass ->
            val on = Canvas(pass, tempo, side, width, height)
            if (i == 0) bottom(on) else over(on, i)
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }

    /** One look in one picture, and the parts of the screen that have a panel of their own. */
    private class Canvas(val pass: LookPass, val tempo: LookTempo, val side: Float, val width: Int, val height: Int) {
        class Part(val left: Float, val right: Float, val column: Float, val panel: Float)

        val parts: List<Part>
        private val scale = width.toFloat() / SCREEN_WIDTH

        init {
            val style = pass.style
            val hasPanel = pass.panel > 0f
            val from = style?.columnFrom?.toFloat() ?: 0f
            val to = pass.panelTo.toFloat()
            val cuts = buildList {
                add(0f)
                if (hasPanel) add(pass.panelFrom)
                if (hasPanel || pass.column > 0f) {
                    add(from)
                    add(to)
                }
                add(SCREEN_WIDTH.toFloat())
            }.distinct().sorted()
            parts = cuts.zipWithNext { left, right ->
                Part(left, right, if (left >= from && right <= to) pass.column else 0f, if (hasPanel && left >= pass.panelFrom && right <= to) pass.panel else 0f)
            }
        }

        /** Only [part] can be drawn on, and with [inFront] only what is in the circle of the front. False when that is nothing. */
        fun open(part: Part, inFront: Boolean): Boolean {
            var left = part.left
            var right = part.right
            var top = 0f
            var bottom = SCREEN_HEIGHT.toFloat()
            if (inFront) {
                val (x, y, radius) = pass.fronts
                val reach = radius + pass.crests[1]
                left = maxOf(left, x - reach)
                right = minOf(right, x + reach)
                top = maxOf(top, y - reach)
                bottom = minOf(bottom, y + reach)
            }
            if (left >= right || top >= bottom) return false
            // The edges of a panel lie on whole pixels, as those the interface draws.
            val from = if (left > part.left) floor(left * scale).toInt() else (left * scale).toInt()
            val to = if (right < part.right) ceil(right * scale).toInt() else (right * scale).toInt()
            val low = floor((SCREEN_HEIGHT - bottom) * scale).toInt()
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(if (side > 0) from else width - to, low, to - from, ceil((SCREEN_HEIGHT - top) * scale).toInt() - low)
            return to > from
        }
    }

    private fun bottom(on: Canvas) {
        val pass = on.pass
        val paint = pass.style?.let(colors::get)
        for (part in on.parts) {
            if (!on.open(part, inFront = false)) continue
            clear(between(between(pass.page, paint?.columnPage ?: pass.page, part.column), pass.panelColor, part.panel))
            // Under a whole panel nothing can be seen.
            if (paint != null && part.panel < 1f) pattern(on, part, hasFront = pass.coats.isNotEmpty() || pass.open > 0f && pass.style.choice.pattern == LookPattern.RIBBED || part.panel > 0f)
        }
    }

    private fun over(on: Canvas, at: Int) {
        val pass = on.pass
        if (pass.fronts[2] + pass.crests[1] <= 0f || pass.much <= 0f) return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_STENCIL_TEST)
        GLES30.glStencilFunc(GLES30.GL_NOTEQUAL, at, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_REPLACE)
        for (part in on.parts) if (part.panel < 1f && on.open(part, inFront = true)) pattern(on, part, hasFront = true)
        flat.use()
        GLES30.glUniform1f(flat["side"], on.side)
        front(flat, on)
        for (part in on.parts) {
            if (!on.open(part, inFront = true)) continue
            val page = between(pass.page, pass.style?.let(colors::get)?.columnPage ?: pass.page, part.column)
            GLES30.glUniform3f(flat["page"], red(page), green(page), blue(page))
            panel(flat, pass, part)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
    }

    private fun pattern(on: Canvas, part: Canvas.Part, hasFront: Boolean) {
        val pass = on.pass
        val style = pass.style ?: return
        val shape = shapes[style.cut] ?: return
        val paint = colors[style] ?: return
        val program = shape.program(hasFront)
        program.use()
        (listOf(style) + pass.coats).forEachIndexed { i, look ->
            LookChip.select(colors[look]?.texture ?: paint.texture, COLORS + i)
            GLES30.glUniform1i(program[if (i == 0) "colors" else "colors$i"], COLORS + i)
        }
        if (shape.isGlow) {
            LookChip.select(noise[0], NOISE)
            GLES30.glUniform1i(program["noise"], NOISE)
        }
        chip.waves(program, LookFrame(style, on.tempo, on.side, on.width, on.height))
        val (times, plus) = LookChip.rows(paint.tables, shape.isGlow, 0)
        val (columnTimes, columnPlus) = LookChip.rows(paint.tables, shape.isGlow, paint.tables - 1)
        GLES30.glUniform4f(program["rows"], times, plus, columnTimes, columnPlus)
        GLES30.glUniform1f(program["column"], part.column)
        if (hasFront) front(program, on)
        panel(program, pass, part)
        shape.draw(program, pass)
    }

    private fun front(program: LookProgram, on: Canvas) {
        val pass = on.pass
        val count = pass.coats.size + 1
        // What is at the back is everywhere already.
        val isWhole = pass.isWhole
        GLES30.glUniform4fv(program["fronts"], count, if (isWhole) pass.fronts.copyOf().also { it[2] = EVERYWHERE; it[3] = 1f } else pass.fronts, 0)
        GLES30.glUniform2fv(program["crests"], count, if (isWhole) pass.crests.copyOf().also { it[0] = 0f; it[1] = 0f } else pass.crests, 0)
        GLES30.glUniform1i(program["coats"], pass.coats.size)
        GLES30.glUniform1f(program["much"], pass.much)
        GLES30.glUniform4f(program["dawn"], red(pass.edge), green(pass.edge), blue(pass.edge), if (pass.edge == 0) 0f else 1f)
    }

    private fun panel(program: LookProgram, pass: LookPass, part: Canvas.Part) =
        GLES30.glUniform4f(program["panel"], red(pass.panelColor), green(pass.panelColor), blue(pass.panelColor), part.panel)

    private fun clear(argb: Int) {
        GLES30.glClearColor(red(argb), green(argb), blue(argb), 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    /** How long [passes] take on a surface of this size, in ms: the best of a few, because a chip has to get going. */
    fun time(passes: List<LookPass>, tempo: LookTempo, width: Int, height: Int): Float = unseen(width, height) {
        GLES30.glFinish()
        (0 until TIMES).minOf {
            val start = System.nanoTime()
            draw(passes, tempo, 1f, width, height)
            GLES30.glFinish()
            (System.nanoTime() - start) / 1_000_000f
        }
    }

    /** Draws all of [pictures] small and where nobody sees it. */
    fun rehearse(pictures: List<List<LookPass>>, tempo: LookTempo) = unseen(SMALL_WIDTH, SMALL_HEIGHT) {
        pictures.forEach { draw(it, tempo, 1f, SMALL_WIDTH, SMALL_HEIGHT) }
        GLES30.glFinish()
    }

    private inline fun <T> unseen(width: Int, height: Int, work: () -> T): T {
        val frame = IntArray(1)
        val parts = IntArray(2)
        GLES30.glGenFramebuffers(1, frame, 0)
        GLES30.glGenRenderbuffers(2, parts, 0)
        try {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0])
            for ((i, part) in listOf(GLES30.GL_RGBA8 to GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH24_STENCIL8 to GLES30.GL_DEPTH_STENCIL_ATTACHMENT).withIndex()) {
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, parts[i])
                GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, part.first, width, height)
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, part.second, GLES30.GL_RENDERBUFFER, parts[i])
            }
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) throw LookGraphicsException("frame", 0)
            return work()
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, frame, 0)
            GLES30.glDeleteRenderbuffers(2, parts, 0)
            chip.check("time")
        }
    }

    private companion object {
        /** The patterns have the first four units. */
        const val COLORS = LookShares.MOST
        const val NOISE = COLORS + 1 + LookLight.MOST_COATS
        const val EVERYWHERE = 1e5f
        const val TIMES = 4
        const val SMALL_WIDTH = 192
        const val SMALL_HEIGHT = 108

        fun red(argb: Int) = (argb shr 16 and 255) / 255f
        fun green(argb: Int) = (argb shr 8 and 255) / 255f
        fun blue(argb: Int) = (argb and 255) / 255f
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
    private class Mesh(val list: Int, val triangles: Int, val count: Int, val used: Int, val slots: IntArray)

    private val meshes = HashMap<Int, Mesh>()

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

    fun program(hasFront: Boolean) = when {
        isRibbed -> chip.program(R.raw.look_glide_ribs, R.raw.look_glide_ribbed, hasFront)
        else -> chip.program(R.raw.look_glide, if (isGlow) R.raw.look_glide_glow else R.raw.look_glide_silk, hasFront)
    }

    fun draw(program: LookProgram, pass: LookPass) {
        GLES30.glUniform4f(program["area"], 0f, 0f, SCREEN_WIDTH.toFloat(), SCREEN_HEIGHT.toFloat())
        GLES30.glUniform1f(program["page"], page)
        val mesh = if (isRibbed) ribbed(program, pass) else glides(program, pass)
        GLES30.glBindVertexArray(mesh.list)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.count, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun glides(program: LookProgram, pass: LookPass): Mesh {
        // The shader has room for four. A fifth is only there for whoever turned back three times: the smallest goes.
        val used = places.indices.filter { pass.shares[it] > 0f }.sortedByDescending { pass.shares[it] }.take(LookShares.MOST).sorted()
        val mesh = meshes.getOrPut(used.sumOf { 1 shl it }) { mesh(used) }
        val all = used.sumOf { pass.shares[it].toDouble() }.toFloat()
        mesh.slots.forEachIndexed { i, at ->
            LookChip.select(textures[places[at].texture], i)
            GLES30.glUniform1i(program["pattern$i"], i)
        }
        fun share(i: Int) = if (i < mesh.used) pass.shares[mesh.slots[i]] / all else 0f
        GLES30.glUniform4f(program["shares"], share(0), share(1), share(2), share(3))
        places(program, mesh.slots.map(places::get))
        // Silk hangs in from the side of the screen, but not when it is large: then it lies across it, as the glow does.
        if (isGlow || pass.open > 0f) GLES30.glUniform2f(program["edge"], -9000f, -8000f) else GLES30.glUniform2f(program["edge"], 750f, 1450f)
        return mesh
    }

    private fun ribbed(program: LookProgram, pass: LookPass): Mesh {
        // The place with ribs in the menu and in the corner; the other ones have them everywhere.
        val menu = places.indexOfFirst { it.spot.picture.pieces.size > 1 }
        val whole = places.indexOfFirst { it.spot.picture.pieces.size == 1 }
        for ((i, at) in listOf(menu, whole).withIndex()) {
            LookChip.select(textures[places[at].texture], i)
            GLES30.glUniform1i(program["pattern$i"], i)
        }
        GLES30.glUniform1f(program["share"], places.indices.filter { it != menu }.sumOf { pass.shares[it].toDouble() }.toFloat())
        GLES30.glUniform1f(program["lift"], LIFT * pass.shares[places.lastIndex])
        GLES30.glUniform1f(program["across"], 1f)
        places(program, listOf(places[menu], places[whole]))
        return meshes.getOrPut(0) {
            val (points, triangles) = wholeScreen(columnFrom, places[menu].spot.picture)
            chip.corners(corners[0], points)
            mesh(triangles, 0, IntArray(0)) { GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0) }
        }
    }

    private fun places(program: LookProgram, of: List<LookPlace>) {
        val pictures = of.flatMap { it.spot.run { listOf(picture.left, top, picture.width, picture.height) } }.map { it.toFloat() }.toFloatArray()
        GLES30.glUniform4fv(program["pictures"], of.size, pictures, 0)
        GLES30.glUniform4fv(program["toPatterns"], of.size, of.flatMap { it.toPattern.asList() }.toFloatArray(), 0)
    }

    private fun mesh(used: List<Int>): Mesh {
        val slots = IntArray(LookShares.MOST) { used.getOrElse(it) { used[0] } }
        return mesh(net.triangles(used.map(places::get)), used.size, slots) {
            slots.forEachIndexed { i, place ->
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, corners[place])
                GLES30.glEnableVertexAttribArray(i)
                GLES30.glVertexAttribPointer(i, 4, GLES30.GL_FLOAT, false, 0, 0)
            }
        }
    }

    private inline fun mesh(triangles: ShortArray, used: Int, slots: IntArray, bind: () -> Unit): Mesh {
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
        return Mesh(names[0], names[1], triangles.size, used, slots)
    }

    fun release() {
        GLES30.glDeleteTextures(textures.size, textures, 0)
        GLES30.glDeleteBuffers(corners.size, corners, 0)
        for (mesh in meshes.values) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(mesh.list), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(mesh.triangles), 0)
        }
    }

    private companion object {
        /** So much higher stands the light behind the glass at the top of the screen when it is large. */
        const val LIFT = 260f
    }
}
