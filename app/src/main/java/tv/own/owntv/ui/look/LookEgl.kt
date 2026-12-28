package tv.own.owntv.ui.look

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.view.Surface

/**
 * The way to the graphics chip: a context that stays, and a surface that comes and goes. For the thread that draws.
 *
 * [hasMask]: with room to say per pixel that it has been drawn. Only the light of the introduction needs that.
 */
internal class LookEgl(private val hasMask: Boolean = false) {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var config: EGLConfig? = null
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE

    val hasSurface: Boolean get() = window != EGL14.EGL_NO_SURFACE

    fun open() {
        if (context != EGL14.EGL_NO_CONTEXT) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) throw LookGraphicsException("display", EGL14.eglGetError())
        val config = config()
        this.config = config
        // The interface goes first, when the graphics chip knows about that.
        val canYield = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty().contains("EGL_IMG_context_priority")
        val wishes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3) +
            (if (canYield) intArrayOf(CONTEXT_PRIORITY, CONTEXT_PRIORITY_LOW) else IntArray(0)) + EGL14.EGL_NONE
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, wishes, 0)
        if (context == EGL14.EGL_NO_CONTEXT) throw LookGraphicsException("context", EGL14.eglGetError())
        // One pixel that nobody sees: textures can be made before there is a surface, and stay when it goes.
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (idle == EGL14.EGL_NO_SURFACE) throw LookGraphicsException("idle surface", EGL14.eglGetError())
        if (!EGL14.eglMakeCurrent(display, idle, idle, context)) throw LookGraphicsException("current", EGL14.eglGetError())
        GLES30.glDisable(GLES30.GL_DITHER)
    }

    private fun config(): EGLConfig {
        val found = arrayOfNulls<EGLConfig>(64)
        val count = IntArray(1)
        val wishes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_STENCIL_SIZE, if (hasMask) 8 else 0, EGL14.EGL_NONE,
        )
        if (!EGL14.eglChooseConfig(display, wishes, 0, found, 0, found.size, count, 0)) throw LookGraphicsException("config", EGL14.eglGetError())
        fun EGLConfig.size(of: Int) = IntArray(1).also { EGL14.eglGetConfigAttrib(display, this, of, it, 0) }[0]
        // Eight bits a color and nothing else: no transparency, no depth, no smoothing.
        return found.take(count[0]).filterNotNull().filter { it.size(EGL14.EGL_RED_SIZE) == 8 }
            .minByOrNull { it.size(EGL14.EGL_ALPHA_SIZE) + it.size(EGL14.EGL_DEPTH_SIZE) + it.size(EGL14.EGL_STENCIL_SIZE) + 100 * it.size(EGL14.EGL_SAMPLES) }
            ?: throw LookGraphicsException("config", 0)
    }

    /** From here on everything is drawn on [surface]. */
    fun use(surface: Surface) {
        leave()
        window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (window == EGL14.EGL_NO_SURFACE) throw LookGraphicsException("surface", EGL14.eglGetError())
        if (!EGL14.eglMakeCurrent(display, window, window, context)) throw LookGraphicsException("current", EGL14.eglGetError())
    }

    fun isSize(width: Int, height: Int) = size(EGL14.EGL_WIDTH) == width && size(EGL14.EGL_HEIGHT) == height

    private fun size(of: Int) = IntArray(1).also { EGL14.eglQuerySurface(display, window, of, it, 0) }[0]

    fun swap() {
        if (!EGL14.eglSwapBuffers(display, window)) throw LookGraphicsException("swap", EGL14.eglGetError())
    }

    /** Lets go of the surface. The textures stay. */
    fun leave() {
        if (!hasSurface) return
        EGL14.eglMakeCurrent(display, idle, idle, context)
        EGL14.eglDestroySurface(display, window)
        window = EGL14.EGL_NO_SURFACE
    }

    /** Lets go of everything: the textures and programs go with the context. */
    fun close() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        for (surface in listOf(window, idle)) if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        // Not eglTerminate: Android's own drawing uses the same display.
        EGL14.eglReleaseThread()
    }

    private companion object {
        const val EGL_OPENGL_ES3_BIT = 0x40
        const val CONTEXT_PRIORITY = 0x3100
        const val CONTEXT_PRIORITY_LOW = 0x3103
    }
}

internal class LookGraphicsException(what: String, code: Int) : Exception("$what 0x${Integer.toHexString(code)}")
