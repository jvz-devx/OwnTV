package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.Choreographer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import tv.own.owntv.R

/**
 * Draws a live background ([LookLive]) on a surface behind the interface, on a thread of its own. The interface never
 * waits for it. Static textures and programs outlive the surface so returning from video or another screen opens
 * quickly; offscreen targets are released when the surface detaches or under memory pressure.
 *
 * After a failure the still picture stays. All public functions are for the main thread.
 */
internal class LookRenderer(
    context: Context,
    private val preferences: LookPreferences,
    private val onShown: (LookShow) -> Unit,
    private val onGlided: (LookSpot) -> Unit,
    onFailed: () -> Unit,
    private val onLiveStopped: () -> Unit = {},
) : LookThread("look", hasMask = false, onFailed) {
    private val app = context.applicationContext

    /** How long one picture of the movement takes until the graphics chip has it done, in ms; 0 when it is not known. */
    @Volatile
    var pictureMs = 0f
        private set

    /** The live pattern that is warm and ready on the chip, or null until warm-up finishes (or if STILL). */
    @Volatile
    private var liveReadyPattern: LookPattern? = null

    /** Bumped on pattern switches or cancellations so queued warm-up steps skip immediately without draining. */
    private val warmGen = AtomicInteger(0)

    @Volatile
    private var wantedPattern: LookPattern? = null

    fun isLiveReady(pattern: LookPattern): Boolean = liveReadyPattern == pattern

    // From here on only used by the thread.
    private val chip by lazy { LookChip(app) }
    private var show: LookShow? = null
    private var spot: LookSpot? = null
    private var style: LookStyle? = null
    private var isRtl = false
    private var isShown = false
    private var go = false

    private var live: LookLive? = null
    private var comingLive: LookLive? = null
    private var comingGen = 0
    private var comingLiveDone: ((Boolean) -> Unit)? = null
    private var livePage: LookPage? = null
    private var liveHasColumn = false
    private var liveWasChanging = false
    private var lastLiveNanos = 0L

    private val nextLive = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            val active = live
            if (!isShown || active == null) return
            // By time and not by turns: a picture that takes longer than one frame has skipped that one already.
            if (shouldSkipHalfRate(active.wantsHalfRate, active.isChanging, active.restIntervalMs, nanos - lastLiveNanos)) {
                screen.postFrameCallback(this)
                return
            }
            guarded { stepLive(nanos) }
        }
    }

    /**
     * Warms up a live background ([LookPattern.usesLive]) in small posted pieces on this thread so nothing blocks
     * the main thread or prevents surface detach. Until [onReady] fires true, the app uses today's still change.
     */
    fun warmLive(
        style: LookStyle,
        page: LookPage,
        hasColumn: Boolean,
        isSmall: Boolean,
        onReady: (Boolean) -> Unit,
    ) {
        val pattern = style.choice.pattern
        if (liveReadyPattern != pattern) liveReadyPattern = null
        val gen = if (wantedPattern == pattern) {
            warmGen.get()
        } else {
            wantedPattern = pattern
            warmGen.incrementAndGet()
        }
        post {
            if (warmGen.get() != gen) {
                main.post { onReady(false) }
                return@post
            }
            egl.open()
            liveHasColumn = hasColumn
            livePage = page
            val current = live
            if (current != null && current.pattern == pattern && current.isWarm && current.level != LookLevel.STILL) {
                current.updateStyle(style)
                liveReadyPattern = pattern
                main.post { onReady(true) }
                return@post
            }
            val warming = comingLive
            if (warming != null && warming.pattern == pattern && comingGen == gen) {
                warming.updateStyle(style)
                comingLiveDone?.let { oldDone -> main.post { oldDone(false) } }
                comingLiveDone = onReady
                return@post
            }
            comingLive?.release()
            comingLive = null
            comingGen = 0
            comingLiveDone?.let { oldDone -> main.post { oldDone(false) } }
            comingLiveDone = null
            live?.release()
            live = null
            val created = createLive(style, page, hasColumn)
            if (created == null) {
                main.post { onReady(false) }
                return@post
            }
            comingLive = created
            comingGen = gen
            comingLiveDone = onReady
            val steps = created.warmSteps
            for (step in 0 until steps) {
                post {
                    if (comingLive !== created || warmGen.get() != gen) return@post
                    try {
                        created.warmStep(step)
                    } catch (e: Exception) {
                        refuseLive(created, e)
                    } catch (e: OutOfMemoryError) {
                        refuseLive(created, e)
                    }
                }
            }
            post {
                if (comingLive !== created || warmGen.get() != gen) return@post
                try {
                    val ok = created.finishWarm(preferences, isSmall)
                    val done = comingLiveDone
                    comingLive = null
                    comingGen = 0
                    comingLiveDone = null
                    if (ok) {
                        live = created
                        liveReadyPattern = pattern
                        done?.let { main.post { it(true) } }
                    } else {
                        created.release()
                        liveReadyPattern = null
                        done?.let { main.post { it(false) } }
                    }
                } catch (e: Exception) {
                    refuseLive(created, e)
                } catch (e: OutOfMemoryError) {
                    refuseLive(created, e)
                }
            }
        }
    }

    /** Aborts an in-flight warm-up for [pattern] (or any pattern if null) so queued steps skip immediately. */
    fun cancelWarm(pattern: LookPattern? = null) {
        if (pattern != null && wantedPattern != pattern) return
        wantedPattern = null
        val gen = warmGen.incrementAndGet()
        post {
            if (warmGen.get() != gen) return@post
            val warming = comingLive ?: return@post
            if (pattern != null && warming.pattern != pattern) return@post
            comingLive = null
            comingGen = 0
            val done = comingLiveDone
            comingLiveDone = null
            warming.release()
            done?.let { main.post { it(false) } }
        }
    }

    private fun createLive(style: LookStyle, page: LookPage, hasColumn: Boolean): LookLive? = when (style.choice.pattern) {
        LookPattern.GLOW -> GlowLive(app, chip, preferences, style, page.screen, hasColumn)
        LookPattern.FLOW -> FlowLive(app, chip, preferences, style)
        LookPattern.RINGS -> RingsLive(app, chip, preferences, style)
        LookPattern.SILK -> SilkLive(app, chip, preferences, style)
        LookPattern.RIBBED -> RibbedLive(app, chip, preferences, style)
        LookPattern.NONE -> null
    }

    private fun refuseLive(created: LookLive, e: Throwable) {
        Log.w(LOOK_TAG, "live look unavailable", e)
        val done = if (comingLive === created) {
            comingLive = null
            comingGen = 0
            comingLiveDone.also { comingLiveDone = null }
        } else {
            null
        }
        created.release()
        chip.forgetErrors()
        liveReadyPattern = null
        done?.let { main.post { it(false) } }
    }

    /** Starts an interruptible directional transition on the active live background. */
    fun liveGo(style: LookStyle, spot: LookSpot, from: LookPage?, to: LookPage, hasColumn: Boolean) = post {
        val active = live ?: run {
            main.post { onGlided(spot) }
            return@post
        }
        if (active.pattern != style.choice.pattern) {
            main.post { onGlided(spot) }
            return@post
        }
        this.style = style
        this.spot = spot
        liveHasColumn = hasColumn
        active.updateStyle(style)
        val prev = from ?: livePage
        val changed = prev == null || prev.id != to.id || prev.screen != to.screen
        livePage = to
        if (changed) {
            active.go(prev, to, hasColumn)
            liveWasChanging = true
        } else {
            active.setColumn(hasColumn)
            if (!active.isChanging) main.post { onGlided(spot) }
        }
        if (isShown) startLiveLoop()
    }

    /** Updates whether the active screen has a column beside the menu. */
    fun liveColumn(hasColumn: Boolean) = post {
        liveHasColumn = hasColumn
        val active = live ?: return@post
        active.setColumn(hasColumn)
        if (isShown && active.isChanging) {
            startLiveLoop()
        }
    }

    /** Applies or clears film/show hue tint on the active live background. */
    fun liveTint(hue: LookHue?) = post {
        val active = live ?: return@post
        active.setTint(hue)
        if (isShown) {
            startLiveLoop()
        }
    }

    /** Releases offscreen targets when nothing is currently shown on the surface. */
    fun trim() = post {
        if (show == null) live?.releaseTargets()
    }

    /**
     * Shows [show] on the surface and notifies [onShown] once the first frame is presented.
     * With [goesOn] the surface is already showing the same live look and only its style is updated.
     */
    fun show(show: LookShow, isRtl: Boolean, goesOn: Boolean) {
        onSurface {
            egl.open()
            this.isRtl = isRtl
            this.style = show.claim.style
            live?.takeIf { it.pattern == show.claim.style.choice.pattern }?.updateStyle(show.claim.style)
            if (goesOn && isShown) return@onSurface
            this.show = show
            this.spot = show.claim.fit.spot
            this.livePage = show.claim.page
            begin()
        }
    }

    /** Whether it moves by itself at rest; active transitions always run to completion. */
    fun move(go: Boolean) = post {
        if (this.go == go) return@post
        this.go = go
        if (isShown && (go || live?.isChanging == true)) startLiveLoop()
        else if (!go && live?.isChanging == false) screen.removeFrameCallback(nextLive)
    }

    override fun begin() {
        val show = show ?: return
        val pattern = show.claim.style.choice.pattern
        isShown = false
        if (!egl.hasSurface || width != SCREEN_WIDTH || height != SCREEN_HEIGHT) return
        rest()
        go = false
        pictureMs = 0f
        val active = live?.takeIf { it.pattern == pattern && it.isWarm && it.level != LookLevel.STILL } ?: return
        active.updateStyle(show.claim.style)
        lastDirection = 0L
        active.lean.clear()
        active.stand(show.claim.page, liveHasColumn)
        first { present { active.draw(0f, width, height, isRtl, moving = false) } }
        LookChip.check("first")
        isShown = true
        lastLiveNanos = System.nanoTime()
        handler.postDelayed({ if (!isEnded && isShown && this.show === show) main.post { onShown(show) } }, SHOWN_MS)
    }

    private fun startLiveLoop() {
        screen.removeFrameCallback(nextLive)
        if (!isShown || live == null) return
        // A new destination can interrupt an active glide. Keep the previous frame time in that
        // case so a second key does not restart the half-rate clock before it can draw a frame.
        val now = System.nanoTime()
        if (now - lastLiveNanos > 50_000_000L) lastLiveNanos = now
        screen.postFrameCallback(nextLive)
    }

    // One slot across threads. Repeats extend the same lean without posting work or waking a still surface.
    @Volatile private var lastDirection = 0L

    fun direction(code: Int, timeMs: Long) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> lastDirection = (timeMs shl 8) or code.toLong()
        }
    }

    private fun stepLive(nanos: Long) {
        val active = live ?: return
        if (!isShown) return
        val dtSec = if (lastLiveNanos == 0L) 1f / 60f else ((nanos - lastLiveNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastLiveNanos = nanos
        val wasChanging = liveWasChanging || active.isChanging
        val input = lastDirection
        val held = go && !wasChanging && input != 0L && SystemClock.uptimeMillis() - (input ushr 8) < 160L
        active.lean.step(if (held) input.toInt() and 255 else 0, isRtl, dtSec)
        val ms = present { active.draw(dtSec, width, height, isRtl, go) }
        if (!ms.isNaN()) {
            if (wasChanging) active.tookFrame(ms)
            else pictureMs = if (pictureMs == 0f) ms else pictureMs + (ms - pictureMs) * 0.1f
        }
        val stillChanging = active.isChanging
        liveWasChanging = stillChanging
        if (wasChanging && !stillChanging) {
            LookChip.check("live")
            spot?.let { main.post { onGlided(it) } }
            if (active.endChange(preferences) && active.level == LookLevel.STILL) {
                liveReadyPattern = null
                rest()
                main.post(onLiveStopped)
                return
            }
        }
        if (stillChanging) {
            screen.postFrameCallback(nextLive)
        } else if (go) {
            val delayMs = nextRestDelayMs(active.restIntervalMs, System.nanoTime() - lastLiveNanos)
            if (delayMs > 0L) screen.postFrameCallbackDelayed(nextLive, delayMs)
            else screen.postFrameCallback(nextLive)
        }
    }

    override fun left() {
        show = null
        live?.releaseTargets()
    }

    override fun rest() {
        screen.removeFrameCallback(nextLive)
        liveWasChanging = false
        isShown = false
    }

    override fun closed() {
        wantedPattern = null
        comingLive?.release()
        comingLive = null
        comingGen = 0
        comingLiveDone?.let { oldDone -> main.post { oldDone(false) } }
        comingLiveDone = null
        live?.release()
        live = null
        liveReadyPattern = null
    }
}

internal const val SCREEN_WIDTH = 1920
internal const val SCREEN_HEIGHT = 1080

/** At half as many pictures the next one comes when this much time went by: one and a half frame of a 60 Hz TV. */
internal const val HALF_RATE_NS = 25_000_000L
private const val HALF_RATE_MS = HALF_RATE_NS / 1_000_000L

/** True when a half-rate live background woke up too soon (< 25 ms since the last frame) and must skip this vsync. */
internal fun shouldSkipHalfRate(
    wantsHalfRate: Boolean,
    isChanging: Boolean,
    restIntervalMs: Long,
    elapsedNs: Long,
): Boolean = wantsHalfRate && (isChanging || restIntervalMs <= HALF_RATE_MS) && elapsedNs < HALF_RATE_NS

/**
 * Remaining delay after a rest frame finished so the next callback aims for [restIntervalMs] after frame start
 * rather than stacking on top of GPU draw time (which would miss vsync 2 and double-skip to 20 Hz on a 17 ms frame).
 */
internal fun nextRestDelayMs(restIntervalMs: Long, elapsedNs: Long): Long {
    if (restIntervalMs <= 0L) return 0L
    val elapsedMs = (elapsedNs / 1_000_000L).coerceAtLeast(0L)
    return (restIntervalMs - elapsedMs).coerceAtLeast(0L)
}

/** What the pictures on one introduction surface have in common: in which look, how far the waves are, and on what. */
internal class LookFrame(val style: LookStyle, val tempo: LookTempo, val side: Float, val width: Int, val height: Int) {
    val pattern = style.choice.pattern
    val skip = if (pattern == LookPattern.GLOW) (SCREEN_WIDTH / width - 1) / 2f else 0f

    /** Three numbers per wave, and two. What a wave is stays the same, where it is does not. */
    val waveValues = FloatArray(LookChip.WAVES * 3)
    val reachValues = FloatArray(LookChip.WAVES * 2)
    private val waves = pattern.waves

    init {
        for (i in waves.indices) {
            waveValues[i * 3] = angle(waves[i].across, SCREEN_WIDTH)
            waveValues[i * 3 + 1] = angle(waves[i].down, SCREEN_HEIGHT)
        }
    }

    /** The waves where they are at this moment. */
    fun step() {
        for (i in waves.indices) {
            waveValues[i * 3 + 2] = tempo.angle(waves[i])
            reachValues[i * 2] = waves[i].reachX * tempo.share
            reachValues[i * 2 + 1] = waves[i].reachY * tempo.share
        }
    }
}

/** So many waves on the whole screen, as an angle per pixel. */
private fun angle(waves: Float, pixels: Int) = (waves * 2 * PI / pixels).toFloat()

private val GLEAM_ACROSS = angle(GLEAM.across, SCREEN_WIDTH)
private val GLEAM_DOWN = angle(GLEAM.down, SCREEN_HEIGHT)

/** Low-level OpenGL helpers shared by the live renderers (device id, error checks) and [LookLightDrawing]. */
internal class LookChip(private val context: Context) {
    private val programs = HashMap<List<Any>, LookProgram>()

    /** [hasFront]: one for a look that comes in or goes, see look_front.frag. */
    fun program(vertex: Int, fragment: Int, hasFront: Boolean = false) =
        programs.getOrPut(listOf(vertex, fragment, hasFront)) { LookProgram(context, vertex, fragment, hasFront) }

    fun waves(program: LookProgram, frame: LookFrame) {
        frame.step()
        GLES30.glUniform3fv(program.waves, WAVES, frame.waveValues, 0)
        GLES30.glUniform2fv(program.reaches, WAVES, frame.reachValues, 0)
        GLES30.glUniform4f(program.gleam, GLEAM_ACROSS, GLEAM_DOWN, frame.tempo.angle(GLEAM), DIM * frame.tempo.share)
    }

    /** What a program has to know of [frame] once. */
    fun surface(program: LookProgram, frame: LookFrame) {
        GLES30.glUniform1f(program.skip, frame.skip)
        GLES30.glUniform1f(program.side, frame.side)
        dither(program, frame.width, frame.height)
    }

    /**
     * The dither goes on by so much per pixel of the surface. The vertex shader works it out for the corners and the chip
     * draws the line between them, so that part of it costs a pixel nothing: see README.md in tools/look.
     */
    fun dither(program: LookProgram, width: Int, height: Int) =
        GLES30.glUniform2f(program.dither, width * 0.06711056f, height * 0.00583715f)

    // Allocated lazily so live renderers (which have their own upload buffers) pay zero bytes for this.
    private val strip by lazy { ByteBuffer.allocateDirect(STRIP).order(ByteOrder.nativeOrder()) }
    private val ints by lazy { strip.asIntBuffer() }
    private val floats by lazy { strip.asFloatBuffer() }
    private val shorts by lazy { strip.asShortBuffer() }

    /** Room for [height] rows of three numbers of ten bits, in the texture that is selected. */
    fun tenBits(width: Int, height: Int) = GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, width, height)

    /** Puts [values] in that room. */
    fun fill(values: IntArray, width: Int, height: Int) {
        val most = STRIP / 4 / width
        var row = 0
        while (row < height) {
            val rows = minOf(most, height - row)
            ints.clear()
            ints.put(values, row * width, rows * width)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, row, width, rows, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, strip)
            row += rows
        }
    }

    fun noise(texture: Int, unit: Int, values: ByteArray) {
        select(texture, unit, GLES30.GL_NEAREST, GLES30.GL_REPEAT)
        strip.clear()
        strip.put(values)
        strip.clear()
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RG8, 256, 256)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 256, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, strip)
    }

    fun corners(buffer: Int, values: FloatArray) {
        floats.clear()
        floats.put(values)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffer)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, values.size * 4, strip, GLES30.GL_STATIC_DRAW)
    }

    fun triangles(buffer: Int, values: ShortArray) {
        shorts.clear()
        shorts.put(values)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffer)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, values.size * 2, strip, GLES30.GL_STATIC_DRAW)
    }

    /** The chip, OS build/app version stamp, and size: any update re-measures both GL and GL-free keys. */
    fun deviceOf(width: Int, height: Int) = "${GLES30.glGetString(GLES30.GL_RENDERER)} ${lookStampProvider()} ${width}x$height"

    /** How long [draw] takes on a surface of this size, in ms: the best of a few, because a chip has to get going. */
    inline fun time(width: Int, height: Int, times: Int, hasMask: Boolean = false, draw: () -> Unit): Float = unseen(width, height, hasMask) {
        GLES30.glFinish()
        var best = Float.MAX_VALUE
        repeat(times) {
            val start = System.nanoTime()
            draw()
            GLES30.glFinish()
            best = minOf(best, (System.nanoTime() - start) / 1_000_000f)
        }
        best
    }

    /** Does [work] where nobody sees what it draws. */
    inline fun <T> unseen(width: Int, height: Int, hasMask: Boolean, work: () -> T): T {
        val frame = IntArray(1)
        val parts = IntArray(2)
        GLES30.glGenFramebuffers(1, frame, 0)
        GLES30.glGenRenderbuffers(2, parts, 0)
        try {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0])
            for (i in 0..if (hasMask) 1 else 0) {
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, parts[i])
                GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, if (i == 0) GLES30.GL_RGBA8 else GLES30.GL_DEPTH24_STENCIL8, width, height)
                val part = if (i == 0) GLES30.GL_COLOR_ATTACHMENT0 else GLES30.GL_DEPTH_STENCIL_ATTACHMENT
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, part, GLES30.GL_RENDERBUFFER, parts[i])
            }
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) throw LookGraphicsException("frame", 0)
            return work()
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, frame, 0)
            GLES30.glDeleteRenderbuffers(2, parts, 0)
            check("time")
        }
    }

    fun forgetErrors() {
        repeat(8) { if (GLES30.glGetError() == GLES30.GL_NO_ERROR) return }
    }

    companion object {
        const val WAVES = 3

        // Every texture has a place of its own. The patterns have the first four.
        const val COLORS = LookShares.MOST
        const val NOISE = COLORS + 1 + LookLight.MOST_COATS

        /** What has gone wrong since the last time. */
        fun check(what: String) {
            val error = GLES30.glGetError()
            if (error != GLES30.GL_NO_ERROR) throw LookGraphicsException(what, error)
        }

        /** So many bytes go to the graphics chip at a time. The longest row of a pattern is 16 KB. */
        const val STRIP = 256 * 1024

        fun select(texture: Int, unit: Int) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        }

        fun select(texture: Int, unit: Int, filter: Int, edge: Int) {
            select(texture, unit)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, edge)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, edge)
        }

        // In a table of 256 or 512 rows the first color is in the middle of the first row: a place times the one, plus the other.
        fun timesOf(tables: Int, isGlow: Boolean) = (if (isGlow) 255f else 255.75f) / (256 * tables)
        fun plusOf(tables: Int, table: Int) = (0.5f + 256 * table) / (256 * tables)
    }
}

