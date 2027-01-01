package tv.own.owntv.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs

/** Drop the controls and their key handlers immediately. Only their last drawing can outlive Back. */
@Composable
internal fun PlayerPanel(
    visible: Boolean,
    modifier: Modifier = Modifier.fillMaxSize(),
    content: @Composable BoxScope.() -> Unit,
) {
    var keepDrawing by remember { mutableStateOf(false) }
    if (!visible && !keepDrawing) return

    val ms = pageMotionMs(if (visible) PageMotion.LIST_MS else PageMotion.OVER_OUT_MS)
    val layer = rememberGraphicsLayer()
    var strength by remember { mutableFloatStateOf(if (ms == 0) 1f else PageMotion.START) }
    LaunchedEffect(visible, ms) {
        if (visible) keepDrawing = ms > 0
        val from = strength
        val to = if (visible) 1f else 0f
        if (from != to) glide(ms) { strength = from + (to - from) * it }
        if (!visible) keepDrawing = false
    }
    Box(
        modifier
            .graphicsLayer {
                alpha = if (ms == 0) 1f else strength
                translationY = (1f - alpha) * PageMotion.Shift.toPx()
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawWithContent {
                if (visible) layer.record { this@drawWithContent.drawContent() }
                if (visible || ms > 0) drawLayer(layer)
            },
    ) {
        if (visible) content() else {
            // Keep a wrapped card anchored at its last size without keeping its focus targets.
            Spacer(Modifier.layout { _, constraints ->
                layout(constraints.constrainWidth(layer.size.width), constraints.constrainHeight(layer.size.height)) {}
            })
        }
    }
}
