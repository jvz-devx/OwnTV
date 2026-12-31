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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.whenMemoryIsCritical

/**
 * The menu and the page beside it. [isCovered] while a player fills the screen: they stay composed, so that going back
 * only has to show them again, but nothing of them is on the screen. They are not placed, which leaves them out of the
 * drawing, the focus search and what TalkBack reads, they cannot take the focus, and their flows and Back handlers stop.
 * What they look like can follow a little later: see [PageFade].
 * [onMemoryShort] when the system asks for memory meanwhile. [onCurrent] is false until the frame after the pages are
 * back: in the first one they still have what they showed before, such as the channel from before a zap.
 */
@Composable
internal fun PagesUnderPlayer(
    isCovered: Boolean,
    fade: PageFade,
    /** The page is on its way out or back in, over the video. */
    isFading: Boolean,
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
    val sheet = StageColors.Page
    Box(
        Modifier.fillMaxSize()
            // A layer of its own, so a step of the fade draws nothing else again.
            .graphicsLayer { }
            .drawWithContent {
                if (isFading) aroundHole(fade.hole) {
                    // The page has no color of its own, and its texts would stand on the moving video.
                    drawRect(sheet, alpha = fade.share)
                    this@drawWithContent.drawContent()
                } else {
                    if (fade.sheet > 0f) aroundHole(fade.hole) { drawRect(sheet, alpha = fade.sheet) }
                    drawContent()
                }
            }
            .graphicsLayer {
                if (isFading) alpha = fade.share
                // Each part fades by itself, so no picture of the whole page has to be made first.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .layout { measurable, constraints ->
                val pages = measurable.measure(constraints)
                layout(pages.width, pages.height) { if (!isCovered || isFading) pages.place(0, 0) }
            }
            .focusProperties { onEnter = { if (covered[0]) cancelFocusChange() } }
            .focusGroup(),
    ) { CompositionLocalProvider(LocalLifecycleOwner provides lifecycle, content = content) }
}

/** Draws everywhere but in [hole], where the video of the pane shows. */
private inline fun DrawScope.aroundHole(hole: IntRect?, draw: DrawScope.() -> Unit) {
    if (hole == null) draw()
    else clipRect(hole.left.toFloat(), hole.top.toFloat(), hole.right.toFloat(), hole.bottom.toFloat(), ClipOp.Difference) { draw() }
}

/**
 * How the page makes way for a video that fills the screen, and comes back over it. The video has its full size all the
 * time, under a sheet in the color of the page, and never moves. This is only what it looks like: the keys, the focus and
 * Back belong to the player, or to the page again, from the first frame. A new start goes on from where it is.
 */
@Stable
internal class PageFade {
    /** How visible the page is over the video. */
    var share by mutableFloatStateOf(1f)
        private set

    /** The sheet stays a moment longer than the video, so that the picture behind the page comes softly. */
    var sheet by mutableFloatStateOf(0f)
        private set

    /** Where the pane of the page has the video. */
    var hole by mutableStateOf<IntRect?>(null)
        private set

    /** True on its way out, false on its way back, null when it stands still. */
    var goes by mutableStateOf<Boolean?>(null)
        private set

    /** Goes up with each start. */
    var turns by mutableIntStateOf(0)
        private set

    fun start(goes: Boolean, hole: IntRect?) {
        if (this.goes == null) share = if (goes) 1f else 0f
        this.goes = goes
        this.hole = hole
        sheet = 0f
        turns++
    }

    fun stop() {
        goes = null
        sheet = 0f
    }

    /** From where it is to where it goes. Without animations both are 0. */
    suspend fun play(goesMs: Int, comesMs: Int) {
        val isLeaving = goes ?: return stop()
        val from = share
        glide(if (isLeaving) goesMs else comesMs) { share = lerp(from, if (isLeaving) 0f else 1f, it) }
        if (!isLeaving) sheet = 1f
        goes = null
        if (!isLeaving) glide(comesMs) { sheet = 1f - it }
    }

    companion object {
        const val GOES_MS = 180
        const val COMES_MS = 200
    }
}

@Composable
private fun WhenMemoryIsShort(onShort: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val latest by rememberUpdatedState(onShort)
    LaunchedEffect(Unit) { whenMemoryIsCritical { latest() } }
    DisposableEffect(context) {
        val callbacks = object : ComponentCallbacks2 {
            // UI_HIDDEN (every Home press) is not memory pressure; keep the page under the player until real pressure arrives.
            @Suppress("DEPRECATION") // Android 14 and later only send the levels above it.
            override fun onTrimMemory(level: Int) {
                if (level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                    level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                ) latest()
            }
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
