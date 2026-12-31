package tv.own.owntv.ui.stage

import android.animation.ValueAnimator
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.look.LookPanelOnScreen
import tv.own.owntv.ui.look.LookReportColumn
import tv.own.owntv.ui.look.lookDrawsColumn
import tv.own.owntv.ui.theme.LocalAnimationLevel
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerCompositing

/**
 * How one page follows another. The new page is there at once for the keys, the focus and what it loads, but the
 * drawing of the page before it stays on screen until the new one has its first rows ([awaitRows]). Then the old one
 * goes a little way in the direction of travel and is gone, while the new one comes to its place behind it.
 *
 * The old page is only that drawing: nothing of it is composed or measured any more, because two living pages are too
 * much for a slow television. The column beside the menu stands still, and only its words change. Its panel slides in
 * and out as one thing, and stays between two pages that both have it.
 *
 * Everything moves as a layer, so a step composes, measures and draws nothing of a page again.
 *
 * A page over the app comes in the same way and also goes softly, because the page under it is there all the time.
 */
object PageMotion {
    const val PAGE_MS = 320
    const val COLUMN_MS = 260

    /** Another list in the same place. */
    const val LIST_MS = 200

    /** The old page is gone after this part of a movement. */
    internal const val PAGE_OUT = 110f / PAGE_MS
    internal const val LIST_OUT = 100f / LIST_MS

    /** A held key was let go when nothing came for so long. */
    internal const val HELD_MS = 120L

    /** The longest that an old page stays for the rows of the new one. */
    internal const val WAIT_NANOS = 150_000_000L

    /** A page over the app, on its way in and out. */
    const val OVER_MS = 240
    const val OVER_OUT_MS = 180

    /** A fast start and a soft end. */
    val Ease: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

    /** How visible a page without one before it is in its first frame. That can stay for a while, and must not be empty. */
    internal const val START = 0.35f

    /** How far a page over the app comes from. */
    internal val Shift = 16.mpx

