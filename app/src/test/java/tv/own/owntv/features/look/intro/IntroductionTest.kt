package tv.own.owntv.features.look.intro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.features.look.LookKey
import tv.own.owntv.features.look.intro.Introduction.Mode
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.LookStrength

class IntroductionTest {
    private val glow = LookChoice(LookPattern.GLOW, LookHue.ORANGE, second = LookHue.BLUE, strength = LookStrength.CALM)

    @Test
    fun theOpeningEndsWithTheFirstQuestion() {
        val screen = IntroTestScreen()
        screen.intro.begin()
        assertEquals(Mode.OPENING, screen.pass(2270).intro.mode)
        assertEquals(Mode.PATTERN, screen.pass(20).intro.mode)
        assertEquals(LookPattern.SILK, screen.intro.pattern)
        assertNull("in the accent of the app", screen.intro.hue)
        assertEquals("only shown", LookPattern.NONE, screen.stored.pattern)
    }

    @Test
    fun itBeginsWithWhatTheUserHas() {
        val screen = IntroTestScreen(stored = glow).open()
        assertEquals(LookPattern.GLOW, screen.intro.pattern)
        assertEquals(LookHue.ORANGE, screen.intro.hue)
    }

    @Test
    fun yesStoresPatternAndColorAndLeavesTheRest() {
        val screen = IntroTestScreen(stored = glow).open()
        screen.press(LookKey.START).pass(700).press(LookKey.OK).pass(700).press(LookKey.END).pass(700)
        assertEquals("nothing is stored while choosing", 0, screen.writes)
        screen.press(LookKey.OK)
        assertEquals("with the key, before anything moves", glow.copy(pattern = LookPattern.SILK, hue = LookHue.YELLOW), screen.stored)
        assertEquals(1, screen.seen)
        assertEquals(Mode.ENDING, screen.intro.mode)
        assertEquals(Mode.OVER, screen.pass(3000).intro.mode)
        assertEquals(1, screen.writes)
        assertEquals(1, screen.seen)
    }

    @Test
    fun noneAsksForNoColorAndKeepsTheOldOne() {
        val screen = IntroTestScreen(stored = glow).open()
        screen.press(LookKey.START, LookKey.START).pass(700)
        assertEquals("down has nowhere to go", Mode.PATTERN, screen.press(LookKey.DOWN).intro.mode)
        screen.press(LookKey.OK)
        assertEquals(Mode.ENDING, screen.intro.mode)
        assertEquals(glow.copy(pattern = LookPattern.NONE), screen.stored)
    }

    @Test
    fun backSkipsEverywhereAndKeepsWhatThereWas() {
        for (question in listOf(false, true)) {
            val screen = IntroTestScreen(stored = glow)
            if (question) screen.toColor() else screen.open()
            screen.press(LookKey.END).pass(300).press(LookKey.BACK).pass(3000)
            assertEquals(glow, screen.stored)
            assertEquals(0, screen.writes)
            assertEquals(1, screen.seen)
            assertEquals(Mode.OVER, screen.intro.mode)
        }
    }

    @Test
    fun fromSettingsItCountsForNothing() {
        val yes = IntroTestScreen(IntroSituation.SETTINGS, stored = glow).toColor().press(LookKey.END).pass(300).press(LookKey.OK).pass(2000)
        assertEquals(LookHue.YELLOW, yes.stored.hue)
        assertEquals(0, yes.seen)
        val no = IntroTestScreen(IntroSituation.SETTINGS, stored = glow).open().press(LookKey.BACK).pass(2000)
        assertEquals(glow, no.stored)
        assertEquals(0, no.seen)
        assertTrue("without a line about later", no.intro.isGone)
    }

    @Test
    fun twoQuickPressesChooseNothingNobodyHasRead() {
        val screen = IntroTestScreen()
        screen.intro.begin()
        screen.pass(900).press(LookKey.OK).pass(100).press(LookKey.OK)
        assertEquals(Mode.PATTERN, screen.intro.mode)
        screen.pass(300).press(LookKey.OK)
        assertEquals(Mode.COLOR, screen.intro.mode)
        screen.pass(200).press(LookKey.OK)
        assertEquals("the same after a change of question", Mode.COLOR, screen.intro.mode)
        assertEquals(0, screen.writes)
    }

    @Test
    fun aHeldOkOrBackDoesNothing() {
        val screen = IntroTestScreen()
        screen.intro.begin()
        for (at in 0..4000 step 50) {
            screen.pass(50)
            screen.intro.press(LookKey.OK, isHeld = true)
            screen.intro.press(LookKey.BACK, isHeld = true)
        }
        assertEquals(Mode.PATTERN, screen.intro.mode)
        assertEquals(0, screen.writes + screen.seen)
    }

