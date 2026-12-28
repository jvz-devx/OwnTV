package tv.own.owntv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay

/**
 * How many milliseconds this has been on screen, counted on every [stepMs]. For a small motion that goes on for hours:
 * a transition draws the whole window again on each frame, which [OwnTVSpinner] explains. Read it while drawing or
 * placing, not while composing. It waits for a frame, so it stands still while the app is not on screen.
 */
@Composable
internal fun rememberStepClock(stepMs: Long): LongState {
    val elapsed = remember { mutableLongStateOf(0L) }
    LaunchedEffect(stepMs) {
        val start = withFrameMillis { it }
        while (true) {
            delay(stepMs)
            elapsed.longValue = withFrameMillis { it } - start
        }
    }
    return elapsed
}

/** From 0 to 1 in [oneWayMs] and back to 0 in as long, over and over. */
internal fun thereAndBack(elapsedMs: Long, oneWayMs: Int): Float {
    val at = elapsedMs % (2L * oneWayMs)
    return (if (at <= oneWayMs) at else 2L * oneWayMs - at) / oneWayMs.toFloat()
}

/** Steps for something that dances. */
internal const val DANCE_STEP_MS = 50L

/** Steps for something that fades in and out. */
internal const val PULSE_STEP_MS = 100L
