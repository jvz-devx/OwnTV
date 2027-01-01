package tv.own.owntv.ui.stage

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.theme.LocalAnimationLevel
import tv.own.owntv.ui.theme.mpx

/*
 * The small answers of the remote: the focus fill that gives a little at OK, the poster that comes forward, the heart
 * that pops, and the list that glides one row. All of it is drawn only. The focus and the action never wait for it.
 */

/**
 * The focus fill behind a [StageSurface] while it is [shown], [out] further than the item on every side. It tells the
 * [FocusTrail] of its list when the focus comes and goes. [highlighted] is a focus that the item does not have itself.
 */
internal data class FocusFillElement(
    val shown: Boolean,
    val highlighted: Boolean,
    val glides: Boolean,
    val gives: Boolean,
    val radius: Dp,
    val out: Dp,
    val color: Color,
    val focusState: MutableState<Boolean>,
) : ModifierNodeElement<FocusFillNode>() {
    override fun create() = FocusFillNode(this)
    override fun update(node: FocusFillNode) = node.become(this)
}

internal class FocusFillNode(private var look: FocusFillElement) :
    Modifier.Node(), DrawModifierNode, FocusEventModifierNode, KeyInputModifierNode, CompositionLocalConsumerModifierNode {
    private var hasFocus = false

    /** How far the fill is pressed in, from 0 to 1. */
    private var give = 0f
    private var press: Job? = null
    private var up: CompletableDeferred<Unit>? = null

    fun become(look: FocusFillElement) {
        val before = this.look
        this.look = look
        if (look.focusState !== before.focusState && look.focusState.value != hasFocus) look.focusState.value = hasFocus
        if (look.highlighted != before.highlighted) tell(look.highlighted)
    }

    override fun onFocusEvent(focusState: FocusState) {
        val isFocused = focusState.isFocused
        if (isFocused == hasFocus) return
        hasFocus = isFocused
        look.focusState.value = isFocused
        if (!isFocused) release()
        tell(isFocused)
    }

    private fun tell(isHere: Boolean) {
        if (!look.glides || !isAttached) return
        val trail = currentValueOf(LocalFocusTrail) ?: return
        // An item that is not laid out yet has no place.
        val at = runCatching { requireLayoutCoordinates() }.getOrNull() ?: return
        if (isHere) trail.arrived(at, requireDensity().run { look.radius.toPx() }, look.color) else trail.left(at)
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        if (look.gives && hasFocus && (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)) {
            if (event.type == KeyEventType.KeyDown) { if (event.nativeKeyEvent.repeatCount == 0) press() } else up?.complete(Unit)
        }
        return false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = false

    private fun press() {
        release()
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val level = currentValueOf(LocalAnimationLevel)
        if (level.scale(PRESS_MS) == 0) return
        val up = CompletableDeferred<Unit>().also { up = it }
        press = coroutineScope.launch {
            // A short press goes all the way in first, or it would not be seen. When OK opened something, the release of
            // the key goes there and is never heard of here, so the fill comes back by itself then.
            glide(level.scale(PRESS_MS)) { give = it; invalidateDraw() }
            withTimeoutOrNull(LONGEST_MS) { up.await() }
            glide(level.scale(RELEASE_MS)) { give = 1f - it; invalidateDraw() }
        }
    }

    private fun release() {
        press?.cancel()
        press = null
        up = null
        if (give != 0f) { give = 0f; if (isAttached) invalidateDraw() }
    }

    override fun onDetach() { press = null; up = null; give = 0f; hasFocus = false }

    override fun ContentDrawScope.draw() {
        if (look.shown) {
            val out = look.out.toPx() - give * GIVE.toPx()
            drawRoundRect(
                look.color, topLeft = Offset(-out, -out), size = Size(size.width + out * 2, size.height + out * 2),
                cornerRadius = CornerRadius((look.radius.toPx() + out).coerceAtLeast(0f)),
            )
        }
        drawContent()
    }

    private companion object {
        val GIVE = 4.mpx
        const val PRESS_MS = 60
        const val RELEASE_MS = 130
        const val LONGEST_MS = 500L
    }
}

/** A picture that comes forward while its card has the focus. */
@Stable
internal class PictureLift {
    /** From 0, in its place, to 1. */
    var up by mutableFloatStateOf(0f)
    var direction by mutableIntStateOf(0)
    var glint by mutableFloatStateOf(0f)

    /** The card has the focus or had it. The others need nothing that moves. */
    var isTouched = false
        internal set

    internal companion object {
        /** What the picture grows by, and the line in it that stays: more room for it above than at the title below. */
        const val GROWS = 0.05f
        const val STILL = 0.7f
        const val MS = 160
        const val GLINT_MS = 340
        const val BACK_MS = 120
        const val QUIET_MS = 120L
    }
}

@Composable
internal fun rememberPictureLift(focused: Boolean): PictureLift {
    val lift = remember { PictureLift() }
    if (focused) lift.isTouched = true
    if (!lift.isTouched) return lift
    val ms = pageMotionMs(PictureLift.MS)
    val backMs = pageMotionMs(PictureLift.BACK_MS)
    val glintMs = pageMotionMs(PictureLift.GLINT_MS)
    LaunchedEffect(lift, focused, ms) {
        lift.glint = 0f
        lift.direction = 0
        if (ms == 0) {
            lift.up = 0f
            return@LaunchedEffect
        }
        // Keep the existing lift after scrolling settles, but skip the tilt and light on repeated steps.
        val held = HeldKeys.isHeld
        if (focused && !held && HeldKeys.quietMs < PictureLift.QUIET_MS) lift.direction = HeldKeys.lastKey
        if (focused) while (HeldKeys.isHeld && HeldKeys.quietMs < PictureLift.QUIET_MS) delay(PictureLift.QUIET_MS / 3)
        val from = lift.up
        val to = if (focused) 1f else 0f
        if (!focused && held) lift.up = 0f
        else if (from != to) glide(if (focused) ms else backMs) { lift.up = lerp(from, to, it) }
        if (focused && !held && !HeldKeys.isHeld) {
            glide(glintMs, LinearEasing) {
                lift.glint = if (HeldKeys.isHeld) 0f else it
            }
        }
    }
    return lift
}

private class Pop(var value: Boolean) {
    var turn = 0
    var size: MutableFloatState? = null
}

/**
 * Pops once when [value] turns on, and dips when it turns off. Only when it changes here, and with [plays]: hearts that
 * come in with a list stay still.
 */
@Composable
internal fun Modifier.popsWith(value: Boolean, plays: Boolean): Modifier {
    val pop = remember { Pop(value) }
    // Here and not in an effect: the first frame with the new heart is a part of the movement.
    if (pop.value != value) {
        pop.value = value
        if (plays) {
            val upMs = pageMotionMs(110)
            if (upMs > 0) {
                pop.turn++
                val state = pop.size ?: mutableFloatStateOf(1f).also { pop.size = it }
                state.floatValue = if (value) 0.8f else 1f
            }
        }
    }
    if (pop.turn == 0) return this
    val upMs = pageMotionMs(110)
    val backMs = pageMotionMs(150)
    val size = pop.size ?: return this
    LaunchedEffect(pop, pop.turn) {
        val from = size.floatValue
        val top = if (pop.value) 1.2f else 0.82f
        glide(upMs) { size.floatValue = lerp(from, top, it) }
        glide(backMs) { size.floatValue = lerp(top, 1f, it) }
    }
    return graphicsLayer {
        scaleX = size.floatValue
        scaleY = size.floatValue
    }
}

/** Scrolls by [distance] in [ms]. Another scroll, of the next press, takes over from where this one is. */
internal suspend fun ScrollableState.glideBy(distance: Float, ms: Int) = scroll {
    var at = 0f
    glide(ms) {
        val to = distance * it
        scrollBy(to - at)
        at = to
    }
}

/** How long a list takes for one row under a focus that goes on, and a grid for a row of posters. */
internal const val ROW_GLIDE_MS = 130
internal const val POSTER_ROW_GLIDE_MS = 200
