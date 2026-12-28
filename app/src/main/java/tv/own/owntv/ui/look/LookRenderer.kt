package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import tv.own.owntv.R

/**
 * Draws a look on a surface behind the interface, on a thread of its own. The interface never waits for it.
 *
 * At rest that is a [LookScene]. Between two screens it is the [LookKit]: one shape on its way from the one to the other.
 * The textures outlive the surface, so with a still background everything is ready and only the surface has to come.
 *
 * What a pixel costs at rest: two reads in the pattern and the colors plus one more (the color without chroma, or the
 * grain), and twenty to twenty-five simple operations. On the way there is one more read, of the other pattern. Where the
 * pattern reads is worked out per corner of a cell, not per pixel, and only cells with something in them are drawn: see
 * README.md in tools/look for the numbers per picture.
 *
 * Any failure ends in [onFailed], once, and the still picture stays. All functions are for the main thread.
 */
internal class LookRenderer(
    context: Context,
    private val onShown: (LookShow) -> Unit,
    private val onGlided: (LookSpot) -> Unit,
    private val onFailed: () -> Unit,
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("look", Process.THREAD_PRIORITY_DEFAULT + 5).apply { start() }
    private val handler = Handler(thread.looper)

    /** How long one picture of the movement takes until the graphics chip has it done, in ms; 0 when it is not known. */
    @Volatile
    var pictureMs = 0f
        private set

    /** Between which pictures it can go: only once everything for that is on the graphics chip, so no change waits for it. */
    private var glides: Pair<LookStyle, List<LookSpot>>? = null

    private val turns = LookTurns()

    /** The surface there is now, for work that comes after it. */
    private var turn = 0

    // From here on only used by the thread.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var glConfig: EGLConfig? = null
    private var glContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var windowTurn = 0
    private val chip by lazy { LookChip(app) }
    private var kit: DrawnKit? = null
    private var scene: DrawnScene? = null
    private var show: LookShow? = null
    private val shares = LookShares()
    private var spot: LookSpot? = null
    private var style: LookStyle? = null
    private var isRtl = false
    private var isShown = false
    private var width = 0
    private var height = 0
    private var tempo = LookTempo()
    private var go = false
    private var isEnded = false
    private var lastMs = 0L
    private var glideMs = 0f
    private val next = Runnable { guarded { move(SystemClock.uptimeMillis()) } }

    // A change goes with the pictures of the screen itself, or it would stutter.
    private val screen by lazy { Choreographer.getInstance() }
    private var isSkipped = false
    private val nextOfScreen = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            // A chip that cannot keep up gets half as many, evenly, and leaves the rest of its time to the page that opens.
            isSkipped = glideMs > SLOW_MS && !isSkipped
            if (isSkipped) screen.postFrameCallback(this) else guarded { move(nanos / 1_000_000) }
        }
    }

    /**
     * Everything to go from any screen in this style to any other. It may come before there is a surface, or after.
     * When the graphics chip does not take it, only the change is missing: [onLoaded] hears that, and the rest goes on.
     */
    fun load(kit: LookKit, onLoaded: (Boolean) -> Unit) {
        glides = null
        post {
            if (glContext == EGL14.EGL_NO_CONTEXT) open()
            this.kit?.release()
            this.kit = null
            val drawn = try {
                DrawnKit(chip, kit)
            } catch (e: Exception) {
                refused(e)
            } catch (e: OutOfMemoryError) {
                refused(e)
            }
            this.kit = drawn
            // What is on the screen stays; from now on it can go somewhere.
            if (kit.style == style) drawn?.indexOf(spot)?.takeIf { it >= 0 }?.let { shares.stand(it, kit.places[it].spot.columnShare) }
            val ways = drawn?.let { kit.style to kit.places.map(LookPlace::spot) }
            main.post {
                glides = ways
                onLoaded(ways != null)
            }
        }
    }

    private fun refused(e: Throwable): DrawnKit? {
        Log.w(LOOK_TAG, "no change with the screen", e)
        chip.forgetErrors()
        return null
    }

    fun canGlide(style: LookStyle, from: LookSpot, to: LookSpot) = glides?.let { it.first == style && from in it.second && to in it.second } == true

    fun attach(surface: Surface) {
        val turn = turns.next()
        this.turn = turn
        post {
            if (!turns.use(turn)) return@post
            leave()
            windowTurn = turn
            if (glContext == EGL14.EGL_NO_CONTEXT) open()
            width = 0
            height = 0
            window = EGL14.eglCreateWindowSurface(display, glConfig, surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (window == EGL14.EGL_NO_SURFACE) throw LookGraphicsException("surface", EGL14.eglGetError())
            if (!EGL14.eglMakeCurrent(display, window, window, glContext)) throw LookGraphicsException("current", EGL14.eglGetError())
        }
    }

    fun resized(width: Int, height: Int) = onSurface {
        if (this.width == width && this.height == height) return@onSurface
        this.width = width
        this.height = height
        begin()
    }

    /**
     * Shows [show]. A new picture begins at its start, which is the still one, and [onShown] hears when it is on the
     * screen. With [goesOn] the shape is there already and this only brings its scene: nobody sees that.
     */
    fun show(show: LookShow, isRtl: Boolean, goesOn: Boolean) {
        onSurface {
            if (glContext == EGL14.EGL_NO_CONTEXT) open()
            if (show.scene != null) {
                scene?.release()
                scene = DrawnScene(chip, show.scene, show.claim.fit)
                chip.check("scene")
            }
            this.isRtl = isRtl
            if (goesOn && isShown) {
                // It may be on its way somewhere else by now. Then the scene waits until that is its place.
                if (!shares.isGliding && spot === show.claim.fit.spot && !tempo.isMoving(go)) draw()
                return@onSurface
            }
            this.show = show
            style = show.claim.style
            spot = show.from ?: show.claim.fit.spot
            kit?.takeIf { it.style == style }?.indexOf(spot)?.takeIf { it >= 0 }?.let { shares.stand(it, panelOver(show.panel, spot!!.columnShare)) }
            begin()
        }
    }

    /**
     * From what is on the screen now, also halfway to something else, to the picture at [to]. [panel]: how much of the
     * panel color the last screen had over the column. That is gone at once, so from here on the surface shows it.
     */
    fun glide(to: LookSpot, panel: Float) = post {
        val at = kit?.takeIf { it.style == style }?.indexOf(to) ?: -1
        if (at < 0 || !isShown) {
            main.post { onGlided(to) }
            return@post
        }
        spot = to
        val wasGliding = shares.isGliding
        shares.go(at, to.columnShare, panelOver(panel, shares.column))
        if (!shares.isGliding) {
            main.post { onGlided(to) }
            return@post
        }
        kit?.choose(shares)
        // Already on its way to something else: the next picture of the screen goes the new way.
        if (wasGliding) return@post
        handler.removeCallbacks(next)
        lastMs = SystemClock.uptimeMillis()
        glideMs = 0f
        screen.postFrameCallback(nextOfScreen)
    }

    /** Whether it moves by itself. It gets going and comes to rest slowly, and at rest nothing is drawn. */
    fun move(go: Boolean) = post {
        if (this.go == go) return@post
        this.go = go
        if (!shares.isGliding) plan()
    }

    /** Lets go of the surface and waits for that: afterwards it may go. The textures stay for the next one. */
    fun detach() {
        // Not used yet, then there is nothing to let go of: the thread will find out that it is gone.
        if (turns.end()) first(quit = false, wait = true) { leave() }
    }

    /** Lets go of everything. */
    fun release() = first(quit = true, wait = turns.end()) { close() }

    /** Does [work] before everything that waits. Only a surface that is in use has to be waited for. */
    private fun first(quit: Boolean, wait: Boolean, work: () -> Unit) {
        val done = CountDownLatch(1)
        val isPosted = handler.postAtFrontOfQueue {
            work()
            done.countDown()
        }
        if (quit) thread.quitSafely()
        if (wait && isPosted && !done.await(RELEASE_MS, TimeUnit.MILLISECONDS)) Log.w(LOOK_TAG, "the moving picture did not stop in time")
    }

    private fun post(work: () -> Unit) {
        handler.post { guarded(work) }
    }

    /** For the surface there is now; left out when that is gone before its turn comes. */
    private fun onSurface(work: () -> Unit) {
        val turn = turn
        post { if (!turns.isGone(turn)) work() }
    }

    private fun guarded(work: () -> Unit) {
        if (isEnded) return
        try {
            work()
        } catch (e: Exception) {
            fail(e)
        } catch (e: OutOfMemoryError) {
            fail(e)
        }
    }

    private fun fail(e: Throwable) {
        // The surface went away under it. That says nothing about this device.
        if (windowTurn != 0 && turns.isGone(windowTurn)) {
            Log.i(LOOK_TAG, "the surface was gone: ${e.message}")
            leave()
            return
        }
        Log.w(LOOK_TAG, "no moving picture", e)
        close()
        main.post(onFailed)
    }

    /** The first picture, as soon as there is one and the surface has its size. */
    private fun begin() {
        val show = show ?: return
        val pattern = show.claim.style.choice.pattern
        isShown = false
        if (window == EGL14.EGL_NO_SURFACE || width != pattern.bufferWidth(show.isSmall) || height != pattern.bufferHeight(show.isSmall)) return
        rest()
        tempo = LookTempo()
        go = false
        pictureMs = 0f
        // Two at least, because a surface only takes its new size after a picture; then the time to show them.
        repeat(2) { draw() }
        repeat(3) { if (size(EGL14.EGL_WIDTH) != width || size(EGL14.EGL_HEIGHT) != height) draw() }
        isShown = true
        handler.postDelayed({ if (!isEnded && isShown && this.show === show) main.post { onShown(show) } }, SHOWN_MS)
    }

    private fun size(of: Int) = IntArray(1).also { EGL14.eglQuerySurface(display, window, of, it, 0) }[0]

    private fun plan() {
        handler.removeCallbacks(next)
        if (!tempo.isMoving(go) || !isShown) return
        lastMs = SystemClock.uptimeMillis()
        handler.postDelayed(next, PICTURE_MS)
    }

    private fun move(now: Long) {
        if (!isShown) return
        val passed = (now - lastMs).coerceAtLeast(0)
        lastMs = now
        // The waves run on during a change: they are the same for every picture of a look.
        if (tempo.isMoving(go)) tempo.step(passed.coerceAtMost(2 * PICTURE_MS) / 1000f, go)
        val wasGliding = shares.isGliding
        shares.step(passed.toFloat())
        draw()
        if (shares.isGliding) {
            screen.postFrameCallback(nextOfScreen)
            return
        }
        if (wasGliding) spot?.let { main.post { onGlided(it) } }
        if (tempo.isMoving(go)) handler.postAtTime(next, maxOf(now + PICTURE_MS, SystemClock.uptimeMillis() + REST_MS))
    }

    private fun draw() {
        val start = System.nanoTime()
        val glides = shares.isGliding
        val kit = kit?.takeIf { it.style == style }
        val still = scene?.takeIf { !glides && it.style == style && it.spot === spot }
        val frame = LookFrame(show!!, tempo, if (isRtl) -1f else 1f, width, height)
        when {
            still != null -> still.draw(frame, spot!!.columnShare)
            kit != null && kit.indexOf(spot) >= 0 -> kit.draw(frame, shares)
            else -> throw LookGraphicsException("nothing to draw", 0)
        }
        val fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        // Only this thread waits. How long says what the movement asks of the graphics chip. During a change handing over
        // a picture can wait for the screen, and that does not count.
        if (!glides) swap()
        val end = GLES30.glClientWaitSync(fence, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, FENCE_NS)
        val ms = (System.nanoTime() - start) / 1_000_000f
        if (glides) swap()
        GLES30.glDeleteSync(fence)
        chip.check("draw")
        if (end == GLES30.GL_WAIT_FAILED) return
        if (glides) glideMs = if (glideMs == 0f) ms else glideMs + (ms - glideMs) * 0.3f
        else pictureMs = if (pictureMs == 0f) ms else pictureMs + (ms - pictureMs) * 0.1f
    }

    private fun swap() {
        if (!EGL14.eglSwapBuffers(display, window)) throw LookGraphicsException("swap", EGL14.eglGetError())
    }

    private fun open() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) throw LookGraphicsException("display", EGL14.eglGetError())
        val config = config()
        glConfig = config
        // The interface goes first, when the graphics chip knows about that.
        val canYield = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty().contains("EGL_IMG_context_priority")
        val wishes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3) +
            (if (canYield) intArrayOf(CONTEXT_PRIORITY, CONTEXT_PRIORITY_LOW) else IntArray(0)) + EGL14.EGL_NONE
        glContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, wishes, 0)
        if (glContext == EGL14.EGL_NO_CONTEXT) throw LookGraphicsException("context", EGL14.eglGetError())
        // One pixel that nobody sees: textures can be made before there is a surface, and stay when it goes.
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (idle == EGL14.EGL_NO_SURFACE) throw LookGraphicsException("idle surface", EGL14.eglGetError())
        if (!EGL14.eglMakeCurrent(display, idle, idle, glContext)) throw LookGraphicsException("current", EGL14.eglGetError())
        GLES30.glDisable(GLES30.GL_DITHER)
    }

    private fun config(): EGLConfig {
        val found = arrayOfNulls<EGLConfig>(64)
        val count = IntArray(1)
        val wishes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE,
        )
        if (!EGL14.eglChooseConfig(display, wishes, 0, found, 0, found.size, count, 0)) throw LookGraphicsException("config", EGL14.eglGetError())
        fun EGLConfig.size(of: Int) = IntArray(1).also { EGL14.eglGetConfigAttrib(display, this, of, it, 0) }[0]
        // Eight bits a color and nothing else: no transparency, no depth, no smoothing.
        return found.take(count[0]).filterNotNull().filter { it.size(EGL14.EGL_RED_SIZE) == 8 }
            .minByOrNull { it.size(EGL14.EGL_ALPHA_SIZE) + it.size(EGL14.EGL_DEPTH_SIZE) + it.size(EGL14.EGL_STENCIL_SIZE) + 100 * it.size(EGL14.EGL_SAMPLES) }
            ?: throw LookGraphicsException("config", 0)
    }

    /** The surface is going away. */
    private fun leave() {
        rest()
        isShown = false
        show = null
        shares.stand(shares.target, shares.column)
        windowTurn = 0
        // A scene is made for one screen, the kit is for all.
        if (isEnded || window == EGL14.EGL_NO_SURFACE) return
        scene?.release()
        scene = null
        EGL14.eglMakeCurrent(display, idle, idle, glContext)
        EGL14.eglDestroySurface(display, window)
        window = EGL14.EGL_NO_SURFACE
    }

    private fun rest() {
        handler.removeCallbacks(next)
        screen.removeFrameCallback(nextOfScreen)
    }

    private fun close() {
        if (isEnded) return
        isEnded = true
        rest()
        scene = null
        kit = null
        if (display == EGL14.EGL_NO_DISPLAY) return
        // The textures and programs go with the context.
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        for (surface in listOf(window, idle)) if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        if (glContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, glContext)
        // Not eglTerminate: Android's own drawing uses the same display.
        EGL14.eglReleaseThread()
    }

    private companion object {
        /** Fifteen pictures a second. The waves move about one pixel in that time. */
        const val PICTURE_MS = 1000L / 15

        /** From here on a picture of a change takes too long to make one for every picture of the screen. */
        const val SLOW_MS = 11f

        /** Free time after a picture, also when it took too long. */
        const val REST_MS = 15L
        const val SHOWN_MS = 60L
        const val RELEASE_MS = 1000L
        const val FENCE_NS = 100_000_000L

        const val EGL_OPENGL_ES3_BIT = 0x40
        const val CONTEXT_PRIORITY = 0x3100
        const val CONTEXT_PRIORITY_LOW = 0x3103
    }
}

