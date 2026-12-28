package tv.own.owntv.features.look.intro

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.settings.SettingsRepository.LiveView
import tv.own.owntv.core.settings.StartupMode
import tv.own.owntv.features.look.LookKey
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookPattern

class IntroRuleTest {
    private fun opens(seen: Int = 0, isUpgrading: Boolean = false, hasLink: Boolean = false, isPlaying: Boolean = false, current: Int = 1) =
        introductionOpens(seen, isUpgrading, hasLink, isPlaying, current)

    /** Runs an introduction from its opening to [key] on a device that has seen [seen]. */
    private fun seenAfter(seen: Int, situation: IntroSituation, vararg keys: LookKey): Int {
        var now = seen
        val screen = IntroTestScreen(situation)
        screen.open()
        keys.forEach { screen.press(it).pass(1000) }
        if (screen.seen > 0) now = LOOK_INTRODUCTION
        return now
    }

    @Test
    fun itOpensOnceAndAgainWhenThereIsANewOne() {
        assertTrue("never seen", opens())
        assertFalse(opens(seen = 1))
        assertTrue("a later version has something new", opens(seen = 1, current = 2))
        assertFalse("an older version after a newer one", opens(seen = 2, current = 1))
    }

    @Test
    fun yesAndSkippingAreBothSeen() {
        for (situation in listOf(IntroSituation.UPDATE, IntroSituation.FIRST)) {
            assertFalse("yes", opens(seenAfter(0, situation, LookKey.OK, LookKey.OK)))
            assertFalse("skipped", opens(seenAfter(0, situation, LookKey.BACK)))
            assertTrue("closed halfway", opens(seenAfter(0, situation, LookKey.OK, LookKey.END)))
        }
        assertTrue("from Settings it says nothing", opens(seenAfter(0, IntroSituation.SETTINGS, LookKey.BACK)))
    }

    @Test
    fun somethingElseGoesFirst() {
        assertFalse("a link from the home screen", opens(hasLink = true))
        assertFalse("the database is being changed", opens(isUpgrading = true))
        assertFalse("something plays", opens(isPlaying = true))
    }

    @Test
    fun oneStartDecidesOnce() {
        val gate = IntroGate()
        gate.decide(isFirst = false) { false }
        gate.decide(isFirst = false) { true }
        assertNull("the link was opened, and it does not come after all", gate.situation)
        assertEquals(IntroSituation.FIRST, IntroGate().also { it.decide(isFirst = true) { true } }.situation)
        assertEquals(IntroSituation.UPDATE, IntroGate().also { it.decide(isFirst = false) { true } }.situation)
        gate.openFromSettings()
        assertEquals("from Settings always", IntroSituation.SETTINGS, gate.situation)
        gate.close()
        assertNull(gate.situation)
    }

    private fun madeAgain(gate: IntroGate): IntroGate {
        val kept = with(IntroGate.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(gate) }
        return IntroGate.Saver.restore(kept!!)!!
    }

    @Test
    fun anotherLanguageBringsTheSameQuestionBack() {
        val gate = IntroGate().also { it.decide(isFirst = false) { true } }
        val screen = IntroTestScreen(stored = LookChoice(LookPattern.GLOW, LookHue.PINK)).toColor()
        gate.open = screen.intro
        val again = madeAgain(gate)
        assertTrue(again.isDecided)
        assertEquals(IntroSituation.UPDATE, again.situation)
        assertEquals(IntroSaved(true, LookPattern.GLOW, LookHue.PINK), again.takeSaved())
        assertNull("once", again.takeSaved())
    }

    @Test
    fun anAnswerDoesNotComeBackAndAnOpeningDoes() {
        val gate = IntroGate().also { it.decide(isFirst = false) { true } }
        val screen = IntroTestScreen()
        gate.open = screen.intro
        assertEquals("nobody has seen it yet", IntroSituation.UPDATE, madeAgain(gate).situation)
        screen.open().press(LookKey.BACK)
        assertNull("skipped, and still on its way", madeAgain(gate).situation)
    }

