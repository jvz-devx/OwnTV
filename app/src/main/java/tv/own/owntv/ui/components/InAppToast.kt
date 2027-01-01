package tv.own.owntv.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.mpx
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/**
 * A small in-app toast: a transient, themed message pinned to the bottom-center of the screen — nicer than a
 * system [android.widget.Toast] on a TV (legible app font, OwnTV colors). Auto-dismisses after ~2.2s, or
 * after the duration [InAppToastState.show] was given for a message too long to read in that time.
 *
 * Usage: `val toast = rememberInAppToast()` near the top of a screen; call `toast.show("…")` from a click
 * lambda; render [InAppToast] once as a sibling overlay (it stacks like the long-press menus). Emits nothing
 * while idle, so it costs nothing and never intercepts D-pad focus when there's no message.
 */
@Stable
class InAppToastState {
    internal var message by mutableStateOf<String?>(null)
        private set
    internal var tick by mutableLongStateOf(0L)
        private set
    internal var durationMs by mutableLongStateOf(DEFAULT_DURATION_MS)
        private set

    fun show(text: String, durationMs: Long = DEFAULT_DURATION_MS) {
        message = text
        this.durationMs = durationMs
        tick++
    }

    internal fun clear() {
        message = null
    }

    companion object {
        const val DEFAULT_DURATION_MS = 2_200L
    }
}

@Composable
fun rememberInAppToast(): InAppToastState = remember { InAppToastState() }

@Composable
fun InAppToast(state: InAppToastState) {
    val msg = state.message ?: return
    val enter = pageMotionMs(190)
    val exit = pageMotionMs(145)
    val tick = state.tick
    var strength by remember(state) { mutableFloatStateOf(if (enter == 0) 1f else 0f) }
    // A replacement takes over the current fade and gets its own full reading time.
    LaunchedEffect(state, tick) {
        val from = strength
        if (from < 1f) glide(enter) { strength = from + (1f - from) * it }
        delay(state.durationMs)
        glide(exit) { strength = 1f - it }
        if (state.tick == tick) state.clear()
    }
    // Just above the line of the key hints. What the keys do has to stay readable, also right after one was pressed.
    Box(
        modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.BottomCenter).padding(bottom = StageFrame.BodyBottom),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            msg,
            modifier = Modifier
                .widthIn(max = 1240.mpx)
                .graphicsLayer {
                    alpha = strength
                    translationY = (1f - strength) * 22.mpx.toPx()
                    scaleX = 0.965f + 0.035f * strength
                    scaleY = scaleX
                }
                .stageGlass(tv.own.owntv.ui.theme.StageRadii.Button, overContent = true)
                .padding(horizontal = 26.mpx, vertical = 12.mpx),
            style = tv.own.owntv.ui.theme.stageText(28, 500),
            color = tv.own.owntv.ui.theme.StageColors.Text,
            maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}