internal class LookGraphicsException(what: String, code: Int) : Exception("$what 0x${Integer.toHexString(code)}")

/**
 * The size of the surface in pixels. It always covers the whole screen, also under a small picture: with another size for
 * another screen every change would begin and end with a flash. The empty part is only wiped.
 */
internal fun LookPattern.bufferWidth(isSmall: Boolean) = SCREEN_WIDTH / steps(isSmall).first
internal fun LookPattern.bufferHeight(isSmall: Boolean) = SCREEN_HEIGHT / steps(isSmall).second

private const val SCREEN_WIDTH = 1920
private const val SCREEN_HEIGHT = 1080

/** One picture to draw: for which screen, how far the waves are, and on what. */
private class LookFrame(show: LookShow, val tempo: LookTempo, val side: Float, val width: Int, val height: Int) {
    val style = show.claim.style
    val pattern = style.choice.pattern
    val skip = if (pattern == LookPattern.GLOW) (SCREEN_WIDTH / width - 1) / 2f else 0f

    /** Calls [draw] for the column and for what lies beside it, each time with only that part open. */
    inline fun parts(share: Float, draw: (share: Float) -> Unit) {
        if (share <= 0f) return draw(0f)
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        val from = style.columnFrom * width / SCREEN_WIDTH
        val to = style.columnTo * width / SCREEN_WIDTH
        for ((left, right, much) in listOf(Triple(0, from, 0f), Triple(from, to, share), Triple(to, width, 0f))) {
            if (right <= left) continue
            GLES30.glScissor(if (side > 0) left else width - right, 0, right - left, height)
            draw(much)
        }
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }
}

