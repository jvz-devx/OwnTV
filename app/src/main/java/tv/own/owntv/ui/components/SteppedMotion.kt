package tv.own.owntv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

/**
 * The time an endless animation has been running, in ms, in steps of [stepMs]. For the same reason as
 * [OwnTVSpinner]: each frame redraws the whole window, so a small mark that moves on every frame takes the
 * time of whatever else is on screen, for as long as music plays or a recording runs.
 *
 * Read it while drawing (a canvas, graphicsLayer { }, offset { }), so a step recomposes nothing. With the
 * animations of the device itself switched off it is [STANDS_STILL].
 */
@Composable
internal fun rememberSteppedMillis(stepMs: Long): LongState {
    val elapsed = remember { mutableLongStateOf(0L) }
    LaunchedEffect(stepMs) {
        var last = withFrameNanos { it }
        var nanos = 0.0
        suspend fun scale() = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        while (true) {
            if (scale() <= 0f) elapsed.longValue = STANDS_STILL
            // Half a frame early, so that the frame waited for next is the one this step belongs to. That wait
            // also stops the steps while the app is not on screen.
            delay(stepMs - HALF_FRAME_MS)
            val scale = scale()
            withFrameNanos { frame ->
                if (scale > 0f) {
                    nanos += (frame - last) / scale
                    elapsed.longValue = (nanos / 1_000_000).toLong()
                }
                last = frame
            }
        }
    }
    return elapsed
}

/** No time but the end of the motion, whatever its period: there an endless animation of Compose rests as well. */
internal const val STANDS_STILL = -1L

/** From 0 to 1 in [periodMs], and then from 0 again. */
internal fun loop(millis: Long, periodMs: Int): Float =
    if (millis == STANDS_STILL) 1f else (millis % periodMs).toFloat() / periodMs

/** From 0 to 1 in [periodMs], and as long back to 0. */
internal fun swing(millis: Long, periodMs: Int): Float {
    if (millis == STANDS_STILL) return 1f
    val way = (millis % (periodMs * 2L)).toFloat() / periodMs
    return if (way <= 1f) way else 2f - way
}

/** The step for small marks that move: ten times a second still reads as moving. */
internal const val MARK_STEP_MS = 100L

/** The step for bars that dance: they go up and down in under a second, so ten steps a second would look jerky. */
internal const val DANCE_STEP_MS = 50L

private const val HALF_FRAME_MS = 8L
