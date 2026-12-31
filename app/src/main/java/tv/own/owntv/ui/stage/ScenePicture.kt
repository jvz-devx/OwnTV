package tv.own.owntv.ui.stage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import coil3.SingletonImageLoader
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.size.Scale
import coil3.toBitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.ui.components.DiskPrefetchExtra
import tv.own.owntv.ui.components.pictureThreads
import tv.own.owntv.ui.look.isSmallDevice
import tv.own.owntv.ui.theme.LocalStagePalette

/**
 * The wide picture of a film, a show or a channel behind a page: at the end of the screen, fading out towards the start,
 * where the text is, and towards the bottom. It has no size of its own. The next [url] comes softly over the one before in
 * [fadeMs]; null goes softly too. [onHue] gives the most telling color of the picture, for LookTint.
 *
 * The fading edges are made once, in the picture itself and off the main thread, so on screen it is one plain bitmap that
 * lets through whatever is behind it.
 */
@Composable
fun ScenePicture(url: String?, modifier: Modifier = Modifier, fadeMs: Int = 400, onHue: (Color?) -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val ground = LocalStagePalette.current.page.luminance()
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val ms by rememberUpdatedState(pageMotionMs(fadeMs))
    val tell by rememberUpdatedState(onHue)
    var room by remember { mutableStateOf(IntSize.Zero) }
    val layers = remember { SceneLayers() }
    val wish = if (url.isNullOrBlank() || room.width == 0 || room.height == 0) null else SceneWish(url, room, ground > 0.5f, mirrored)
    LaunchedEffect(wish, url.isNullOrBlank()) {
        if (wish == null) {
            // Without a size yet it only has to wait.
            if (url.isNullOrBlank()) {
                tell(null)
                layers.show(null, ms)
            }
            return@LaunchedEffect
        }
        val scene = SceneCache[wish] ?: coroutineScope {
            val work = async { makeScene(context, wish) }
            // The one before stays for a moment, so that one goes over into the next. It is not left there for long: it is of something else.
            withTimeoutOrNull(WAIT_MS) { work.join() } ?: layers.show(null, ms)
            work.await()
        }
        tell(scene?.hue)
        layers.show(scene?.image, ms)
    }
    Box(
        modifier.onSizeChanged { room = it }.drawBehind {
            val whole = IntSize(size.width.roundToInt(), size.height.roundToInt())
            layers.all.forEach { drawImage(it.image, dstOffset = IntOffset.Zero, dstSize = whole, alpha = it.alpha) }
        },
    )
}

/** Puts the picture at [url] on the disk at [width]x[height] without decoding it or placing it in memory. */
internal fun fetchAhead(context: Context, url: String?, width: Int, height: Int, scale: Scale = Scale.FIT) {
    if (url.isNullOrBlank() || width <= 0 || height <= 0) return
    SingletonImageLoader.get(context).enqueue(fetchAheadRequest(context.applicationContext, url, width, height, scale))
}

/** Puts a scene backdrop on the disk at the exact size and scale [ScenePicture] will request for [roomWidth]x[roomHeight]. */
internal fun fetchAheadScene(context: Context, url: String?, roomWidth: Int, roomHeight: Int) {
    if (url.isNullOrBlank() || roomWidth <= 0 || roomHeight <= 0) return
    val size = sceneSize(context.applicationContext, roomWidth, roomHeight)
    SingletonImageLoader.get(context).enqueue(
        fetchAheadRequest(context.applicationContext, url, size.width, size.height, Scale.FILL),
    )
}

internal fun fetchAheadRequest(
    context: Context,
    url: String,
    width: Int,
    height: Int,
    scale: Scale = Scale.FIT,
): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .size(width, height)
        .scale(scale)
        .memoryCachePolicy(CachePolicy.DISABLED)
        .decoderFactory(BlackholeDecoder.Factory())
        .apply { extras.set(DiskPrefetchExtra, true) }
        .build()

/** Lets go of the pictures that are not on screen, for when the system is short of memory. */
internal fun forgetScenes() = SceneCache.evictAll()

/** How long the picture before stays while the next one is not there yet. */
private const val WAIT_MS = 300L

/** What is on screen, and what it was until a moment ago. */
private class SceneLayers {
    class Layer(val image: ImageBitmap) {
        var alpha by mutableFloatStateOf(0f)
    }

