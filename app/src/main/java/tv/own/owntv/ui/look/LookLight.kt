package tv.own.owntv.ui.look

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.hypot
import kotlin.math.max
import tv.own.owntv.ui.stage.PageMotion

/*
 * The light of the introduction: one picture behind everything, in which a look comes in from a place on the screen and
 * goes back into it. It has the shapes of the app (LookNet.kt) and one more that is large and lies over the whole screen.
 *
 * The page says what has to happen. The thread that draws asks for the values of its next picture with [LookLight.step]
 * and nothing is composed for that. Whatever is asked for halfway goes on from what is on the screen.
 *
 * Nothing in this file draws or waits. LookLightStage.kt has the surface and what is there without one, LookLightDrawing.kt
 * puts it on the graphics chip.
 */

/** What a device can draw of it. Which one it is, is measured before the first picture: see LookLightDrawing.kt. */
internal enum class LookPace(
    /** The surface has half the pixels in both directions. */
    val isHalf: Boolean,
    /** So many looks with a pattern can lie over each other. */
    val most: Int,
    /** A look that comes in is large at first and bright in its edge, and in the light theme the evening goes first. */
    val isRich: Boolean,
) {
    WHOLE(isHalf = false, most = 3, isRich = true),
    HALF(isHalf = true, most = 2, isRich = true),
    CALM(isHalf = true, most = 2, isRich = false),
}

/** The colors that do not depend on what is chosen. */
internal data class LookLightColors(
    val tokens: LookTokens,
    /** Those of the dark theme when the app is in the light one: there the light begins as in the evening. */
    val evening: LookTokens?,
    /** The launch image of Android. */
    val launch: Int,
    val columnFrom: Int,
    val columnTo: Int,
) {
    fun styleOf(choice: LookChoice, tokens: LookTokens = this.tokens): LookStyle? = if (choice.pattern == LookPattern.NONE) null else LookStyle(
        // As in lookBackdrop: the same picture must have the same style, or the page that comes after this cannot have it.
        choice.copy(movement = LookMovement.MOVING), if (choice.hue == null) tokens else tokens.copy(accent = NO_ACCENT), columnFrom, columnTo,
    )

    private companion object {
        const val NO_ACCENT = 0xFF shl 24
    }
}

/**
 * One look in one picture: everything the graphics chip has to know. Places are pixels of a 1920 x 1080 screen. A look has
 * one for as long as it is there, and every [LookLight.step] writes the next picture over the last.
 */
internal class LookPass(
    val page: Int,
    val panelColor: Int,
    val panelTo: Int,
) {
    /** Null for the page without a pattern. */
    var style: LookStyle? = null

    /** How much there is of each of [lightSpots]. */
    val shares = FloatArray(LookShares.MOST + 1)

    /** How much of it is the large one. */
    var open = 0f

    /** How much of the panel the picture itself has over the column, and how much lies over it, from [panelFrom] on. */
    var column = 0f
    var panel = 0f
    var panelFrom = 0f

    /** Colors over that of [style]. */
    val coats = ArrayList<LookStyle>(LookLight.MOST_COATS)

    /** Per front its middle, how far it has come and how soft it is: that of the look first, then one per coat. */
    val fronts = FloatArray(4 * (LookLight.MOST_COATS + 1))

    /** Per front how much brighter its edge is, and how far what is bright runs ahead. */
    val crests = FloatArray(2 * (LookLight.MOST_COATS + 1))
    var much = 1f
    var edge = 0

    /** It is everywhere: nothing under it can be seen. */
    var isWhole = false
}

/** The places a look can have in the light: those of the screens, and the large one last. */
internal val LookPattern.lightSpots: List<LookSpot> get() = glideSpots + listOfNotNull(openSpot)

/** A number on its way to another one. */
internal class LookValue(start: Float) {
    var now = start
        private set
    private var from = start
    private var to = start
    private var wait = 0f
    private var passed = 0f
    private var length = 0f
    private var ease: Easing = PageMotion.Ease

    val isMoving: Boolean get() = passed < length
    val goal: Float get() = if (isMoving) to else now

    /** From where it is now, or from [from] once [wait] is over. */
    fun go(to: Float, ms: Float, ease: Easing = PageMotion.Ease, wait: Float = 0f, from: Float? = null) {
        this.to = to
        this.ease = ease
        this.wait = wait
        this.from = from ?: now
        passed = 0f
        length = ms
        if (wait <= 0f && from != null) now = from
        if (!isMoving) now = to
    }

