package tv.own.owntv.ui.components

import android.os.Process
import android.view.Choreographer
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.pxOrElse
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A new picture gets this many frames for itself before the next one comes. */
private const val FRAMES_EACH = 2

/** So high a picture is a poster or a still. A logo costs next to nothing, and there are many of them in a list. */
private const val LARGE = 200

/** Without a screen that draws there are no frames, and a picture may be wanted all the same. */
private const val LONGEST_TURN_MS = 60L

/**
 * Pictures that come from the network or the disk appear one after another. A page of posters used to get them all
 * within a few frames of each other, just while the page itself was still coming in. One that is in memory is there
 * at once, as before.
 */
internal class PictureTurnsInterceptor : Interceptor {
    private val turn = Mutex()

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val result = chain.proceed()
        if (result !is SuccessResult || result.dataSource == DataSource.MEMORY_CACHE || chain.size.height.pxOrElse { LARGE } < LARGE) return result
        withContext(Dispatchers.Main.immediate) {
            turn.withLock { withTimeoutOrNull(LONGEST_TURN_MS) { repeat(FRAMES_EACH) { nextFrame() } } }
        }
        return result
    }

    private suspend fun nextFrame() = suspendCancellableCoroutine { waiting ->
        val choreographer = Choreographer.getInstance()
        val callback = Choreographer.FrameCallback { waiting.resume(Unit) }
        choreographer.postFrameCallback(callback)
        waiting.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
    }
}

/** Just above the background: from there on Android may give a thread next to nothing while a video plays. */
private const val PICTURE_PRIORITY = Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE

/** At most [threads] of them, that give way to the threads that draw the screen, and stop when there is nothing to do. */
internal fun pictureThreads(name: String, threads: Int, priority: Int = PICTURE_PRIORITY): CoroutineDispatcher =
    quietThreads(name, threads, seconds = 5, priority).asCoroutineDispatcher()

/** The same as an executor, at any [priority]. They stop after [seconds] without work. */
internal fun quietThreads(name: String, threads: Int, seconds: Long, priority: Int = PICTURE_PRIORITY): ThreadPoolExecutor =
    ThreadPoolExecutor(threads, threads, seconds, TimeUnit.SECONDS, LinkedBlockingQueue(), quiet(name, priority))
        .apply { allowCoreThreadTimeOut(true) }

/**
 * The threads OkHttp waits for an answer on: one for every call, as many as it makes itself, because a server that does
 * not answer must not hold back the pictures of another. Only these give way to the threads that draw the screen.
 */
internal fun pictureCalls(): ExecutorService =
    ThreadPoolExecutor(0, Int.MAX_VALUE, 15, TimeUnit.SECONDS, SynchronousQueue(), quiet("picture-call", PICTURE_PRIORITY))

private fun quiet(name: String, priority: Int) = ThreadFactory { work ->
    Thread({ Process.setThreadPriority(priority); work.run() }, name)
}
