package tv.own.owntv.ui.look.fake

import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.IntBuffer

/**
 * A graphics chip that draws nothing but knows what it would draw with: which textures there are, what was put in them and
 * which ones are selected. For OnFakeChip.
 */
object Chip {
    /** [content]: a number for what is in it. 0: nothing, so whoever draws with it draws black. */
    class Texture(var width: Int = 0, var height: Int = 0, var content: Int = 0)

    val textures = HashMap<Int, Texture>()
    val buffers = HashSet<Int>()
    val lists = HashSet<Int>()
    private val selected = IntArray(32)
    private var unit = 0
    private var names = 1
    private var error = 0

    /** Where it draws: 0 is the surface. */
    private var target = 0
    private var painted = 0

    /** There is no room any more for a texture of which this is true. */
    var isFull: (width: Int) -> Boolean = { false }

    /** So long it is busy with a picture that nobody sees. */
    var busyMs = 0L

    /** Bytes that were handed over. */
    var uploaded = 0L

    /** The pictures on the surface, which of them had something missing, and what the last one had its colors from. */
    var pictures = 0
    var black = 0
    var colors = 0
    private var isBlack = false

    fun reset() {
        textures.clear()
        buffers.clear()
        lists.clear()
        selected.fill(0)
        unit = 0
        error = 0
        target = 0
        painted = 0
        isFull = { false }
        busyMs = 0
        uploaded = 0
        pictures = 0
        black = 0
        colors = 0
        isBlack = false
    }

    fun name() = names++
    fun error() = error.also { error = 0 }

    fun unit(i: Int) {
        unit = i
    }

    fun select(texture: Int) {
        selected[unit] = texture
    }

    fun forget(texture: Int) {
        textures -= texture
        // As GL does it: what is gone is selected nowhere.
        for (i in selected.indices) if (selected[i] == texture) selected[i] = 0
    }

    fun room(width: Int, height: Int) {
        if (isFull(width)) {
            error = OUT_OF_MEMORY
            return
        }
        textures[selected[unit]] = Texture(width, height)
    }

    fun put(from: Int, width: Int, height: Int, values: IntBuffer) {
        uploaded += width * height * 4L
        val texture = textures[selected[unit]] ?: return
        for (i in 0 until width * height) texture.content = texture.content * 31 + values[i]
        if (from + height == texture.height && texture.content == 0) texture.content = 1
    }

    fun target(frame: Int) {
        target = frame
    }

    fun paintOn(texture: Int) {
        painted = texture
    }

    /** Draws with the textures at [units]. */
    fun draw(vararg units: Int) {
        val isMissing = units.any { (textures[selected[it]]?.content ?: 0) == 0 }
        if (target == 0) {
            isBlack = isBlack || isMissing
            colors = textures[selected[COLORS]]?.content ?: 0
        } else if (painted != 0) {
            // Two tables in a third.
            textures[painted]?.content = if (isMissing) 0 else units.fold(painted) { all, it -> all * 31 + textures.getValue(selected[it]).content }
        }
    }

    fun show() {
        pictures++
        if (isBlack) black++
        isBlack = false
    }

    /** The place of the colors: see LookChip. */
    const val COLORS = 4
    private const val OUT_OF_MEMORY = 0x0505
}

private fun names(count: Int, to: IntArray, at: Int, made: MutableSet<Int>? = null) {
    for (i in at until at + count) to[i] = Chip.name().also { made?.add(it) }
}

@Suppress("UNUSED_PARAMETER", "FunctionName")
object GLES30 {
    @JvmStatic fun glGetError() = Chip.error()
    @JvmStatic fun glGetString(name: Int) = "Fake"
    @JvmStatic fun glFinish() = Thread.sleep(Chip.busyMs)

    @JvmStatic fun glGenTextures(count: Int, to: IntArray, at: Int) = names(count, to, at)
    @JvmStatic fun glDeleteTextures(count: Int, from: IntArray, at: Int) = (at until at + count).forEach { Chip.forget(from[it]) }
    @JvmStatic fun glActiveTexture(unit: Int) = Chip.unit(unit - 0x84C0)
    @JvmStatic fun glBindTexture(kind: Int, texture: Int) = Chip.select(texture)
    @JvmStatic fun glTexParameteri(kind: Int, name: Int, value: Int) = Unit
    @JvmStatic fun glTexStorage2D(kind: Int, levels: Int, format: Int, width: Int, height: Int) = Chip.room(width, height)
    @JvmStatic fun glTexSubImage2D(kind: Int, level: Int, x: Int, y: Int, width: Int, height: Int, format: Int, type: Int, values: Buffer) =
        // The noise has half as many bytes, and what those are says nothing here.
        Chip.put(y, width, height, if (type == 0x1401) IntBuffer.allocate(width * height) else (values as ByteBuffer).duplicate().order(values.order()).asIntBuffer())