/** What the scene and the kit share on the graphics chip: programs, the colors, the noise and the waves. */
private class LookChip(private val context: Context) {
    private val programs = HashMap<Int, LookProgram>()
    private var paint: LookPaint? = null
    private val shared = IntArray(2)
    private val waveValues = FloatArray(WAVES * 3)
    private val reachValues = FloatArray(WAVES * 2)

    fun program(vertex: Int, fragment: Int) = programs.getOrPut(fragment * 31 + vertex) { LookProgram(context, vertex, fragment) }

    /** The colors of [paint] at unit [unit] and the noise at the next. */
    fun colors(program: LookProgram, paint: LookPaint, unit: Int) {
        if (this.paint !== paint) {
            if (shared[0] == 0) GLES30.glGenTextures(2, shared, 0)
            this.paint = paint
            select(shared[0], unit, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
            tenBits(paint.colors, LookScene.COLOR_WIDTH, 256 * paint.tables)
            paint.noise?.let {
                select(shared[1], unit + 1, GLES30.GL_NEAREST, GLES30.GL_REPEAT)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RG8, 256, 256, 0, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, room(it.size).put(it).rewind())
            }
        }
        select(shared[0], unit)
        GLES30.glUniform1i(program["colors"], unit)
        if (paint.noise == null) return
        select(shared[1], unit + 1)
        GLES30.glUniform1i(program["noise"], unit + 1)
    }