    @Test
    fun everyStartHasAnEnd() {
        assertEquals(IntroEnd.HOME, introEndOf(StartupMode.HOME, LiveView.GUIDE, hasFavoritesOnHome = true))
        assertEquals(IntroEnd.HOME_PLAIN, introEndOf(StartupMode.HOME, LiveView.LIST, hasFavoritesOnHome = false))
        assertEquals(IntroEnd.LIVE, introEndOf(StartupMode.FAVORITES, LiveView.LIST, true))
        assertEquals("the guide has no example", IntroEnd.OTHER, introEndOf(StartupMode.LAST_CHANNEL_LIVE, LiveView.GUIDE, true))
        assertEquals(IntroEnd.OTHER, introEndOf(StartupMode.LAST_CHANNEL_GUIDE, LiveView.LIST, true))
        assertEquals(IntroEnd.PLAYER, introEndOf(StartupMode.LAST_CHANNEL, LiveView.LIST, true))
        assertEquals(IntroEnd.PLAYER, introEndOf(StartupMode.SPECIFIC_CHANNEL, LiveView.LIST, true))
    }

    private class Remote(val screen: IntroTestScreen, isRtl: Boolean = false) {
        val pressed = ArrayList<LookKey>()
        val keys = IntroKeys({ screen.intro }, { isRtl }) { key, isHeld -> pressed += key; screen.intro.press(key, isHeld) }
        fun down(code: Int, repeat: Int = 0) = keys.take(code, isDown = true, repeat)
        fun up(code: Int) = keys.take(code, isDown = false, 0)
    }

    @Test
    fun backCountsWhenItComesUpAndOnlyWhenItWentDownHere() {
        val remote = Remote(IntroTestScreen().open())
        assertTrue(remote.up(KeyEvent.KEYCODE_BACK))
        assertEquals("it went down before", emptyList<LookKey>(), remote.pressed)
        remote.down(KeyEvent.KEYCODE_BACK)
        assertEquals(emptyList<LookKey>(), remote.pressed)
        remote.up(KeyEvent.KEYCODE_BACK)
        assertEquals(listOf(LookKey.BACK), remote.pressed)
    }

    @Test
    fun aKeyHeldFromBeforeDoesNothing() {
        val remote = Remote(IntroTestScreen().open())
        repeat(5) { assertTrue(remote.down(KeyEvent.KEYCODE_DPAD_RIGHT, repeat = it + 1)) }
        assertEquals(emptyList<LookKey>(), remote.pressed)
    }

    @Test
    fun mediaKeysStopHereAndTheVolumeGoesOn() {
        val remote = Remote(IntroTestScreen().open())
        assertTrue(remote.down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertTrue(remote.down(KeyEvent.KEYCODE_CHANNEL_UP))
        assertFalse(remote.down(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(emptyList<LookKey>(), remote.pressed)
    }

    @Test
    fun inARightToLeftLanguageTheArrowsChangePlaces() {
        val remote = Remote(IntroTestScreen().open(), isRtl = true)
        remote.down(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(listOf(LookKey.END), remote.pressed)
        assertEquals(LookPattern.GLOW, remote.screen.intro.pattern)
    }

    @Test
    fun theLastKeyBeforeTheEndIsForThePageAndTheKeyThatEndedItIsNot() {
        val remote = Remote(IntroTestScreen(appTakes = 0).toColor())
        remote.down(KeyEvent.KEYCODE_DPAD_CENTER)
        assertNull("this one was the answer", remote.keys.pending)
        remote.screen.pass(100)
        remote.down(KeyEvent.KEYCODE_DPAD_DOWN)
        remote.up(KeyEvent.KEYCODE_DPAD_DOWN)
        remote.down(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, remote.keys.pending)
        remote.screen.pass(400)
        assertFalse(remote.screen.intro.hasKeys)
        assertTrue("held on, it stays here", remote.down(KeyEvent.KEYCODE_DPAD_RIGHT, repeat = 1))
        assertTrue("and also comes up here", remote.up(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("as the answer does", remote.up(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse("a new one is for the page", remote.down(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, remote.keys.takePending())
        assertNull(remote.keys.takePending())
    }
}
