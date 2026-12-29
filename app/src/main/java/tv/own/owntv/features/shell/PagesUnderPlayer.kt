package tv.own.owntv.features.shell

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner

/**
 * The menu and the page beside it. [isCovered] while a player fills the screen: they stay composed, so that going back
 * only has to show them again, but nothing of them is on the screen. They are not placed, which leaves them out of the
 * drawing, the focus search and what TalkBack reads, they cannot take the focus, and their flows and Back handlers stop.
 * [onMemoryShort] when the system asks for memory meanwhile. [onCurrent] is false until the frame after the pages are
 * back: in the first one they still have what they showed before, such as the channel from before a zap.
 */
@Composable
internal fun PagesUnderPlayer(
    isCovered: Boolean,
    onMemoryShort: () -> Unit,
    onCurrent: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val lifecycle = rememberLifecycleOwner(if (isCovered) Lifecycle.State.CREATED else Lifecycle.State.RESUMED)
    // As the last frame was drawn: whoever closes the player asks for the focus before the pages are back.
    val covered = remember { booleanArrayOf(isCovered) }
    SideEffect { covered[0] = isCovered }
    if (isCovered) WhenMemoryIsShort(onMemoryShort)
    val current by rememberUpdatedState(onCurrent)
    LaunchedEffect(isCovered) {
        if (!isCovered) withFrameNanos { }
        current(!isCovered)
    }
    DisposableEffect(Unit) { onDispose { current(true) } }
    Box(
        Modifier.fillMaxSize()
            .layout { measurable, constraints ->
                val pages = measurable.measure(constraints)
                layout(pages.width, pages.height) { if (!isCovered) pages.place(0, 0) }
            }
            .focusProperties { onEnter = { if (covered[0]) cancelFocusChange() } }
            .focusGroup(),
    ) { CompositionLocalProvider(LocalLifecycleOwner provides lifecycle, content = content) }
}

@Composable
private fun WhenMemoryIsShort(onShort: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val latest by rememberUpdatedState(onShort)
    DisposableEffect(context) {
        val callbacks = object : ComponentCallbacks2 {
            @Suppress("DEPRECATION") // Android 14 and later only send the levels above it.
            override fun onTrimMemory(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) latest() }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = latest()
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
        }
        context.registerComponentCallbacks(callbacks)
        onDispose { context.unregisterComponentCallbacks(callbacks) }
    }
}

/** False in the first frame of [wanted], for a part of the screen that is too much work next to the rest of that frame. */
@Composable
internal fun rememberNextFrame(wanted: Boolean): Boolean {
    var isDue by remember(wanted) { mutableStateOf(false) }
    if (wanted) LaunchedEffect(Unit) { withFrameNanos { }; isDue = true }
    return wanted && isDue
}