    @Test
    fun theArrowThatCutsTheOpeningShortChoosesNothingHoweverLongItIsHeld() {
        val screen = IntroTestScreen()
        screen.intro.begin()
        screen.pass(600).press(LookKey.END)
        repeat(10) { screen.pass(50).intro.press(LookKey.END, isHeld = true) }
        assertEquals(LookPattern.SILK, screen.intro.pattern)
        assertEquals(LookPattern.GLOW, screen.press(LookKey.END).intro.pattern)
    }

    @Test
    fun aHeldArrowShowsOnlyWhereItStops() {
        val screen = IntroTestScreen().toColor()
        val looks = ArrayList<LookChoice?>()
        screen.press(LookKey.END)
        repeat(6) {
            screen.pass(50).intro.press(LookKey.END, isHeld = true)
            looks += screen.light.look
        }
        assertEquals("only the first press is shown", 1, looks.distinct().size)
        assertEquals(LookHue.CYAN, screen.intro.hue)
        assertEquals(LookHue.CYAN, screen.pass(150).light.look?.hue)
    }

    @Test
    fun okRightAfterAHeldArrowStoresAndShowsWhatTheFocusIsOn() {
        val screen = IntroTestScreen().toColor().press(LookKey.END)
        screen.intro.press(LookKey.END, isHeld = true)
        screen.press(LookKey.OK)
        assertEquals(LookHue.ORANGE, screen.stored.hue)
        assertEquals(screen.stored, screen.light.look)
    }

    @Test
    fun theLightComesOutOfTheIconAndDrawsAside() {
        val screen = IntroTestScreen()
        screen.intro.begin()
        assertEquals(listOf("show SILK from 960, 548"), screen.pass(210).light.asked)
        assertEquals("open at 960, 548", screen.pass(20).light.asked.last())
        assertEquals("travel to DETAILS in 1300", screen.pass(1020).light.asked.last())
        assertEquals("nothing more until a key", 3, screen.pass(2000).light.asked.size)
        val short = IntroTestScreen()
        short.intro.begin()
        assertEquals(listOf("open at 960, 548", "travel to DETAILS in 1300", "hurry in 240"), short.pass(100).press(LookKey.OK).light.asked.drop(1))
        val skipped = IntroTestScreen()
        skipped.intro.begin()
        assertEquals(listOf("show NONE from 960, 540", "open at 960, 540", "travel to HOME in 600"), skipped.pass(30).press(LookKey.BACK).light.asked.drop(1))
    }

    @Test
    fun theChoicesStopAtBothEnds() {
        val screen = IntroTestScreen().open()
        repeat(6) { screen.press(LookKey.END).pass(50) }
        assertEquals(LookPattern.RIBBED, screen.intro.pattern)
        repeat(6) { screen.press(LookKey.START).pass(50) }
        assertEquals(LookPattern.NONE, screen.intro.pattern)
    }

    @Test
    fun ribbedGlassIsColoredOnTheFilmPageAndTheOthersOnHome() {
        val silk = IntroTestScreen().toColor()
        assertEquals(IntroPage.HOME, silk.intro.page)
        assertEquals(PLACES.inMenu.y, silk.stage.iconY.value)
        val ribbed = IntroTestScreen(stored = LookChoice(LookPattern.RIBBED)).toColor()
        assertEquals(IntroPage.FILM, ribbed.intro.page)
        assertEquals("the icon stays in the strip", PLACES.inStrip.y, ribbed.stage.iconY.value)
        assertEquals("so the colors begin after it", 300f, ribbed.stage.focusX.value)
        ribbed.press(LookKey.OK).pass(3000)
        assertEquals(IntroPage.HOME, ribbed.intro.page)
        assertEquals(PLACES.inMenu.y, ribbed.stage.iconY.value)
    }

    @Test
    fun upGoesBackToThePatternAndTheIconComesAlong() {
        val screen = IntroTestScreen().toColor().press(LookKey.UP).pass(1000)
        assertEquals(Mode.PATTERN, screen.intro.mode)
        assertEquals(IntroPage.FILM, screen.intro.page)
        assertEquals(PLACES.inStrip.x, screen.stage.iconX.value)
        assertEquals(LookScreen.DETAILS, screen.light.screen)
    }

