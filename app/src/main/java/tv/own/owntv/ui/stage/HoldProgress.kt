package tv.own.owntv.ui.stage

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.own.owntv.ui.theme.LocalAnimationLevel
import tv.own.owntv.ui.theme.mpx

/** Observe the real OK gesture. Only combinedClickable decides when the menu opens. */
internal object HoldProgress : ModifierNodeElement<HoldProgressNode>() {
    override fun create() = HoldProgressNode()
    override fun update(node: HoldProgressNode) = Unit
    override fun equals(other: Any?) = this === other
    override fun hashCode() = 1907
}

internal class HoldProgressNode : Modifier.Node(), KeyInputModifierNode, FocusEventModifierNode,
    CompositionLocalConsumerModifierNode, DrawModifierNode {
    private var focused = false
    private var job: Job? = null
    private var progress = 0f

    override fun onFocusEvent(focusState: FocusState) {
        focused = focusState.isFocused
        if (!focused) clear()
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        if (!focused) return false
        when (event.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                if (event.type == KeyEventType.KeyUp) clear()
                else if (event.nativeKeyEvent.repeatCount == 0) start(event.nativeKeyEvent.downTime)
            }
            else -> clear()
        }
        return false
    }

    override fun onKeyEvent(event: KeyEvent) = false

    private fun start(started: Long) {
        clear()
        if (!ValueAnimator.areAnimatorsEnabled() || currentValueOf(LocalAnimationLevel).scale(100) == 0) return
        val timeout = currentValueOf(LocalViewConfiguration).longPressTimeoutMillis
        val quiet = minOf(120L, timeout / 3)
        if (timeout <= quiet) return
        job = coroutineScope.launch {
            delay((started + quiet - SystemClock.uptimeMillis()).coerceAtLeast(0L))
            do {
                withFrameNanos {
                    progress = ((SystemClock.uptimeMillis() - started - quiet).toFloat() / (timeout - quiet)).coerceIn(0f, 1f)
                    invalidateDraw()
                }
            } while (progress < 1f)
            delay(65)
            progress = 0f
            invalidateDraw()
        }
    }

    private fun clear() {
        job?.cancel()
        job = null
        if (progress != 0f) {
            progress = 0f
            if (isAttached) invalidateDraw()
        }
    }

    override fun onDetach() { focused = false; clear() }
    override fun onReset() = clear()

    override fun ContentDrawScope.draw() {
        drawContent()
        if (progress <= 0f) return
        val r = minOf(21.mpx.toPx(), size.minDimension * 0.34f)
        if (r <= 0f) return
        val center = Offset(if (layoutDirection == LayoutDirection.Ltr) size.width - r * 1.4f else r * 1.4f, r * 1.4f)
        drawCircle(Color(0xED0B191B), r, center)
        val radius = r * 0.72f
        val stroke = Stroke(width = r * 0.17f, cap = StrokeCap.Round)
        drawCircle(Color.White.copy(alpha = 0.24f), radius, center, style = stroke)
        drawArc(Color.White, -90f, progress * 360f, false, center - Offset(radius, radius),
            Size(radius * 2f, radius * 2f), style = stroke)
    }
}
