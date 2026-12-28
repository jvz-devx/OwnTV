package tv.own.owntv.features.look.intro

import tv.own.owntv.features.look.LookKey
import tv.own.owntv.features.look.LookTrial
import tv.own.owntv.ui.look.LookChoice

/** An introduction with a screen of sixty pictures a second and an app that is ready [appTakes] after it is wanted. */
internal class IntroTestScreen(
    val situation: IntroSituation = IntroSituation.UPDATE,
    val end: IntroEnd = when (situation) {
        IntroSituation.UPDATE -> IntroEnd.HOME
        IntroSituation.FIRST -> IntroEnd.SETUP
        IntroSituation.SETTINGS -> IntroEnd.SETTINGS
    },
    var stored: LookChoice = LookChoice(),
    isLight: Boolean = false,
    options: IntroOptions = IntroOptions(),
    private val appTakes: Int = 300,
    val places: IntroPlaces = PLACES,
) {
    var writes = 0
    var seen = 0
    private val trial = LookTrial({ stored }) { stored = it; writes++ }
    val intro = Introduction(situation, trial, places, isLight, options, { end }) { seen++ }
    val stage get() = intro.stage
    private var appWantedAt = -1.0

    fun pass(ms: Int): IntroTestScreen {
        var left = ms
        while (left > 0) {
            val step = minOf(STEP, left)
            intro.clock.advance(step.toDouble())
            left -= step
            if (intro.isAppWanted && appWantedAt < 0) appWantedAt = intro.clock.now
            if (intro.isAppWanted && intro.clock.now - appWantedAt >= appTakes) intro.appIsReady()
        }
        return this
    }

    fun press(vararg keys: LookKey): IntroTestScreen {
        keys.forEach { intro.press(it) }
        return this
    }

    fun open(): IntroTestScreen {
        intro.begin()
        return pass(OPENING)
    }

    fun toColor() = open().press(LookKey.OK).pass(1000)

    companion object {
        const val STEP = 10

        /** The opening and everything it brought, and the time in which OK does nothing. */
        const val OPENING = 2700

        /** The widths of the texts in Dutch. */
        val PLACES = IntroPlaces(listOf(137f, 128f, 150f, 221f), IntroPlaces.Keys(pattern = 590f, none = 600f, color = 760f, back = 143f))
    }
}