    fun set(value: Float) {
        now = value
        stay()
    }

    /** It stays where it is now. */
    fun stay() {
        passed = 0f
        length = 0f
    }

    fun hurry(ms: Float) {
        if (isMoving && wait + length - passed > ms) go(to, ms)
    }

    fun step(ms: Float) {
        if (!isMoving) return
        val rest = ms - wait
        wait = (wait - ms).coerceAtLeast(0f)
        if (rest < 0f) return
        passed += rest
        now = if (isMoving) from + (to - from) * ease.transform(passed / length) else to
    }
}

/** A circle with a soft edge that lets something in: from nothing until it covers the whole screen, or back. */
private class LookFront(var x: Float, var y: Float, val soft: Float, val early: Float, radius: Float, crest: Float = 0f) {
    val radius = LookValue(radius)
    val crest = LookValue(crest)

    /** Where it has to come to be over the whole screen. */
    val reach: Float get() = reachOf(x, y, soft)
    val isWhole: Boolean get() = !radius.isMoving && radius.now >= reach
    val isMoving: Boolean get() = radius.isMoving || crest.isMoving

    fun step(ms: Float) {
        radius.step(ms)
        crest.step(ms)
    }

    fun hurry(ms: Float) {
        radius.hurry(ms)
        crest.hurry(ms)
    }

    fun stay() {
        radius.stay()
        crest.stay()
    }

    companion object {
        fun reachOf(x: Float, y: Float, soft: Float) = hypot(max(x, WIDTH - x), max(y, HEIGHT - y)) + soft + 4f
        fun whole() = LookFront(WIDTH / 2, HEIGHT / 2, 1f, 0f, 1e5f)
    }
}

private class LookCoat(val style: LookStyle, val front: LookFront)