    /** How far a page comes from, how much of that the old one goes, and the panel of the column. */
    internal val Travel = 56.mpx
    internal const val AWAY = 40f / 56f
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

/** Calls [step] on every frame with how far the movement is, from 0 to 1. For [latest], see [PageMotion.LATEST]. */
internal suspend fun glide(ms: Int, ease: Easing = PageMotion.Ease, latest: Float = PageMotion.LATEST, step: (Float) -> Unit) {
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
                frame - start > total * latest -> total / 2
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

    /** Where it is, in parts of [PageMotion.Travel]: 1 is below its place, -1 above it. */
    internal var shift by mutableFloatStateOf(0f)
        private set

    /** The same two for the drawing of the page before it. */
    internal var oldAlpha by mutableFloatStateOf(0f)
        private set
    internal var oldShift by mutableFloatStateOf(0f)
        private set
    private var isMoving by mutableStateOf(false)
    internal var isUnderWay = false
        private set
    private var direction = 0

    /** The same with that of the page around it, for something that does not go along. */
    internal val wholeShift: Float get() = shift + (parent?.wholeShift ?: 0f)

    /** How visible this page is, together with the one around it. */
    internal val wholeAlpha: Float get() = alpha * (parent?.wholeAlpha ?: 1f)

    /** False while this page or the one around it moves. A video surface waits for this: it cannot fade. */
    val isStill: Boolean get() = !isMoving && parent?.isStill != false

    /** The video on this page, which is a hole in it, on the screen. A drawing of the page cannot keep that. */
    internal var hole: Rect? = null
        private set
    private var columns = 0
    internal val hasColumn: Boolean get() = columns > 0

    /** Those of a page inside another one are on that one too. */
    internal fun cut(hole: Rect?) {
        this.hole = hole
        parent?.cut(hole)
    }

    internal fun column(isThere: Boolean) {
        columns += if (isThere) 1 else -1
        parent?.column(isThere)
    }

    /**
     * Another page. With [leaves] the one that was here goes as a drawing, from where it is. Without it a page that
     * comes while the last is still moving goes on from there.
     */
    internal fun begin(direction: Int, leaves: Boolean = false) {
        this.direction = direction
        if (leaves) {
            oldAlpha = alpha
            oldShift = shift
            alpha = 0f
        } else if (!isUnderWay) {
            alpha = PageMotion.START
        }
        if (leaves || !isUnderWay || alpha == 0f) shift = direction.toFloat()
        isUnderWay = true
        isMoving = true
    }

    /** In its place now, whatever it was doing. */
    internal fun settle() {
        alpha = 1f
        shift = 0f
        oldAlpha = 0f
        oldShift = 0f
        isUnderWay = false
        isMoving = false
    }

    /** The old page is gone after [out] of the movement. */
    internal suspend fun play(ms: Int, out: Float = PageMotion.PAGE_OUT) {
        if (!isUnderWay) return
        val fromAlpha = alpha
        val fromShift = shift
        val fromOldAlpha = oldAlpha
        val fromOldShift = oldShift
        val toOldShift = fromOldShift - direction * PageMotion.AWAY
        // The words of the new page only come when those of the old one are gone, or they lie through each other.
        val late = if (fromOldAlpha > 0f) out * 0.9f else 0f
        glide(ms, LinearEasing) { time ->
            alpha = lerp(fromAlpha, 1f, PageMotion.Ease.transform(((time - late) / (1f - late)).coerceIn(0f, 1f)))
            shift = lerp(fromShift, 0f, PageMotion.Ease.transform(time))
            val gone = (time / out).coerceAtMost(1f)
            oldAlpha = lerp(fromOldAlpha, 0f, gone)
            oldShift = lerp(fromOldShift, toOldShift, PageMotion.Ease.transform(gone))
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

/** A page as it was drawn last: a list of drawing commands, and no picture of the screen. */
private class PageDrawing(val layer: GraphicsLayer) {
    var isDrawn = false

    /** Of the page when it left: whether it had a column, how far that was moved back in it, and its [PageArrival.hole]. */
    var hasColumn = false
    var columnShift = 0f
    var hole: Rect? = null
}

/** The drawing the page on screen is made through, and that of the page before it while it leaves. Never more than one. */
@Stable
private class PageDrawings(private val context: GraphicsContext) {
    var current by mutableStateOf(new())
        private set
    var leaving by mutableStateOf<PageDrawing?>(null)
        private set

    /** Where the page is on the screen, asked for only when a video hole has to be placed in it. */
    var place: LayoutCoordinates? = null

    // Each part fades by itself, as with the page.
    private fun new() = PageDrawing(context.createGraphicsLayer().apply { compositingStrategy = LayerCompositing.ModulateAlpha })

    /** The page that is here now becomes the one that leaves. False when nothing of it was drawn. */
    fun keep(page: PageArrival): Boolean {
        if (!current.isDrawn) return false
        drop()
        leaving = current.also {
            it.hasColumn = page.hasColumn
            it.columnShift = page.shift
            it.hole = page.hole?.let { hole ->
                val at = place?.takeIf { p -> p.isAttached }?.positionInRoot() ?: Offset.Zero
                hole.translate(-at)
            }
        }
        current = new()
        return true
    }

    fun drop() {
        leaving?.let { context.releaseGraphicsLayer(it.layer) }
        leaving = null
    }

    fun release() {
        drop()
        context.releaseGraphicsLayer(current.layer)
    }
}

/** The page before this one, on its way out. Its column stays where it is, and a flat [plate] stands for its video. */
private fun DrawScope.drawLeaving(page: PageDrawing, arrival: PageArrival, plate: Color) {
    val alpha = arrival.oldAlpha
    if (alpha <= 0f) return
    page.layer.alpha = alpha
    val travel = PageMotion.Travel.toPx()
    if (!page.hasColumn) return translate(top = arrival.oldShift * travel) { drawLeavingPage(page, alpha, plate) }
    val column = StageFrame.Column.toPx()
    val isRtl = layoutDirection == LayoutDirection.Rtl
    clipRect(left = if (isRtl) size.width - column else 0f, right = if (isRtl) size.width else column) {
        if (page.columnShift == 0f) drawLayer(page.layer)
        else translate(top = page.columnShift * travel) { drawLayer(page.layer) }
    }
    clipRect(left = if (isRtl) 0f else column, right = if (isRtl) size.width - column else size.width) {
        translate(top = arrival.oldShift * travel) { drawLeavingPage(page, alpha, plate) }
    }
}

private fun DrawScope.drawLeavingPage(page: PageDrawing, alpha: Float, plate: Color) {
    val hole = page.hole ?: return drawLayer(page.layer)
    clipRect(hole.left, hole.top, hole.right, hole.bottom, ClipOp.Difference) { drawLayer(page.layer) }
    drawRoundRect(plate, hole.topLeft, hole.size, CornerRadius(StageRadii.Row.toPx()), alpha = alpha)
}

/**
 * The place of a page. When [page] becomes another one, the new content comes in softly: from below when its [place]
 * is after that of the page before it, as with the next item of the menu, and from above when it is before it.
 * The page it opens with is simply there; so is everything when the browse screens come back after the player.
 * Nothing in [content] outlives a change of [page].
 */
@Composable
fun ArrivingPage(page: Any?, place: Int, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    TurningPage(page, place, PageMotion.PAGE_MS, PageMotion.PAGE_OUT, modifier, content)

/** The place of a list, for when another one comes there: the old one goes and the new one comes without moving. */
@Composable
fun ChangingList(list: Any?, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    TurningPage(list, 0, PageMotion.LIST_MS, PageMotion.LIST_OUT, modifier) { content() }

@Composable
private fun TurningPage(page: Any?, place: Int, fullMs: Int, out: Float, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val parent = LocalPageArrival.current
    val panel = LocalPageColumn.current
    val turns = LocalPageTurns.current?.takeIf { it.owner === LocalView.current }
    val context = LocalGraphicsContext.current
    val arrival = remember(parent) { PageArrival(parent) }
    val drawings = remember(context) { PageDrawings(context) }
    val shown = remember { ShownPage(page, place) }
    val ms = pageMotionMs(fullMs)
    // Here and not in an effect: the first frame of the new page is drawn right after this. A key that is held brings
    // the next page before this one is there, so then it just changes. Waiting for its rows again and again would keep
    // the page of the first step on screen for as long as the key is down.
    val isHeld = HeldKeys.isHeld && HeldKeys.quietMs < PageMotion.HELD_MS
    if (shown.page != page && isHeld) Snapshot.withoutReadObservation { if (arrival.isUnderWay) arrival.settle() }
    if (shown.page != page && ms > 0 && !shown.isOpening && !isHeld) Snapshot.withoutReadObservation {
        // Nobody sees the page around it yet, so what changes on it now is simply there.
        if (parent?.wholeAlpha == 0f) return@withoutReadObservation
        // The page on its way in has hardly been seen yet: the one before it is still the old one, and goes on.
        val goesOn = arrival.isUnderWay && arrival.alpha < 0.5f && drawings.leaving != null
        arrival.begin(place.compareTo(shown.place), leaves = !goesOn && drawings.keep(arrival))
        panel?.waitFor(arrival)
    }
    shown.page = page
    shown.place = place
    LaunchedEffect(shown) {
        repeat(PageMotion.OPENING_FRAMES) { withFrameNanos { } }
        shown.isOpening = false
    }
    LaunchedEffect(arrival, page, ms) {
        if (arrival.isUnderWay && arrival.alpha == 0f && ms > 0) turns?.awaitRows(PageMotion.WAIT_NANOS)
        panel?.goOn(arrival)
        arrival.play(ms, out)
        drawings.drop()
    }
    DisposableEffect(arrival, panel) { onDispose { panel?.goOn(arrival) } }
    DisposableEffect(drawings) { onDispose { drawings.release() } }
    val plate = StageColors.Raised
    Box(
        modifier
            .onPlaced { drawings.place = it }
            .graphicsLayer { }
            .drawWithContent {
                if (arrival.oldAlpha > 0f) drawings.leaving?.let { drawLeaving(it, arrival, plate) }
                val shift = arrival.shift
                if (shift == 0f) drawContent()
                else translate(top = shift * PageMotion.Travel.toPx()) { this@drawWithContent.drawContent() }
            }
            .graphicsLayer {
                alpha = arrival.alpha
                // Each part fades by itself, so no picture of the whole page has to be made first.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawWithContent {
                val drawing = drawings.current
                drawing.layer.record { this@drawWithContent.drawContent() }
                drawing.isDrawn = true
                drawLayer(drawing.layer)
            },
    ) {
        // Nothing of the old page is used again for the new one: that would change its drawing too.
        CompositionLocalProvider(LocalPageArrival provides arrival) { key(page) { content() } }
    }
}

/** For a video surface: a hole in the page, which stays open however far the page is faded. */
@Composable
internal fun Modifier.holeInPage(): Modifier {
    val arrival = LocalPageArrival.current ?: return this
    DisposableEffect(arrival) { onDispose { arrival.cut(null) } }
    return onGloballyPositioned { arrival.cut(it.boundsInRoot()) }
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
    internal val hasColumn: Boolean get() = columns > 0
    private var inPicture by mutableStateOf(inPicture)
    private var isOpening = true
    private var ms = 0

    /** The page whose rows are still awaited: the panel moves together with it. */
    private var awaited by mutableStateOf<PageArrival?>(null)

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
        if (isOpening || ms == 0) open = 1f
    }

    internal fun waitFor(page: PageArrival) { awaited = page }

    internal fun goOn(page: PageArrival) { if (awaited === page) awaited = null }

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
        snapshotFlow { Triple(columns > 0, inPicture, awaited != null) }.collectLatest { (isThere, inPicture, waits) ->
            if (!waits) move(isThere, inPicture)
        }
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
    val onSurface = lookDrawsColumn()
    column.update(pageMotionMs(PageMotion.COLUMN_MS), inPicture)
    LaunchedEffect(column) { column.follow() }
    LookPanelOnScreen { if (onSurface) 0f else column.open * column.paint }
    LookReportColumn(column.hasColumn)
    val toStart = towardsStart()
    // Cut off at the menu, which has no color of its own to slide behind.
    Box(Modifier.width(StageFrame.Column).fillMaxHeight().clipToBounds()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = if (onSurface) 0f else column.open * column.paint
                translationX = (1f - column.open) * PageMotion.ColumnSlide.toPx() * toStart
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }.background(StageColors.Panel),
        )
    }
    CompositionLocalProvider(LocalPageColumn provides column, content = content)
}

/**
 * The fade of what is in the column, on top of that of the [page] it is on: together they are as visible as the panel
 * is [open], but never more than the page.
 */
internal fun columnFade(open: Float, page: Float): Float = if (open >= page) 1f else open / page

/** What is in the column goes in and out with its panel [on], and does not take part in the movement of the page. */
@Composable
internal fun Modifier.movesWithPanel(on: PageColumn?, inPicture: Boolean): Modifier {
    val arrival = LocalPageArrival.current
    if (on == null && arrival == null) return this
    if (on != null && arrival != null) DisposableEffect(arrival) {
        arrival.column(true)
        onDispose { arrival.column(false) }
    }
    if (on != null) DisposableEffect(on) {
        on.enter(inPicture)
        onDispose { on.leave() }
    }
    val toStart = towardsStart()
    return this
        .drawnAt {
            Offset(
                if (on != null) (1f - on.open) * PageMotion.ColumnSlide.toPx() * toStart else 0f,
                -(arrival?.wholeShift ?: 0f) * PageMotion.Travel.toPx(),
            )
        }
        .graphicsLayer {
            if (on != null) {
                val open = on.open
                alpha = if (open >= 1f) 1f else columnFade(open, arrival?.wholeAlpha ?: 1f)
            }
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
    if (at.x == 0f && at.y == 0f) drawContent() else translate(at.x, at.y) { this@drawWithContent.drawContent() }
}

@Composable
@ReadOnlyComposable
private fun towardsStart(): Float = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
