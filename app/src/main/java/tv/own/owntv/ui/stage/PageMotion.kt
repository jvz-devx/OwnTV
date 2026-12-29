package tv.own.owntv.ui.stage

import android.animation.ValueAnimator
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import tv.own.owntv.ui.look.LookPanelOnScreen
import tv.own.owntv.ui.theme.LocalAnimationLevel
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx

/**
 * How one page follows another. The new page is there at once, a little see-through, and comes to its place in a
 * moment; the page before it is gone, because two pages at a time are too much for a slow television. The panel of
 * the column beside the menu slides in and out as one thing, and stands still between two pages that both have it.
 *
 * Everything moves as a layer, so a step composes, measures and draws nothing of a page again. It starts with
 * the first frame that shows the new page and never waits, so focus, keys and loading go on as without it.
 *
 * A page over the app comes in the same way and also goes softly, because the page under it is there all the time.
 */
object PageMotion {
    const val PAGE_MS = 220
    const val COLUMN_MS = 260

    /** A page over the app, on its way in and out. */
    const val OVER_MS = 240
    const val OVER_OUT_MS = 180

    /** A fast start and a soft end. */
    val Ease: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

    /** How visible a page is in its first frame. Not 0: that frame can stay for a while, and must not be empty. */
    internal const val START = 0.35f

    /** How far a page comes from, and the panel of the column. */
    internal val Shift = 16.mpx
    internal val ColumnSlide = 48.mpx

    /** Longer than this a frame does not count. A late one then makes the movement a little longer, and not a jump. */
    internal const val LONGEST_FRAME_NANOS = 34_000_000L

    /** What the first frame of a movement counts for: the page has been drawn once by then. */
    internal const val FIRST_FRAME_NANOS = 16_000_000L

    /** A movement that takes this many times its duration on the clock is over in two more frames. */
    internal const val LATEST = 1.5f

    /** Frames after a page host appears in which a page takes its place without moving: it is still being opened. */
    internal const val OPENING_FRAMES = 2
}

/** [ms] for a movement between pages, or 0 when the animations of the app or of the system are off. */
@Composable
@ReadOnlyComposable
internal fun pageMotionMs(ms: Int): Int = if (ValueAnimator.areAnimatorsEnabled()) LocalAnimationLevel.current.scale(ms) else 0

/** Calls [step] on every frame with how far the movement is, from 0 to 1. */
internal suspend fun glide(ms: Int, ease: Easing = PageMotion.Ease, step: (Float) -> Unit) {
    val total = ms * 1_000_000f * (currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f)
    if (total <= 0f) return step(1f)
    var start = 0L
    var last = 0L
    var done = 0f
    while (done < total) {
        withFrameNanos { frame ->
            done += when {
                done == 0f -> {
                    start = frame
                    PageMotion.FIRST_FRAME_NANOS.toFloat()
                }
                frame - start > total * PageMotion.LATEST -> total / 2
                else -> (frame - last).coerceIn(0L, PageMotion.LONGEST_FRAME_NANOS).toFloat()
            }
            last = frame
            step(ease.transform((done / total).coerceAtMost(1f)))
        }
    }
}

/** The page of an [ArrivingPage] on its way to its place. */
@Stable
class PageArrival internal constructor(private val parent: PageArrival?) {
    internal var alpha by mutableFloatStateOf(1f)
        private set

    /** Where it is, in parts of [PageMotion.Shift]: 1 is below its place, -1 above it. */
    internal var shift by mutableFloatStateOf(0f)
        private set
    private var isMoving by mutableStateOf(false)
    private var isUnderWay = false

    /** The same with that of the page around it, for something that does not go along. */
    internal val wholeShift: Float get() = shift + (parent?.wholeShift ?: 0f)

    /** How visible this page is, together with the one around it. */
    internal val wholeAlpha: Float get() = alpha * (parent?.wholeAlpha ?: 1f)