    fun waves(program: LookProgram, frame: LookFrame) {
        waveValues.fill(0f)
        reachValues.fill(0f)
        frame.pattern.waves.forEachIndexed { i, wave ->
            waveValues[i * 3] = (wave.across * 2 * PI / SCREEN_WIDTH).toFloat()
            waveValues[i * 3 + 1] = (wave.down * 2 * PI / SCREEN_HEIGHT).toFloat()
            waveValues[i * 3 + 2] = frame.tempo.angle(wave)
            reachValues[i * 2] = wave.reachX * frame.tempo.share
            reachValues[i * 2 + 1] = wave.reachY * frame.tempo.share
        }
        GLES30.glUniform3fv(program["waves"], WAVES, waveValues, 0)
        GLES30.glUniform2fv(program["reaches"], WAVES, reachValues, 0)
        GLES30.glUniform4f(
            program["gleam"], (GLEAM.across * 2 * PI / SCREEN_WIDTH).toFloat(), (GLEAM.down * 2 * PI / SCREEN_HEIGHT).toFloat(),
            frame.tempo.angle(GLEAM), DIM * frame.tempo.share,
        )
        GLES30.glUniform1f(program["skip"], frame.skip)
        GLES30.glUniform1f(program["side"], frame.side)
    }

    /** The empty page, and the column in as much of its color as it has. */
    fun ground(frame: LookFrame, paint: LookPaint, column: Float) {
        GLES30.glViewport(0, 0, frame.width, frame.height)
        val page = frame.style.tokens.page
        clear(page)
        if (column > 0f) frame.parts(column) { if (it > 0f) clear(between(page, paint.columnPage, it)) }
    }

