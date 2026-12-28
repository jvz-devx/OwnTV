package tv.own.owntv.features.look.intro

import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.own.owntv.features.look.FilmPart
import tv.own.owntv.features.look.LookKey
import tv.own.owntv.features.look.LookTrial
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.showsSecond
import kotlin.math.abs

/** What the introduction leaves out. */
internal class IntroOptions(
    /** How long movements take; 0 when animations are off: then everything is a cut. */
    val pace: Float = 1f,
    /** Something reads the screen aloud. Then nothing moves by itself, and a key counts at once: the question was heard. */
    val isSpoken: Boolean = false,
    /** Other examples come by when nobody presses anything. */
    val hasTour: Boolean = true,
)

/** What was on the screen when the opening could begin. */
internal class IntroStart(
    /** The launch image of Android was there until now, so the icon goes on from it. Otherwise it fades in first. */
    val hasLaunchImage: Boolean = true,
    /** That image had the name and the fold; before Android 12 it has the icon alone. */
    val hasName: Boolean = true,
    /** The light can not spread: the still picture fades in, and everything after that comes sooner. */
    val isLate: Boolean = false,
)

/** What is kept when the screen is made again. */
internal data class IntroSaved(val isColor: Boolean, val pattern: LookPattern, val hue: LookHue?)

/**
 * The introduction without a screen: what every key does at every moment, when something moves and where to, and when
 * something is stored. It asks for a pattern and then for its color, and ends on the page the app opens with. [stage] has
 * everything that is drawn, [light] is told what has to happen behind that, and [clock] has to be advanced for every picture.
 *
 * [trial] shows a look without storing it; it is stored with the key that says yes, before anything moves. [onSeen] is
 * called with the same key, and when it is skipped. [end] says what the app opens on.
 */