    val all = mutableStateListOf<Layer>()

    /** Everything goes on from how visible it is now, so a picture that comes halfway a fade makes no jump. */
    suspend fun show(next: ImageBitmap?, ms: Int) {
        if (next != null && all.none { it.image === next }) {
            while (all.size > 1) all.remove(all.minBy { it.alpha })
            all += Layer(next)
        }
        if (all.isEmpty()) return
        val from = all.map { it.alpha }
        glide(ms, LinearEasing) { share ->
            all.forEachIndexed { i, layer -> layer.alpha = lerp(from[i], if (layer.image === next) 1f else 0f, share) }
        }
        all.removeAll { it.image !== next }
    }
}

private data class SceneWish(val url: String, val room: IntSize, val isLight: Boolean, val mirrored: Boolean)

private class Scene(val image: ImageBitmap, val hue: Color?)

/** The last one and the one before, for going back and forth. Each is about four MB. */
private object SceneCache : LruCache<SceneWish, Scene>(2)

/** One of its own: the other pictures come one after another, and this large one would wait for all of them or hold them up. */
private val sceneThread by lazy { pictureThreads("scene-picture", 1) }

/** TMDB's wide picture is not larger, and more could not be seen behind a page. */
private const val WIDEST = 1280

/** For a device with little memory: about two MB instead of four. It is soft at its edges, and behind text. */
private const val WIDEST_SMALL = 960
private var isSmall: Boolean? = null

/** Asked once: the answer never changes, and the question goes to the system. */
private fun isSmall(context: Context): Boolean = isSmall ?: isSmallDevice(context).also {
    isSmall = it
    // What is on screen stays there; only the one before it is made again when the user goes back.
    if (it) SceneCache.resize(1)
}

internal fun sceneSize(context: Context, roomWidth: Int, roomHeight: Int): IntSize =
    sceneSize(roomWidth, roomHeight, isSmall(context))

internal fun sceneSize(roomWidth: Int, roomHeight: Int, smallDevice: Boolean): IntSize {
    val safeW = max(1, roomWidth)
    val width = min(safeW, if (smallDevice) WIDEST_SMALL else WIDEST)
    val height = max(1, width * max(1, roomHeight) / safeW)
    return IntSize(width, height)
}

private suspend fun makeScene(context: Context, wish: SceneWish): Scene? {
    val target = sceneSize(context, wish.room.width, wish.room.height)
    val width = target.width
    val height = target.height
    val request = ImageRequest.Builder(context)
        .data(wish.url)
        .size(width, height)
        .scale(Scale.FILL)
        // The pixels are read here, and a dark sky would show stripes in 16 bits.
        .allowHardware(false)
        .allowRgb565(false)
        .memoryCachePolicy(CachePolicy.DISABLED)
        .decoderCoroutineContext(sceneThread)
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return withContext(sceneThread) {
        runCatching { bake(result.image.toBitmap(), width, height, wish) }.getOrNull()
    }?.also { SceneCache.put(wish, it) }
}

