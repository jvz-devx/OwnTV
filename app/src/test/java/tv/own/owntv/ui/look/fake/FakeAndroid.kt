@file:Suppress("UNUSED_PARAMETER")

package tv.own.owntv.ui.look.fake

import android.content.SharedPreferences
import androidx.compose.runtime.snapshots.Snapshot
import java.io.File
import java.io.InputStream
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job

/*
 * What the moving picture uses of Android, for OnFakeChip: the names and the functions are those of the real classes. There
 * is one thread and one line of time for all of it, so a test is the same every time and never waits.
 */

/** Everything that still has to happen, in order. */
object Time {
    private class Task(val at: Long, val number: Long, val owner: Any?, val what: Any, val work: (Long) -> Unit)

    private val tasks = PriorityQueue<Task>(compareBy<Task> { it.at }.thenBy { it.number })
    private var number = 0L
    var nanos = START
        private set

    fun reset() = synchronized(this) {
        tasks.clear()
        nanos = START
    }

    fun put(owner: Any?, what: Any, at: Long, work: (Long) -> Unit) = synchronized(this) {
        tasks += Task(maxOf(at, nanos), number++, owner, what, work)
    }

    fun drop(owner: Any?, what: Any) = synchronized(this) {
        tasks.removeAll { it.owner === owner && it.what === what }
        Unit
    }

    /** What comes next, when that is not after [until]. */
    private fun next(until: Long): Boolean {
        val task = synchronized(this) { tasks.peek()?.takeIf { it.at <= until }?.also { tasks.poll(); nanos = maxOf(nanos, it.at) } } ?: return false
        task.work(task.at)
        Snapshot.sendApplyNotifications()
        return true
    }

    fun run(ms: Long) {
        val until = nanos + ms * MS
        Snapshot.sendApplyNotifications()
        while (next(until)) Unit
        nanos = until
    }

    /** Goes on until [job] is done, also when that is busy on another thread. */
    fun await(job: Job) {
        val end = System.currentTimeMillis() + 60_000
        while (!job.isCompleted) {
            Snapshot.sendApplyNotifications()
            if (!next(Long.MAX_VALUE)) Thread.sleep(1)
            check(System.currentTimeMillis() < end) { "it never came to an end" }
        }
    }

    const val MS = 1_000_000L
    private const val START = 1000 * MS
}

/** Coroutines in the same line of time. */
@OptIn(InternalCoroutinesApi::class, ExperimentalCoroutinesApi::class)
object InTime : CoroutineDispatcher(), Delay {
    override fun dispatch(context: CoroutineContext, block: Runnable) = Time.put(this, block, 0) { block.run() }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) =
        Time.put(this, continuation, Time.nanos + timeMillis * Time.MS) { with(continuation) { resumeUndispatched(Unit) } }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
        Time.put(this, block, Time.nanos + timeMillis * Time.MS) { block.run() }
        return DisposableHandle { Time.drop(this, block) }
    }
}

object Log {
    /** What went wrong last. */
    var last: Throwable? = null

    @JvmStatic
    fun d(tag: String, text: String) = 0

    @JvmStatic
    fun i(tag: String, text: String) = 0

    @JvmStatic
    fun w(tag: String, text: String) = 0

    @JvmStatic
    fun w(tag: String, text: String, error: Throwable): Int {
        last = error
        return 0
    }
}

object SystemClock {
    @JvmStatic
    fun uptimeMillis() = Time.nanos / Time.MS
}

class Looper {
    companion object {
        private val only = Looper()

        @JvmStatic
        fun getMainLooper() = only
    }
}

class HandlerThread(name: String, priority: Int) {
    fun start() = Unit
    fun getLooper() = Looper.getMainLooper()
    fun quitSafely() = true
}

class Handler(looper: Looper) {
    fun post(work: Runnable) = postDelayed(work, 0)

    fun postDelayed(work: Runnable, ms: Long): Boolean {
        Time.put(this, work, Time.nanos + ms * Time.MS) { work.run() }
        return true
    }

    /** At once, because somebody is waiting for it. */
    fun postAtFrontOfQueue(work: Runnable): Boolean {
        work.run()
        return true
    }
}

/** A screen of sixty pictures a second. */
class Choreographer {
    interface FrameCallback {
        fun doFrame(nanos: Long)
    }

    fun postFrameCallback(callback: FrameCallback) = postFrameCallbackDelayed(callback, 0)

    fun postFrameCallbackDelayed(callback: FrameCallback, ms: Long) =
        Time.put(this, callback, ((Time.nanos + ms * Time.MS) / PICTURE + 1) * PICTURE, callback::doFrame)

    fun removeFrameCallback(callback: FrameCallback) = Time.drop(this, callback)

    companion object {
        private const val PICTURE = 16_666_667L
        private val only = Choreographer()

        @JvmStatic
        fun getInstance() = only
    }
}

/** The app itself, with [stored] on its disk. */
class Context(private val stored: SharedPreferences) {
    fun getApplicationContext() = this
    fun getResources() = Resources()
    fun getAssets() = AssetManager()
    fun getCacheDir(): File = File(System.getProperty("java.io.tmpdir"))
    fun getSharedPreferences(name: String, mode: Int) = stored
    fun getSystemService(service: Class<*>): Any? = null
}

class Resources {
    /** The shaders. Nobody reads them here. */
    fun openRawResource(id: Int): InputStream = "\n".byteInputStream()
}

class AssetManager {
    fun open(name: String): InputStream = File("src/main/assets/$name").inputStream()
}