@Stable
internal class Introduction(
    val situation: IntroSituation,
    val trial: LookTrial,
    places: IntroPlaces,
    private val light: IntroLight,
    private val isLight: Boolean,
    private val options: IntroOptions = IntroOptions(),
    private val end: () -> IntroEnd,
    private val onSeen: () -> Unit,
) {
    enum class Mode { OPENING, PATTERN, COLOR, ENDING, OVER }

    /** What can be called off. */
    private enum class Wait { REST, HELD, NEXT, LATEST, LANDED }

    val clock = IntroClock(options.pace)
    val stage = IntroStage(places.menu.size)
    private val before = trial.look

    var places = places
        private set
    var mode by mutableStateOf(Mode.OPENING)
        private set
    var pattern by mutableStateOf(if (before.pattern == LookPattern.NONE) LookPattern.SILK else before.pattern)
        private set
    var hue by mutableStateOf(if (before.pattern == LookPattern.NONE) null else before.hue)
        private set
    var page by mutableStateOf(IntroPage.FILM)
        private set

    /** The examples that have to be there: the one on the screen and the one that is next. Never more than two. */
    var examples by mutableStateOf(setOf(IntroPage.FILM))
        private set

    /** The question about the color stands beside the icon, over the film page: this pattern hardly shows on Home. */
    var isColorBesideIcon by mutableStateOf(false)
        private set

    /** The first item of the example has its fill under it, so its text turns. */
    var isItemOn by mutableStateOf(false)
        private set

    /** The page of the app has to be there now. It costs a lot to make, so not before the outline has arrived. */
    var isAppWanted by mutableStateOf(situation == IntroSituation.SETTINGS)
        private set

    /** That page may take the focus. */
    var hasLetGo by mutableStateOf(false)
        private set

    /** The line after skipping is there, or will be: the page keeps its own line with keys away. */
    var isTelling by mutableStateOf(false)
        private set

    /** What can be chosen next, the nearest first, so that it can be made ready. */
    var next by mutableStateOf<List<LookChoice>>(emptyList())
        private set

    val endsInPlayer: Boolean get() = ending == IntroEnd.PLAYER

    /** All of the screen is black, on its way to a channel: nothing of the introduction may come back when that goes. */
    var isCovered by mutableStateOf(false)
        private set

    /** Nothing of the introduction is on the screen any more. */
    var isGone by mutableStateOf(false)
        private set

    /** Where the outline goes on each page; measured there, because text size and zoom move it. Null while it is not there. */
    val goals = HashMap<IntroPage, () -> IntroBox?>()

    /** The two ends of the way of the outline. */
    var outlineFrom: () -> IntroBox = { focusOnScreen() }
        private set
    var outlineTo: () -> IntroBox = outlineFrom
        private set

    /** The page of the app that has no example. */
    var realPage by mutableStateOf(realOf(end()))
        private set

    private var hasBegun = false

    /** The light came out of the icon. From Settings it is there already. */
    private var isLit = situation == IntroSituation.SETTINGS
    private var isIconUp = false
    private var isTouring = false
    private var hasToured = false
    private var isAhead = false
    private var ignoresHeld = false
    private var guardUntil = 0.0
    private var isEarly = false
    private var isRested = false
    private var isAppReady = false
    private var isChanging = false
    private var ending by mutableStateOf(IntroEnd.HOME)

    val look: LookChoice get() = before.copy(pattern = pattern, hue = hue)
    val saved: IntroSaved? get() = if (hasBegun && mode != Mode.ENDING && mode != Mode.OVER) IntroSaved(mode == Mode.COLOR, pattern, hue) else null
    val hasKeys: Boolean get() = mode != Mode.OVER

    /** It opens with the question, so there is nothing to wait for. */
    val isStill: Boolean get() = hasBegun || options.pace == 0f || options.isSpoken

    init {
        clock.put(stage.iconLit, if (situation == IntroSituation.SETTINGS) 1f else 0f)
        clock.put(stage.iconAlpha, 1f)
        iconAt(if (situation == IntroSituation.SETTINGS) places.inMenu else places.launch)
        if (situation == IntroSituation.SETTINGS) {
            page = IntroPage.REAL_SETTINGS
            stage.pages.getValue(page).rows[0].set(clock, 1f)
        } else {
            clock.put(stage.launch, 1f)
        }
    }

    // ---- beginning ----

    fun begin(start: IntroStart = IntroStart()) {
        if (hasBegun) return
        if (options.pace == 0f || options.isSpoken) return beginStill(null)
        hasBegun = true
        if (situation == IntroSituation.SETTINGS) fromSettings() else fromLaunch(start)
        clock.run()
    }

    /** Begins with the question, and nothing on its way: after the screen was made again, and without animations. */
    fun beginStill(saved: IntroSaved?) {
        if (hasBegun) return
        hasBegun = true
        if (saved != null) {
            pattern = saved.pattern
            hue = saved.hue
        }
        clock.scale = 0f
        if (situation == IntroSituation.SETTINGS) fromSettings() else fromLaunch(IntroStart())
        clock.run()
        if (saved?.isColor == true) {
            toColor()
            clock.run()
        }
        clock.scale = options.pace
    }

    /**
     * The icon of the launch image is pressed, the pattern comes out of it and draws aside to its place on the film page,
     * whose parts come in along the same way. Then the icon goes to the edge and opens to the strip.
     */
    private fun fromLaunch(start: IntroStart) {
        val s = stage
        // What the icon needs to be there at all, when nothing was.
        val first = if (start.hasLaunchImage) 0 else ICON_COMES
        if (!start.hasLaunchImage) {
            clock.put(s.iconAlpha, 0f)
            clock.to(s.iconAlpha, 1f, ICON_COMES, 0, IntroEase.Even)
        }
        val go = first + if (start.isLate) LATE_GO else GO
        clock.put(s.launch, if (start.hasLaunchImage && start.hasName) 1f else 0f)
        clock.to(s.launch, 0f, 150, 0)
        s.pages.getValue(IntroPage.FILM).all!!.set(clock, 1f)
        clock.put(s.backX, places.backAloneX)
        clock.put(s.backY, places.backAloneY)
        val middle = places.launch
        shine(middle.x to middle.y + 8f)
        if (start.isLate) {
            clock.later(first) { lightUp(middle.x to middle.y + 8f) }
            clock.to(s.iconLit, 1f, LATE_GO, first)
        } else {
            clock.to(s.iconSize, middle.size * 270 / 299, 180, first + 40)
            clock.also(s.iconSize, middle.size * 311 / 299, 240, first + LIGHT)
            clock.also(s.iconSize, middle.size, 480, first + 460)
            clock.to(s.iconLit, 1f, 380, first + LIGHT + 60)
            clock.later(first + LIGHT) { lightUp(middle.x to middle.y + 8f) }
        }
        clock.to(s.backAlpha, 1f, 250, first + if (start.isLate) 0 else 300)
        clock.to(s.backLit, 1f, if (isLight) 140 else 200, first + if (start.isLate) 0 else LIGHT + if (isLight) 590 else 560)

        clock.later(go) { travel(LookScreen.DETAILS, 1300) }
        FilmPart.entries.forEachIndexed { i, part ->
            s.film[i].come(clock, 640, go + 40 + (part.at * 0.36f).toInt(), x = -44f, scale = if (part == FilmPart.POSTER) 0.965f else 1f)
        }
        val strip = places.inStrip
        clock.to(s.iconY, strip.y, 740, go + 60, IntroEase.Down)
        clock.to(s.iconX, strip.x, 840, go + 60, IntroEase.Aside)
        clock.also(s.iconSize, strip.size, 740, go + 60)
        openStrip(go + 640)
        clock.later(go + 1040) { ask() }
    }

    /** The row lets go of the focus, and that goes to the pattern the user has. */
    private fun fromSettings() {
        val s = stage
        iconAt(places.inMenu)
        isIconUp = true
        val row = goal(IntroPage.REAL_SETTINGS)
        outlineFrom = { row }
        outlineTo = { places.onScreen(places.pattern(pattern.ordinal)) }
        clock.put(s.outlineAlpha, 1f)
        clock.put(s.outlineWay, 0f)
        clock.put(s.backLit, 1f)
        clock.put(s.launch, 0f)
        turn(IntroPage.FILM)
        iconDown(40)
        openStrip(340, isFromRow = true)
        clock.to(s.outlineWay, 1f, 460, 60, IntroEase.Travel)
        clock.to(s.focusAlpha, 1f, 120, 500)
        clock.to(s.outlineAlpha, 0f, 120, 540)
        clock.later(680) { ask() }
        shine(above(focusOnStrip()))
    }

    private fun openStrip(at: Int, isFromRow: Boolean = false) {
        val s = stage
        clock.to(s.stripAlpha, 1f, 160, at)
        clock.put(s.stripY, 0f)
        clock.put(s.stripOpen, 0f)
        clock.to(s.stripOpen, 1f, 560, at + 60)
        listOf(s.pattern.ask to 140, s.pattern.values to 210, s.pattern.about to 290, s.pattern.keys to 340).forEach { (text, delay) ->
            text.come(clock, 400, at + delay, x = -18f)
        }
        val back = places.backBesidePattern(pattern == LookPattern.NONE)
        if (isFromRow) {
            clock.put(s.backX, back)
            clock.put(s.backY, IntroStrip.HINTS_TOP)
            clock.to(s.backAlpha, 1f, 260, at + 340)
        } else {
            clock.to(s.backX, back, 620, at + 40)
            clock.to(s.backY, IntroStrip.HINTS_TOP, 620, at + 40)
            clock.to(s.focusAlpha, 1f, 220, at + 320)
        }
        focusOnStrip().let { clock.put(s.focusX, it.x); clock.put(s.focusWidth, it.width) }
    }

    /** The question is there. */
    private fun ask() {
        if (mode != Mode.OPENING) return
        mode = Mode.PATTERN
        guard()
        isIconUp = false
        rest()
        prepareNext()
    }

    private fun guard() {
        guardUntil = clock.now + if (options.isSpoken) 0 else GUARD
    }

    // ---- what lies behind ----

    /** The look of now comes out of [from]. With None what is there goes back into that place. */
    private fun shine(from: Pair<Float, Float>, look: LookChoice = this.look) {
        trial.show(look)
        light.show(look, from.first, from.second)
    }

    private fun lightUp(from: Pair<Float, Float>) {
        if (isLit) return
        isLit = true
        light.open(from.first, from.second)
    }

    private fun travel(to: LookScreen, ms: Int = CHANGE, hasPanel: Boolean = true) = light.travel(to, (ms * clock.scale).toInt(), hasPanel)

    /** Everything that is on its way, in front and behind, arrives within [ms]. */
    private fun hurry(ms: Int) {
        clock.hurry(ms)
        light.hurry(ms)
    }

    // ---- pages ----

    /** The names of the menu come from the side, each when the icon is past it. */
    private fun menuComes(delay: Int, icon: IntroSpot?) {
        val pitch = places.menuItem
        stage.menu.forEachIndexed { i, name ->
            val top = places.menu[i]
            if (icon == null) return@forEachIndexed name.come(clock, 240, delay + i * 12, x = -14f)
            var from = delay
            for (t in 0..ICON_MS step 10) {
                val up = places.inMenu
                val x = mix(icon.x, up.x, IntroEase.Soft.transform((t / 260f).coerceAtMost(1f)))
                val y = mix(icon.y, up.y, IntroEase.Climb.transform(t / ICON_MS.toFloat()))
                val half = mix(icon.size, up.size, IntroEase.Soft.transform(t / ICON_MS.toFloat())) / 2
                if (x - half < 150f && y + half > top - 6 && y - half < top + pitch + 6) from = t + 10
            }
            // One that is there already steps aside for the icon.
            if (name.alpha.value > 0.01f) {
                clock.to(name.alpha, 0f, 60)
                clock.also(name.alpha, 1f, 200, from.coerceAtLeast(60))
                clock.to(name.x, 0f, 240, from)
            } else {
                name.come(clock, 240, from, x = -14f)
            }
        }
    }

    private fun iconAt(spot: IntroSpot) {
        clock.put(stage.iconX, spot.x)
        clock.put(stage.iconY, spot.y)
        clock.put(stage.iconSize, spot.size)
    }

    private fun iconUp(delay: Int = 0) {
        isIconUp = true
        clock.to(stage.iconX, places.inMenu.x, 260, delay)
        clock.to(stage.iconY, places.inMenu.y, ICON_MS, delay, IntroEase.Climb)
        clock.to(stage.iconSize, places.inMenu.size, ICON_MS, delay)
    }

    /** Down along the edge, and only then aside: there is a poster beside it. */
    private fun iconDown(delay: Int) {
        isIconUp = false
        clock.to(stage.iconY, places.inStrip.y, 460, delay, IntroEase.Climb)
        clock.to(stage.iconX, places.inStrip.x, 320, delay + 170)
        clock.to(stage.iconSize, places.inStrip.size, 460, delay)
    }

    /** To another page. [climbs]: the icon goes from the strip to the menu, which comes behind it. */
    private fun turn(to: IntroPage, climbs: Boolean = false, delay: Int = 20, column: Int = 0) {
        val s = stage
        val old = page
        val icon = IntroSpot(s.iconX.value, s.iconY.value, s.iconSize.value)
        if (climbs) iconUp()
        s.menuIcon.go(clock, 80)
        if (to.menu != null) s.open = to.menu
        if (to == old) {
            if (climbs && to.menu != null) menuComes(delay, icon)
            return
        }
        page = to
        examples = setOf(old, to).filterTo(LinkedHashSet()) { !it.isReal }
        val leaving = s.pages.getValue(old)
        val coming = s.pages.getValue(to)
        // What was there goes at once.
        leaving.all?.let { clock.to(it.alpha, 0f, 110); clock.to(it.x, -40f, 200) }
        leaving.column?.go(clock, 110, x = if (coming.column != null) 0f else -30f)
        leaving.rows.forEach { it.go(clock, 120, x = if (to == IntroPage.FILM) 36f else -30f) }
        if (to.menu == null) s.menu.forEach { it.go(clock, 110, x = -14f) }
        else if (old.menu == null || climbs) menuComes(delay, if (climbs) icon else null)
        coming.all?.let {
            s.film.forEach { part -> part.set(clock, 1f) }
            it.come(clock, 380, delay + 20, x = -40f)
        }
        val fromFilm = if (leaving.all != null) 20 else 50
        coming.column?.come(clock, 360, delay + column + if (leaving.all != null) 40 else 50, x = -30f)
        val rises = to == IntroPage.PROFILES || to == IntroPage.REAL_PROFILES
        coming.rows.forEachIndexed { i, row ->
            // Not before the text that stood in the same place has gone.
            row.come(clock, 420, (delay + fromFilm + i * 40).coerceAtLeast(100 + i * 20), x = if (rises) 0f else 40f, y = if (rises) 30f else 0f)
        }
        travel(to.screen)
    }

    private fun homePage() = if (situation == IntroSituation.UPDATE && end() == IntroEnd.HOME_PLAIN) IntroPage.HOME_PLAIN else IntroPage.HOME

    /** When nobody presses anything, two more pages come by on the same pattern. Once. */
    private fun rest() {
        clock.callOff(Wait.REST)
        if (mode != Mode.PATTERN || !options.hasTour || options.isSpoken || clock.scale == 0f || hasToured) return
        fun at(delay: Int, run: () -> Unit) = clock.later(delay, Wait.REST, isWait = true, run)
        at(REST_MS - MAKE_MS) { examples = setOf(IntroPage.FILM, IntroPage.LIVE) }
        at(REST_MS) {
            hasToured = true
            isTouring = true
            turn(IntroPage.LIVE)
            stage.menuIcon.come(clock, 260, 80)
        }
        at(REST_MS + NEXT_MS - MAKE_MS) { examples = setOf(IntroPage.LIVE, IntroPage.PROFILES) }
        at(REST_MS + NEXT_MS) { turn(IntroPage.PROFILES) }
        at(REST_MS + 2 * NEXT_MS - MAKE_MS) { examples = setOf(IntroPage.PROFILES, IntroPage.FILM) }
        at(REST_MS + 2 * NEXT_MS) {
            turn(IntroPage.FILM)
            isTouring = false
            prepareNext()
        }
    }

    /** Makes the page that comes next, when nothing has moved for a moment. */
    private fun prepareNext() {
        clock.callOff(Wait.NEXT)
        next = neighbors()
        clock.later(QUIET_MS, Wait.NEXT, isWait = true) {
            if (isTouring) return@later
            if (mode == Mode.PATTERN && page == IntroPage.FILM) examples = setOf(IntroPage.FILM, homePage())
            val last = exampleOf(end())
            if (mode == Mode.COLOR && last != null && last != page) examples = setOf(page, last)
        }
    }

    private fun neighbors(): List<LookChoice> = if (mode == Mode.COLOR) {
        (0..LookHue.entries.size).sortedBy { abs(it - hue.place) }.drop(1).map { look.copy(hue = LookHue.entries.getOrNull(it - 1)) }
    } else {
        LookPattern.entries.filter { it != LookPattern.NONE && it != pattern }.sortedBy { abs(it.ordinal - pattern.ordinal) }.map { look.copy(pattern = it) }
    }

    // ---- choosing ----

    /** What the focus is on, as the strip is drawn. */
    fun focusOnStrip(): IntroBox = if (mode == Mode.COLOR) places.color(hue.place, isColorBesideIcon) else places.pattern(pattern.ordinal)
    private fun focusOnScreen() = places.onScreen(focusOnStrip())

    /** A front begins on the top edge of the strip, over the value: under the strip nobody would see it begin. */
    private fun above(box: IntroBox) = places.screenX(box.x + box.width / 2) to places.screenY(IntroStrip.TOP)

    private fun moveFocus(ms: Int) {
        val to = focusOnStrip()
        clock.to(stage.focusX, to.x, ms)
        clock.to(stage.focusWidth, to.width, ms)
        clock.to(stage.backX, backBeside(), ms)
    }

    private fun backBeside() =
        if (mode == Mode.COLOR) places.backBesideColor(isColorBesideIcon) else places.backBesidePattern(pattern == LookPattern.NONE)

    private fun choose(by: Int, isHeld: Boolean) {
        val isColor = mode == Mode.COLOR
        if (isColor) {
            val next = (hue.place + by).coerceIn(0, LookHue.entries.size)
            if (next == hue.place) return
            hue = LookHue.entries.getOrNull(next - 1)
        } else {
            val next = (pattern.ordinal + by).coerceIn(0, LookPattern.entries.size - 1)
            if (next == pattern.ordinal) return
            pattern = LookPattern.entries[next]
        }
        moveFocus(220)
        clock.callOff(Wait.HELD)
        isAhead = true
        if (isHeld) clock.later(HELD_MS, Wait.HELD, isWait = true) { follow() } else follow()
    }

    /** The picture goes where the focus is. While an arrow is held it is behind. */
    private fun follow() {
        clock.callOff(Wait.HELD)
        if (!isAhead) return
        isAhead = false
        shine(above(focusOnStrip()))
    }

    private fun question(next: Mode) {
        val isColor = next == Mode.COLOR
        val gone = if (isColor) stage.pattern else stage.color
        val there = if (isColor) stage.color else stage.pattern
        val way = if (isColor) 1f else -1f
        mode = next
        guard()
        gone.every.forEach { it.go(clock, 150, y = -26f * way) }
        there.every.forEachIndexed { i, text ->
            val isLeftOut = text === stage.pattern.later || text === stage.color.later && situation == IntroSituation.SETTINGS
            if (!isLeftOut) text.come(clock, 340, 90 + i * 25, y = 26f * way)
        }
        moveFocus(300)
        rest()
        prepareNext()
    }

    private fun toColor() {
        follow()
        isColorBesideIcon = !pattern.showsSecond(LookScreen.HOME)
        if (isColorBesideIcon) {
            if (page != IntroPage.FILM) turn(IntroPage.FILM)
        } else {
            turn(homePage(), climbs = true)
        }
        question(Mode.COLOR)
    }

    private fun toPattern() {
        follow()
        if (page != IntroPage.FILM) turn(IntroPage.FILM, delay = 60)
        if (isIconUp) iconDown(40)
        question(Mode.PATTERN)
    }

    // ---- the end ----

    private fun finish(yes: Boolean) {
        val wasOpening = mode == Mode.OPENING
        val wasColor = mode == Mode.COLOR
        val s = stage
        if (yes) follow()
        clock.callOff(Wait.REST)
        clock.callOff(Wait.HELD)
        clock.callOff(Wait.NEXT)
        next = emptyList()
        ending = end()
        realPage = realOf(ending)
        val to = exampleOf(ending) ?: realPage
        val from = if (wasOpening) s.iconX.value to s.iconY.value else above(focusOnStrip())
        val focus = s.focusX.value to s.focusWidth.value
        if (wasOpening) stopOpening()
        if (yes) {
            // With None the color stays as it was: nobody was asked for one.
            trial.show(if (pattern == LookPattern.NONE) before.copy(pattern = pattern) else look)
            trial.store()
        } else {
            trial.drop()
        }
        if (situation != IntroSituation.SETTINGS) onSeen()
        // The page that comes has the same look as what is stored now, so the light can go on under it.
        shine(from, trial.look)
        if (wasOpening) lightUp(from)
        mode = Mode.ENDING
        isTouring = false

        (s.pattern.every + s.color.every).forEach { it.go(clock, 110, y = 22f) }
        clock.to(s.stripAlpha, 0f, 150, 30)
        clock.to(s.stripY, 26f, 220)
        clock.to(s.backAlpha, 0f, 110)
        // On its way the focus is only a line, so it can cross anything.
        val box = if (wasOpening && s.outlineAlpha.value > 0.5f) {
            outlineFrom().towards(outlineTo(), s.outlineWay.value)
        } else if (wasOpening && s.focusAlpha.value < 0.5f) iconOutline() else places.onScreen(focusOnStrip().copy(x = focus.first, width = focus.second))
        clock.to(s.focusAlpha, 0f, 90)

        // Half of the film page can still be on its way.
        if (wasOpening) s.film.forEach { if (to == null) it.come(clock, CUT_MS) else it.go(clock, 110) }
        if (ending == IntroEnd.PLAYER) {
            clock.to(s.black, 1f, 200)
            clock.to(s.outlineAlpha, 0f, 60)
            clock.later(200) { wantApp(0) }
        } else if (to == null) {
            clock.to(s.outlineAlpha, 0f, 60)
            if (!isIconUp) {
                val icon = IntroSpot(s.iconX.value, s.iconY.value, s.iconSize.value)
                iconUp()
                menuComes(20, icon)
            }
            // The guide looks up its channels first, and nobody has to see that.
            clock.later(280) { wantApp(400) }
        } else {
            outlineFrom = { box }
            outlineTo = { goal(to) }
            clock.put(s.outlineAlpha, 0f)
            clock.put(s.outlineWay, 0f)
            clock.to(s.outlineAlpha, 1f, 60)
            clock.to(s.outlineWay, 1f, 420, 30, IntroEase.Travel)
            if (to.isReal) isAppWanted = true
            clock.later(440) { arrive(to) }
            // Settings has its own menu with its own icon, and "Who's watching?" has none.
            val climbs = !isIconUp && ending != IntroEnd.PROFILES && ending != IntroEnd.SETTINGS
            val losesIcon = ending == IntroEnd.PROFILES || ending == IntroEnd.SETTINGS && !isIconUp
            if (!wasColor || to != page) turn(to, climbs, column = if (wasOpening) 130 else 0)
            if (losesIcon) clock.to(s.iconAlpha, 0f, 130)
        }
        if (!yes && situation == IntroSituation.UPDATE && ending != IntroEnd.PLAYER) {
            isTelling = true
            s.told.come(clock, 360, 600, y = 12f)
            clock.later(600 + TOLD_MS, isWait = true) {
                s.told.go(clock, 240)
                clock.later(240) {
                    isTelling = false
                    if (mode == Mode.OVER) isGone = true
                }
            }
        }
    }

    /** What is there already goes the same way as the rest. */
    private fun stopOpening() {
        clock.stopAll()
        hasBegun = true
        clock.to(stage.launch, 0f, 100)
        clock.to(stage.iconLit, 1f, 200)
        clock.to(stage.iconAlpha, 1f, 100)
    }

    private fun iconOutline(): IntroBox {
        val size = stage.iconSize.value
        return IntroBox(stage.iconX.value - size * 0.393f, stage.iconY.value - size * 0.411f, size * 0.786f, size * 0.821f, size * 0.18f)
    }

    fun cornerOf(page: IntroPage) = when (page) {
        IntroPage.HOME -> 16f
        IntroPage.HOME_PLAIN -> 14f
        else -> 12f
    }

    fun goal(page: IntroPage): IntroBox = goals[page]?.invoke() ?: when (page) {
        IntroPage.HOME_PLAIN -> IntroBox(624f, 175f, 410.6f, 78f, 14f)
        IntroPage.LIVE -> IntroBox(624f, 140f, 736f, 78f, 12f)
        IntroPage.PROFILES, IntroPage.REAL_PROFILES -> IntroBox(566f, 445f, 236f, 236f, 28f)
        IntroPage.REAL_SETUP -> IntroBox(624f, 182f, 740f, 92f, 12f)
        IntroPage.REAL_SETTINGS -> IntroBox(624f, 428f, 764f, 92f, 12f)
        else -> IntroBox(624f, 173f, 296f, 206f, 16f)
    }

    /** The outline is there. */
    private fun arrive(to: IntroPage) {
        clock.to(stage.outlineAlpha, 0f, 90, 60)
        if (to.isReal) {
            hasLetGo = true
            landIn(150)
        } else {
            clock.to(stage.landing, 1f, 130)
            // The text turns as the fill comes: a moment later and it stands light on light.
            isItemOn = true
            wantApp(430)
        }
    }

    /** Lets the app make its page under the example. It takes over when it is ready, but not within [rest]. */
    private fun wantApp(rest: Int) {
        isAppWanted = true
        // Without animations nothing covers a page that is still filling, so the example stays until that has been done.
        val isStill = clock.scale == 0f
        clock.later(if (isStill) STILL_REST_MS else rest, isWait = isStill) {
            isRested = true
            change()
        }
        clock.later(LATEST_MS, Wait.LATEST, isWait = true) { appIsReady() }
        change()
    }

    /** The page of the app stands where it opens. */
    fun appIsReady() {
        if (!isAppWanted) return
        isAppReady = true
        change()
        if (clock.scale == 0f) clock.run()
    }

    private fun change() {
        if (mode != Mode.ENDING || isChanging || !isAppReady || !isRested) return
        isChanging = true
        hasLetGo = true
        clock.callOff(Wait.LATEST)
        if (ending == IntroEnd.PLAYER) {
            clock.put(stage.app, 1f)
            // The surface of the video comes a little after its page, and the light goes a little after the introduction.
            // Until then one looks right through it.
            isCovered = true
            clock.to(stage.black, 0f, 200, PLAYER_MS)
            return landIn(PLAYER_MS + 200)
        }
        // First what is only in the example goes, and then what is really there comes: it has other text in the same places.
        val wait = if (isEarly) 0 else 80
        if (ending == IntroEnd.OTHER) travel(LookScreen.LISTS, wait + 220, hasPanel = false)
        stage.pages.getValue(page).every.forEach { clock.to(it.alpha, 0f, 110, 0, IntroEase.Even) }
        clock.to(stage.app, 1f, if (isEarly) EARLY_MS else 220, wait)
        clock.to(stage.landing, 0f, if (isEarly) EARLY_MS else 220, wait)
        landIn(wait + 240)
    }

    /** A real wait, so a key does not make it come before the movements it waits for. */
    private fun landIn(ms: Int) {
        clock.callOff(Wait.LANDED)
        // Before the introduction lets go of the focus the page has to have it, or the menu gets it.
        clock.later(((if (isEarly) EARLY_MS else ms) * clock.scale).toInt().coerceAtLeast(FOCUS_MS), Wait.LANDED, isWait = true) { landed() }
    }

    private fun landed() {
        mode = Mode.OVER
        clock.callOff(Wait.LANDED)
        clock.callOff(Wait.LATEST)
        examples = emptySet()
        clock.put(stage.app, 1f)
        clock.put(stage.black, 0f)
        clock.put(stage.outlineAlpha, 0f)
        clock.put(stage.landing, 0f)
        isAppWanted = true
        hasLetGo = true
        if (!isTelling) isGone = true
    }

    /** A key before the end: everything arrives now. The key itself is for the page of the app, once that has the focus. */
    private fun comeEarly() {
        if (isEarly) return
        isEarly = true
        hurry(EARLY_MS)
        if (isChanging || realPage != null && hasLetGo) landIn(EARLY_MS)
    }

    /** Something else has to be on the screen now. Nothing is stored, so it comes back at the next start. */
    fun leave() {
        if (mode == Mode.OVER) return
        hasBegun = true
        clock.stopAll()
        trial.drop()
        isTelling = false
        landed()
    }

    /** Another text size, language or zoom: everything goes to where it belongs now. */
    fun layOut(new: IntroPlaces) {
        places = new
        if (!hasBegun) return iconAt(if (situation == IntroSituation.SETTINGS) new.inMenu else new.launch)
        if (mode != Mode.PATTERN && mode != Mode.COLOR) return
        val to = focusOnStrip()
        clock.put(stage.focusX, to.x)
        clock.put(stage.focusWidth, to.width)
        clock.put(stage.backX, backBeside())
        clock.put(stage.backY, IntroStrip.HINTS_TOP)
        iconAt(if (isIconUp) new.inMenu else new.inStrip)
    }

    // ---- keys ----

    fun press(key: LookKey, isHeld: Boolean = false) {
        // Holding one of these is still one press.
        if (isHeld && (key == LookKey.OK || key == LookKey.BACK)) return
        if (isHeld && ignoresHeld) return
        ignoresHeld = false
        when (mode) {
            Mode.OVER -> return
            Mode.OPENING -> if (key == LookKey.BACK) finish(yes = false) else cutShort()
            Mode.ENDING -> comeEarly()
            Mode.PATTERN, Mode.COLOR -> answer(key, isHeld)
        }
        // Without animations it is there in the same picture.
        if (clock.scale == 0f) clock.run()
    }

    private fun cutShort() {
        if (!hasBegun) begin()
        val texts = with(stage.pattern) { listOf(ask, values, about, keys) }
        val isBeforeStrip = texts.all { it.alpha.value == 0f }
        hurry(CUT_MS)
        if (isBeforeStrip) {
            // The icon still has to cross that place.
            texts.forEach { it.come(clock, 200, 170, x = -18f) }
            clock.to(stage.focusAlpha, 1f, 120, 200)
        }
        ask()
        guard()
        // The arrow that did this says nothing about a pattern, however long it is held.
        ignoresHeld = true
    }

    private fun answer(key: LookKey, isHeld: Boolean) {
        rest()
        if (key == LookKey.BACK) return finish(yes = false)
        if (key == LookKey.OK && clock.now < guardUntil) return
        val isPattern = mode == Mode.PATTERN
        val leaves = isPattern && (key == LookKey.OK || key == LookKey.DOWN && pattern != LookPattern.NONE && !isHeld)
        // The first key takes the examples away and does what it always does.
        if (isTouring && !leaves) turn(IntroPage.FILM)
        isTouring = false
        when {
            key == LookKey.START -> choose(-1, isHeld)
            key == LookKey.END -> choose(1, isHeld)
            leaves -> if (pattern == LookPattern.NONE) finish(yes = true) else toColor()
            !isPattern && key == LookKey.OK -> finish(yes = true)
            !isPattern && key == LookKey.UP && !isHeld -> toPattern()
        }
        if (mode == Mode.PATTERN) prepareNext()
    }

    companion object {
        /** When the light comes, and when it draws aside. */
        private const val LIGHT = 220
        private const val GO = 1240
        private const val LATE_GO = 200
        private const val ICON_COMES = 200
        private const val CHANGE = 600
        private const val ICON_MS = 480
        private const val CUT_MS = 240
        private const val EARLY_MS = 120
        private const val PLAYER_MS = 450
        private const val FOCUS_MS = 60
        private const val STILL_REST_MS = 400

        /** So long OK does nothing after a new question: nobody has read it yet. */
        const val GUARD = 350
        const val HELD_MS = 140
        const val REST_MS = 6000
        const val NEXT_MS = 5000
        const val TOLD_MS = 5000
        const val LATEST_MS = 3000

        private const val MAKE_MS = 1000
        private const val QUIET_MS = 700

        private fun exampleOf(end: IntroEnd): IntroPage? = when (end) {
            IntroEnd.HOME -> IntroPage.HOME
            IntroEnd.HOME_PLAIN -> IntroPage.HOME_PLAIN
            IntroEnd.LIVE -> IntroPage.LIVE
            else -> null
        }

        private fun realOf(end: IntroEnd): IntroPage? = when (end) {
            IntroEnd.PROFILES -> IntroPage.REAL_PROFILES
            IntroEnd.SETUP -> IntroPage.REAL_SETUP
            IntroEnd.SETTINGS -> IntroPage.REAL_SETTINGS
            else -> null
        }
    }
}

/** Its place among the colors: the accent is the first. */
internal val LookHue?.place: Int get() = if (this == null) 0 else ordinal + 1
