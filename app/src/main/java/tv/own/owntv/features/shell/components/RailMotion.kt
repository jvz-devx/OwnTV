package tv.own.owntv.features.shell.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent

/** A single stroke for the whole rail. A new selection interrupts the previous stroke immediately. */
internal class RailMotion(private val scope: CoroutineScope) {
    var section by mutableStateOf<MainSection?>(null)
        private set
    var progress by mutableFloatStateOf(1f)
        private set
    private var job: Job? = null

    fun select(next: MainSection, ms: Int) {
        job?.cancel()
        if (ms == 0 || (HeldKeys.isHeld && HeldKeys.quietMs < 120L)) {
            section = null
            return
        }
        progress = 0f
        section = next
        job = scope.launch {
            glide(ms, LinearEasing) { progress = it }
            section = null
        }
    }
}

@Composable
internal fun RailStroke(motion: RailMotion, center: Dp, modifier: Modifier) {
    val accent = stageAccent.accent
    val path = remember { Path() }
    Box(modifier.graphicsLayer { }.drawWithCache {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val sign = if (rtl) -1f else 1f
        val x = if (rtl) 0f else size.width
        val y = center.toPx()
        val top = (StageFrame.HeadTop + StageFrame.HeadHeight + 8.mpx).toPx()
        val radius = minOf(20.mpx.toPx(), (y - top).coerceAtLeast(0f) / 2f)
        val route = Path().apply {
            moveTo(x - sign * 9.mpx.toPx(), y)
            cubicTo(x, y, x, y - radius / 2, x, y - radius)
            lineTo(x, top + radius)
            cubicTo(x, top + radius * 0.4f, x + sign * radius * 0.4f, top, x + sign * radius, top)
            lineTo(x + sign * 126.mpx.toPx(), top)
        }
        val measure = PathMeasure().apply { setPath(route, false) }
        val length = measure.length
        val core = Stroke(4.mpx.toPx(), cap = StrokeCap.Round)
        val halo = Stroke(11.mpx.toPx(), cap = StrokeCap.Round)
        onDrawBehind {
            val t = motion.progress
            val head = (t / 0.77f).coerceIn(0f, 1f)
            val tail = ((t - 0.21f) / 0.79f).coerceIn(0f, 1f)
            fun distance(p: Float) = length * p * p * (3f - 2f * p)
            val stop = distance(head)
            val start = maxOf(distance(tail), stop - 155.mpx.toPx())
            val opacity = minOf(1f, (1f - t) * 4.5f)
            path.rewind()
            if (measure.getSegment(start, stop, path, true)) {
                drawPath(path, accent, alpha = 0.16f * opacity, style = halo)
                drawPath(path, accent, alpha = opacity, style = core)
            }
        }
    })
}

/** Only the icon moves. The label, focus target and remote hit area remain anchored. */
internal fun Modifier.railKick(motion: RailMotion): Modifier = graphicsLayer {
    val t = motion.progress
    val push = if (t < 0.32f) t / 0.32f else ((0.86f - t) / 0.54f).coerceAtLeast(0f)
    val weight = push * push * (3f - 2f * push)
    translationX = (if (layoutDirection == LayoutDirection.Rtl) -1f else 1f) * weight * 9.mpx.toPx()
    scaleX = 1f + weight * 0.15f
    scaleY = scaleX
}