/** Shader program helper used by [LookLightDrawing] for the introduction. */
internal class LookProgram(context: Context, vertex: Int, fragment: Int, hasFront: Boolean) {
    private val id = GLES30.glCreateProgram()

    init {
        fun textOf(file: Int) = context.resources.openRawResource(file).use { it.readBytes().decodeToString() }
        for ((type, file) in listOf(GLES30.GL_VERTEX_SHADER to vertex, GLES30.GL_FRAGMENT_SHADER to fragment)) {
            val shader = GLES30.glCreateShader(type)
            val text = textOf(file)
            // The first line has to stay the first.
            val front = if (!hasFront) "" else if (type == GLES30.GL_VERTEX_SHADER) "#define FRONT\n" else textOf(R.raw.look_front)
            GLES30.glShaderSource(shader, text.replaceFirst("\n", "\n$front"))
            GLES30.glCompileShader(shader)
            GLES30.glAttachShader(id, shader)
            // It goes when the program goes.
            GLES30.glDeleteShader(shader)
        }
        GLES30.glLinkProgram(id)
        val linked = IntArray(1).also { GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, it, 0) }
        if (linked[0] == 0) {
            val why = GLES30.glGetProgramInfoLog(id)
            GLES30.glDeleteProgram(id)
            throw LookGraphicsException("program $why", 0)
        }
    }

    // Where every number goes, asked once. A program that does not have it ignores what it gets.
    val side = at("side")
    val skip = at("skip")
    val area = at("area")
    val page = at("page")
    val rows = at("rows")
    val waves = at("waves")
    val reaches = at("reaches")
    val gleam = at("gleam")
    val dither = at("dither")
    val column = at("column")
    val panel = at("panel")

    /** Of a shape change in the introduction. */
    val shares = at("shares")
    val share = at("share")
    val pictures = at("pictures")
    val toPatterns = at("toPatterns")
    val edge = at("edge")
    val across = at("across")

    /** Of the introduction fronts. */
    val lift = at("lift")
    val fronts = at("fronts")
    val crests = at("crests")
    val coats = at("coats")
    val much = at("much")
    val dawn = at("dawn")

    init {
        use()
        for (i in 0 until LookShares.MOST) unit("pattern$i", i)
        unit("colors", LookChip.COLORS)
        for (i in 1..LookLight.MOST_COATS) unit("colors$i", LookChip.COLORS + i)
        unit("noise", LookChip.NOISE)
    }

    private fun at(name: String) = GLES30.glGetUniformLocation(id, name)
    private fun unit(name: String, unit: Int) = GLES30.glUniform1i(at(name), unit)

    fun use() = GLES30.glUseProgram(id)
}