    private fun clear(argb: Int) {
        GLES30.glClearColor((argb shr 16 and 255) / 255f, (argb shr 8 and 255) / 255f, (argb and 255) / 255f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    fun forgetErrors() {
        repeat(8) { if (GLES30.glGetError() == GLES30.GL_NO_ERROR) return }
    }

    fun check(what: String) {
        val error = GLES30.glGetError()
        if (error != GLES30.GL_NO_ERROR) throw LookGraphicsException(what, error)
    }

    companion object {
        const val WAVES = 3

        fun room(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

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

        fun tenBits(values: IntArray, width: Int, height: Int) {
            val bytes = room(values.size * 4).also { it.asIntBuffer().put(values) }
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGB10_A2, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, bytes)
        }

        fun corners(buffer: Int, values: FloatArray) {
            val bytes = room(values.size * 4).also { it.asFloatBuffer().put(values) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffer)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, bytes.capacity(), bytes, GLES30.GL_STATIC_DRAW)
        }

        fun triangles(buffer: Int, values: ShortArray) {
            val bytes = room(values.size * 2).also { it.asShortBuffer().put(values) }
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffer)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, bytes.capacity(), bytes, GLES30.GL_STATIC_DRAW)
        }

        /** In a table of 256 or 512 rows the first color is in the middle of the first row: times, then plus. */
        fun rows(paint: LookPaint, isGlow: Boolean, table: Int) =
            (if (isGlow) 255f else 255.75f) / (256 * paint.tables) to (0.5f + 256 * table) / (256 * paint.tables)
    }
}

