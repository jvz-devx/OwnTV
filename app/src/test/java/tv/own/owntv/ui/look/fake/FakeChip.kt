package tv.own.owntv.ui.look.fake

import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer

/**
 * A graphics chip that draws nothing but tracks OpenGL ES 3.0 objects (textures, buffers, VAOs, FBOs, programs),
 * LUT uploads, OOM failures, and surface draws. For OnFakeChip.
 */
object Chip {
    /** [content]: a number for what is in it. 0: nothing uploaded or drawn yet. */
    class Texture(var width: Int = 0, var height: Int = 0, var content: Int = 0)

    val textures = HashMap<Int, Texture>()
    val buffers = HashSet<Int>()
    val lists = HashSet<Int>()
    val framebuffers = HashSet<Int>()
    val programs = HashSet<Int>()
    private val fboTextures = HashMap<Int, Int>()
    private val fboRenderbuffers = HashSet<Int>()
    private val selected = IntArray(32)
    private var unit = 0
    private var names = 1
    private var error = 0
    private var activeProgram = 0

    /** Where it draws: 0 is the surface. */
    private var target = 0

    /** Whether this fake GPU advertises float color targets (EXT_color_buffer_float). */
    var hasFloatTargets = true

    /** There is no room any more for a texture of which this is true. */
    var isFull: (width: Int) -> Boolean = { false }

    /** So long it is busy with a glFinish() call. */
    var busyMs = 0L

    /** Bytes that were handed over. */
    var uploaded = 0L

    /** Content hash of the most recently uploaded RGB10_A2 LUT texture. */
    var lutHash = 0
        private set

    /** The pictures on the surface, surface draw calls, and frames that failed to draw cleanly. */
    var pictures = 0
    var drawsOnSurface = 0
    var black = 0
    private var drewOnSurface = false
    private var clearedSurface = false
    private var isBlack = false

    fun reset() {
        textures.clear()
        buffers.clear()
        lists.clear()
        framebuffers.clear()
        programs.clear()
        fboTextures.clear()
        fboRenderbuffers.clear()
        selected.fill(0)
        unit = 0
        error = 0
        activeProgram = 0
        target = 0
        hasFloatTargets = true
        isFull = { false }
        busyMs = 0
        uploaded = 0
        lutHash = 0
        pictures = 0
        drawsOnSurface = 0
        black = 0
        drewOnSurface = false
        clearedSurface = false
        isBlack = false
    }

    fun name() = names++
    fun error() = error.also { error = 0 }

    fun unit(i: Int) {
        if (i in selected.indices) unit = i
    }

    fun select(texture: Int) {
        selected[unit] = texture
    }

    fun forgetTexture(texture: Int) {
        if (texture == 0) return
        textures -= texture
        for (i in selected.indices) if (selected[i] == texture) selected[i] = 0
    }

    fun forgetFramebuffer(fbo: Int) {
        if (fbo == 0) return
        framebuffers -= fbo
        fboTextures -= fbo
        fboRenderbuffers -= fbo
        if (target == fbo) target = 0
    }

    fun createProgram(): Int = name().also { programs += it }

    fun deleteProgram(program: Int) {
        if (program == 0) return
        programs -= program
        if (activeProgram == program) activeProgram = 0
    }

    fun useProgram(program: Int) {
        activeProgram = program
    }

    fun room(width: Int, height: Int) {
        if (isFull(width)) {
            error = OUT_OF_MEMORY
            return
        }
        textures[selected[unit]] = Texture(width, height)
    }

