package tv.own.owntv.ui.look

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Process
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val LOOK_TAG = "OwnTVLook"

/** A file of tools/look, whole. */
internal fun lookFile(context: Context, name: String): ByteArray = context.assets.open("look/$name").use { it.readBytes() }

/** The noise of the grain, for every picture that has it. */
internal const val LOOK_NOISE = "grain.tile"
internal const val LOOK_NOISE_BYTES = 2 * 65536

/** One finished picture: which one, in which colors. [columnFrom] and [columnTo] are 1920ths of the screen. */
internal data class LookRequest(
    val picture: LookPicture,
    val choice: LookChoice,
    val tokens: LookTokens,
    val columnFrom: Int,
    val columnTo: Int,
    /** [LookSpot.lower]: the grain is that of the place on the screen. */
    val lower: Int = 0,
    /** How wide the menu is, also in 1920ths. */
    val menu: Int = LOOK_MENU,
)

/** A finished picture: a bitmap for each of [LookPicture.pieces]. */
internal class LookImage(val pieces: List<ImageBitmap>)

/**
 * The pictures behind the screens. Each is made once, off the main thread, one at a time, and is then a plain bitmap
 * in graphics memory, or two small ones where the screen between them is empty. Kept are the ones on screen and the one
 * that was left last, so Back has it at once.
 *
 * There is no copy on disk: that would be eight megabytes for every picture and color, to win a moment once.
 */
internal class LookPictures(context: Context, private val scope: CoroutineScope) : ComponentCallbacks2 {

    private val app = context.applicationContext
    private val ready = HashMap<LookRequest, LookImage>()
    private val users = HashMap<LookRequest, Int>()
    private var left: LookRequest? = null

    private val making = Mutex()
    private var workshop: Workshop? = null
    private var closing: Job? = null

    val small: Boolean by lazy { isSmallDevice(app) }

    init {
        app.registerComponentCallbacks(this)
    }

    /** The picture when it is there already. */
    fun ready(request: LookRequest): LookImage? = synchronized(ready) { ready[request] }

    /**
     * Hands the picture to [show] and keeps it until this is cancelled. It is null when it cannot be made. [have] is
     * what [ready] gave: the screen before this one may have pushed it out in the meantime.
     */
    suspend fun use(request: LookRequest, have: LookImage?, show: suspend (LookImage?) -> Unit) {
        synchronized(ready) {
            users[request] = (users[request] ?: 0) + 1
            if (have != null && request !in ready) ready[request] = have
        }
        try {
            show(ready(request) ?: making.withLock { ready(request) ?: make(request) })
            awaitCancellation()
        } finally {
            synchronized(ready) {
                val others = users.getValue(request) - 1
                if (others > 0) users[request] = others else users -= request
                if (others == 0 && request in ready) left = request
                letGo()
            }
        }
    }

    private fun letGo() {
        ready.keys.retainAll { it in users || it == left }
    }

    private suspend fun make(request: LookRequest): LookImage? = withContext(Dispatchers.Default) {
        closing?.cancel()
        // The screen goes first: it is opening at this very moment. Not the background group of Android, which gets
        // next to nothing while the app starts.
        val thread = Process.myTid()
        val priority = Process.getThreadPriority(thread)
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 5)
        try {
            val shop = workshop ?: Workshop(app, small).also { workshop = it }
            LookImage(shop.make(request) { ensureActive() }.map { it.asImageBitmap() }).also { synchronized(ready) { ready[request] = it } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(LOOK_TAG, "no picture", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.w(LOOK_TAG, "no memory for a picture", e)
            workshop = null
            null
        } finally {
            Process.setThreadPriority(priority)
            closing = scope.launch {
                delay(IDLE_MS)
                making.withLock { workshop = null }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        @Suppress("DEPRECATION")
        if (level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        synchronized(ready) {
            left = null
            letGo()
        }
        if (making.tryLock()) try { workshop = null } finally { making.unlock() }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onLowMemory() = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    /** The pattern and the buffers of the last picture, for the next one: someone going through the colors makes many. */
    private class Workshop(private val app: Context, private val small: Boolean) {
        private val painter = LookPainter()
        private var patterns = emptyMap<String, LookShape>()
        private var noise: ByteArray? = null

        fun make(request: LookRequest, check: () -> Unit): List<Bitmap> {
            val plain = LookTable.of(request.choice, request.tokens, request.picture, column = false)
            val names = request.picture.pieces.associateWith { if (request.tokens.isLight) it.light else it.dark }
            patterns = patterns.filterKeys { it in names.values }
            return names.map { (picture, name) ->
                check()
                val pattern = patterns[name] ?: LookShape.read(asset(name)).also { patterns += name to it }
                make(request, picture, pattern, plain, check)
            }
        }

        private fun make(request: LookRequest, picture: LookPicture, pattern: LookShape, plain: LookTable, check: () -> Unit): Bitmap {
            val isLight = request.tokens.isLight
            val grain = if (isLight) picture.lightGrain else picture.darkGrain
            val tile = grain?.let { noise ?: asset(LOOK_NOISE).also { if (it.size != LOOK_NOISE_BYTES) throw java.io.IOException("damaged noise"); noise = it } }
            check()
            val parts = lookParts(request, pattern.width, plain)
            check()
            val half = small && pattern.width == picture.width && picture.width > SMALL_PICTURE
            val shift = if (half) 1 else 0
            val soft = Bitmap.createBitmap(pattern.width shr shift, pattern.height shr shift, Bitmap.Config.ARGB_8888)
            soft.setHasAlpha(false)
            try {
                painter.paint(pattern, parts, tile, grain?.let(LookPainter::gainOf), half, picture.left, picture.top + request.lower, check) { first, count, pixels ->
                    soft.setPixels(pixels, 0, soft.width, 0, first, soft.width, count)
                }
                val hard = soft.copy(Bitmap.Config.HARDWARE, false) ?: throw java.io.IOException("no graphics memory")
                return hard
            } finally {
                soft.recycle()
            }
        }

        private fun asset(name: String) = lookFile(app, name)
    }

    private companion object {
        const val IDLE_MS = 10_000L
        const val SMALL_PICTURE = 960
    }
}

private const val SMALL_DEVICE_BYTES = 1_250_000_000L

/** A device with little memory gets the full-screen pictures at half size. */
internal fun isSmallDevice(context: Context): Boolean {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return false
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return manager.isLowRamDevice || memory.totalMem < SMALL_DEVICE_BYTES
}

/** The tables of a picture that is [width] pixels wide: one, or three parts when the column has its panel in it. */
internal fun lookParts(
    request: LookRequest, width: Int,
    plain: LookTable = LookTable.of(request.choice, request.tokens, request.picture, column = false),
): List<LookPainter.Part> {
    if (request.picture.column == 0f || request.columnTo <= request.columnFrom) return listOf(LookPainter.Part(0, width, plain))
    val from = (request.columnFrom * width / request.picture.width).coerceIn(0, width)
    val to = (request.columnTo * width / request.picture.width).coerceIn(from, width)
    val column = LookTable.of(request.choice, request.tokens, request.picture, column = true)
    return listOf(LookPainter.Part(0, from, plain), LookPainter.Part(from, to, column), LookPainter.Part(to, width, plain))
}