    @JvmStatic fun glGenBuffers(count: Int, to: IntArray, at: Int) = names(count, to, at, Chip.buffers)
    @JvmStatic fun glDeleteBuffers(count: Int, from: IntArray, at: Int) = (at until at + count).forEach { Chip.buffers -= from[it] }
    @JvmStatic fun glBindBuffer(kind: Int, buffer: Int) = Unit
    @JvmStatic fun glBufferData(kind: Int, size: Int, values: Buffer?, use: Int) { Chip.uploaded += size }
    @JvmStatic fun glGenVertexArrays(count: Int, to: IntArray, at: Int) = names(count, to, at, Chip.lists)
    @JvmStatic fun glDeleteVertexArrays(count: Int, from: IntArray, at: Int) = (at until at + count).forEach { Chip.lists -= from[it] }
    @JvmStatic fun glBindVertexArray(list: Int) = Unit
    @JvmStatic fun glEnableVertexAttribArray(at: Int) = Unit
    @JvmStatic fun glVertexAttribPointer(at: Int, size: Int, type: Int, isWhole: Boolean, step: Int, from: Int) = Unit

    @JvmStatic fun glGenFramebuffers(count: Int, to: IntArray, at: Int) = names(count, to, at)
    @JvmStatic fun glDeleteFramebuffers(count: Int, from: IntArray, at: Int) = Unit
    @JvmStatic fun glBindFramebuffer(kind: Int, frame: Int) = Chip.target(frame)
    @JvmStatic fun glFramebufferTexture2D(kind: Int, part: Int, texture: Int, name: Int, level: Int) = Chip.paintOn(name)
    @JvmStatic fun glGenRenderbuffers(count: Int, to: IntArray, at: Int) = names(count, to, at)
    @JvmStatic fun glDeleteRenderbuffers(count: Int, from: IntArray, at: Int) = Unit
    @JvmStatic fun glBindRenderbuffer(kind: Int, buffer: Int) = Unit
    @JvmStatic fun glRenderbufferStorage(kind: Int, format: Int, width: Int, height: Int) = Unit
    @JvmStatic fun glFramebufferRenderbuffer(kind: Int, part: Int, what: Int, buffer: Int) = Chip.paintOn(0)
    @JvmStatic fun glCheckFramebufferStatus(kind: Int) = 0x8CD5

    @JvmStatic fun glCreateProgram() = Chip.name()
    @JvmStatic fun glDeleteProgram(program: Int) = Unit
    @JvmStatic fun glCreateShader(kind: Int) = Chip.name()
    @JvmStatic fun glDeleteShader(shader: Int) = Unit
    @JvmStatic fun glShaderSource(shader: Int, text: String) = Unit
    @JvmStatic fun glCompileShader(shader: Int) = Unit
    @JvmStatic fun glAttachShader(program: Int, shader: Int) = Unit
    @JvmStatic fun glLinkProgram(program: Int) = Unit
    @JvmStatic fun glGetProgramiv(program: Int, name: Int, to: IntArray, at: Int) { to[at] = 1 }
    @JvmStatic fun glGetProgramInfoLog(program: Int) = ""
    @JvmStatic fun glUseProgram(program: Int) = Unit
    @JvmStatic fun glGetUniformLocation(program: Int, name: String) = 0
    @JvmStatic fun glUniform1i(at: Int, a: Int) = Unit
    @JvmStatic fun glUniform1f(at: Int, a: Float) = Unit
    @JvmStatic fun glUniform2f(at: Int, a: Float, b: Float) = Unit
    @JvmStatic fun glUniform4f(at: Int, a: Float, b: Float, c: Float, d: Float) = Unit
    @JvmStatic fun glUniform2fv(at: Int, count: Int, values: FloatArray, from: Int) = Unit
    @JvmStatic fun glUniform3fv(at: Int, count: Int, values: FloatArray, from: Int) = Unit
    @JvmStatic fun glUniform4fv(at: Int, count: Int, values: FloatArray, from: Int) = Unit

    @JvmStatic fun glEnable(what: Int) = Unit
    @JvmStatic fun glDisable(what: Int) = Unit
    @JvmStatic fun glScissor(x: Int, y: Int, width: Int, height: Int) = Unit
    @JvmStatic fun glViewport(x: Int, y: Int, width: Int, height: Int) = Unit
    @JvmStatic fun glClearColor(red: Float, green: Float, blue: Float, alpha: Float) = Unit
    @JvmStatic fun glClear(what: Int) = Unit
    @JvmStatic fun glDrawElements(kind: Int, count: Int, type: Int, from: Int) = Chip.draw(0, Chip.COLORS)
    @JvmStatic fun glDrawArrays(kind: Int, from: Int, count: Int) = Chip.draw(0, 1)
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
        Chip.textures.clear()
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
