package tv.own.owntv.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs

/** Split the triangle vertically so each half can open into one pause bar. */
@Composable
internal fun TransportIcon(icon: OwnTVIcon, tint: Color, modifier: Modifier, filled: Boolean) {
    if (icon != OwnTVIcon.PLAY && icon != OwnTVIcon.PAUSE) {
        OwnTVIcon(icon, tint, modifier, filled = filled)
        return
    }
    val pause by animateFloatAsState(
        if (icon == OwnTVIcon.PAUSE) 1f else 0f, tween(pageMotionMs(180)), label = "transport",
    )
    val path = remember { Path() }
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        val p = pause
        path.reset()
        fun bar(left: Float, right: Float, leftTop: Float, rightTop: Float) {
            path.moveTo(left * unit, leftTop * unit)
            path.lineTo(right * unit, rightTop * unit)
            path.lineTo(right * unit, (24f - rightTop) * unit)
            path.lineTo(left * unit, (24f - leftTop) * unit)
            path.close()
        }
        bar(6f - p, 13f - 3f * p, 4f, 8f - 4f * p)
        bar(13f + p, 20f - p, 8f - 4f * p, 12f - 8f * p)
        drawPath(path, tint)
    }
}

/** Only the last stretch back to live glides. Every other seek follows the remote immediately. */
@Composable
internal fun liveFill(offsetSec: Int): () -> Float {
    val target = offsetFrac(offsetSec)
    val ms = pageMotionMs(260)
    var drawn by remember { mutableFloatStateOf(target) }
    LaunchedEffect(target, ms) {
        val start = drawn
        if (target == 1f && start < target && ms > 0) {
            glide(ms) { drawn = start + (target - start) * it }
        } else drawn = target
    }
    return { if (target == 1f && ms > 0) drawn else target }
}
