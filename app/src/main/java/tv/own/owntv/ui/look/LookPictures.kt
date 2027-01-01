package tv.own.owntv.ui.look

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Process
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger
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
import tv.own.owntv.whenMemoryIsCritical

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
internal class LookImage(val pieces: List<ImageBitmap>) {
    val bytes = pieces.sumOf { it.width * it.height * 4 }
}

/**
 * The pictures behind the screens. Each is made once, off the main thread, one at a time, and is then a plain bitmap
 * in graphics memory, or two small ones where the screen between them is empty. Kept are the ones on screen and those that
 * were left last, so who comes back has them at once: see [LookShelf].
 *
 * There is no copy on disk: that would be eight megabytes for every picture and color, to win a moment once.
 */
internal class LookPictures(context: Context, private val scope: CoroutineScope) : ComponentCallbacks2 {

    private val app = context.applicationContext
    private val ready by lazy { LookShelf<LookRequest, LookImage>(if (small) 0 else KEPT_BYTES, LookImage::bytes) }

    private val making = Mutex()
    private var workshop: Workshop? = null
    private var closing: Job? = null

    val small: Boolean by lazy { isSmallDevice(app) }

    /** Small ones of the looks to choose from, the one that was used last at the end. Only while, and shortly after, a page shows them. */
    private val previews = LinkedHashMap<LookRequest, LookImage>(16, 0.75f, true)
    private var previewUsers = 0
    private var dropping: Job? = null

    /** So many screens wait for their own picture: a preview that is being made gives way to them. */
    private val waiting = AtomicInteger()

    init {
        app.registerComponentCallbacks(this)
        scope.launch { whenMemoryIsCritical(::letGo) }
    }

    /** The picture when it is there already. */
    fun ready(request: LookRequest): LookImage? = synchronized(this) { ready[request] }

    /**
     * Hands the picture to [show] and keeps it until this is cancelled. It is null when it cannot be made. [have] is
     * what [ready] gave: the screen before this one may have pushed it out in the meantime.
     */
    suspend fun use(request: LookRequest, have: LookImage?, show: suspend (LookImage?) -> Unit) {
        synchronized(this) { ready.take(request, have) }
        try {
            show(ready(request) ?: makeNow(request))
            awaitCancellation()
        } finally {
            synchronized(this) { ready.leave(request) }
        }
    }

    private suspend fun makeNow(request: LookRequest): LookImage? {
        waiting.incrementAndGet()
        try {
            return making.withLock { ready(request) ?: make(request) }
        } finally {
            waiting.decrementAndGet()
        }
    }

    /** The small picture of [request] when it is there already. */
    fun preview(request: LookRequest): LookImage? = synchronized(this) { previews[request] }

    /**
     * Makes the small picture of [request]: the same painters and colors as the whole one, with a quarter of the pixels or
     * less. One at a time, and never before the picture of a screen. Null when it cannot be made.
     */
    suspend fun makePreview(request: LookRequest): LookImage? {
        while (true) {
            while (waiting.get() > 0) delay(GIVE_WAY_MS)
            try {
                return making.withLock { preview(request) ?: make(request, if (small) 4 else 2) }
            } catch (e: GivesWay) {
                // A screen came in between. This one starts again after it.
            }
        }
    }

    /** A preview is on screen until [closePreviews]. */
    fun openPreviews(): Unit = synchronized(this) {
        previewUsers++
        dropping?.cancel()
        dropping = null
    }

    fun closePreviews(): Unit = synchronized(this) {
        if (--previewUsers > 0) return
        // Who looks at the full example comes back to them.
        dropping = scope.launch {
            delay(PREVIEWS_STAY_MS)
            synchronized(this@LookPictures) { if (previewUsers == 0) previews.clear() }
        }
    }

    private fun keepPreview(request: LookRequest, image: LookImage) {
        previews[request] = image
        var bytes = previews.values.sumOf { it.bytes }
        val oldest = previews.entries.iterator()
        while (bytes > PREVIEW_BYTES && previews.size > 1) {
            bytes -= oldest.next().value.bytes
            oldest.remove()
        }
    }