/** A look in the light, with its place and what lets it in. */
private class LookLayer(
    var style: LookStyle?, val page: Int, panelColor: Int, private val columnFrom: Int, columnTo: Int,
    var front: LookFront, private val edge: Int = 0, much: Float = 1f,
) {
    val spots = style?.choice?.pattern?.lightSpots.orEmpty()

    /** Colors over the first one, on their way. */
    val coats = ArrayList<LookCoat>(LookLight.MOST_COATS)
    val much = LookValue(much)
    private val panel = LookValue(0f)
    private val panelFrom = LookValue(0f)

    /** On its way out: when its front is gone, it goes. */
    var isLeaving = false
        private set

    /** It stays as it is, whatever happens: something is about to cover it. */
    var isHeld = false
        private set

    private val from = FloatArray(PLACES)
    private val now = FloatArray(PLACES)
    private val way = LookValue(1f)
    private var target = 0

    val isMoving: Boolean
        get() {
            for (i in coats.indices) if (coats[i].front.isMoving) return true
            return way.isMoving || front.isMoving || much.isMoving || panel.isMoving || panelFrom.isMoving
        }
    val isWhole: Boolean get() = !isLeaving && front.isWhole && !much.isMoving && much.now == 1f

    /** The color it has when everything has arrived. */
    val last: LookStyle? get() = coats.lastOrNull()?.style ?: style

    /** At [to] without a way there, and for [open] still large. */
    fun stand(to: LookScreen, open: Float = 0f) {
        way.set(1f)
        now.fill(0f)
        if (spots.isNotEmpty()) {
            target = placeOf(to)
            now[target] = 1f - open
            now[spots.lastIndex] += open
        }
        panel.set(panelOn(to))
        panelFrom.set(panelFromOn(to))
    }

    fun go(to: LookScreen, ms: Float, ease: Easing, hasPanel: Boolean = true) {
        if (isHeld) return
        if (spots.isNotEmpty()) go(placeOf(to), ms, ease)
        if (isLeaving) return
        panel.go(if (hasPanel) panelOn(to) else 0f, ms, ease)
        // Without a panel nobody sees where it begins.
        if (panel.now == 0f) panelFrom.set(panelFromOn(to)) else panelFrom.go(panelFromOn(to), ms, ease)
    }

    /** To the place of a page that has its own panel. */
    fun go(spot: LookSpot, ms: Float, ease: Easing) {
        val place = spots.indexOfFirst { it === spot }
        if (place != target) go(place, ms, ease)
        // The page brings its own panel up over this one, and only then nobody sees that this one goes.
        if (spot.column) panel.go(0f, ms, ease) else panel.go(0f, 1f, wait = LookPanel.LENGTH_MS)
    }

    private fun go(place: Int, ms: Float, ease: Easing) {
        now.copyInto(from)
        target = place
        way.go(1f, ms, ease, from = 0f)
        if (!way.isMoving) mix()
    }

    fun step(ms: Float) {
        if (way.isMoving) {
            way.step(ms)
            mix()
        }
        front.step(ms)
        much.step(ms)
        panel.step(ms)
        panelFrom.step(ms)
        for (i in coats.indices) coats[i].front.step(ms)
        // What the last color covers is not drawn any more.
        for (i in coats.indices.reversed()) if (coats[i].front.isWhole) {
            style = coats[i].style
            coats.subList(0, i + 1).clear()
            break
        }
    }

    private fun mix() {
        for (i in now.indices) now[i] = from[i] + ((if (i == target) 1f else 0f) - from[i]) * way.now
    }

    /** The panel that comes belongs to what is under it. */
    fun leave() {
        isLeaving = true
        panel.stay()
        panelFrom.stay()
    }

    fun hurry(ms: Float) {
        front.hurry(ms)
        for (value in listOf(way, much, panel, panelFrom)) value.hurry(ms)
        coats.forEach { it.front.hurry(ms) }
    }

    /** Only what lets it in or out. */
    fun hurryIn(ms: Float) {
        front.hurry(ms)
        much.hurry(ms)
    }

    fun hold() {
        isHeld = true
        for (value in listOf(way, much, panel, panelFrom)) value.stay()
        (coats.map { it.front } + front).forEach { it.stay() }
    }

    private fun placeOf(screen: LookScreen): Int = spots.indexOf(style!!.choice.pattern.spotOn(screen)).coerceAtLeast(0)

    /** The panel of a page is in the light, so it comes and goes with the look. A column that is in the picture has none. */
    private fun panelOn(screen: LookScreen): Float = when {
        screen == LookScreen.PROFILES || screen == LookScreen.PROGRAMMES || screen == LookScreen.PLAYER -> 0f
        style?.choice?.pattern?.coversColumn(screen) == true -> 0f
        else -> 1f
    }

    /** The page of a film has no menu, so there it begins at the side of the screen. */
    private fun panelFromOn(screen: LookScreen): Float = if (screen == LookScreen.DETAILS) 0f else columnFrom.toFloat()

    private val pass = LookPass(page, panelColor, columnTo)

    /** What there is of it now, written over the last one. */
    fun pass(): LookPass {
        pass.style = style
        now.copyInto(pass.shares)
        pass.open = if (spots.isEmpty()) 0f else now[spots.lastIndex]
        var column = 0.0
        for (i in spots.indices) column += now[i] * spots[i].columnShare
        pass.column = column.toFloat()
        pass.panel = panel.now
        pass.panelFrom = panelFrom.now
        pass.coats.clear()
        write(front, 0)
        for (i in coats.indices) {
            pass.coats += coats[i].style
            write(coats[i].front, i + 1)
        }
        pass.much = much.now
        pass.edge = if (isWhole) 0 else edge
        pass.isWhole = isWhole
        return pass
    }

    private fun write(front: LookFront, at: Int) {
        pass.fronts[at * 4] = front.x
        pass.fronts[at * 4 + 1] = front.y
        pass.fronts[at * 4 + 2] = front.radius.now
        pass.fronts[at * 4 + 3] = front.soft
        pass.crests[at * 2] = front.crest.now
        pass.crests[at * 2 + 1] = front.early
    }

    companion object {
        /** Those of the screens and the large one. */
        const val PLACES = LookShares.MOST + 1
    }
}

/** What is there of the light. */
enum class LookLightState {
    /** It is being made, or its surface was taken away for a moment. The still picture is on the screen. */
    COMING,

    /** It is on the screen and does what it is asked at once. */
    ON,

    /** It does not come: animations are off, or this device cannot draw it. The still pictures do what it is asked, with a short fade. */
    STILL,
}