private class LookProgram(context: Context, vertex: Int, fragment: Int) {
    private val id = GLES30.glCreateProgram()
    private val places = HashMap<String, Int>()

    init {
        for ((type, file) in listOf(GLES30.GL_VERTEX_SHADER to vertex, GLES30.GL_FRAGMENT_SHADER to fragment)) {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, context.resources.openRawResource(file).use { it.readBytes().decodeToString() })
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

    /** Where a uniform is; a program that does not have it ignores what it gets. */
    operator fun get(name: String): Int = places.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

    fun use() = GLES30.glUseProgram(id)
}

/** A scene on the graphics chip: its pattern and its cells. */
private class DrawnScene(private val chip: LookChip, private val scene: LookScene, fit: LookFit) {
    val spot = fit.spot
    val style = LookStyle(scene.request.choice, scene.request.tokens, fit.columnFrom, fit.columnTo)
    private val program = chip.program(R.raw.look_place, if (scene.isGlow) R.raw.look_glow else R.raw.look_shaded)
    private val texture = IntArray(1)
    private val buffers = IntArray(2)
    private val list = IntArray(1)

    init {
        GLES30.glGenTextures(1, texture, 0)
        LookChip.select(texture[0], 0, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        LookChip.tenBits(scene.pattern, scene.patternWidth, scene.patternHeight)
        GLES30.glGenVertexArrays(1, list, 0)
        GLES30.glBindVertexArray(list[0])
        GLES30.glGenBuffers(buffers.size, buffers, 0)
        LookChip.corners(buffers[0], scene.points)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
        LookChip.triangles(buffers[1], scene.triangles)
    }

    fun draw(frame: LookFrame, column: Float) {
        val picture = spot.picture
        chip.ground(frame, scene.paint, column)
        program.use()
        LookChip.select(texture[0], 0)
        GLES30.glUniform1i(program["pattern"], 0)
        chip.colors(program, scene.paint, unit = 1)
        chip.waves(program, frame)
        GLES30.glUniform4f(program["area"], -picture.left.toFloat(), -spot.top.toFloat(), SCREEN_WIDTH.toFloat(), SCREEN_HEIGHT.toFloat())
        GLES30.glUniform2f(program["picture"], picture.width.toFloat(), picture.height.toFloat())
        GLES30.glUniform2f(program["origin"], picture.left.toFloat(), spot.top.toFloat())
        GLES30.glUniform1f(program["page"], LookTable.pageAt(style.tokens.isLight) * 4 / 1023f)
        GLES30.glUniform4fv(program["toPattern"], 1, scene.toPattern, 0)
        GLES30.glBindVertexArray(list[0])
        cells(table = 0, from = 0, count = scene.plainCorners)
        cells(table = 1, from = scene.plainCorners, count = scene.triangles.size - scene.plainCorners)
    }

    private fun cells(table: Int, from: Int, count: Int) {
        if (count == 0) return
        val (times, plus) = LookChip.rows(scene.paint, scene.isGlow, table)
        GLES30.glUniform2f(program["rows"], times, plus)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_SHORT, from * 2)
    }

