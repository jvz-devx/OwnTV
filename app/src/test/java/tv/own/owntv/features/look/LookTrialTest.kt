package tv.own.owntv.features.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookPattern

class LookTrialTest {
    private var stored = LookChoice()
    private var saves = 0
    private val silk = LookChoice(LookPattern.SILK)
    private val trial = LookTrial({ stored }) { stored = it; saves++ }

    @Test
    fun aShownLookIsNotStored() {
        trial.show(silk)
        assertEquals(silk, trial.look)
        assertEquals(LookChoice(), stored)
        assertFalse(trial.isStored)
    }

    @Test
    fun storingKeepsItAndIsDoneOnce() {
        trial.show(silk)
        trial.store()
        trial.store()
        assertEquals(silk, stored)
        assertEquals(1, saves)
        assertTrue(trial.isStored)
    }

    @Test
    fun droppingGoesBackToTheStoredOne() {
        trial.show(silk)
        trial.drop()
        assertEquals(LookChoice(), trial.look)
        assertEquals(0, saves)
    }
}