/**
 * The light, for the page of the introduction. [rememberLookLight] makes one and [lookLight] puts it on the screen.
 *
 * Every function may be called at any moment, also while something else is on its way. Places are pixels of what
 * [lookLight] is on; in a right-to-left language they are turned over together with the picture.
 */
@Stable
class LookLight internal constructor(private val colors: LookLightColors, choice: LookChoice, screen: LookScreen, fromLaunch: Boolean) {

    /** The look that is on the screen, or on its way there. */
    var choice by mutableStateOf(choice)
        private set

    /** The screen its picture is that of, or is going to. */
    var screen by mutableStateOf(screen)
        private set

    /** Nothing but the color of the launch image: [open] has not been called. */
    var isDark by mutableStateOf(fromLaunch)
        private set

    var state by mutableStateOf(LookLightState.COMING)
        internal set

    /** Set by the surface: how large the screen is, and what this device can do. */
    internal var size = IntSize(1920, 1080)
    internal var isRtl = false

    @Volatile
    internal var pace = LookPace.WHOLE

    /** Whether everything for a look is on the graphics chip. One that is not comes as soon as it is. */
    @Volatile
    internal var has: (LookStyle) -> Boolean = { true }

    /** Called when there is something to draw again. */
    @Volatile
    internal var onAsked: () -> Unit = {}

    internal var onPrepare: (List<LookStyle>) -> Unit = {}

    /** Another look may move while the last one did not. */
    internal var onChosen: () -> Unit = {}

    private class Wish(val choice: LookChoice, val x: Float, val y: Float)

    private var wish: Wish? = null

    /** From back to front. */
    private val layers = ArrayList<LookLayer>()

    init {
        if (fromLaunch) layers += flat(colors.launch, LookFront.whole(), panel = colors.launch) else arrive()
    }

    // -- what the page asks -------------------------------------------------------------------------------------------

    /**
     * The light begins: the look it was made with comes out of [from] and lies large over the whole screen. In the light
     * theme it begins as in the evening, and the day comes behind it. Then [travel] brings it to its place.
     */
    fun open(from: Offset) = ask {
        if (!isDark) return@ask
        isDark = false
        if (state == LookLightState.STILL) return@ask
        val (x, y) = placed(from)
        val style = colors.styleOf(choice)
        if (style == null) {
            layers += flat(colors.tokens.page, LookFront(x, y, FLAT_SOFT, 0f, 0f).apply { radius.go(reach, FLAT_MS, Front) }).apply { stand(screen) }
            return@ask
        }
        fun cloth(style: LookStyle, page: LookTokens, front: LookFront, much: Float = 1f, edge: Int = 0) =
            layer(style, front, page, edge, much).apply { stand(screen, open = 1f) }.also { layers += it }
        fun growing(ms: Float) = LookFront(x, y, SOFT, EARLY, OPEN_FROM, OPEN_CREST).apply {
            radius.go(reach, ms, Dawn)
            crest.go(0f, OPEN_CREST_MS, wait = OPEN_CREST_AT)
        }
        val evening = colors.evening
        when {
            evening == null -> cloth(style, colors.tokens, growing(OPEN_MS))
            !pace.isRich -> cloth(style, colors.tokens, LookFront.whole(), much = 0f).much.go(1f, DAY_FADE_MS, wait = DAY_AT)
            else -> {
                cloth(colors.styleOf(choice, evening)!!, evening, growing(EVENING_MS))
                val day = LookFront(x, y, DAY_SOFT, DAY_EARLY, -DAY_EARLY).apply { radius.go(reach, DAY_MS, Dawn, DAY_AT) }
                cloth(style, colors.tokens, day, edge = dawnOf(choice))
            }
        }
    }

    /** The picture goes to its place on another screen, in [ms]. The guide has no column, so no panel either: [hasPanel]. */
    fun travel(to: LookScreen, ms: Int = TRAVEL_MS, ease: Easing = PageMotion.Ease, hasPanel: Boolean = true) = ask {
        screen = to
        layers.forEach { it.go(to, ms.toFloat(), ease, hasPanel) }
    }

