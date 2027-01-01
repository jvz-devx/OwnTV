package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import android.view.KeyEvent
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import tv.own.owntv.BuildConfig

/*
 * Shared contract and low-level OpenGL ES 3.0 helpers for live backgrounds (Glow, Flow).
 * Everything here runs on LookThread; nothing blocks the main thread and draw() allocates zero objects.
 */

internal interface LookLive {
    val lean: LookLean
    val pattern: LookPattern
    val level: LookLevel
    val isWarm: Boolean
    val isChanging: Boolean
    val wantsHalfRate: Boolean
    val drawsColumn: Boolean

    /** Minimum delay between frames at rest (0 = every vsync; e.g. 50 ms = 20 Hz for slow resting light drift). */
    val restIntervalMs: Long get() = 0L

    /** Number of small incremental warm-up steps before [finishWarm]. */
    val warmSteps: Int

    /** Runs one incremental warm-up piece on LookThread. */
    fun warmStep(step: Int)

    /** Finalises warm-up, chooses/caches [level], and returns true if this device can run the live look. */
    fun finishWarm(preferences: LookPreferences, isSmall: Boolean): Boolean

    /** Applies new colors, theme, or column geometry without rebuilding shaders or meshes. */
    fun updateStyle(style: LookStyle)

    /** Updates whether the active screen has a side column beside the menu. */
    fun setColumn(hasColumn: Boolean)

    /** Applies or clears the film/show [hue] tint. */
    fun setTint(hue: LookHue?)

    /** Jumps cleanly to the resting pose of [page] when a fresh surface opens. */
    fun stand(page: LookPage, hasColumn: Boolean)

    /** Starts an interruptible directional transition from [from] to [to]. */
    fun go(from: LookPage?, to: LookPage, hasColumn: Boolean)

    /** Advances simulation by [dtSec] and draws one frame to the active window surface. */
    fun draw(dtSec: Float, width: Int, height: Int, isRtl: Boolean, moving: Boolean)

    /** Records one measured change-frame duration in ms. */
    fun tookFrame(ms: Float)

    /** Evaluates the change that just settled; returns true when [level] permanently dropped. */
    fun endChange(preferences: LookPreferences): Boolean

    /** Releases offscreen FBOs when video covers the screen (surface detached), keeping shaders/meshes warm. */
    fun releaseTargets()

    /** Releases all GL resources owned by this live renderer. */
    fun release()
}

/** Bounded displacement in scene coordinates. Ease in quickly, then settle more slowly. */
internal class LookLean {
    var x = 0f
        private set
    var y = 0f
        private set

    fun clear() {
        x = 0f
        y = 0f
    }

    fun step(code: Int, rtl: Boolean, dt: Float) {
        if (code == 0 && x == 0f && y == 0f) return
        val right = if (rtl) -1f else 1f
        val dx = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -right
            KeyEvent.KEYCODE_DPAD_RIGHT -> right
            else -> 0f
        }
        val dy = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> -1f
            KeyEvent.KEYCODE_DPAD_DOWN -> 1f
            else -> 0f
        }
        val blend = 1f - kotlin.math.exp(-dt * if (code == 0) 6f else 12f)
        x += (dx - x) * blend
        y += (dy - y) * blend
        if (code == 0 && kotlin.math.abs(x) + kotlin.math.abs(y) < 0.001f) clear()
    }
}

/** An offscreen 2D texture + framebuffer pair owned by a [LookLive]. */
internal class GlTarget(
    val width: Int,
    val height: Int,
    val texture: Int,
    val framebuffer: Int,
) {
    fun bind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, width, height)
    }

    fun release() {
        val ids = intArrayOf(framebuffer, texture)
        GLES30.glDeleteFramebuffers(1, ids, 0)
        GLES30.glDeleteTextures(1, ids, 1)
    }
}

