package tv.own.owntv.ui.components

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.util.lerp
import org.junit.Assert.assertEquals
import org.junit.Test

/** The stepped marks take the same values at the same moments as the per-frame animations they replaced. */
class SteppedMotionTest {

    private fun animated(from: Float, to: Float, periodMs: Int, mode: RepeatMode, easing: Easing, millis: Long): Float {
        val vector = Float.VectorConverter
        return vector.convertFromVector(
            infiniteRepeatable<Float>(tween(periodMs, easing = easing), mode).vectorize(vector).getValueFromNanos(
                millis * 1_000_000L, vector.convertToVector(from), vector.convertToVector(to), vector.convertToVector(0f),
            ),
        )
    }

    private fun assertSame(periodMs: Int, from: Float, to: Float, mode: RepeatMode, easing: Easing = LinearEasing, stepped: (Long) -> Float) {
        for (millis in 0L..periodMs * 5L step 37L) {
            // At the very turn both ends of a repeat are right.
            if (millis % periodMs == 0L) continue
            assertEquals("at $millis ms", animated(from, to, periodMs, mode, easing, millis), stepped(millis), (to - from).let { if (it < 0) -it else it } * 0.001f)
        }
    }

    @Test
    fun `the red dot of a recording`() =
        assertSame(900, 1f, 0.25f, RepeatMode.Reverse) { lerp(1f, 0.25f, swing(it, 900)) }

    @Test
    fun `the bars of the music in the top bar`() = (0 until 5).forEach { bar ->
        val period = 420 + bar * 90
        assertSame(period, 0.25f, 1f, RepeatMode.Reverse) { lerp(0.25f, 1f, swing(it, period)) }
    }

    @Test
    fun `the record`() = assertSame(6000, 0f, 360f, RepeatMode.Restart) { 360f * loop(it, 6000) }

    @Test
    fun `the bars beside the title`() =
        assertSame(1000, 0f, 2f, RepeatMode.Restart, FastOutSlowInEasing) { 2f * FastOutSlowInEasing.transform(loop(it, 1000)) }

    /** The animations they replaced went to their end then: the Live dot lit, the bars at full height. */
    @Test
    fun `with the animations of the device off they rest at their end`() {
        for (period in listOf(420, 700, 40_000)) assertEquals(1f, swing(STANDS_STILL, period), 0f)
        for (period in listOf(1000, 6000)) assertEquals(1f, loop(STANDS_STILL, period), 0f)
    }

    @Test
    fun `the page that wanders`() =
        assertSame(40_000, -7f, 7f, RepeatMode.Reverse, FastOutSlowInEasing) { lerp(-7f, 7f, FastOutSlowInEasing.transform(swing(it, 40_000))) }
}