    /**
     * Another look comes out of [from] and spreads over the screen: over the pattern of now, or as another color of it.
     * With [LookPattern.NONE] the pattern of now goes back into that place. When it is there already, or on its way,
     * that takes no longer than this would have.
     */
    fun show(choice: LookChoice, from: Offset) = ask {
        if (choice == this.choice) {
            if (wish == null) layers.forEach { it.hurry(SPREAD_MS) }
            return@ask
        }
        this.choice = choice
        onChosen()
        // The opening begins with it.
        if (isDark) return@ask
        val (x, y) = placed(from)
        // It begins with the next picture, on the thread that knows what is there.
        wish = Wish(choice, x, y)
    }

    /** Everything that is on its way arrives within [ms]. */
    fun hurry(ms: Int) = ask { layers.forEach { it.hurry(ms.toFloat()) } }

    /**
     * What may be asked for soon, the most likely first. It is made one at a time while nothing is on its way, so that it
     * is there at the first key. What is not in the list any more goes, except what is on the screen.
     */
    fun prepare(choices: List<LookChoice>) = onPrepare(choices.mapNotNull { colors.styleOf(it) })

    // -- what the surface asks ---------------------------------------------------------------------------------------

    /**
     * The thread that draws: [ms] later, and what to draw then, from back to front. A picture that comes late counts for
     * less than its time: a slow moment takes longer and does not jump. What comes back is written over by the next step.
     */
    internal fun step(ms: Float): List<LookPass> = synchronized(this) {
        val passed = ms.coerceIn(0f, LookShares.LONGEST_STEP_MS)
        for (i in layers.indices.reversed()) {
            val layer = layers[i]
            layer.step(passed)
            if (layer.isLeaving && !layer.front.isMoving) layers.removeAt(i)
        }
        for (i in layers.indices.reversed()) if (layers[i].isWhole) {
            if (i > 0) layers.subList(0, i).clear()
            break
        }
        begin()
        passes.clear()
        for (i in layers.indices) passes += layers[i].pass()
        passes
    }

    /** What [step] gives, kept: a picture of the light makes nothing. */
    private val passes = ArrayList<LookPass>()

    /** The look that comes next, when it cannot begin yet. */
    internal val wished: LookStyle? get() = synchronized(this) { wish?.let { colors.styleOf(it.choice) } }

    /** There is something on its way, so every picture is another one. */
    internal val isMoving: Boolean
        get() = synchronized(this) {
            for (i in layers.indices) if (layers[i].isMoving) return@synchronized true
            false
        }

    /** The looks that are on the screen or wanted there. */
    internal val used: Set<LookStyle>
        get() = synchronized(this) {
            val evening = if (isDark) colors.evening?.let { colors.styleOf(choice, it) } else null
            (layers.flatMap { layer -> layer.coats.map { it.style } + layer.style } + colors.styleOf(choice) + evening).filterNotNull().toSet()
        }

    /** The look a device is measured with, and what it then has to draw: that look twice, large, over the whole screen. */
    internal val sampleStyle: LookStyle
        get() = colors.styleOf(choice)?.takeIf { it.choice.pattern != LookPattern.FLOW }
            ?: colors.styleOf(LookChoice(LookPattern.SILK))!!

    internal fun sample(): List<LookPass> = sampleStyle.let { style ->
        val over = LookFront(WIDTH / 2, HEIGHT / 2, SOFT, EARLY, LookFront.reachOf(WIDTH / 2, HEIGHT / 2, SOFT) - LEAVE_FROM, OPEN_CREST)
        listOf(LookFront.whole(), over).map { front -> layer(style, front).apply { stand(LookScreen.DETAILS, open = 1f) }.pass() }
    }

    /**
     * Pictures as they can come with [style]. A driver does some of its work only when it draws a thing for the first
     * time; that has to be done before somebody sees it.
     */
    internal fun trials(style: LookStyle): List<List<LookPass>> {
        fun of(isOver: Boolean, screen: LookScreen, open: Float, to: LookScreen = screen) =
            layer(style, if (isOver) LookFront(WIDTH / 2, HEIGHT / 2, SOFT, EARLY, OPEN_FROM, CREST) else LookFront.whole()).apply {
                stand(screen, open)
                if (to != screen) go(to, 2f, Slow)
                step(1f)
                if (isOver) coats += LookCoat(style, LookFront(WIDTH / 2, HEIGHT / 2, COLOR_SOFT, EARLY, COLOR_FROM, CREST))
            }.pass()
        return listOf(LookScreen.DETAILS to 0f, LookScreen.DETAILS to 0.5f, LookScreen.HOME to 0f, LookScreen.HOME to 0.5f)
            .map { (screen, open) -> listOf(of(false, screen, open), of(true, screen, open)) } +
            listOf(listOf(of(false, LookScreen.DETAILS, 0f, LookScreen.HOME), of(true, LookScreen.DETAILS, 0f, LookScreen.HOME)))
    }

