package tv.own.owntv.features.live

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.drawStageGlyph
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import kotlin.math.sin

/** Only a successful remote step starts this. Rows and the picture sample it while drawing. */
internal class ChannelStep {
    private var channel by mutableStateOf<Long?>(null)
    private var shift by mutableFloatStateOf(0f)
    private var job: Job? = null

    fun move(scope: CoroutineScope, id: Long, direction: Int, ms: Int) {
        job?.cancel()
        channel = id
        job = scope.launch { glide(ms) { shift = direction * (1f - it) } }
    }

    fun offset(id: Long) = if (channel == id) shift else 0f
}

internal class HeartAnchor {
    var coordinates: LayoutCoordinates? = null
    var iconOffset = 0f

    fun center(): Offset? {
        val layout = coordinates?.takeIf { it.isAttached } ?: return null
        val bounds = layout.boundsInRoot()
        if (bounds.width < layout.size.width - 1 || bounds.height < layout.size.height - 1) return null
        return bounds.center + Offset(iconOffset, 0f)
    }
}

internal class FavoriteFlight {
    var target: HeartAnchor? = null
    private var job: Job? = null
    private var origin = Offset.Zero
    private var destination = Offset.Zero
    private var progress by mutableFloatStateOf(1f)
    var pulse by mutableFloatStateOf(0f)
        private set

    fun toggle(scope: CoroutineScope, source: Offset?, ms: Int, added: suspend () -> Boolean) {
        job?.cancel()
        progress = 1f
        pulse = 0f
        if (ms == 0 || source == null) return
        val anchor = target ?: return
        val end = anchor.center() ?: return
        origin = source
        destination = end
        job = scope.launch {
            if (withTimeoutOrNull(700) { added() } != true) return@launch
            var interrupted = false
            glide(ms, LinearEasing) { time ->
                if (interrupted || target !== anchor || anchor.center() != end) {
                    interrupted = true
                    progress = 1f
                    pulse = 0f
                    return@glide
                }
                progress = (time / 0.68f).coerceAtMost(1f)
                pulse = sin(((time - 0.6f) / 0.4f).coerceIn(0f, 1f) * Math.PI).toFloat()
            }
            pulse = 0f
        }
    }

    @Composable
    fun Overlay(modifier: Modifier) {
        val color = StageColors.Favorite
        val layer = remember { HeartAnchor() }
        Canvas(modifier.onGloballyPositioned { layer.coordinates = it }) {
            val t = progress
            if (t >= 1f) return@Canvas
            val start = layer.coordinates?.takeIf { it.isAttached }?.positionInRoot() ?: return@Canvas
            val arc = 4f * t * (1f - t)
            val center = lerp(origin, destination, t * (2f - t)) - start
            val side = (38f + 12f * arc - 6f * t).mpx.toPx()
            val top = center.y - minOf(84.mpx.toPx(), center.y * 0.45f) * arc
            drawStageGlyph(OwnTVIcon.FAVORITE, color, Offset(center.x - side / 2, top - side / 2), side, true)
        }
    }
}
