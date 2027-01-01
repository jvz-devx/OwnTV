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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import tv.own.owntv.ui.theme.OwnTVTheme
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.own.owntv.ui.stage.glide

private class RevealFrame(val mask: ImageBitmap, val glow: ImageBitmap)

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
    // The soft light has no fine detail. A quarter-size map interpolates smoothly on the TV.
    val glowWidth = w / 4
    val glowHeight = h / 4
    val light = IntArray(glowWidth * glowHeight)
    val radii = FloatArray(light.size) { i ->
        val x = (i % glowWidth + 0.5f) / glowWidth - 0.5f
        val y = (i / glowWidth + 0.5f) / glowHeight - 0.5f
        hypot(x, y) * 1.12f
    }
    Array(32) { frame ->
        val edge = (frame + 1) / 32f
        for (i in pixels.indices) {
            val a = ((edge - threshold[i]) / 0.066f).coerceIn(0f, 1f)
            pixels[i] = ((255f * a * a * (3f - 2f * a)).roundToInt() shl 24) or 0xffffff
        }
        // Follow the middle of the dither band. Fade before the last corners clear.
        val strength = 0.22f * (edge / 0.18f).coerceAtMost(1f) * ((1f - edge) / 0.30f).coerceAtMost(1f)
        for (i in light.indices) {
            val distance = (radii[i] - edge + 0.103f) / 0.155f
            val falloff = (1f - distance * distance).coerceAtLeast(0f)
            light[i] = ((255f * strength * falloff * falloff).roundToInt() shl 24) or 0xc3fff3
        }
        RevealFrame(
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap(),
            Bitmap.createBitmap(light, glowWidth, glowHeight, Bitmap.Config.ARGB_8888).asImageBitmap(),
        )
    }
}

/** Only an actual late image needs a layer. Cached images and settled cards use the original modifier. */
@Composable
internal fun Modifier.posterReveal(duration: Int, onDone: () -> Unit): Modifier {
    val accent = OwnTVTheme.colors.accentOnVideo
    val tint = remember(accent) { ColorFilter.tint(lerp(accent, Color.White, 0.6f)) }
    var masks by remember { mutableStateOf<Array<RevealFrame>?>(null) }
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
        if (frame < frames.size) {
            val target = IntSize(size.width.roundToInt(), size.height.roundToInt())
            val reveal = frames[frame]
            drawImage(reveal.mask, dstSize = target, blendMode = BlendMode.DstIn, filterQuality = FilterQuality.None)
            drawImage(reveal.glow, dstSize = target, colorFilter = tint, blendMode = BlendMode.Screen, filterQuality = FilterQuality.Low)
        }
    }
}