    fun release() {
        GLES30.glDeleteTextures(1, texture, 0)
        GLES30.glDeleteBuffers(buffers.size, buffers, 0)
        GLES30.glDeleteVertexArrays(1, list, 0)
    }
}

/** All pictures of a look on the graphics chip, to draw one on its way to another. See LookNet.kt. */
private class DrawnKit(private val chip: LookChip, kit: LookKit) {
    val style = kit.style
    private val paint = kit.paint
    private val places = kit.places
    // Not the kit itself: that also has the patterns, and once they are on the chip nobody reads those here.
    private val net = kit.net
    private val pattern = style.choice.pattern
    private val isRibbed = pattern == LookPattern.RIBBED
    private val isGlow = pattern == LookPattern.GLOW
    private val program = when {
        isRibbed -> chip.program(R.raw.look_glide_ribs, R.raw.look_glide_ribbed)
        else -> chip.program(R.raw.look_glide, if (isGlow) R.raw.look_glide_glow else R.raw.look_glide_silk)
    }
    private val textures = IntArray(kit.textures.size)
    private val list = IntArray(1)

    /** The corners of every place, and the triangles that are drawn now. */
    private val buffers = IntArray(maxOf(places.size, 1) + 1)
    private var count = 0

    /** Which place each of the four parts of the shader is, the ones that are not needed last. */
    private var slots = IntArray(LookShares.MOST)

    /** The place with ribs in the menu and in the corner; the other one has them everywhere. */
    private val ribbedPage = places.indexOfFirst { it.spot.picture.pieces.size > 1 }
    private val page = (if (isGlow) 0 else LookTable.pageAt(style.tokens.isLight) * 4) / 1023f

    init {
        try {
            upload(kit)
            chip.check("kit")
        } catch (e: Throwable) {
            release()
            throw e
        }
    }

    private fun upload(kit: LookKit) {
        GLES30.glGenTextures(textures.size, textures, 0)
        kit.textures.forEachIndexed { i, texture ->
            LookChip.select(textures[i], 0, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
            LookChip.tenBits(texture.values, texture.width, texture.height)
        }
        GLES30.glGenVertexArrays(1, list, 0)
        GLES30.glBindVertexArray(list[0])
        GLES30.glGenBuffers(buffers.size, buffers, 0)
        if (isRibbed) {
            val (points, triangles) = wholeScreen(style.columnFrom, places[ribbedPage].spot.picture)
            LookChip.corners(buffers[0], points)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
            LookChip.triangles(buffers.last(), triangles)
            count = triangles.size
        } else {
            places.forEachIndexed { i, place -> LookChip.corners(buffers[i], place.corners) }
        }
        // Uploads the colors now, not in the first picture of a change.
        program.use()
        chip.colors(program, paint, unit = LookShares.MOST)
    }

    fun indexOf(spot: LookSpot?) = places.indexOfFirst { it.spot === spot }

    /** Which pictures take part from now on. Called when a change begins; [draw] does it for a picture at rest. */
    fun choose(shares: LookShares) {
        if (isRibbed) return
        val used = places.indices.filter { shares.now[it] > 0f || it == shares.target }
        slots = IntArray(LookShares.MOST) { used.getOrElse(it) { used[0] } }
        GLES30.glBindVertexArray(list[0])
        slots.forEachIndexed { i, place ->
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[place])
            GLES30.glEnableVertexAttribArray(i)
            GLES30.glVertexAttribPointer(i, 4, GLES30.GL_FLOAT, false, 0, 0)
        }
        val triangles = net.triangles(used.map(places::get))
        LookChip.triangles(buffers.last(), triangles)
        count = triangles.size
        chosen = used.size
    }