    fun put(from: Int, width: Int, height: Int, type: Int, values: Buffer?) {
        if (values == null) return
        val bytesPerTexel = when (type) {
            GL_UNSIGNED_BYTE -> 1L
            GL_FLOAT -> 16L
            else -> 4L
        }
        uploaded += width * height * bytesPerTexel
        val texture = textures[selected[unit]] ?: return
        var hash = if (from == 0) 0 else texture.content
        when (values) {
            is ByteBuffer -> {
                val dup = values.duplicate().order(values.order())
                if (type == GL_UNSIGNED_INT_2_10_10_10_REV) {
                    val ints = dup.asIntBuffer()
                    val n = minOf(width * height, ints.remaining())
                    for (i in 0 until n) hash = hash * 31 + ints.get()
                } else {
                    val n = minOf(width * height * bytesPerTexel.toInt(), dup.remaining())
                    var i = 0
                    while (i < n) {
                        hash = hash * 31 + dup.get(dup.position() + i)
                        i += maxOf(1, n / 256)
                    }
                }
            }
            is IntBuffer -> {
                val dup = values.duplicate()
                val n = minOf(width * height, dup.remaining())
                for (i in 0 until n) hash = hash * 31 + dup.get()
            }
            is FloatBuffer -> {
                val dup = values.duplicate()
                val n = minOf(width * height, dup.remaining())
                for (i in 0 until n) hash = hash * 31 + dup.get().toBits()
            }
        }
        if (from + height >= texture.height && hash == 0) hash = 1
        texture.content = hash
        if (type == GL_UNSIGNED_INT_2_10_10_10_REV && texture.height > 1) {
            lutHash = hash
        }
    }

    fun target(frame: Int) {
        target = frame
    }

    fun attachTexture(texture: Int) {
        if (target != 0) fboTextures[target] = texture
    }

    fun attachRenderbuffer() {
        if (target != 0) fboRenderbuffers += target
    }

    fun isTargetComplete(): Boolean {
        if (target == 0) return true
        if (target in fboRenderbuffers) return true
        val tex = fboTextures[target] ?: return false
        return tex in textures
    }

    fun clear(what: Int) {
        if (target == 0 && (what and GL_COLOR_BUFFER_BIT) != 0) clearedSurface = true
    }

    fun draw() {
        if (activeProgram == 0 || activeProgram !in programs) {
            if (target == 0) isBlack = true
            return
        }
        if (target == 0) {
            drewOnSurface = true
            drawsOnSurface++
        } else {
            fboTextures[target]?.let { textures[it]?.content = 1 }
        }
    }

    fun show() {
        pictures++
        if (isBlack || (!drewOnSurface && !clearedSurface)) black++
        isBlack = false
        drewOnSurface = false
        clearedSurface = false
    }

    fun clearContext() {
        textures.clear()
        buffers.clear()
        lists.clear()
        framebuffers.clear()
        programs.clear()
        fboTextures.clear()
        fboRenderbuffers.clear()
        activeProgram = 0
        target = 0
    }

    private const val OUT_OF_MEMORY = 0x0505
    private const val GL_COLOR_BUFFER_BIT = 0x4000
    private const val GL_UNSIGNED_BYTE = 0x1401
    private const val GL_FLOAT = 0x1406
    private const val GL_UNSIGNED_INT_2_10_10_10_REV = 0x8368
}

private fun names(count: Int, to: IntArray, at: Int, made: MutableSet<Int>? = null) {
    for (i in at until at + count) to[i] = Chip.name().also { made?.add(it) }
}

@Suppress("UNUSED_PARAMETER", "FunctionName")
object GLES30 {
    @JvmStatic fun glGetError() = Chip.error()
    @JvmStatic fun glGetString(name: Int): String = when (name) {
        0x1F03 -> if (Chip.hasFloatTargets) "GL_EXT_color_buffer_float GL_EXT_color_buffer_half_float" else ""
        0x1F02 -> "OpenGL ES 3.0 Fake"
        else -> "Fake"
    }
    @JvmStatic fun glGetIntegerv(pname: Int, params: IntArray, offset: Int) { params[offset] = 0 }
    @JvmStatic fun glFinish() { if (Chip.busyMs > 0) Thread.sleep(Chip.busyMs) }
    @JvmStatic fun glPixelStorei(pname: Int, param: Int) = Unit