    @Test
    fun atRestOtherExamplesComeByOnce() {
        val screen = IntroTestScreen().open()
        val seen = ArrayList<IntroPage>()
        repeat(400) {
            screen.pass(100)
            if (seen.lastOrNull() != screen.intro.page) seen += screen.intro.page
            assertTrue("never more than two pages", screen.intro.examples.size <= 2)
            assertTrue("the page on the screen is there", screen.intro.page in screen.intro.examples)
        }
        assertEquals(listOf(IntroPage.FILM, IntroPage.LIVE, IntroPage.PROFILES, IntroPage.FILM), seen)
        assertEquals("the question did not change", Mode.PATTERN, screen.intro.mode)
    }

    @Test
    fun aKeyAtRestBringsTheFilmPageBackAndDoesItsWork() {
        val screen = IntroTestScreen().open().pass(6500)
        assertEquals(IntroPage.LIVE, screen.intro.page)
        screen.press(LookKey.END)
        assertEquals(IntroPage.FILM, screen.intro.page)
        assertEquals(LookPattern.GLOW, screen.intro.pattern)
        val other = IntroTestScreen().open().pass(6500).press(LookKey.OK)
        assertEquals("without going past the film page", IntroPage.HOME, other.intro.page)
    }

    @Test
    fun theAppIsNotMadeWhileSomethingMoves() {
        val screen = IntroTestScreen().toColor().press(LookKey.OK)
        assertFalse(screen.pass(430).intro.isAppWanted)
        assertTrue(screen.pass(20).intro.isAppWanted)
        assertFalse("the example is still there", screen.pass(400).intro.hasLetGo)
        assertTrue(screen.pass(40).intro.hasLetGo)
        assertEquals(Mode.ENDING, screen.pass(270).intro.mode)
        assertEquals(Mode.OVER, screen.pass(60).intro.mode)
    }

    @Test
    fun anAppThatIsSlowTakesOverWhenItIsReadyAndOneThatHangsAfterThreeSeconds() {
        val slow = IntroTestScreen(appTakes = 1500).toColor().press(LookKey.OK).pass(1900)
        assertFalse(slow.intro.hasLetGo)
        assertEquals(Mode.OVER, slow.pass(500).intro.mode)
        val hangs = IntroTestScreen(appTakes = 100_000).toColor().press(LookKey.OK).pass(3400)
        assertFalse(hangs.intro.hasLetGo)
        assertEquals(Mode.OVER, hangs.pass(400).intro.mode)
    }

    @Test
    fun aKeyBeforeTheEndMakesItArriveAndHeldKeysDoNotPutItOff() {
        val screen = IntroTestScreen(appTakes = 0).toColor().press(LookKey.OK).pass(100).press(LookKey.DOWN)
        repeat(6) { screen.pass(40).intro.press(LookKey.DOWN, isHeld = true) }
        assertEquals(Mode.OVER, screen.intro.mode)
        val setup = IntroTestScreen(IntroSituation.FIRST).toColor().press(LookKey.OK).pass(100).press(LookKey.DOWN).pass(130)
        assertEquals(Mode.OVER, setup.intro.mode)
        assertTrue(setup.intro.hasLetGo)
    }

    @Test
    fun afterSkippingAnUpdateTheLineAboutLaterStaysForFiveSeconds() {
        val screen = IntroTestScreen().open().press(LookKey.BACK).pass(1300)
        assertEquals(Mode.OVER, screen.intro.mode)
        assertTrue(screen.intro.isTelling)
        assertEquals(1f, screen.stage.told.alpha.value)
        screen.pass(4200)
        assertTrue(screen.intro.isTelling)
        screen.pass(500)
        assertTrue(screen.intro.isGone)
        assertTrue("not at a first installation", IntroTestScreen(IntroSituation.FIRST).open().press(LookKey.BACK).pass(1300).intro.isGone)
    }

    @Test
    fun aLinkClosesItWithoutAnAnswer() {
        val screen = IntroTestScreen(stored = glow).toColor().press(LookKey.END).pass(50)
        screen.intro.leave()
        assertTrue(screen.intro.isGone)
        assertTrue(screen.intro.hasLetGo)
        assertEquals(glow, screen.stored)
        assertEquals(0, screen.writes + screen.seen)
    }