    private var chosen = 0

    fun draw(frame: LookFrame, shares: LookShares) {
        if (!isRibbed && (chosen == 0 || !shares.isGliding && (chosen > 1 || slots[0] != shares.target))) choose(shares)
        chip.ground(frame, paint, shares.column)
        program.use()
        chip.colors(program, paint, unit = LookShares.MOST)
        chip.waves(program, frame)
        GLES30.glUniform4f(program["area"], 0f, 0f, SCREEN_WIDTH.toFloat(), SCREEN_HEIGHT.toFloat())
        GLES30.glUniform1f(program["page"], page)
        val (times, plus) = LookChip.rows(paint, isGlow, 0)
        val (columnTimes, columnPlus) = LookChip.rows(paint, isGlow, paint.tables - 1)
        GLES30.glUniform4f(program["rows"], times, plus, columnTimes, columnPlus)
        if (isRibbed) ribbed(shares) else glides(shares)
        GLES30.glBindVertexArray(list[0])
        frame.parts(shares.column) { column ->
            GLES30.glUniform1f(program["column"], column)
            val panel = paint.columnPage
            GLES30.glUniform4f(program["panel"], (panel shr 16 and 255) / 255f, (panel shr 8 and 255) / 255f, (panel and 255) / 255f, column)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_SHORT, 0)
        }
    }

    private fun glides(shares: LookShares) {
        slots.forEachIndexed { i, at ->
            LookChip.select(textures[places[at].texture], i)
            GLES30.glUniform1i(program["pattern$i"], i)
        }
        fun share(i: Int) = if (i < chosen) shares.now[slots[i]] else 0f
        GLES30.glUniform4f(program["shares"], share(0), share(1), share(2), share(3))
        places(slots.map(places::get))
        // Silk hangs in from the side of the screen; the glow goes all the way across.
        if (isGlow) GLES30.glUniform2f(program["edge"], -9000f, -8000f) else GLES30.glUniform2f(program["edge"], 750f, 1450f)
    }

    private fun ribbed(shares: LookShares) {
        val whole = places.indices.first { it != ribbedPage }
        for ((i, at) in listOf(ribbedPage, whole).withIndex()) {
            LookChip.select(textures[places[at].texture], i)
            GLES30.glUniform1i(program["pattern$i"], i)
        }
        GLES30.glUniform1f(program["share"], shares.now[whole])
        // The ribs of the menu are as wide in the pattern as they are on the screen.
        GLES30.glUniform1f(program["across"], 1f)
        places(listOf(places[ribbedPage], places[whole]))
    }

    private fun places(of: List<LookPlace>) {
        val pictures = of.flatMap { it.spot.run { listOf(picture.left, top, picture.width, picture.height) } }.map { it.toFloat() }.toFloatArray()
        GLES30.glUniform4fv(program["pictures"], of.size, pictures, 0)
        GLES30.glUniform4fv(program["toPatterns"], of.size, of.flatMap { it.toPattern.asList() }.toFloatArray(), 0)
    }

    fun release() {
        GLES30.glDeleteTextures(textures.size, textures, 0)
        GLES30.glDeleteBuffers(buffers.size, buffers, 0)
        GLES30.glDeleteVertexArrays(1, list, 0)
    }

    private companion object {
        /**
         * Cells over the whole screen. The menu and the part that the corner can reach stand apart, because only there
         * [picture], which has those two, is read. Three numbers per corner of a cell: see look_glide_ribs.vert.
         */
        fun wholeScreen(menu: Int, picture: LookPicture): Pair<FloatArray, ShortArray> {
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
    }
}