    @JvmStatic fun glGenTextures(count: Int, to: IntArray, at: Int) = names(count, to, at)
    @JvmStatic fun glDeleteTextures(count: Int, from: IntArray, at: Int) = (at until at + count).forEach { Chip.forgetTexture(from[it]) }
    @JvmStatic fun glActiveTexture(unit: Int) = Chip.unit(unit - 0x84C0)
    @JvmStatic fun glBindTexture(kind: Int, texture: Int) = Chip.select(texture)
    @JvmStatic fun glTexParameteri(kind: Int, name: Int, value: Int) = Unit
    @JvmStatic fun glTexStorage2D(kind: Int, levels: Int, format: Int, width: Int, height: Int) = Chip.room(width, height)
    @JvmStatic fun glTexImage2D(kind: Int, level: Int, internalFormat: Int, width: Int, height: Int, border: Int, format: Int, type: Int, values: Buffer?) {
        Chip.room(width, height)
        if (values != null) Chip.put(0, width, height, type, values)
    }
    @JvmStatic fun glTexSubImage2D(kind: Int, level: Int, x: Int, y: Int, width: Int, height: Int, format: Int, type: Int, values: Buffer?) =
        Chip.put(y, width, height, type, values)

    @JvmStatic fun glGenBuffers(count: Int, to: IntArray, at: Int) = names(count, to, at, Chip.buffers)
    @JvmStatic fun glDeleteBuffers(count: Int, from: IntArray, at: Int) = (at until at + count).forEach { if (from[it] != 0) Chip.buffers -= from[it] }
    @JvmStatic fun glBindBuffer(kind: Int, buffer: Int) = Unit
    @JvmStatic fun glBindBufferBase(kind: Int, index: Int, buffer: Int) = Unit
    @JvmStatic fun glBufferData(kind: Int, size: Int, values: Buffer?, use: Int) { Chip.uploaded += size }
    @JvmStatic fun glBufferSubData(kind: Int, offset: Int, size: Int, values: Buffer?) { Chip.uploaded += size }

    @JvmStatic fun glGenVertexArrays(count: Int, to: IntArray, at: Int) = names(count, to, at, Chip.lists)
    @JvmStatic fun glDeleteVertexArrays(count: Int, from: IntArray, at: Int) = (at until at + count).forEach { if (from[it] != 0) Chip.lists -= from[it] }
    @JvmStatic fun glBindVertexArray(list: Int) = Unit
    @JvmStatic fun glEnableVertexAttribArray(at: Int) = Unit
    @JvmStatic fun glVertexAttribPointer(at: Int, size: Int, type: Int, isWhole: Boolean, step: Int, from: Int) = Unit
    @JvmStatic fun glVertexAttribDivisor(index: Int, divisor: Int) = Unit

    @JvmStatic fun glGenTransformFeedbacks(count: Int, to: IntArray, at: Int) = names(count, to, at)
    @JvmStatic fun glDeleteTransformFeedbacks(count: Int, from: IntArray, at: Int) = Unit
    @JvmStatic fun glBindTransformFeedback(kind: Int, id: Int) = Unit
    @JvmStatic fun glBeginTransformFeedback(primitiveMode: Int) = Unit
    @JvmStatic fun glEndTransformFeedback() = Unit
    @JvmStatic fun glTransformFeedbackVaryings(program: Int, varyings: Array<String>, bufferMode: Int) = Unit