    /** False while this page or the one around it moves. A video surface waits for this: it cannot fade. */
    val isStill: Boolean get() = !isMoving && parent?.isStill != false

    /** Another page. One that comes while the last is still moving goes on from there. */
    internal fun begin(direction: Int) {
        if (isUnderWay) return
        isUnderWay = true
        isMoving = true
        alpha = PageMotion.START
        shift = direction.toFloat()
    }

    internal suspend fun play(ms: Int) {
        if (!isUnderWay) return
        val fromAlpha = alpha
        val fromShift = shift
        glide(ms) {
            alpha = lerp(fromAlpha, 1f, it)
            shift = lerp(fromShift, 0f, it)
        }
        isUnderWay = false
        isMoving = false
    }
}

/** The arrival of the page this is on. Null in a popup and in the player: nothing arrives there. */
val LocalPageArrival = staticCompositionLocalOf<PageArrival?> { null }

private class ShownPage(var page: Any?, var place: Int) {
    var isOpening = true
}

/**
 * The place of a page. When [page] becomes another one, the new content comes in softly: from below when its [place]
 * is after that of the page before it, as with the next item of the menu, and from above when it is before it.
 * The page it opens with is simply there; so is everything when the browse screens come back after the player.
 */
@Composable
fun ArrivingPage(page: Any?, place: Int, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val parent = LocalPageArrival.current
    val arrival = remember(parent) { PageArrival(parent) }
    val shown = remember { ShownPage(page, place) }
    val ms = pageMotionMs(PageMotion.PAGE_MS)
    // Here and not in an effect: the first frame of the new page is drawn right after this.
    if (shown.page != page && ms > 0 && !shown.isOpening) arrival.begin(place.compareTo(shown.place))
    shown.page = page
    shown.place = place
    LaunchedEffect(shown) {
        repeat(PageMotion.OPENING_FRAMES) { withFrameNanos { } }
        shown.isOpening = false
    }
    LaunchedEffect(arrival, page, ms) { arrival.play(ms) }
    Box(
        modifier
            .drawnAt { Offset(0f, arrival.shift * PageMotion.Shift.toPx()) }
            .graphicsLayer {
                alpha = arrival.alpha
                // Each part fades by itself, so no picture of the whole page has to be made first.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) { CompositionLocalProvider(LocalPageArrival provides arrival) { content() } }
}

/** True once the page this is on stands still, and from then on. For a video surface, which cannot fade or move along. */
@Composable
internal fun rememberPageArrived(): Boolean {
    val arrival = LocalPageArrival.current ?: return true
    var arrived by remember { mutableStateOf(arrival.isStill) }
    if (!arrived) LaunchedEffect(arrival) {
        snapshotFlow { arrival.isStill }.first { it }
        arrived = true
    }
    return arrived
}

/** The panel under the column beside the menu. The [StageColumn] of a page tells it that there is one. */
@Stable
class PageColumn internal constructor(inPicture: Boolean) {
    private var columns by mutableIntStateOf(0)
    private var inPicture by mutableStateOf(inPicture)
    private var isOpening = true
    private var ms = 0

    /** From 0, away, to 1, in its place. */
    internal var open by mutableFloatStateOf(0f)
        private set

    /** 1 with a color of its own, 0 where the picture behind the page has it. */
    internal var paint by mutableFloatStateOf(paintFor(inPicture))
        private set

    private fun paintFor(inPicture: Boolean) = if (inPicture) 0f else 1f

    internal fun update(ms: Int, inPicture: Boolean) {
        this.ms = ms
        this.inPicture = inPicture
        if (ms == 0) paint = paintFor(inPicture)
    }

    internal fun enter(inPicture: Boolean) {
        columns++
        if (open == 0f) paint = paintFor(inPicture)
        // A panel still on its way out turns around where it is.
        if (isOpening || ms == 0) open = 1f else if (open == 0f) open = PageMotion.START
    }

    internal fun leave() {
        columns--
        if (columns == 0 && (isOpening || ms == 0)) open = 0f
    }

    /** From where it is to where it belongs. */
    internal suspend fun move(isThere: Boolean, inPicture: Boolean) {
        val fromOpen = open
        val fromPaint = paint
        val toOpen = if (isThere) 1f else 0f
        val toPaint = if (isThere) paintFor(inPicture) else paint
        if (fromOpen == toOpen && fromPaint == toPaint) return
        glide(ms) {
            open = lerp(fromOpen, toOpen, it)
            paint = lerp(fromPaint, toPaint, it)
        }
    }

    internal suspend fun follow() {
        repeat(PageMotion.OPENING_FRAMES) { withFrameNanos { } }
        isOpening = false
        // A page with a column after another page with one changes nothing here.
        snapshotFlow { (columns > 0) to inPicture }.collectLatest { (isThere, inPicture) -> move(isThere, inPicture) }
    }
}

/** The panel a [StageColumn] lies on. Null where the column draws its own: over a page, in a popup, in the wizard. */
val LocalPageColumn = staticCompositionLocalOf<PageColumn?> { null }

/**
 * The part of the screen beside the menu: an [ArrivingPage] with the panel of the column under it. [columnInPicture]
 * when the picture behind the page has the color of the column.
 */
@Composable
fun PagesBesideMenu(page: Any?, place: Int, columnInPicture: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier) {
        ColumnPanel(columnInPicture) { ArrivingPage(page, place, Modifier.fillMaxSize(), content) }
    }
}

@Composable
private fun ColumnPanel(inPicture: Boolean, content: @Composable () -> Unit) {
    val column = remember { PageColumn(inPicture) }
    column.update(pageMotionMs(PageMotion.COLUMN_MS), inPicture)
    LaunchedEffect(column) { column.follow() }
    LookPanelOnScreen { column.open * column.paint }
    val toStart = towardsStart()
    // Cut off at the menu, which has no color of its own to slide behind.
    Box(Modifier.width(StageFrame.Column).fillMaxHeight().clipToBounds()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = column.open * column.paint
                translationX = (1f - column.open) * PageMotion.ColumnSlide.toPx() * toStart
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }.background(StageColors.Panel),
        )
    }
    CompositionLocalProvider(LocalPageColumn provides column, content = content)
}

