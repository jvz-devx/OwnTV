package tv.own.owntv.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs

/** Drop the controls and their key handlers immediately. Only their last drawing can outlive Back. */
@Composable
internal fun PlayerPanel(visible: Boolean, content: @Composable BoxScope.() -> Unit) {
    var keepDrawing by remember { mutableStateOf(false) }
    if (!visible && !keepDrawing) return

    val ms = pageMotionMs(if (visible) PageMotion.LIST_MS else PageMotion.OVER_OUT_MS)
    val layer = rememberGraphicsLayer()
    var strength by remember { mutableFloatStateOf(if (ms == 0) 1f else PageMotion.START) }
    LaunchedEffect(visible, ms) {
        keepDrawing = true
        val from = strength
        val to = if (visible) 1f else 0f
        if (from != to) glide(ms) { strength = from + (to - from) * it }
        if (!visible) keepDrawing = false
    }
    Box(
        Modifier.fillMaxSize()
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
        if (visible) content()
    }
}