/** Shared OpenGL ES 3.0 builders used by live renderers on LookThread. */
internal object GlLive {
    /** Probes real FBO completeness for R16F, RG16F and RGBA16F color attachments on this GPU. */
    fun probeFloatTargets(): Boolean {
        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        if (!exts.contains("EXT_color_buffer_float") && !exts.contains("EXT_color_buffer_half_float")) {
            return false
        }
        val formats = intArrayOf(GLES30.GL_R16F, GLES30.GL_RG16F, GLES30.GL_RGBA16F)
        val fbo = IntArray(1)
        val tex = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glGenTextures(1, tex, 0)
        var ok = true
        try {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
            for (fmt in formats) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D, 0, fmt, 4, 4, 0,
                    if (fmt == GLES30.GL_R16F) GLES30.GL_RED else if (fmt == GLES30.GL_RG16F) GLES30.GL_RG else GLES30.GL_RGBA,
                    GLES30.GL_HALF_FLOAT, null,
                )
                GLES30.glFramebufferTexture2D(
                    GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0,
                )
                if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE ||
                    GLES30.glGetError() != GLES30.GL_NO_ERROR
                ) {
                    ok = false
                    break
                }
            }
        } catch (_: Throwable) {
            ok = false
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            GLES30.glDeleteTextures(1, tex, 0)
            repeat(4) { if (GLES30.glGetError() == GLES30.GL_NO_ERROR) return@repeat }
        }
        return ok
    }

    /** Creates an immutable-storage 2D texture and attaches it to a framebuffer. */
    fun target(
        width: Int,
        height: Int,
        internalFormat: Int,
        filter: Int = GLES30.GL_LINEAR,
        wrap: Int = GLES30.GL_CLAMP_TO_EDGE,
    ): GlTarget {
        val tex = IntArray(1)
        val fbo = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, internalFormat, width, height)

        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0,
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            GLES30.glDeleteTextures(1, tex, 0)
            throw LookGraphicsException("target ${width}x$height", status)
        }
        return GlTarget(width, height, tex[0], fbo[0])
    }

    /**
     * Links a GLSL ES 3.00 program from raw resources, using cached program binaries on disk when the GPU
     * supports `GL_NUM_PROGRAM_BINARY_FORMATS > 0`. Optional [tfVaryings] registers interleaved transform feedback.
     */
    fun linkProgram(
        context: Context,
        vertexRes: Int,
        fragmentRes: Int,
        tfVaryings: Array<String>? = null,
    ): Int {
        val program = GLES30.glCreateProgram()
        val canBinary = tfVaryings == null && supportsProgramBinary()
        val cacheFile = if (canBinary) binaryCacheFile(context, vertexRes, fragmentRes) else null

        if (cacheFile != null && tryLoadBinary(program, cacheFile)) {
            return program
        }

        val vs = compileShader(context, GLES30.GL_VERTEX_SHADER, vertexRes)
        val fs = try {
            compileShader(context, GLES30.GL_FRAGMENT_SHADER, fragmentRes)
        } catch (t: Throwable) {
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteProgram(program)
            throw t
        }

        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        if (tfVaryings != null) {
            GLES30.glTransformFeedbackVaryings(program, tfVaryings, GLES30.GL_INTERLEAVED_ATTRIBS)
        }
        if (canBinary) {
            GLES30.glProgramParameteri(program, GLES30.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GLES30.GL_TRUE)
        }
        GLES30.glLinkProgram(program)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        val linked = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            val info = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            throw LookGraphicsException("link $info", 0)
        }
        if (cacheFile != null) saveBinary(program, cacheFile)
        return program
    }

    private fun compileShader(context: Context, type: Int, rawRes: Int): Int {
        val src = context.resources.openRawResource(rawRes).use { it.readBytes().decodeToString() }
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val info = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw LookGraphicsException("shader $info", 0)
        }
        return shader
    }

    private fun supportsProgramBinary(): Boolean {
        val count = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_NUM_PROGRAM_BINARY_FORMATS, count, 0)
        return count[0] > 0 && GLES30.glGetError() == GLES30.GL_NO_ERROR
    }

    private fun binaryCacheFile(context: Context, vRes: Int, fRes: Int): File? {
        val renderer = GLES30.glGetString(GLES30.GL_RENDERER).orEmpty()
        val version = GLES30.glGetString(GLES30.GL_VERSION).orEmpty()
        val key = "${renderer}_${version}_${vRes}_${fRes}".hashCode()
        // The folder of the installed app is another one after every install, also when the version stays the same.
        val installed = "i_" + Integer.toHexString("${context.applicationInfo.sourceDir}_${BuildConfig.VERSION_CODE}".hashCode())
        val all = File(context.cacheDir, "look-bin")
        val dir = File(all, installed)
        if (!dir.exists()) {
            all.listFiles()?.forEach { it.deleteRecursively() }
            if (!dir.mkdirs()) return null
        }
        return File(dir, "p_${Integer.toHexString(key)}.bin")
    }

    private fun tryLoadBinary(program: Int, file: File): Boolean {
        if (!file.isFile || file.length() <= 4L || file.length() > 4 * 1024 * 1024L) return false
        return try {
            val bytes = file.readBytes()
            val header = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN)
            val format = header.int
            val dataLen = bytes.size - 4
            val direct = ByteBuffer.allocateDirect(dataLen).order(ByteOrder.nativeOrder())
            direct.put(bytes, 4, dataLen)
            direct.flip()
            GLES30.glProgramBinary(program, format, direct, dataLen)
            val linked = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0)
            val ok = linked[0] != 0 && GLES30.glGetError() == GLES30.GL_NO_ERROR
            if (!ok) {
                file.delete()
                repeat(4) { if (GLES30.glGetError() == GLES30.GL_NO_ERROR) return@repeat }
            }
            ok
        } catch (_: Throwable) {
            file.delete()
            false
        }
    }

    private fun saveBinary(program: Int, file: File) {
        try {
            val lenArr = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_PROGRAM_BINARY_LENGTH, lenArr, 0)
            val len = lenArr[0]
            if (len <= 0 || len > 4 * 1024 * 1024) return
            val direct = ByteBuffer.allocateDirect(len).order(ByteOrder.nativeOrder())
            val outLen = IntArray(1)
            val format = IntArray(1)
            GLES30.glGetProgramBinary(program, len, outLen, 0, format, 0, direct)
            if (outLen[0] <= 0 || GLES30.glGetError() != GLES30.GL_NO_ERROR) return
            val bytes = ByteArray(4 + outLen[0])
            ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(format[0])
            direct.rewind()
            direct.get(bytes, 4, outLen[0])
            file.writeBytes(bytes)
        } catch (t: Throwable) {
            Log.d(LOOK_TAG, "program binary not saved: ${t.message}")
        }
    }

    fun bindTex(unit: Int, texture: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
    }

    fun clearArgb(argb: Int) {
        GLES30.glClearColor(
            (argb shr 16 and 255) / 255f,
            (argb shr 8 and 255) / 255f,
            (argb and 255) / 255f,
            1f,
        )
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    /**
     * Times [draw] (which receives the target FBO id to draw its final screen pass into) on an offscreen
     * [width]x[height] RGBA8 target and returns the fastest of [times] passes in ms.
     */
    inline fun timeOffscreen(width: Int, height: Int, times: Int, draw: (fbo: Int) -> Unit): Float {
        val bench = target(width, height, GLES30.GL_RGBA8)
        return try {
            GLES30.glFinish()
            var best = Float.MAX_VALUE
            repeat(times) {
                val start = System.nanoTime()
                draw(bench.framebuffer)
                GLES30.glFinish()
                best = minOf(best, (System.nanoTime() - start) / 1_000_000f)
            }
            best
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            bench.release()
            LookChip.check("timeOffscreen")
        }
    }
}
