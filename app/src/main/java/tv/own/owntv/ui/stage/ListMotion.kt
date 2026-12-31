package tv.own.owntv.ui.stage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import tv.own.owntv.ui.components.HeldKeys

/** A change inside the same list. Keep the focused item and its scroll state attached throughout. */
@Composable
internal fun Modifier.listChange(selection: Any?): Modifier {
    val ms = pageMotionMs(PageMotion.LIST_MS)
    var shown by remember { mutableStateOf(selection) }
    var opacity by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(selection, ms) {
        val changed = shown != selection
        shown = selection
        if (!changed || ms == 0 || (HeldKeys.isHeld && HeldKeys.quietMs < PageMotion.HELD_MS)) {
            opacity = 1f
            return@LaunchedEffect
        }
        opacity = PageMotion.START
        glide(ms) { opacity = PageMotion.START + (1f - PageMotion.START) * it }
    }
    return if (ms == 0) this else graphicsLayer {
        alpha = opacity
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}
