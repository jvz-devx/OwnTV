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
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import tv.own.owntv.R

/**
 * Draws a [LookScene] on a surface behind the interface, on a thread of its own. The interface never waits for it.
 *
 * What a pixel costs: two reads in the pattern and the colors plus one more (the color without chroma, or the grain),
 * and twenty to twenty-five simple operations. Where the pattern reads is worked out per corner of a cell of 40 pixels, not per
 * pixel, and only cells with something in them are drawn: see README.md in tools/look for the numbers per picture.
 *
 * Any failure ends in [onFailed], once, and the still picture stays. All functions are for the main thread.
 */
internal class LookRenderer(
    context: Context,
    private val surface: Surface,
    private val onShown: (LookScene) -> Unit,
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

    // From here on only used by the thread.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var glContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var drawn: DrawnLook? = null
    private var width = 0
    private var height = 0
    private var tempo = LookTempo()
    private var go = false
    private var isEnded = false
    private var lastMs = 0L
    private val next = Runnable { guarded { move() } }

    fun resized(width: Int, height: Int) = post {
        if (this.width == width && this.height == height) return@post
        this.width = width
        this.height = height
        begin()
    }

    /** Shows [scene] from its start, which is the still picture. [onShown] hears when it is on the screen. */
    fun show(scene: LookScene, isRtl: Boolean) = post {
        if (window == EGL14.EGL_NO_SURFACE) open()
        drawn?.release()
        drawn = DrawnLook(app, scene, isRtl)
        begin()
    }

    /** Whether it moves. It gets going and comes to rest slowly, and at rest nothing is drawn. */
    fun move(go: Boolean) = post {
        if (this.go == go) return@post
        this.go = go
        plan()
    }

    /** Lets go of everything and waits for that: afterwards the surface may go. */
    fun release() {
        val done = CountDownLatch(1)
        handler.postAtFrontOfQueue {
            close()
            done.countDown()
        }
        thread.quitSafely()
        if (!done.await(RELEASE_MS, TimeUnit.MILLISECONDS)) Log.w(LOOK_TAG, "the moving picture did not stop in time")
    }

    private fun post(work: () -> Unit) {
        handler.post { guarded(work) }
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
        Log.w(LOOK_TAG, "no moving picture", e)
        close()
        main.post(onFailed)
    }

    /** The first picture, as soon as there is one and the surface has its size. */
    private fun begin() {
        val scene = drawn?.scene ?: return
        if (scene.bufferWidth != width || scene.bufferHeight != height) return
        handler.removeCallbacks(next)
        tempo = LookTempo()
        go = false
        pictureMs = 0f
        // Two at least, because a surface only takes its new size after a picture; then the time to show them.
        repeat(2) { draw() }
        repeat(3) { if (size(EGL14.EGL_WIDTH) != width || size(EGL14.EGL_HEIGHT) != height) draw() }
        handler.postDelayed({ if (!isEnded && drawn?.scene === scene) main.post { onShown(scene) } }, SHOWN_MS)
    }

    private fun size(of: Int) = IntArray(1).also { EGL14.eglQuerySurface(display, window, of, it, 0) }[0]

    private fun plan() {
        handler.removeCallbacks(next)
        if (!tempo.isMoving(go) || drawn == null) return
        lastMs = SystemClock.uptimeMillis()
        handler.postDelayed(next, PICTURE_MS)
    }

    private fun move() {
        val now = SystemClock.uptimeMillis()
        tempo.step((now - lastMs).coerceAtMost(2 * PICTURE_MS) / 1000f, go)
        lastMs = now
        draw()
        if (tempo.isMoving(go)) handler.postAtTime(next, maxOf(now + PICTURE_MS, SystemClock.uptimeMillis() + REST_MS))
    }

    private fun draw() {
        val look = drawn ?: return
        val start = System.nanoTime()
        look.draw(tempo)
        val fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        if (!EGL14.eglSwapBuffers(display, window)) throw LookGraphicsException("swap", EGL14.eglGetError())
        // Only this thread waits. How long says what the movement asks of the graphics chip.
        val end = GLES30.glClientWaitSync(fence, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, FENCE_NS)
        GLES30.glDeleteSync(fence)
        val error = GLES30.glGetError()
        if (error != GLES30.GL_NO_ERROR) throw LookGraphicsException("draw", error)
        if (end != GLES30.GL_WAIT_FAILED) {
            val ms = (System.nanoTime() - start) / 1_000_000f
            pictureMs = if (pictureMs == 0f) ms else pictureMs + (ms - pictureMs) * 0.1f
        }
    }

    private fun open() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) throw LookGraphicsException("display", EGL14.eglGetError())
        val config = config()
        // The interface goes first, when the graphics chip knows about that.
        val canYield = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty().contains("EGL_IMG_context_priority")
        val wishes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3) +
            (if (canYield) intArrayOf(CONTEXT_PRIORITY, CONTEXT_PRIORITY_LOW) else IntArray(0)) + EGL14.EGL_NONE
        glContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, wishes, 0)
        if (glContext == EGL14.EGL_NO_CONTEXT) throw LookGraphicsException("context", EGL14.eglGetError())
        window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (window == EGL14.EGL_NO_SURFACE) throw LookGraphicsException("surface", EGL14.eglGetError())
        if (!EGL14.eglMakeCurrent(display, window, window, glContext)) throw LookGraphicsException("current", EGL14.eglGetError())
        GLES30.glDisable(GLES30.GL_DITHER)
    }

    private fun config(): EGLConfig {
        val found = arrayOfNulls<EGLConfig>(64)
        val count = IntArray(1)
        val wishes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE,
        )
        if (!EGL14.eglChooseConfig(display, wishes, 0, found, 0, found.size, count, 0)) throw LookGraphicsException("config", EGL14.eglGetError())
        fun EGLConfig.size(of: Int) = IntArray(1).also { EGL14.eglGetConfigAttrib(display, this, of, it, 0) }[0]
        // Eight bits a color and nothing else: no transparency, no depth, no smoothing.
        return found.take(count[0]).filterNotNull().filter { it.size(EGL14.EGL_RED_SIZE) == 8 }
            .minByOrNull { it.size(EGL14.EGL_ALPHA_SIZE) + it.size(EGL14.EGL_DEPTH_SIZE) + it.size(EGL14.EGL_STENCIL_SIZE) + 100 * it.size(EGL14.EGL_SAMPLES) }
            ?: throw LookGraphicsException("config", 0)
    }

    private fun close() {
        if (isEnded) return
        isEnded = true
        handler.removeCallbacks(next)
        drawn = null
        if (display == EGL14.EGL_NO_DISPLAY) return
        // The textures and programs go with the context.
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
        if (glContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, glContext)
        // Not eglTerminate: Android's own drawing uses the same display.
        EGL14.eglReleaseThread()
    }

    private companion object {
        /** Fifteen pictures a second. The waves move about one pixel in that time. */
        const val PICTURE_MS = 1000L / 15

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

/** A scene on the graphics chip: its textures, its cells and the program that draws them. */
private class DrawnLook(context: Context, val scene: LookScene, isRtl: Boolean) {
    private val program = program(context, if (scene.isGlow) R.raw.look_glow else R.raw.look_shaded)
    private val textures = IntArray(3)
    private val buffers = IntArray(2)
    private val list = IntArray(1)
    private val waves = scene.request.choice.pattern.waves
    private val side = if (isRtl) -1f else 1f
    private val wavesAt = at("waves")
    private val reachesAt = at("reaches")
    private val rowsAt = at("rows")
    private val waveValues = FloatArray(WAVES * 3)
    private val reachValues = FloatArray(WAVES * 2)

    // In a table of 256 or 512 rows the first color is in the middle of the first row.
    private val tables = scene.colors.size / LookScene.COLOR_WIDTH / 256
    private val rowTimes = (if (scene.isGlow) 255f else 255.75f) / (256 * tables)

    init {
        GLES30.glUseProgram(program)
        GLES30.glGenTextures(textures.size, textures, 0)
        texture(0, "pattern", GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        tenBits(scene.pattern, scene.patternWidth, scene.patternHeight)
        texture(1, "colors", GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        tenBits(scene.colors, LookScene.COLOR_WIDTH, 256 * tables)
        scene.noise?.let {
            texture(2, "noise", GLES30.GL_NEAREST, GLES30.GL_REPEAT)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RG8, 256, 256, 0, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, room(it.size).put(it).rewind())
        }

        GLES30.glGenVertexArrays(1, list, 0)
        GLES30.glBindVertexArray(list[0])
        GLES30.glGenBuffers(buffers.size, buffers, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[0])
        val points = room(scene.points.size * 4).also { it.asFloatBuffer().put(scene.points) }
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, points.capacity(), points, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffers[1])
        val triangles = room(scene.triangles.size * 2).also { it.asShortBuffer().put(scene.triangles) }
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, triangles.capacity(), triangles, GLES30.GL_STATIC_DRAW)

        val picture = scene.request.picture
        GLES30.glUniform4f(at("area"), scene.left.toFloat(), scene.top.toFloat(), scene.width.toFloat(), scene.height.toFloat())
        GLES30.glUniform2f(at("picture"), picture.width.toFloat(), picture.height.toFloat())
        GLES30.glUniform4fv(at("toPattern"), 1, scene.toPattern, 0)
        GLES30.glUniform1f(at("skip"), if (scene.isGlow) (scene.stepX - 1) / 2f else 0f)
        GLES30.glUniform1f(at("side"), side)
        val error = GLES30.glGetError()
        if (error != GLES30.GL_NO_ERROR) {
            release()
            throw LookGraphicsException("upload", error)
        }
    }

    fun draw(tempo: LookTempo) {
        GLES30.glViewport(0, 0, scene.bufferWidth, scene.bufferHeight)
        clear(scene.page)
        if (scene.hasColumn) {
            val from = (scene.columnFrom - scene.left).coerceIn(0, scene.width) / scene.stepX
            val to = (scene.columnTo - scene.left).coerceIn(0, scene.width) / scene.stepX
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(if (side > 0) from else scene.bufferWidth - to, 0, to - from, scene.bufferHeight)
            clear(scene.columnPage)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        }
        waves.forEachIndexed { i, wave ->
            waveValues[i * 3] = (wave.across * 2 * PI / SCREEN_WIDTH).toFloat()
            waveValues[i * 3 + 1] = (wave.down * 2 * PI / SCREEN_HEIGHT).toFloat()
            waveValues[i * 3 + 2] = tempo.angle(wave)
            reachValues[i * 2] = wave.reachX * tempo.share
            reachValues[i * 2 + 1] = wave.reachY * tempo.share
        }
        GLES30.glUniform3fv(wavesAt, WAVES, waveValues, 0)
        GLES30.glUniform2fv(reachesAt, WAVES, reachValues, 0)
        cells(table = 0, from = 0, count = scene.plainCorners)
        cells(table = 1, from = scene.plainCorners, count = scene.triangles.size - scene.plainCorners)
    }

    private fun cells(table: Int, from: Int, count: Int) {
        if (count == 0) return
        GLES30.glUniform2f(rowsAt, rowTimes, (0.5f + 256 * table) / (256 * tables))
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_SHORT, from * 2)
    }

    fun release() {
        GLES30.glDeleteTextures(textures.size, textures, 0)
        GLES30.glDeleteBuffers(buffers.size, buffers, 0)
        GLES30.glDeleteVertexArrays(1, list, 0)
        GLES30.glDeleteProgram(program)
    }

    private fun clear(argb: Int) {
        GLES30.glClearColor((argb shr 16 and 255) / 255f, (argb shr 8 and 255) / 255f, (argb and 255) / 255f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    private fun at(name: String) = GLES30.glGetUniformLocation(program, name)

    private fun texture(unit: Int, name: String, filter: Int, edge: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[unit])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, edge)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, edge)
        GLES30.glUniform1i(at(name), unit)
    }

    private fun tenBits(values: IntArray, width: Int, height: Int) {
        val bytes = room(values.size * 4).also { it.asIntBuffer().put(values) }
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGB10_A2, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, bytes)
    }

    private companion object {
        const val WAVES = 3
        const val SCREEN_WIDTH = 1920
        const val SCREEN_HEIGHT = 1080

        fun room(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

        fun program(context: Context, fragment: Int): Int {
            val program = GLES30.glCreateProgram()
            for ((type, file) in listOf(GLES30.GL_VERTEX_SHADER to R.raw.look_place, GLES30.GL_FRAGMENT_SHADER to fragment)) {
                val shader = GLES30.glCreateShader(type)
                GLES30.glShaderSource(shader, context.resources.openRawResource(file).use { it.readBytes().decodeToString() })
                GLES30.glCompileShader(shader)
                GLES30.glAttachShader(program, shader)
                // It goes when the program goes.
                GLES30.glDeleteShader(shader)
            }
            GLES30.glLinkProgram(program)
            val linked = IntArray(1).also { GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, it, 0) }
            if (linked[0] == 0) {
                val why = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                throw LookGraphicsException("program $why", 0)
            }
            return program
        }
    }
}