    /** [step]: 0 for the whole picture, otherwise how many pixels of the screen one of the preview is wide. */
    private suspend fun make(request: LookRequest, step: Int = 0): LookImage? = withContext(Dispatchers.Default) {
        closing?.cancel()
        // The screen goes first: it is opening at this very moment. Not the background group of Android, which gets
        // next to nothing while the app starts.
        val thread = Process.myTid()
        val priority = Process.getThreadPriority(thread)
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 5)
        try {
            val shop = workshop ?: Workshop(app, small).also { workshop = it }
            val pieces = shop.make(request, step) {
                ensureActive()
                if (step > 0 && waiting.get() > 0) throw GivesWay()
            }
            LookImage(pieces.map { it.asImageBitmap() }).also {
                synchronized(this@LookPictures) { if (step == 0) ready.set(request, it) else keepPreview(request, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GivesWay) {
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
        letGo()
    }

    private fun letGo() {
        synchronized(this) {
            ready.clear()
            previews.clear()
        }
        RingsBakeCache.clear()
        if (making.tryLock()) try { workshop = null } finally { making.unlock() }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onLowMemory() = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    private class GivesWay : RuntimeException()

    /** The pattern and the buffers of the last picture, for the next one: someone going through the colors makes many. */
    private class Workshop(private val app: Context, private val small: Boolean) {
        private val painter = LookPainter()
        private var rings: RingsStill? = null
        private var patterns = emptyMap<String, LookShape>()
        private var noise: ByteArray? = null

        /** [step]: 0 for the whole picture, see [LookPictures.make]. */
        fun make(request: LookRequest, step: Int, check: () -> Unit): List<Bitmap> {
            if (request.choice.pattern == LookPattern.FLOW) {
                return if (step == 0) FlowStillPainter.make(request, small, check) else FlowStillPainter.make(request, small, check, step)
            }
            if (request.choice.pattern == LookPattern.RINGS) {
                val painter = rings ?: RingsStill().also { rings = it }
                return if (step == 0) painter.make(request, small, check) else painter.make(request, small, check, step)
            }
            val plain = LookTable.of(request.choice, request.tokens, request.picture, column = false)
            val names = request.picture.pieces.associateWith { if (request.tokens.isLight) it.light else it.dark }
            patterns = patterns.filterKeys { it in names.values }
            return names.map { (picture, name) ->
                check()
                val pattern = patterns[name] ?: LookShape.read(asset(name)).also { patterns += name to it }
                make(request, picture, pattern, plain, step, check)
            }
        }

        private fun make(request: LookRequest, picture: LookPicture, pattern: LookShape, plain: LookTable, step: Int, check: () -> Unit): Bitmap {
            val isLight = request.tokens.isLight
            val grain = if (isLight) picture.lightGrain else picture.darkGrain
            val tile = grain?.let { noise ?: asset(LOOK_NOISE).also { if (it.size != LOOK_NOISE_BYTES) throw java.io.IOException("damaged noise"); noise = it } }
            check()
            val parts = lookParts(request, pattern.width, plain)
            check()
            val shift = when {
                // Some patterns are stored at half size already.
                step > 0 -> previewShift(picture.width, pattern.width, step)
                small && pattern.width == picture.width && picture.width > SMALL_PICTURE -> 1
                else -> 0
            }
            val gain = grain?.let(LookPainter::gainOf)
            // Grain that is made smaller evens out.
            if (step > 0 && gain != null) for (i in gain.indices) gain[i] = gain[i] shr shift
            val soft = Bitmap.createBitmap(pattern.width shr shift, pattern.height shr shift, Bitmap.Config.ARGB_8888)
            soft.setHasAlpha(false)
            try {
                painter.paint(pattern, parts, tile, gain, shift > 0, picture.left, picture.top + request.lower, check, shift) { first, count, pixels ->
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
        const val GIVE_WAY_MS = 16L
        const val PREVIEWS_STAY_MS = 60_000L

        /** The five presets with a pattern are about 7 MB together, and a quarter of that on a small device. */
        const val PREVIEW_BYTES = 11_000_000

        /** One of glow over the whole screen is 8 MB, one of silk 1 to 4. */
        const val KEPT_BYTES = 12_000_000
        const val SMALL_PICTURE = 960
    }
}

/**
 * What somebody uses, and what was left last: that one always, and more of them for as long as they are no more than [most]
 * bytes together.
 */
internal class LookShelf<K : Any, V : Any>(private val most: Int, private val bytesOf: (V) -> Int) {
    /** The one that was left last is at the end. */
    private val all = LinkedHashMap<K, V>()
    private val users = HashMap<K, Int>()

    operator fun get(key: K): V? = all[key]

    operator fun set(key: K, value: V) {
        all[key] = value
    }

    /** From now on somebody uses it. [have]: it may have been pushed out since he got it. */
    fun take(key: K, have: V?) {
        users[key] = (users[key] ?: 0) + 1
        if (have != null && key !in all) all[key] = have
    }

    fun leave(key: K) {
        val others = users.getValue(key) - 1
        if (others > 0) {
            users[key] = others
            return
        }
        users -= key
        all.remove(key)?.let { all[key] = it }
        var bytes = 0
        var isLast = true
        for (old in all.keys.filter { it !in users }.asReversed()) {
            bytes += bytesOf(all.getValue(old))
            if (!isLast && bytes > most) all -= old
            isLast = false
        }
    }

    /** Only what is used stays. */
    fun clear() {
        all.keys.retainAll { it in users }
    }
}

private const val SMALL_DEVICE_BYTES = 1_250_000_000L

/** A device with little memory gets the full-screen pictures at half size. */
internal fun isSmallDevice(context: Context): Boolean {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return false
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return manager.isLowRamDevice || memory.totalMem < SMALL_DEVICE_BYTES
}

/** How often a pattern of [pattern] pixels is halved for a picture of [picture] to have one pixel for every [step]. */
internal fun previewShift(picture: Int, pattern: Int, step: Int): Int {
    var shift = 0
    while (pattern shr shift > picture / step) shift++
    return shift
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
