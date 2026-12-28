package tv.own.owntv.features.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import tv.own.owntv.ui.stage.stageStillBack
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The drawn pictures of the examples, made at the size they are shown at and kept for as long as this is: a page holds
 * one for all its examples. Making them takes a moment on a slow television, so that is done beside the main thread.
 */
class LookExampleArt internal constructor(private val context: Context) {
    private val made = HashMap<Pair<Int, Int>, ImageBitmap>()
    private val shapes = HashMap<Int, Float>()

    internal fun ready(@DrawableRes id: Int, room: IntSize): ImageBitmap? = made[id to widthFor(id, room)]

    /** The picture [id] so large that it fills [room]. Null when it cannot be made. */
    internal suspend fun make(@DrawableRes id: Int, room: IntSize): ImageBitmap? {
        val width = widthFor(id, room)
        if (width <= 0) return null
        made[id to width]?.let { return it }
        val picture = withContext(one) {
            runCatching {
                val drawing = checkNotNull(context.getDrawable(id))
                val height = (width * drawing.intrinsicHeight.toFloat() / drawing.intrinsicWidth).roundToInt()
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                    drawing.setBounds(0, 0, width, height)
                    drawing.draw(Canvas(it))
                }.asImageBitmap()
            }.getOrNull()
        }
        if (picture != null) made[id to width] = picture
        return picture
    }

    private fun widthFor(id: Int, room: IntSize): Int = ceil(max(room.width.toFloat(), room.height * shape(id))).toInt()

    /** How wide the drawing is for its height. Known from the start of the drawing, so it costs next to nothing. */
    private fun shape(@DrawableRes id: Int): Float = shapes.getOrPut(id) {
        context.getDrawable(id)?.let { it.intrinsicWidth.toFloat() / it.intrinsicHeight } ?: 1f
    }

    private companion object {
        /** One at a time: two sizes of one drawing share what they are drawn from. */
        @OptIn(ExperimentalCoroutinesApi::class)
        private val one = Dispatchers.Default.limitedParallelism(1)
    }
}

@Composable
fun rememberLookExampleArt(): LookExampleArt {
    val context = LocalContext.current.applicationContext
    return remember(context) { LookExampleArt(context) }
}

private fun roomFor(width: Float, height: Float, share: Float) = IntSize((width * share).roundToInt(), (height * share).roundToInt())

/** The drawing [id] over the whole of its place; what does not fit is cut off on both sides. [share]: made that much smaller. */
@Composable
internal fun ExamplePicture(art: LookExampleArt, @DrawableRes id: Int, modifier: Modifier = Modifier, share: Float = 1f) {
    var room by remember { mutableStateOf(IntSize.Zero) }
    var picture by remember(art, id, room) { mutableStateOf(if (room == IntSize.Zero) null else art.ready(id, room)) }
    LaunchedEffect(art, id, room) { if (picture == null && room != IntSize.Zero) picture = art.make(id, room) }
    val back = stageStillBack
    Box(
        modifier.onSizeChanged { room = roomFor(it.width.toFloat(), it.height.toFloat(), share) }.drawBehind {
            // The room is only known after the first frame; a picture made before is there from that frame on.
            val now = picture ?: art.ready(id, roomFor(size.width, size.height, share)) ?: return@drawBehind drawRect(back)
            val scale = max(size.width / now.width, size.height / now.height)
            val shown = IntSize((size.width / scale).roundToInt().coerceAtMost(now.width), (size.height / scale).roundToInt().coerceAtMost(now.height))
            drawImage(
                now, IntOffset((now.width - shown.width) / 2, (now.height - shown.height) / 2), shown,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Low,
            )
        },
    )
}
