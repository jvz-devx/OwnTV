package tv.own.owntv.ui.look

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookQualityTest {
    @Test
    fun `chooses full, light, half-rate light or still by PERF thresholds`() {
        assertEquals(LookLevel.FULL, LookLevel.choose(4.8f, 3.0f, hasFloatTargets = true, isSmall = false))
        assertEquals(LookLevel.FULL, LookLevel.choose(6.0f, 3.0f, hasFloatTargets = true, isSmall = false))
        assertEquals(LookLevel.LIGHT, LookLevel.choose(6.5f, 7.7f, hasFloatTargets = true, isSmall = false))
        assertEquals(LookLevel.LIGHT, LookLevel.choose(20f, 10.0f, hasFloatTargets = true, isSmall = false))
        assertEquals(LookLevel.LIGHT_HALF, LookLevel.choose(20f, 15.0f, hasFloatTargets = true, isSmall = false))
        assertEquals(LookLevel.LIGHT_HALF, LookLevel.choose(20f, 20.0f, hasFloatTargets = true, isSmall = false))
        assertEquals(LookLevel.STILL, LookLevel.choose(25f, 20.5f, hasFloatTargets = true, isSmall = false))
    }

    @Test
    fun `weak devices and missing float targets fall back safely`() {
        assertEquals(
            "small-memory box always stays on still picture",
            LookLevel.STILL,
            LookLevel.choose(2.0f, 1.5f, hasFloatTargets = true, isSmall = true),
        )
        assertEquals(
            "without float targets Glow skips level 0 and takes level 1",
            LookLevel.LIGHT,
            LookLevel.choose(3.0f, 7.5f, hasFloatTargets = false, isSmall = false, fullNeedsFloat = true, lightNeedsFloat = false),
        )
        assertEquals(
            "when light also needs float targets, falls back to still",
            LookLevel.STILL,
            LookLevel.choose(3.0f, 4.0f, hasFloatTargets = false, isSmall = false, fullNeedsFloat = true, lightNeedsFloat = true),
        )
        assertEquals(
            "Flow level 0 does not need float targets",
            LookLevel.FULL,
            LookLevel.choose(4.2f, 3.0f, hasFloatTargets = false, isSmall = false, fullNeedsFloat = false, lightNeedsFloat = false),
        )
    }

    @Test
    fun `two consecutive over-budget changes permanently lower the level between changes`() {
        val tracker = LookQualityTracker(LookLevel.FULL)
        // First slow change does not lower level yet, and never mid-change.
        repeat(10) {
            tracker.took(8.5f)
            assertEquals(LookLevel.FULL, tracker.level)
        }
        assertFalse("one slow change is tolerated", tracker.endChange())
        assertEquals(LookLevel.FULL, tracker.level)

        // Second slow change in a row lowers FULL -> LIGHT.
        repeat(10) { tracker.took(8.5f) }
        assertTrue(tracker.endChange())
        assertEquals(LookLevel.LIGHT, tracker.level)
        assertFalse(tracker.isHalfRate)

        // A good change resets the streak.
        repeat(10) { tracker.took(12f) }
        assertFalse(tracker.endChange())
        assertTrue("hysteresis drops to 30 Hz above 11 ms", tracker.isHalfRate)
        repeat(20) { tracker.took(6.5f) }
        assertFalse(tracker.endChange())
        assertFalse("returns to 60 Hz below 8 ms", tracker.isHalfRate)

        // Two consecutive changes over 10 ms lower LIGHT -> LIGHT_HALF -> STILL.
        repeat(12) { tracker.took(14f) }
        assertFalse(tracker.endChange())
        repeat(12) { tracker.took(14f) }
        assertTrue(tracker.endChange())
        assertEquals(LookLevel.LIGHT_HALF, tracker.level)
        assertTrue(tracker.isHalfRate)

        repeat(12) { tracker.took(25f) }
        assertFalse(tracker.endChange())
        repeat(12) { tracker.took(25f) }
        assertTrue(tracker.endChange())
        assertEquals(LookLevel.STILL, tracker.level)
    }

    @Test
    fun `a pattern with thin lines may take more of a frame before it loses its sharp tier`() {
        assertEquals(LookLevel.LIGHT, LookLevel.choose(7.2f, 4.9f, hasFloatTargets = true, isSmall = false))
        assertEquals(LookLevel.FULL, LookLevel.choose(7.2f, 4.9f, hasFloatTargets = true, isSmall = false, fullBudgetMs = 10f))

        val tracker = LookQualityTracker(LookLevel.FULL, fullBudgetMs = 10f)
        repeat(4) {
            repeat(10) { tracker.took(9f) }
            assertFalse(tracker.endChange())
        }
        assertEquals(LookLevel.FULL, tracker.level)
    }

    @Test
    fun `Flow chooses native full quality at 30 Hz on Chromecast HD timings without immediate downgrade`() {
        // Chromecast HD measured 17.24 ms at level 0 and 10.35 ms at level 1 -> FULL_HALF (native, 30 Hz).
        val chromecast = LookLevel.choose(
            level0Ms = 17.24f,
            level1Ms = 10.35f,
            hasFloatTargets = false,
            isSmall = false,
            fullNeedsFloat = false,
            lightNeedsFloat = false,
            preferFullHalf = true,
            fullHalfBudgetMs = 24f,
        )
        assertEquals(LookLevel.FULL_HALF, chromecast)
        assertFalse("FULL_HALF keeps native full shader and density", chromecast.isLight)
        assertTrue("FULL_HALF runs at even 30 Hz", chromecast.isHalfRate)

        // Faster TVs still resolve to FULL at 60 Hz.
        val fastTv = LookLevel.choose(
            level0Ms = 4.2f,
            level1Ms = 3.0f,
            hasFloatTargets = false,
            isSmall = false,
            fullNeedsFloat = false,
            lightNeedsFloat = false,
            preferFullHalf = true,
            fullHalfBudgetMs = 24f,
        )
        assertEquals(LookLevel.FULL, fastTv)
        assertFalse(fastTv.isHalfRate)

        // Boxes slower than the 30 Hz full budget still fall back cleanly to LIGHT_HALF / STILL.
        assertEquals(
            LookLevel.LIGHT_HALF,
            LookLevel.choose(
                level0Ms = 26f,
                level1Ms = 15f,
                hasFloatTargets = false,
                isSmall = false,
                fullNeedsFloat = false,
                lightNeedsFloat = false,
                preferFullHalf = true,
                fullHalfBudgetMs = 24f,
            ),
        )
        assertEquals(
            LookLevel.STILL,
            LookLevel.choose(
                level0Ms = 28f,
                level1Ms = 22f,
                hasFloatTargets = false,
                isSmall = false,
                fullNeedsFloat = false,
                lightNeedsFloat = false,
                preferFullHalf = true,
                fullHalfBudgetMs = 24f,
            ),
        )

        // Live 17-21 ms transition frames do not immediately downgrade FULL_HALF.
        val tracker = LookQualityTracker(LookLevel.FULL_HALF, fullHalfBudgetMs = 24f, preferFullHalf = true)
        assertTrue(tracker.isHalfRate)
        repeat(4) {
            repeat(10) { tracker.took(20.5f) }
            assertFalse("headroom inside 24 ms 30 Hz budget avoids downgrade", tracker.endChange())
            assertEquals(LookLevel.FULL_HALF, tracker.level)
            assertTrue(tracker.isHalfRate)
        }

        // Sustained frames above 24 ms lower FULL_HALF -> LIGHT_HALF.
        repeat(10) { tracker.took(26f) }
        assertFalse("one slow change is tolerated", tracker.endChange())
        repeat(10) { tracker.took(26f) }
        assertTrue("two consecutive over-budget changes lower FULL_HALF -> LIGHT_HALF", tracker.endChange())
        assertEquals(LookLevel.LIGHT_HALF, tracker.level)
        assertTrue(tracker.isHalfRate)
    }

    @Test
    fun `half-rate cadence avoids double skipping on 17 ms transition and rest frames`() {
        // Transition frame took 17.24 ms -> next vsync is at 33.33 ms (>= 25 ms), must NOT skip again.
        assertFalse(shouldSkipHalfRate(wantsHalfRate = true, isChanging = true, restIntervalMs = 20L, elapsedNs = 33_333_333L))
        // Faster transition frame finished before vsync 1 (16.67 ms < 25 ms) -> skips once to hit 30 Hz.
        assertTrue(shouldSkipHalfRate(wantsHalfRate = true, isChanging = true, restIntervalMs = 20L, elapsedNs = 16_666_667L))
        // Full 60 Hz tier never skips.
        assertFalse(shouldSkipHalfRate(wantsHalfRate = false, isChanging = true, restIntervalMs = 20L, elapsedNs = 16_666_667L))

        // Rest frame at 20 ms target: subtract already-elapsed draw time so a 17 ms frame still hits vsync 2 (33.3 ms).
        assertEquals(19L, nextRestDelayMs(restIntervalMs = 20L, elapsedNs = 1_000_000L))
        assertEquals(3L, nextRestDelayMs(restIntervalMs = 20L, elapsedNs = 17_240_000L))
        assertEquals(0L, nextRestDelayMs(restIntervalMs = 20L, elapsedNs = 21_000_000L))
    }

    @Test
    fun `quality level is stored per GPU and app version in LookPreferences`() {
        val stored = HashMap<String, Any?>()
        fun open() = LookPreferences(object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = Stored(stored)
        })

        assertNull(open().levelOf("GLOW_LIVE", "Mali-G31 10 1920x1080"))
        open().keepLevel("GLOW_LIVE", "Mali-G31 10 1920x1080", LookLevel.LIGHT)
        assertEquals(LookLevel.LIGHT, open().levelOf("GLOW_LIVE", "Mali-G31 10 1920x1080"))
        assertNull("another app version invalidates cached level", open().levelOf("GLOW_LIVE", "Mali-G31 11 1920x1080"))
        assertNull("another look has its own slot", open().levelOf("FLOW_LIVE", "Mali-G31 10 1920x1080"))
        open().keepLevel("GLOW_LIVE", "Mali-G31 10 1920x1080", null)
        assertNull(open().levelOf("GLOW_LIVE", "Mali-G31 10 1920x1080"))
    }
}
