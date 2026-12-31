package tv.own.owntv.ui.look

import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import tv.own.owntv.BuildConfig

/**
 * A thread of its own that draws on a surface behind the interface. The interface never waits for it, except for letting
 * go of a surface that is in use.
 *
 * Any failure ends in [onFailed], once. The public functions are for the main thread, everything else for this one.
 */
internal abstract class LookThread(name: String, hasMask: Boolean, private val onFailed: () -> Unit) {
    protected val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread(name, Process.THREAD_PRIORITY_DEFAULT + 5).apply { start() }
    protected val handler = Handler(thread.looper)
    protected val egl = LookEgl(hasMask)
    private val turns = LookTurns()

    /** The surface there is now, for work that comes after it. */
    private var turn = 0
    private var windowTurn = 0
    protected var isEnded = false
        private set
    protected var width = 0
        private set
    protected var height = 0
        private set

    fun attach(surface: Surface) {
        val turn = turns.next()
        this.turn = turn
        post {
            if (!turns.use(turn)) return@post
            leave()
            windowTurn = turn
            egl.open()
            width = 0
            height = 0
            egl.use(surface)
        }
    }

    fun resized(width: Int, height: Int) = onSurface {
        if (this.width == width && this.height == height) return@onSurface
        this.width = width
        this.height = height
        begin()
    }

    /** Lets go of the surface and waits for that: afterwards it may go. The textures stay for the next one. */
    fun detach() {
        // Not used yet, then there is nothing to let go of: the thread will find out that it is gone.
        if (turns.end()) atOnce(quit = false, wait = true) { leave() }
    }

    /** Lets go of everything. */
    fun release() = atOnce(quit = true, wait = turns.end()) { close() }

    /** The first picture, as soon as there is one and the surface has its size. */
    protected abstract fun begin()

    /** Nothing is drawn after this until [begin]. */
    protected abstract fun rest()

    /** The surface is about to go, or there was none. What was made for it can go as well. */
    protected abstract fun left()

    /** Called on the render thread right before the EGL context is destroyed. */
    protected open fun closed() = Unit

    /** Does [work] before everything that waits. Only a surface that is in use has to be waited for. */
    private fun atOnce(quit: Boolean, wait: Boolean, work: () -> Unit) {
        val done = CountDownLatch(1)
        val isPosted = handler.postAtFrontOfQueue {
            work()
            done.countDown()
        }
        if (quit) thread.quitSafely()
        if (wait && isPosted && !done.await(RELEASE_MS, TimeUnit.MILLISECONDS)) Log.w(LOOK_TAG, "the moving picture did not stop in time")
    }

    /**
     * Draws a picture and hands it over at once, so the screen has it as early as it can. How long it took until the
     * graphics chip had it done, in ms; NaN when that is not known.
     */
    protected inline fun present(draw: () -> Unit): Float {
        val start = System.nanoTime()
        draw()
        val fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        val handed = System.nanoTime()
        egl.swap()
        val hasWaited = System.nanoTime() - handed > HANDED_NS
        // Only this thread waits. How long says what the movement asks of the graphics chip.
        val end = await(fence)
        val ms = (System.nanoTime() - start) / 1_000_000f
        GLES30.glDeleteSync(fence)
        // Asking can make the driver catch up with everything, so a viewer has it only once per change.
        if (BuildConfig.DEBUG) LookChip.check("draw")
        // Handing over can wait for the screen. When the picture was done by then, nobody knows since when.
        val isUnknown = end == GLES30.GL_WAIT_FAILED || end == GLES30.GL_ALREADY_SIGNALED && hasWaited
        return if (isUnknown) Float.NaN else ms
    }

    /** What the last look at [fence] said. In short turns: when the surface has to go, somebody waits for this thread. */
    protected fun await(fence: Long): Int {
        var turnsLeft = FENCE_TURNS
        while (true) {
            val end = GLES30.glClientWaitSync(fence, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, FENCE_NS)
            if (end != GLES30.GL_TIMEOUT_EXPIRED || --turnsLeft == 0 || turns.isGone(windowTurn)) return end
        }
    }

    /** The first pictures on a new surface: two at least, because it only takes its new size after a picture. */
    protected inline fun first(draw: () -> Unit) {
        repeat(2) { draw() }
        repeat(3) { if (!egl.isSize(width, height)) draw() }
    }

    /** When the next picture of the screen comes. Everything that is drawn goes with those, or it would stutter. */
    protected val screen: Choreographer by lazy { Choreographer.getInstance() }

    /** [next] for the picture after the one at [last], when nothing is on its way: always as many pictures of the screen later. */
    protected fun slowly(next: Choreographer.FrameCallback, last: Long) {
        val now = SystemClock.uptimeMillis()
        screen.postFrameCallbackDelayed(next, maxOf(last + PICTURE_MS - EARLY_MS, now + REST_MS) - now)
    }

    protected fun post(work: () -> Unit) {
        handler.post { guarded(work) }
    }

    /** For the surface there is now; left out when that is gone before its turn comes. */
    protected fun onSurface(work: () -> Unit) {
        val turn = turn
        post { if (!turns.isGone(turn)) work() }
    }

    protected inline fun guarded(work: () -> Unit) {
        if (isEnded) return
        try {
            work()
        } catch (e: Exception) {
            fail(e)
        } catch (e: OutOfMemoryError) {
            fail(e)
        }
    }

    protected fun fail(e: Throwable) {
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

    private fun leave() {
        rest()
        windowTurn = 0
        if (isEnded) return
        left()
        egl.leave()
    }

    private fun close() {
        if (isEnded) return
        isEnded = true
        rest()
        closed()
        egl.close()
    }

    protected companion object {
        /** Fifteen pictures a second. The waves move about one pixel in that time. */
        const val PICTURE_MS = 1000L / 15

        /** Half a picture of the screen: asked for this much earlier, it is the right one also when the clocks differ a little. */
        const val EARLY_MS = 8L

        /** Free time after a picture, also when it took too long. */
        const val REST_MS = 15L

        /** So long after its first picture a surface is on the screen. */
        const val SHOWN_MS = 60L
        const val FENCE_NS = 10_000_000L
        const val FENCE_TURNS = 10

        /** Handing a picture over takes no longer than this when it does not have to wait. */
        const val HANDED_NS = 2_000_000L
        private const val RELEASE_MS = 1000L
    }
}
