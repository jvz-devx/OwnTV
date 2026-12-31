package tv.own.owntv.features.shell

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.toRect
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import kotlin.math.abs
import kotlin.math.roundToInt
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.stageAccent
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
    val focus = stageAccent.focus
    Box(
        Modifier.fillMaxSize()
            // A layer of its own, so a step of the fade draws nothing else again.
            .graphicsLayer { }
            .drawWithContent {
                val hole = fade.hole?.toRect()
                when {
                    !isFading -> {
                        if (fade.sheet > 0f) aroundHole(hole) { drawRect(sheet, alpha = fade.sheet) }
                        drawContent()
                    }
                    // The picture of the pane grows to the whole screen, and shrinks to it again.
                    hole != null -> aroundHole(PageFade.grown(hole, size, fade.open)) {
                        // The page has no color of its own, and its texts would stand on the moving video.
                        drawRect(sheet, alpha = PageFade.edge(fade.open))
                        this@drawWithContent.drawContent()
                    }
                    else -> {
                        val cover = PageFade.cover(fade.open)
                        val backdrop = fade.backdrop
                        if (backdrop > 0f) drawRect(sheet, alpha = backdrop)
                        // A pane has cut its hole through everything, also through what is opening now.
                        aroundHole(fade.pane?.toRect()) { this@drawWithContent.drawContent() }
                        fade.from?.let { drawPlate(PageFade.grown(it, size, fade.open), fade.open, cover, focus, sheet) }
                    }
                }
            }
            .graphicsLayer {
                if (isFading) alpha = fade.words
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
private inline fun DrawScope.aroundHole(hole: Rect?, draw: DrawScope.() -> Unit) {
    if (hole == null) draw()
    else clipRect(hole.left, hole.top, hole.right, hole.bottom, ClipOp.Difference) { draw() }
}

/** The fill of the item that was pressed, on its way to the page of the player: it takes the color of that as it grows. */
private fun DrawScope.drawPlate(place: Rect, open: Float, cover: Float, focus: Color, page: Color) {
    val color = lerp(focus, page, PageFade.part(open, PLATE_TURNS, PLATE_TURNED))
    // A poster is not a fill: it goes over into one.
    val alpha = cover * PageFade.part(open, 0f, PLATE_THERE)
    drawRoundRect(color, place.topLeft, place.size, CornerRadius(StageRadii.Row.toPx() * (1f - open)), alpha = alpha)
}

/**
 * How the page makes way for a player that fills the screen, and comes back after it.
 *
 * A channel that plays in the pane of the page goes on: its picture grows from the pane to the whole screen. The video
 * itself has its full size all the time and never moves, only the [hole] in the page over it grows. Anything else has to
 * be opened first: then the item that was pressed grows [from] its place, and becomes the page that says what is coming.
 *
 * This is only what it looks like. The player has started before it, and the keys, the focus and Back belong to the
 * player, or to the page again, from the first frame. A new start goes on from where it is.
 */
@Stable
internal class PageFade {
    /** How far the player is open: 0 is the whole page, 1 is nothing of it. */
    var open by mutableFloatStateOf(0f)
        private set

    /** The sheet stays a moment longer than the video, so that the picture behind the page comes softly. */
    var sheet by mutableFloatStateOf(0f)
        private set

    /** Where the pane of the page has the video that goes on. Null when there is none. */
    var hole by mutableStateOf<IntRect?>(null)
        private set

    /** The item that was pressed. Null when it is not known, and then the page only fades. */
    var from by mutableStateOf<Rect?>(null)
        private set

    /** The pane when its video does not go on. */
    var pane by mutableStateOf<IntRect?>(null)
        private set

    /** True on its way out, false on its way back, null when it stands still. */
    var goes by mutableStateOf<Boolean?>(null)
        private set

    /** Goes up with each start. */
    var turns by mutableIntStateOf(0)
        private set

    /** How much there is of what stands on the page when it only fades. Coming back it can be seen from the first frame. */
    val words: Float get() = if (goes == false && from == null && hole == null) 1f - open else words(open)

    /**
     * The flat cover behind the page while it fades out over a player, or fades off when called back halfway.
     * After a finished watch the player is already gone, so the look behind the page stays uncovered.
     */
    val backdrop: Float get() = when {
        goes == true -> cover(open)
        from != null -> cover(open) * part(open, 0f, BACK_COVER_END)
        else -> 0f
    }

    /** The page goes: around the video in [hole], or under [from]. */
    fun leave(hole: IntRect?, from: Rect? = null, pane: IntRect? = null) {
        if (goes == null) open = 0f
        this.hole = hole
        this.from = from.takeIf { hole == null }
        this.pane = pane.takeIf { hole == null }
        start(true)
    }

    /** The page comes back, around the video that goes on in [hole]. Called back halfway it goes the way it came. */
    fun comeBack(hole: IntRect?) {
        if (goes == null) open = 1f
        if (goes == null || hole != null) {
            from = null
            pane = null
        }
        this.hole = hole
        start(false)
    }

    private fun start(goes: Boolean) {
        this.goes = goes
        sheet = 0f
        turns++
    }

    fun stop() {
        goes = null
        sheet = 0f
    }

    /**
     * From where it is to where it goes. Without animations both are 0. The player is made in the first frames, which is
     * the most work of all: these do not count, or a slow television would have nothing left to show of the movement.
     */
    suspend fun play(goesMs: Int, comesMs: Int) {
        val isLeaving = goes ?: return stop()
        val start = open
        val end = if (isLeaving) 1f else 0f
        val ms = ((if (isLeaving) goesMs else comesMs) * abs(end - start)).roundToInt()
        if (ms > 0 && isLeaving) repeat(MAKING_FRAMES) { withFrameNanos { } }
        glide(ms, if (isLeaving) Grow else Shrink, LATEST) { open = lerp(start, end, it) }
        val aroundVideo = hole != null
        if (!isLeaving && aroundVideo) sheet = 1f
        goes = null
        if (!isLeaving && aroundVideo) glide(comesMs) { sheet = 1f - it }
    }

    companion object {
        const val GOES_MS = 380
        const val COMES_MS = 260

        /** The video comes in the first of these, and the controls in the one after it. */
        private const val MAKING_FRAMES = 2

        /** As with a poster that flies: rather a little longer than a jump to the end. */
        private const val LATEST = 3f

        /** Off at once, so that it answers the key, and with a long soft end. */
        val Grow: Easing = CubicBezierEasing(0.3f, 0.25f, 0.1f, 1f)

        /** A shorter end on the way back: only then the video gets the size of its pane, and until that it shows a part. */
        val Shrink: Easing = CubicBezierEasing(0.25f, 0.25f, 0.5f, 1f)

        /** How far [open] is between [start] and [end]. */
        fun part(open: Float, start: Float, end: Float): Float = ((open - start) / (end - start)).coerceIn(0f, 1f)

        /** [place] on its way to the whole [screen]. */
        fun grown(place: Rect, screen: Size, open: Float): Rect = Rect(
            lerp(place.left, 0f, open), lerp(place.top, 0f, open), lerp(place.right, screen.width, open), lerp(place.bottom, screen.height, open),
        )

        /** The flat page around the video. It stays solid, and only its last edge fades. */
        fun edge(open: Float): Float = 1f - part(open, 0.6f, 0.95f)

        /** What stands on the page is gone before the player shows what is coming, so two texts never lie through each other. */
        fun words(open: Float): Float = 1f - part(open, 0f, 0.5f)

        /** The flat page under that, which then goes too. */
        fun cover(open: Float): Float = 1f - part(open, 0.7f, 1f)
    }
}

/** The fill of the pressed item takes the color of the page between these two, and is there from the last one. */
private const val PLATE_TURNS = 0.05f
private const val PLATE_TURNED = 0.5f
private const val PLATE_THERE = 0.06f

/** Called back halfway, the flat cover fades off over this last part so the look behind the page does not pop in. */
private const val BACK_COVER_END = 0.3f

/** Where the item with the focus is in [view], or null when there is none to be seen: nothing then says where it is. */
internal fun pressedPlace(view: View): Rect? {
    val place = android.graphics.Rect()
    view.getFocusedRect(place)
    return pressedPlace(Rect(place.left.toFloat(), place.top.toFloat(), place.right.toFloat(), place.bottom.toFloat()), Size(view.width.toFloat(), view.height.toFloat()))
}

internal fun pressedPlace(place: Rect, screen: Size): Rect? {
    if (place.right <= place.left || place.bottom <= place.top) return null
    val seen = place.intersect(Rect(0f, 0f, screen.width, screen.height))
    // Something as large as the screen is the page itself, and has nowhere to grow to.
    return seen.takeIf { it.width > 0f && it.height > 0f && it.width * it.height < screen.width * screen.height / 2 }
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
