package tv.own.owntv.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.own.owntv.ui.stage.glide

/** The same grain in every frame. Only a narrow band around the expanding ellipse is translucent. */
private val revealMasks by lazy {
    val w = 96
    val h = 144
    val random = Random(42)
    val threshold = FloatArray(w * h) { i ->
        val x = (i % w + 0.5f) / w - 0.5f
        val y = (i / w + 0.5f) / h - 0.5f
        hypot(x, y) * 1.12f + random.nextFloat() * 0.14f
    }
    val pixels = IntArray(w * h)
    Array(32) { frame ->
        val edge = (frame + 1) / 32f
        for (i in pixels.indices) {
            val a = ((edge - threshold[i]) / 0.066f).coerceIn(0f, 1f)
            pixels[i] = ((255f * a * a * (3f - 2f * a)).roundToInt() shl 24) or 0xffffff
        }
        Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

/** Only an actual late image needs a layer. Cached images and settled cards use the original modifier. */
@Composable
internal fun Modifier.posterReveal(duration: Int, onDone: () -> Unit): Modifier {
    var masks by remember { mutableStateOf<Array<androidx.compose.ui.graphics.ImageBitmap>?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(duration) {
        if (duration > 0) {
            masks = withContext(Dispatchers.Default) { revealMasks }
            glide(duration, androidx.compose.animation.core.LinearEasing) {
                progress = if (HeldKeys.isHeld && HeldKeys.quietMs < 120L) 1f else maxOf(progress, it)
            }
        }
        onDone()
    }
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        val frames = masks ?: return@drawWithContent
        drawContent()
        val frame = (progress * frames.size).toInt()
        if (frame < frames.size) drawImage(
            frames[frame], dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            blendMode = BlendMode.DstIn, filterQuality = FilterQuality.None,
        )
    }
}