    @JvmStatic fun glGenFramebuffers(count: Int, to: IntArray, at: Int) = names(count, to, at, Chip.framebuffers)
    @JvmStatic fun glDeleteFramebuffers(count: Int, from: IntArray, at: Int) = (at until at + count).forEach { Chip.forgetFramebuffer(from[it]) }
    @JvmStatic fun glBindFramebuffer(kind: Int, frame: Int) = Chip.target(frame)
    @JvmStatic fun glFramebufferTexture2D(kind: Int, part: Int, texture: Int, name: Int, level: Int) = Chip.attachTexture(name)
    @JvmStatic fun glInvalidateFramebuffer(kind: Int, numAttachments: Int, attachments: IntArray, offset: Int) = Unit
    @JvmStatic fun glGenRenderbuffers(count: Int, to: IntArray, at: Int) = names(count, to, at)
    @JvmStatic fun glDeleteRenderbuffers(count: Int, from: IntArray, at: Int) = Unit
    @JvmStatic fun glBindRenderbuffer(kind: Int, buffer: Int) = Unit
    @JvmStatic fun glRenderbufferStorage(kind: Int, format: Int, width: Int, height: Int) = Unit
    @JvmStatic fun glFramebufferRenderbuffer(kind: Int, part: Int, what: Int, buffer: Int) = Chip.attachRenderbuffer()
    @JvmStatic fun glCheckFramebufferStatus(kind: Int) = if (Chip.isTargetComplete()) 0x8CD5 else 0

    @JvmStatic fun glCreateProgram() = Chip.createProgram()
    @JvmStatic fun glDeleteProgram(program: Int) = Chip.deleteProgram(program)
    @JvmStatic fun glCreateShader(kind: Int) = Chip.name()
    @JvmStatic fun glDeleteShader(shader: Int) = Unit
    @JvmStatic fun glShaderSource(shader: Int, text: String) = Unit
    @JvmStatic fun glCompileShader(shader: Int) = Unit
    @JvmStatic fun glGetShaderiv(shader: Int, name: Int, to: IntArray, at: Int) { to[at] = 1 }
    @JvmStatic fun glGetShaderInfoLog(shader: Int) = ""
    @JvmStatic fun glAttachShader(program: Int, shader: Int) = Unit
    @JvmStatic fun glLinkProgram(program: Int) = Unit
    @JvmStatic fun glProgramParameteri(program: Int, pname: Int, value: Int) = Unit
    @JvmStatic fun glProgramBinary(program: Int, binaryFormat: Int, binary: Buffer, length: Int) = Unit
    @JvmStatic fun glGetProgramBinary(program: Int, bufSize: Int, length: IntArray, lengthOffset: Int, binaryFormat: IntArray, binaryFormatOffset: Int, binary: Buffer) { length[lengthOffset] = 0 }
    @JvmStatic fun glGetProgramiv(program: Int, name: Int, to: IntArray, at: Int) { to[at] = 1 }
    @JvmStatic fun glGetProgramInfoLog(program: Int) = ""
    @JvmStatic fun glUseProgram(program: Int) = Chip.useProgram(program)
    @JvmStatic fun glGetUniformLocation(program: Int, name: String) = 0
    @JvmStatic fun glUniform1i(at: Int, a: Int) = Unit
    @JvmStatic fun glUniform1f(at: Int, a: Float) = Unit
    @JvmStatic fun glUniform2f(at: Int, a: Float, b: Float) = Unit
    @JvmStatic fun glUniform3f(at: Int, a: Float, b: Float, c: Float) = Unit
    @JvmStatic fun glUniform4f(at: Int, a: Float, b: Float, c: Float, d: Float) = Unit
    @JvmStatic fun glUniform1fv(at: Int, count: Int, values: FloatArray, from: Int) = Unit
    @JvmStatic fun glUniform2fv(at: Int, count: Int, values: FloatArray, from: Int) = Unit
    @JvmStatic fun glUniform3fv(at: Int, count: Int, values: FloatArray, from: Int) = Unit
    @JvmStatic fun glUniform4fv(at: Int, count: Int, values: FloatArray, from: Int) = Unit