    internal fun styleOf(choice: LookChoice): LookStyle? = colors.styleOf(choice)

    /**
     * The real page takes over: from here on the picture goes to the places of that. It has its own panel over the
     * column. False when this look is not what is here.
     */
    internal fun goOn(style: LookStyle, spot: LookSpot): Boolean {
        synchronized(this) {
            if (!canGoOn(style, spot)) return false
            layers.last().go(spot, LookShares.MOST_MS, Slow)
        }
        onAsked()
        return true
    }

    internal fun canGoOn(style: LookStyle, spot: LookSpot): Boolean = synchronized(this) {
        style.choice.pattern != LookPattern.FLOW &&
            layers.last().let { wish == null && !it.isLeaving && it.last == style && spot in it.spots }
    }

    /** What was asked for is there at once. For a surface that comes back, and for one that never comes. */
    internal fun arrive() = synchronized(this) {
        if (isDark) return@synchronized
        wish = null
        layers.clear()
        val style = colors.styleOf(choice)
        layers += (if (style == null) flat(colors.tokens.page, LookFront.whole()) else layer(style, LookFront.whole())).apply { stand(screen) }
    }

    // -- how a look comes and goes -----------------------------------------------------------------------------------

    private inline fun ask(what: () -> Unit) {
        synchronized(this) { what() }
        onAsked()
    }

    private fun placed(at: Offset): Pair<Float, Float> {
        val x = at.x * WIDTH / size.width.coerceAtLeast(1)
        // As the picture: as wide as the screen, and it ends at the bottom of it.
        val y = HEIGHT - (size.height - at.y) * WIDTH / size.width.coerceAtLeast(1)
        return (if (isRtl) WIDTH - x else x) to y
    }

    private fun layer(style: LookStyle?, front: LookFront, tokens: LookTokens = colors.tokens, edge: Int = 0, much: Float = 1f) =
        LookLayer(style, tokens.page, tokens.panel, colors.columnFrom, colors.columnTo, front, edge, much)

    private fun flat(page: Int, front: LookFront, panel: Int = colors.tokens.panel, edge: Int = 0) =
        LookLayer(null, page, panel, colors.columnFrom, colors.columnTo, front, edge)

    /** The look that is wanted begins, when there is room for it and everything it needs is there. */
    private fun begin() {
        val wish = wish ?: return
        val style = colors.styleOf(wish.choice)
        if (style == null) {
            this.wish = null
            val there = layers.lastOrNull { !it.isLeaving }
            // Only an empty page is there already, or on its way.
            if (there?.style != null || there?.page != colors.tokens.page) leave(wish.x, wish.y)
            return
        }
        if (!has(style)) return
        val top = layers.last()
        // Turned back before the last one had begun.
        if (!top.isLeaving && top.last == style) {
            this.wish = null
            return
        }
        val pattern = wish.choice.pattern
        val crest = if (!pace.isRich) 0f else if (pattern == LookPattern.GLOW) CREST_GLOW else CREST
        fun front(from: Float, soft: Float) = LookFront(wish.x, wish.y, soft, EARLY, from, crest).apply {
            radius.go(reach, SPREAD_MS, Front)
            this.crest.go(0f, CREST_MS, wait = CREST_AT)
        }
        if (!top.isLeaving && top.style?.choice?.pattern == pattern && top.style?.tokens?.isLight == style.tokens.isLight) {
            // Only the color is another one: the same shape, so it is drawn once.
            if (top.coats.size == MOST_COATS) return top.coats.first().front.hurry(ROOM_MS * 2)
            top.coats += LookCoat(style, front(COLOR_FROM, COLOR_SOFT))
        } else {
            val patterns = layers.filter { it.style != null }
            if (patterns.size >= pace.most) {
                // The one at the back makes room: what lies over it, or its own way out, is a little faster.
                val first = patterns.first()
                val over = if (first.isLeaving) first else layers.drop(layers.indexOf(first) + 1).firstOrNull { !it.isHeld && !it.isLeaving }
                (over ?: first).hurryIn(ROOM_MS)
                return
            }
            layers += layer(style, front(SPREAD_FROM, SOFT)).apply {
                stand(screen, if (pace.isRich) SPREAD_OPEN else 0f)
                go(screen, SPREAD_MS, Wide)
            }
        }
        this.wish = null
    }

