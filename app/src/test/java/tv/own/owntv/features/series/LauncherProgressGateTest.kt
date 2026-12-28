package tv.own.owntv.features.series

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherProgressGateTest {
    private var clock = 0L
    private val gate = LauncherProgressGate { clock }
    private val length = 45 * 60_000L

    /** What a save each ten seconds does: true when it went to the launcher. */
    private fun tick(episode: Long, position: Long, profile: Long = 1): Boolean =
        gate.isDue(profile, episode, position, length).also { if (it) gate.offered(profile, episode, position, length) }

    @Test
    fun `a playing episode goes once a minute`() {
        val sent = (1..18).filter { i -> clock = i * 10_000L; tick(5, 60_000L + clock) }
        assertEquals(listOf(1, 7, 13), sent)
    }

    @Test
    fun `the first seconds do not hold up the row`() {
        clock = 9_000; assertTrue(tick(5, 9_000))
        clock = 19_000; assertTrue(tick(5, 19_000))
        clock = 29_000; assertFalse(tick(5, 29_000))
    }

    @Test
    fun `going back to the start goes at once, and so does what follows`() {
        clock = 10_000; assertTrue(tick(5, 600_000))
        clock = 20_000; assertTrue(tick(5, 4_000))
        clock = 30_000; assertTrue(tick(5, 14_000))
    }

    @Test
    fun `another episode or another profile goes at once`() {
        clock = 10_000; assertTrue(tick(5, 600_000))
        clock = 20_000; assertTrue(tick(6, 20_000))
        clock = 30_000; assertTrue(tick(6, 30_000, profile = 2))
        clock = 40_000; assertFalse(tick(6, 40_000, profile = 2))
    }

    @Test
    fun `the end of an episode always goes`() {
        clock = 10_000; assertTrue(tick(5, length / 2))
        clock = 20_000; assertTrue(tick(5, length * 95 / 100))
        clock = 30_000; assertTrue(tick(5, length * 96 / 100))
        // Back into the episode: the row has to leave the next one again.
        clock = 40_000; assertTrue(tick(5, length / 2))
        clock = 50_000; assertFalse(tick(5, length / 2 + 10_000))
    }
}
