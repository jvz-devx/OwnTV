package tv.own.owntv.features.look.intro

import tv.own.owntv.features.look.LookKey
import tv.own.owntv.features.look.LookTrial
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookScreen

/** Keeps what the light was asked, in the order that was. */
internal class IntroTestLight : IntroLight {
    var look: LookChoice? = null
    var screen: LookScreen? = null
    var opened = 0
    val asked = ArrayList<String>()

    override fun open(x: Float, y: Float) {
        opened++
        asked += "open at ${x.toInt()}, ${y.toInt()}"
    }

    override fun travel(to: LookScreen, ms: Int, hasPanel: Boolean) {
        screen = to
        asked += "travel to $to in $ms" + if (hasPanel) "" else " without a panel"
    }

    override fun show(look: LookChoice, x: Float, y: Float) {
        this.look = look
        asked += "show ${look.pattern} from ${x.toInt()}, ${y.toInt()}"
    }

    override fun hurry(ms: Int) {
        asked += "hurry in $ms"
    }
}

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
    val light = IntroTestLight()
    val intro = Introduction(situation, trial, places, light, isLight, options, { end }) { seen++ }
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
        val PLACES = IntroPlaces(
            List(LookPattern.entries.size) { listOf(137f, 128f, 150f, 221f, 168f).getOrElse(it) { 150f } },
            IntroPlaces.Keys(pattern = 590f, none = 600f, color = 760f, back = 143f),
        )
    }
}