/** [source] in its new size, with the fading edges in it. */
private fun bake(source: Bitmap, width: Int, height: Int, wish: SceneWish): Scene {
    val small = Bitmap.createScaledBitmap(source, SAMPLE_WIDTH, SAMPLE_HEIGHT, true)
    val pixels = IntArray(SAMPLE_WIDTH * SAMPLE_HEIGHT)
    small.getPixels(pixels, 0, SAMPLE_WIDTH, 0, 0, SAMPLE_WIDTH, SAMPLE_HEIGHT)
    val calm = calmUnderText(pixels, wish.isLight)

    val soft = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(soft)
    val zoom = max(width / source.width.toFloat(), height / source.height.toFloat())
    val fit = Matrix().apply {
        setScale(zoom, zoom)
        // Faces are rather at the top.
        postTranslate((width - source.width * zoom) / 2, (height - source.height * zoom) / 4)
    }
    canvas.drawBitmap(source, fit, Paint(Paint.FILTER_BITMAP_FLAG))
    // Nobody else has it, and with the copy for the graphics chip there would be three of this size at once.
    source.recycle()
    val edge = Paint(Paint.DITHER_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    fun fade(places: FloatArray, shares: FloatArray, down: Boolean) {
        val colors = IntArray(shares.size) { (shares[it] * 255).roundToInt() shl 24 }
        edge.shader = when {
            down -> LinearGradient(0f, 0f, 0f, height.toFloat(), colors, places, Shader.TileMode.CLAMP)
            wish.mirrored -> LinearGradient(width.toFloat(), 0f, 0f, 0f, colors, places, Shader.TileMode.CLAMP)
            else -> LinearGradient(0f, 0f, width.toFloat(), 0f, colors, places, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), edge)
    }
    fade(ACROSS, FloatArray(ACROSS.size) { ACROSS_SHARE[it] * lerp(calm, 1f, ((ACROSS[it] - 0.6f) / 0.35f).coerceIn(0f, 1f)) }, down = false)
    fade(DOWN, DOWN_SHARE, down = true)
    val hard = soft.copy(Bitmap.Config.HARDWARE, false)
    if (hard != null) soft.recycle()
    return Scene((hard ?: soft).asImageBitmap(), tellingColor(pixels)?.let { Color(it) })
}

// How much of the picture there is, from the side of the text to the end, and from the top to the bottom.
private val ACROSS = floatArrayOf(0f, 0.12f, 0.26f, 0.4f, 0.57f, 0.74f, 0.86f, 1f)
private val ACROSS_SHARE = floatArrayOf(0f, 0f, 0.14f, 0.38f, 0.7f, 0.95f, 1f, 1f)
private val DOWN = floatArrayOf(0f, 0.3f, 0.45f, 0.6f, 0.75f, 0.88f, 0.96f, 1f)
private val DOWN_SHARE = floatArrayOf(1f, 1f, 0.9f, 0.6f, 0.27f, 0.05f, 0f, 0f)

private const val SAMPLE_WIDTH = 32
private const val SAMPLE_HEIGHT = 18

private fun lightOf(pixel: Int): Float = (0.2126f * (pixel shr 16 and 255) + 0.7152f * (pixel shr 8 and 255) + 0.0722f * (pixel and 255)) / 255f

/**
 * How much of its strength the picture keeps where text lies on it: less, the more it looks like the text. That is light
 * on the dark page and dark on the light one. A few white clouds count as much as they are large.
 */
internal fun calmUnderText(pixels: IntArray, isLight: Boolean): Float {
    val light = pixels.map(::lightOf)
    // The lighter half says more than the average: text can lie on any of it.
    val likeText = light.map { if (isLight) 1f - it else it }.sortedDescending().take(max(1, pixels.size / 3)).average().toFloat()
    return lerp(1f, 0.5f, ((likeText - 0.3f) / 0.45f).coerceIn(0f, 1f))
}

/**
 * The hue most of the color in the picture has, as the average of the pixels with about that hue. Gray, black and white say
 * nothing. Null when there is hardly any color.
 */
internal fun tellingColor(pixels: IntArray): Int? {
    val weights = FloatArray(HUES)
    val reds = FloatArray(HUES)
    val greens = FloatArray(HUES)
    val blues = FloatArray(HUES)
    for (pixel in pixels) {
        val r = pixel shr 16 and 255
        val g = pixel shr 8 and 255
        val b = pixel and 255
        val most = max(r, max(g, b))
        val spread = most - min(r, min(g, b))
        if (most < 36 || spread < most * 0.18f) continue
        val turn = when (most) {
            r -> (g - b) / spread.toFloat() + 6f
            g -> (b - r) / spread.toFloat() + 2f
            else -> (r - g) / spread.toFloat() + 4f
        } % 6f
        val at = (turn / 6f * HUES).toInt().coerceIn(0, HUES - 1)
        val weight = spread / 255f
        weights[at] += weight
        reds[at] += r * weight
        greens[at] += g * weight
        blues[at] += b * weight
    }
    // A hue on the border of two parts belongs to both, so the neighbors count along.
    fun around(at: Int) = weights[at] + 0.5f * (weights[(at + 1) % HUES] + weights[(at + HUES - 1) % HUES])
    val best = (0 until HUES).maxBy(::around)
    if (weights[best] == 0f || around(best) < pixels.size * 0.012f) return null
    fun part(sums: FloatArray) = (sums[best] / weights[best]).roundToInt().coerceIn(0, 255)
    return (255 shl 24) or (part(reds) shl 16) or (part(greens) shl 8) or part(blues)
}

private const val HUES = 12