/**
 * The fade of what is in the column, on top of that of the [page] it is on: together they are as visible as the panel
 * is [open], but never less than a page in its first frame.
 */
internal fun columnFade(open: Float, page: Float): Float = (open.coerceAtLeast(PageMotion.START) / page).coerceAtMost(1f)

/** What is in the column goes in and out with its panel [on], and does not take part in the movement of the page. */
@Composable
internal fun Modifier.movesWithPanel(on: PageColumn?, inPicture: Boolean): Modifier {
    val arrival = LocalPageArrival.current
    if (on == null && arrival == null) return this
    if (on != null) DisposableEffect(on) {
        on.enter(inPicture)
        onDispose { on.leave() }
    }
    val toStart = towardsStart()
    return this
        .drawnAt {
            Offset(
                if (on != null) (1f - on.open) * PageMotion.ColumnSlide.toPx() * toStart else 0f,
                -(arrival?.wholeShift ?: 0f) * PageMotion.Shift.toPx(),
            )
        }
        .graphicsLayer {
            if (on != null) alpha = columnFade(on.open, arrival?.wholeAlpha ?: 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
}

/**
 * Draws a page [by] so far from its place, for a page that moves. What comes after this has to be a layer: only that
 * one picture is then drawn again in each step. The translation of a layer would do the same on screen, but Compose
 * then works out the place of everything on the page again in every frame.
 */
internal fun Modifier.drawnAt(by: Density.() -> Offset): Modifier = graphicsLayer { }.drawWithContent {
    val at = by()
    translate(at.x, at.y) { this@drawWithContent.drawContent() }
}

@Composable
@ReadOnlyComposable
private fun towardsStart(): Float = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