    @JvmStatic fun glEnable(what: Int) = Unit
    @JvmStatic fun glDisable(what: Int) = Unit
    @JvmStatic fun glBlendEquation(mode: Int) = Unit
    @JvmStatic fun glBlendFunc(sfactor: Int, dfactor: Int) = Unit
    @JvmStatic fun glStencilFunc(func: Int, ref: Int, mask: Int) = Unit
    @JvmStatic fun glStencilOp(fail: Int, zfail: Int, zpass: Int) = Unit
    @JvmStatic fun glClearStencil(s: Int) = Unit
    @JvmStatic fun glScissor(x: Int, y: Int, width: Int, height: Int) = Unit
    @JvmStatic fun glViewport(x: Int, y: Int, width: Int, height: Int) = Unit
    @JvmStatic fun glClearColor(red: Float, green: Float, blue: Float, alpha: Float) = Unit
    @JvmStatic fun glClear(what: Int) = Chip.clear(what)
    @JvmStatic fun glDrawElements(kind: Int, count: Int, type: Int, from: Int) = Chip.draw()
    @JvmStatic fun glDrawArrays(kind: Int, from: Int, count: Int) = Chip.draw()
    @JvmStatic fun glDrawArraysInstanced(kind: Int, from: Int, count: Int, instanceCount: Int) = Chip.draw()
    @JvmStatic fun glFenceSync(what: Int, flags: Int) = 1L
    @JvmStatic fun glClientWaitSync(fence: Long, flags: Int, nanos: Long) = 0x911C
    @JvmStatic fun glDeleteSync(fence: Long) = Unit
}

class EGLDisplay
class EGLConfig
class EGLContext
class EGLSurface

@Suppress("UNUSED_PARAMETER", "FunctionName", "PropertyName")
object EGL14 {
    @JvmField val EGL_NO_DISPLAY = EGLDisplay()
    @JvmField val EGL_NO_CONTEXT = EGLContext()
    @JvmField val EGL_NO_SURFACE = EGLSurface()
    private val display = EGLDisplay()

    @JvmStatic fun eglGetError() = 0x3000
    @JvmStatic fun eglGetDisplay(which: Int) = display
    @JvmStatic fun eglInitialize(display: EGLDisplay, major: IntArray, at: Int, minor: IntArray, there: Int) = true
    @JvmStatic fun eglQueryString(display: EGLDisplay, name: Int) = ""
    @JvmStatic fun eglChooseConfig(display: EGLDisplay, wishes: IntArray, at: Int, to: Array<EGLConfig?>, from: Int, most: Int, count: IntArray, there: Int): Boolean {
        to[from] = EGLConfig()
        count[there] = 1
        return true
    }
    @JvmStatic fun eglGetConfigAttrib(display: EGLDisplay, config: EGLConfig, name: Int, to: IntArray, at: Int): Boolean {
        to[at] = 8
        return true
    }
    @JvmStatic fun eglCreateContext(display: EGLDisplay, config: EGLConfig, shared: EGLContext, wishes: IntArray, at: Int) = EGLContext()
    @JvmStatic fun eglCreatePbufferSurface(display: EGLDisplay, config: EGLConfig, wishes: IntArray, at: Int) = EGLSurface()
    @JvmStatic fun eglCreateWindowSurface(display: EGLDisplay, config: EGLConfig, window: Any, wishes: IntArray, at: Int) = EGLSurface()
    @JvmStatic fun eglMakeCurrent(display: EGLDisplay, draw: EGLSurface, read: EGLSurface, context: EGLContext) = true
    @JvmStatic fun eglDestroySurface(display: EGLDisplay, surface: EGLSurface) = true
    @JvmStatic fun eglDestroyContext(display: EGLDisplay, context: EGLContext): Boolean {
        Chip.clearContext()
        return true
    }
    @JvmStatic fun eglReleaseThread() = true

    /** It always has the size that was asked for. */
    @JvmStatic fun eglQuerySurface(display: EGLDisplay, surface: EGLSurface, name: Int, to: IntArray, at: Int): Boolean {
        to[at] = if (name == 0x3057) width else height
        return true
    }
    @JvmStatic fun eglSwapBuffers(display: EGLDisplay, surface: EGLSurface): Boolean {
        Chip.show()
        return true
    }

    var width = 0
    var height = 0
}
