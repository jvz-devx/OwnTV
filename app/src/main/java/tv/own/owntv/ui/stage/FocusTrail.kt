package tv.own.owntv.ui.stage

import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.own.owntv.ui.components.HeldKeys

/**
 * The focus that glides through one list. The item it comes to fills itself at once, so its text can be read from the
 * first frame. This draws the rest of the block: it still lies over the item it leaves, and draws in to the new one.
 * It lies on top of that text, so there is never light text on the light block. While the list scrolls under the focus,
 * the block stays where it was on the screen and the new item comes to it.
 *
 * An item only tells where it is at the moment it gets the focus, so it costs nothing while the user does nothing.
 */
@Stable
class FocusTrail internal constructor(private val scope: CoroutineScope) {
    internal var ms = 0
    internal var reach = 1f
    internal var scrolls: () -> Boolean = { false }
    internal var list: LayoutCoordinates? = null

    private var item: LayoutCoordinates? = null
    private var cameAt = 0L

    /** When the focus left [item], or 0 while it is there. */
    private var leftAt = 0L
    private var from = Rect.Zero
    private var radius = 0f
    private var color = Color.Transparent
    private var job: Job? = null

    /** From 0, all of the block still there, to 1, only the new item. */
    private var done by mutableFloatStateOf(1f)
    // Kept per trail to avoid per-frame allocations; allocated only when a list actually glides.
    private val path by lazy(LazyThreadSafetyMode.NONE) { Path() }
    private val inner by lazy(LazyThreadSafetyMode.NONE) { Path() }
    private val outerRect by lazy(LazyThreadSafetyMode.NONE) { RectF() }
    private val innerRect by lazy(LazyThreadSafetyMode.NONE) { RectF() }
    private val outerBounds by lazy(LazyThreadSafetyMode.NONE) { FloatArray(4) }
    private val trailPaint by lazy(LazyThreadSafetyMode.NONE) { Paint(Paint.ANTI_ALIAS_FLAG) }

    internal fun arrived(at: LayoutCoordinates, radius: Float, color: Color) {
        val now = SystemClock.uptimeMillis()
        // Only straight from one item to the next. One that had the focus for a moment, on the way in, does not count.
        val before = item?.takeIf { it !== at && (leftAt == 0L || now - leftAt <= SAME_MOVE_MS) && now - cameAt >= RESTED_MS }
        item = at
        cameAt = now
        leftAt = 0L
        job?.cancel()
        done = 1f
        if (before == null || ms == 0 || HeldKeys.isHeld) return
        from = trailFrom(boundsOf(before) ?: return, boundsOf(at) ?: return, reach) ?: return
        this.radius = radius
        this.color = color
        trailPaint.color = color.toArgb()
        done = 0f
        job = scope.launch {
            withFrameNanos { }
            while (scrolls()) withFrameNanos { }
            glide(ms) { done = it }
        }
    }

    internal fun left(from: LayoutCoordinates) {
        if (from === item) leftAt = SystemClock.uptimeMillis()
    }

    private fun boundsOf(of: LayoutCoordinates): Rect? {
        val list = list?.takeIf { it.isAttached } ?: return null
        if (!of.isAttached) return null
        // In a window of its own an item has no place in this list.
        return runCatching { list.localBoundingBoxOf(of, clipBounds = false) }.getOrNull()
    }

    internal fun DrawScope.drawTrail() {
        val at = done
        if (at >= 1f) return
        val new = item?.let(::boundsOf) ?: return
        writeTrailOuter(from, new, at, outerBounds)
        val left = outerBounds[0]
        val top = outerBounds[1]
        val right = outerBounds[2]
        val bottom = outerBounds[3]
        if ((right - left) - new.width < 1f && (bottom - top) - new.height < 1f) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            outerRect.set(left, top, right, bottom)
            innerRect.set(new.left, new.top, new.right, new.bottom)
            clipRect {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawDoubleRoundRect(outerRect, radius, radius, innerRect, radius, radius, trailPaint)
                }
            }
        } else {
            path.rewind()
            path.addRoundRect(RoundRect(left, top, right, bottom, radius, radius))
            inner.rewind()
            inner.addRoundRect(RoundRect(new.left, new.top, new.right, new.bottom, radius, radius))
            path.op(path, inner, PathOperation.Difference)
            clipRect { drawPath(path, color) }
        }
    }

    internal companion object {
        const val MS = 120

        /** For the wide rows of a list: less of the light block at a time, for a dark room. */
        const val SHORT = 0.6f

        /** The old item loses the focus in the same move that gives it to the new one. */
        private const val SAME_MOVE_MS = 34L
        private const val RESTED_MS = 50L
    }
}

/**
 * Writes the outer bounds of the gliding block at [at] (0..1) into [out] as [left, top, right, bottom].
 * Clamped so the outer rect always contains [new] even under float rounding, as drawDoubleRoundRect requires.
 */
internal fun writeTrailOuter(from: Rect, new: Rect, at: Float, out: FloatArray) {
    out[0] = if (from.left < new.left) minOf(lerp(from.left, new.left, at), new.left) else new.left
    out[1] = if (from.top < new.top) minOf(lerp(from.top, new.top, at), new.top) else new.top
    out[2] = if (from.right > new.right) maxOf(lerp(from.right, new.right, at), new.right) else new.right
    out[3] = if (from.bottom > new.bottom) maxOf(lerp(from.bottom, new.bottom, at), new.bottom) else new.bottom
}

/**
 * What of the [old] item the block still covers as it goes to the [new] one: at most [reach] of it, and never more than
 * the new item is high. Null when they are no neighbours in one line: the block does not fly over the screen.
 */
internal fun trailFrom(old: Rect, new: Rect, reach: Float): Rect? {
    val down = maxOf(new.top - old.bottom, old.top - new.bottom)
    val aside = maxOf(new.left - old.right, old.left - new.right)
    if (maxOf(down, aside) > new.minDimension || (down > 0f && aside > 0f)) return null
    return if (down >= aside) {
        val room = minOf(old.height, new.height) * reach
        if (old.top < new.top) Rect(new.left, old.bottom - room, new.right, old.bottom) else Rect(new.left, old.top, new.right, old.top + room)
    } else {
        val room = minOf(old.width, new.height) * reach
        if (old.left < new.left) Rect(old.right - room, new.top, old.right, new.bottom) else Rect(old.left, new.top, old.left + room, new.bottom)
    }
}

/** The trail of the list this is in. Null where the focus does not glide. */
val LocalFocusTrail = staticCompositionLocalOf<FocusTrail?> { null }

/** A [FocusTrail] for one list, to hand down in [LocalFocusTrail]. [scrolls] says that the list is moving. */
@Composable
internal fun rememberFocusTrail(reach: Float = 1f, scrolls: () -> Boolean = { false }): FocusTrail {
    val scope = rememberCoroutineScope()
    val trail = remember(scope) { FocusTrail(scope) }
    trail.ms = pageMotionMs(FocusTrail.MS)
    trail.reach = reach
    trail.scrolls = scrolls
    return trail
}

/**
 * Draws [trail] over the list. Both are layers: a step draws only the block again, and neither the list under it nor the
 * page around it.
 */
internal fun Modifier.focusTrail(trail: FocusTrail): Modifier = onPlaced { trail.list = it }
    .graphicsLayer { }
    .drawWithContent {
        drawContent()
        with(trail) { drawTrail() }
    }
    .graphicsLayer { }