/**
 * Cells over the whole screen, for [LookLightDrawing]'s ribbed glass introduction. The menu and the part that the corner
 * can reach stand apart, because only there [picture], which has those two, is read.
 */
internal fun wholeScreen(menu: Int, picture: LookPicture): Pair<FloatArray, ShortArray> {
    val foot = picture.pieces.last()
    val cell = LookScene.CELL
    val points = ArrayList<Float>()
    val triangles = ArrayList<Short>()
    fun part(from: Int, to: Int, top: Int, bottom: Int, isFilled: Boolean) {
        val across = (from until to step cell).toList() + to
        val first = points.size / 3
        for (y in top..bottom step cell) for (x in across) {
            points += listOf(x.toFloat(), y.toFloat(), if (isFilled) 1 + picture.freedom(x.toFloat(), y.toFloat()) else 0f)
        }
        for (row in 0 until (bottom - top) / cell) for (column in 0 until across.size - 1) {
            val at = first + row * across.size + column
            for (corner in intArrayOf(at, at + across.size, at + 1, at + 1, at + across.size, at + across.size + 1)) triangles += corner.toShort()
        }
    }
    val top = (foot.top - LookPattern.RIBBED.reachY.toInt() - 2 * cell) / cell * cell
    part(0, menu, 0, SCREEN_HEIGHT, isFilled = true)
    part(menu, foot.left, 0, SCREEN_HEIGHT, isFilled = false)
    part(foot.left, SCREEN_WIDTH, 0, top, isFilled = false)
    part(foot.left, SCREEN_WIDTH, top, SCREEN_HEIGHT, isFilled = true)
    return points.toFloatArray() to triangles.toShortArray()
}