    @Test
    fun withoutAnimationsEverythingIsThereAtOnce() {
        val screen = IntroTestScreen(options = IntroOptions(pace = 0f))
        screen.intro.begin()
        assertEquals(Mode.PATTERN, screen.intro.mode)
        assertEquals(1f, screen.stage.stripOpen.value)
        assertEquals(1, screen.light.opened)
        screen.pass(400).press(LookKey.OK)
        assertEquals(PLACES.inMenu.y, screen.stage.iconY.value)
        assertEquals("the time to read stays", Mode.COLOR, screen.press(LookKey.OK).intro.mode)
        screen.pass(400).press(LookKey.OK).pass(330)
        assertEquals("the page behind it is still filling", Mode.ENDING, screen.intro.mode)
        assertEquals(Mode.OVER, screen.pass(100).intro.mode)
        assertEquals("no other examples", IntroPage.FILM, IntroTestScreen(options = IntroOptions(pace = 0f)).also { it.intro.begin() }.pass(9000).intro.page)
        val skipped = IntroTestScreen(options = IntroOptions(pace = 0f)).also { it.intro.begin() }.press(LookKey.BACK).pass(4900)
        assertTrue("the line about later has its time", skipped.intro.isTelling)
    }

    @Test
    fun readAloudItOpensWithTheQuestionAndEveryKeyCounts() {
        val screen = IntroTestScreen(options = IntroOptions(isSpoken = true))
        screen.intro.begin()
        assertEquals(Mode.PATTERN, screen.intro.mode)
        assertEquals(Mode.COLOR, screen.press(LookKey.OK).intro.mode)
        assertEquals(Mode.ENDING, screen.press(LookKey.OK).intro.mode)
        val still = IntroTestScreen(options = IntroOptions(isSpoken = true)).also { it.intro.begin() }.pass(20_000)
        assertEquals(IntroPage.FILM, still.intro.page)
    }

    @Test
    fun aScreenThatIsMadeAgainStandsStillAtTheSameQuestion() {
        val first = IntroTestScreen().open().press(LookKey.END).pass(400).press(LookKey.OK).pass(500).press(LookKey.END).pass(100)
        val again = IntroTestScreen()
        again.intro.beginStill(first.intro.saved)
        assertEquals(Mode.COLOR, again.intro.mode)
        assertEquals(LookPattern.GLOW, again.intro.pattern)
        assertEquals(LookHue.RED, again.intro.hue)
        assertFalse(again.intro.clock.isBusy)
        again.intro.begin()
        assertFalse("the opening never plays twice", again.intro.clock.isBusy)
        again.pass(10)
        assertEverythingRests(again, "again")
        assertNull("nothing to come back to once it was answered", first.pass(400).press(LookKey.OK).intro.saved)
    }

    @Test
    fun withoutALaunchImageTheIconComesFirst() {
        val screen = IntroTestScreen()
        screen.intro.begin(IntroStart(hasLaunchImage = false))
        assertEquals(0f, screen.stage.iconAlpha.value)
        assertEquals(0f, screen.stage.launch.value)
        assertEquals(1f, screen.pass(210).stage.iconAlpha.value)
        assertEquals(Mode.OPENING, screen.pass(2260).intro.mode)
        assertEquals(Mode.PATTERN, screen.pass(20).intro.mode)
    }

    @Test
    fun lightThatComesLateMakesTheOpeningShorter() {
        val screen = IntroTestScreen()
        screen.intro.begin(IntroStart(isLate = true))
        assertEquals(Mode.PATTERN, screen.pass(1250).intro.mode)
        assertEverythingRests(screen.pass(1000), "late")
    }

    @Test
    fun everyKeyAtEveryMomentEndsSomewhereKnown() {
        val situations = listOf(
            IntroSituation.UPDATE to IntroEnd.HOME, IntroSituation.UPDATE to IntroEnd.HOME_PLAIN, IntroSituation.UPDATE to IntroEnd.LIVE,
            IntroSituation.UPDATE to IntroEnd.PROFILES, IntroSituation.UPDATE to IntroEnd.OTHER, IntroSituation.UPDATE to IntroEnd.PLAYER,
            IntroSituation.FIRST to IntroEnd.SETUP, IntroSituation.SETTINGS to IntroEnd.SETTINGS,
        )
        val ways = listOf<Pair<String, (IntroTestScreen) -> Unit>>(
            "opening" to { it.intro.begin() },
            "other pattern" to { it.open().press(LookKey.END) },
            "none" to { it.open().press(LookKey.START) },
            "to the color" to { it.open().press(LookKey.OK) },
            "other color" to { it.toColor().press(LookKey.END) },
            "back to the pattern" to { it.toColor().press(LookKey.UP) },
            "yes" to { it.toColor().press(LookKey.OK) },
            "skipped" to { it.open().press(LookKey.BACK) },
        )
        for ((situation, end) in situations) for (light in listOf(false, true)) for (stored in listOf(LookChoice(), glow, LookChoice(LookPattern.RIBBED))) {
            for ((way, begin) in ways) for (key in LookKey.entries) for (at in 0..(if (way == "opening") 2700 else 1300) step 50) {
                val name = "$key at $at of $way, $situation to $end, light $light, ${stored.pattern}"
                val screen = IntroTestScreen(situation, end, stored, light)
                begin(screen)
                screen.pass(at)
                val before = screen.intro.mode
                val writes = screen.writes
                screen.press(key)
                if (key == LookKey.BACK) assertEquals("$name stores nothing", writes, screen.writes)
                if (before == Mode.OPENING) {
                    assertEquals(name, if (key == LookKey.BACK) Mode.ENDING else Mode.PATTERN, screen.intro.mode)
                    assertEquals("$name stores nothing", writes, screen.writes)
                    if (key != LookKey.BACK) {
                        screen.pass(250)
                        assertEquals("$name: the strip is there", 1f, screen.stage.stripOpen.value)
                        assertEquals("$name: the icon is there", PLACES.inStrip.x, screen.stage.iconX.value)
                    }
                }
                // The line after skipping is gone by then, and no other example is there yet.
                screen.pass(if (screen.intro.mode >= Mode.ENDING) 6500 else 2000)
                assertEverythingRests(screen, name)
            }
        }
    }