    /** What is there goes back into a place, and the page is left. */
    private fun leave(x: Float, y: Float) {
        val evening = colors.evening
        val night = layers.first().takeIf { it.page == colors.launch && it.style == null }
        if (evening != null && layers.any { it.page == colors.launch || it.page == evening.page }) {
            // It was still evening. The day comes at once, over everything: a cloth that goes and also travels shows holes.
            layers.forEach { it.hold() }
            val day = LookFront(x, y, DAWN_SOFT, 0f, 0f).apply { radius.go(reach, DAWN_MS, Front) }
            layers += flat(colors.tokens.page, day, edge = dawnOf(choice)).apply { stand(screen) }
            return
        }
        val old = layers.filter { it.style != null }
        val page = LookFront(x, y, FLAT_SOFT, 0f, 0f).takeIf { night != null }?.apply { radius.go(reach, FLAT_MS, Front) } ?: LookFront.whole()
        val flat = flat(colors.tokens.page, page).apply { stand(screen) }
        layers.clear()
        if (night != null) layers += night
        layers += flat
        layers += old
        for (layer in old) {
            if (layer.isLeaving) continue
            val isWhole = layer.isWhole
            layer.leave()
            if (isWhole) layer.front = LookFront(x, y, SOFT, EARLY, LookFront.reachOf(x, y, SOFT) - LEAVE_FROM)
            if (pace.isRich) layer.front.crest.go(max(layer.front.crest.now, LEAVE_CREST), if (isWhole) 0f else ROOM_MS)
            layer.front.radius.go(-layer.front.early, SPREAD_MS, Front)
        }
    }

    /** What the edge of the day looks like: a full color, or white would come out of black. */
    private fun dawnOf(choice: LookChoice): Int =
        colorOf(0.8, 0.125, choice.hue?.degrees?.toDouble() ?: labOf(colors.tokens.accent).hue).toArgb()

    internal companion object {
        /** Colors over the first one that are on their way at the same time: so many the shaders have room for. */
        const val MOST_COATS = 2

        /** [LookShares.ease]. */
        private val Slow = Easing(LookShares::ease)

        /** A look that spreads. */
        private val Front = CubicBezierEasing(0.2f, 0.5f, 0.4f, 1f)

        /** A pattern that is large for a moment. */
        private val Wide = CubicBezierEasing(0.4f, 0.3f, 0.4f, 1f)

        /** The light in the opening. */
        private val Dawn = CubicBezierEasing(0.42f, 0.22f, 0.45f, 1f)

        const val TRAVEL_MS = 600
        const val SOFT = 430f
        const val EARLY = 150f

        const val OPEN_MS = 1460f
        const val OPEN_FROM = 110f
        const val OPEN_CREST = 0.6f
        const val OPEN_CREST_AT = 670f
        const val OPEN_CREST_MS = 700f
        const val EVENING_MS = 1300f
        const val DAY_AT = 240f
        const val DAY_MS = 960f
        const val DAY_FADE_MS = 400f
        const val DAY_SOFT = 1500f
        const val DAY_EARLY = 700f

        const val SPREAD_MS = 600f

        /** It has come so far when it begins, so the first picture after a key shows it. */
        const val SPREAD_FROM = 280f
        const val SPREAD_OPEN = 0.7f
        const val CREST = 0.4f
        const val CREST_GLOW = 0.12f
        const val CREST_AT = 210f
        const val CREST_MS = 360f

        /** A color is wide at once: on some screens the pattern is far from the word that was chosen. */
        const val COLOR_FROM = 800f
        const val COLOR_SOFT = 1400f

        const val LEAVE_FROM = 200f
        const val LEAVE_CREST = 0.35f
        const val DAWN_MS = 450f
        const val DAWN_SOFT = 1100f
        const val FLAT_MS = 480f
        const val FLAT_SOFT = 900f

        /** One that has to make room is gone in this time. */
        const val ROOM_MS = 120f
    }
}

private const val WIDTH = 1920f
private const val HEIGHT = 1080f