    @Test
    fun twoKeysShortlyAfterEachOtherToo() {
        for (first in LookKey.entries) for (second in LookKey.entries) for (at in 0..2700 step 150) for (between in listOf(0, 60, 180, 400)) {
            val screen = IntroTestScreen()
            screen.intro.begin()
            screen.pass(at).press(first).pass(between).press(second)
            if (between < Introduction.GUARD) assertEquals("$first, $second", 0, screen.writes)
            screen.pass(if (screen.intro.mode >= Mode.ENDING) 6500 else 2000)
            assertEverythingRests(screen, "$first and $second after $between at $at")
        }
    }

    private fun assertEverythingRests(screen: IntroTestScreen, name: String) {
        val intro = screen.intro
        val s = intro.stage
        val all = s.film + s.menu + s.menuIcon + s.told + s.pattern.every + s.color.every + s.pages.values.flatMap { it.every }
        for (part in all) if (part.alpha.value != 0f) {
            assertEquals("$name: half visible", 1f, part.alpha.value)
            assertEquals("$name: not in its place", 0f, part.x.value)
            assertEquals("$name: not in its place", 0f, part.y.value)
            assertEquals("$name: not its size", 1f, part.scale.value)
        }
        assertEquals("$name: outline", 0f, s.outlineAlpha.value)
        assertEquals("$name: launch image", 0f, s.launch.value)
        assertEquals("$name: accent", 1f, s.iconLit.value)
        if (intro.mode == Mode.OVER) {
            assertTrue("$name: gone", intro.isGone)
            assertEquals("$name: the page goes on with the light", screen.stored, screen.light.look)
            assertEquals("$name: out of the dark once", if (screen.situation == IntroSituation.SETTINGS) 0 else 1, screen.light.opened)
            assertEquals("$name: strip", 0f, s.stripAlpha.value)
            assertEquals("$name: focus", 0f, s.focusAlpha.value)
            assertEquals("$name: hint", 0f, s.backAlpha.value)
            assertEquals("$name: black", 0f, s.black.value)
            assertTrue(name, intro.hasLetGo)
            return
        }
        val isColor = intro.mode == Mode.COLOR
        assertNotEquals(name, Mode.OPENING, intro.mode)
        assertEquals("$name: strip", 1f, s.stripAlpha.value)
        assertEquals("$name: hint", 1f, s.backAlpha.value)
        assertEquals("$name: focus", 1f, s.focusAlpha.value)
        assertEquals("$name: focus", intro.focusOnStrip().x, s.focusX.value)
        assertEquals("$name: focus", intro.focusOnStrip().width, s.focusWidth.value)
        assertEquals("$name: question", if (isColor) 0f else 1f, s.pattern.values.alpha.value)
        assertEquals("$name: question", if (isColor) 1f else 0f, s.color.values.alpha.value)
        assertEquals("$name: icon", if (intro.page == IntroPage.FILM) PLACES.inStrip.x else PLACES.inMenu.x, s.iconX.value)
        for ((page, parts) in s.pages) for (part in parts.every) assertEquals("$name: $page", if (page == intro.page) 1f else 0f, part.alpha.value)
        assertEquals(name, intro.look, screen.light.look)
        assertEquals("$name: where the pattern lies", intro.page.screen, screen.light.screen)
        assertTrue("$name: the page is there", intro.page in intro.examples)
    }

    private companion object {
        val PLACES = IntroTestScreen.PLACES
    }
}
