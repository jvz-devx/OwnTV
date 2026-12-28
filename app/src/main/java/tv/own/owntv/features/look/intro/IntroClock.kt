package tv.own.owntv.features.look.intro

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import tv.own.owntv.ui.stage.PageMotion

/** The ways the introduction moves: all of them start fast and end softly. */
internal object IntroEase {
    val Soft: Easing = PageMotion.Ease

    /** A pattern that spreads over the screen. */
    val Front: Easing = CubicBezierEasing(0.2f, 0.5f, 0.4f, 1f)

    /** The outline of the focus. */
    val Travel: Easing = CubicBezierEasing(0.3f, 0.4f, 0.15f, 1f)

    /** The icon, up to the menu and down to the strip. */
    val Climb: Easing = CubicBezierEasing(0.3f, 0.45f, 0.2f, 1f)

    /** A pattern that is large for a moment. */
    val Wide: Easing = CubicBezierEasing(0.4f, 0.3f, 0.4f, 1f)

    /** The light in the opening. */
    val Dawn: Easing = CubicBezierEasing(0.42f, 0.22f, 0.45f, 1f)
    val Down: Easing = CubicBezierEasing(0.3f, 0.5f, 0.2f, 1f)
    val Aside: Easing = CubicBezierEasing(0.5f, 0.05f, 0.2f, 1f)
    val Even: Easing = Easing { it }
}

/** A number on the screen that an [IntroClock] can bring somewhere else. Read it only where something is drawn. */
@Stable
internal class Moving(first: Float = 0f) {
    var value by mutableFloatStateOf(first)

    override fun toString() = value.toString()
}

/**
 * The one clock of the introduction. Every movement is [to]: from where a number is now to where it has to be. Another
 * one for the same number takes over halfway, so everything can be interrupted. Nothing here knows about a screen; who
 * has one calls [advance] for every picture of it.
 *
 * [scale] makes every movement and every start of one longer or shorter; with 0 each of them is a cut. What is really
 * waiting for the user ([later] with isWait) keeps its time.
 */
internal class IntroClock(var scale: Float = 1f) {
    var now = 0.0
        private set
    private var steps = ArrayList<Step>()

    private sealed class Step(val start: Double)

    private class Move(start: Double, val what: Moving, val target: Float, val ms: Float, val ease: Easing) : Step(start) {
        var from = Float.NaN
    }

    private class Call(start: Double, val tag: Any?, val isWait: Boolean, val run: () -> Unit) : Step(start)

    /** Something is on its way, or will be. */
    val hasMore: Boolean get() = steps.isNotEmpty()

    /** So long nothing changes; null when nothing comes at all. */
    val quietFor: Double? get() = steps.minOfOrNull { it.start }?.let { (it - now).coerceAtLeast(0.0) }

    /** Something moves now, or has to very soon. */
    val isBusy: Boolean get() = quietFor?.let { it < SOON } == true

    fun isOnItsWay(what: Moving) = steps.any { it is Move && it.what === what }

    /** [what] goes on to [target] after everything it already has to do. */
    fun also(what: Moving, target: Float, ms: Int, delay: Int = 0, ease: Easing = IntroEase.Soft) {
        steps += Move(now + delay * scale, what, target, ms * scale, ease)
    }

    /** [what] goes to [target], whatever it was doing. */
    fun to(what: Moving, target: Float, ms: Int, delay: Int = 0, ease: Easing = IntroEase.Soft) {
        stop(what)
        also(what, target, ms, delay, ease)
    }

    /** [what] is there at once. */
    fun put(what: Moving, value: Float) {
        stop(what)
        what.value = value
    }

    fun stop(what: Moving) {
        steps.removeAll { it is Move && it.what === what }
    }

    fun later(delay: Int, tag: Any? = null, isWait: Boolean = false, run: () -> Unit) {
        steps += Call(now + delay * if (isWait) 1f else scale, tag, isWait, run)
    }

    fun callOff(tag: Any) {
        steps.removeAll { it is Call && it.tag == tag }
    }

    /** Nothing moves any more; everything stays where it is. */
    fun stopAll() = steps.clear()

    /** One picture further. A picture that took long makes a movement take longer; it does not make it jump. */
    fun advance(ms: Double) = pass(ms.coerceIn(0.0, LONGEST))

    /** Further while nothing moved, so the whole time counts. */
    fun wait(ms: Double) = pass(ms.coerceIn(0.0, quietFor ?: Double.MAX_VALUE))

    private fun pass(ms: Double) {
        now += ms
        run()
    }

    /** Does everything that is due now. */
    fun run() {
        repeat(ROUNDS) {
            val due = steps.filter { it.start <= now }
            if (due.isEmpty()) return
            val ended = due.filter { it is Call || move(it as Move) }
            if (ended.isEmpty()) return
            steps.removeAll(ended.toSet())
            // One of these can call off another, or start it again.
            ended.forEach { if (it is Call) it.run() }
        }
    }

    /** True when it has arrived. */
    private fun move(move: Move): Boolean {
        if (move.from.isNaN()) move.from = move.what.value
        val done = if (move.ms > 0f) ((now - move.start) / move.ms).toFloat().coerceAtMost(1f) else 1f
        move.what.value = if (done >= 1f) move.target else move.from + (move.target - move.from) * move.ease.transform(done)
        return done >= 1f
    }

    /** Everything that is still on its way arrives within [ms]. Real waits go on. */
    fun hurry(ms: Int) {
        val waits = steps.filter { it is Call && it.isWait }
        steps.removeAll(waits.toSet())
        repeat(ROUNDS) {
            val calls = steps.filterIsInstance<Call>().filter { !it.isWait }
            if (calls.isEmpty()) return@repeat
            steps.removeAll(calls.toSet())
            calls.forEach { it.run() }
        }
        val ends = LinkedHashMap<Moving, Float>()
        steps.forEach { if (it is Move) ends[it.what] = it.target }
        // What one of the calls started to wait for.
        steps = ArrayList(steps.filter { it is Call })
        steps += waits
        ends.forEach { (what, target) -> also(what, target, ms) }
    }

    private companion object {
        const val LONGEST = PageMotion.LONGEST_FRAME_NANOS / 1_000_000.0
        const val SOON = 60.0
        const val ROUNDS = 12
    }
}

/** Something that comes and goes as one layer: how visible it is, how far from its place, and how large. */
@Stable
internal class IntroPart(alpha: Float = 0f) {
    val alpha = Moving(alpha)
    val x = Moving()
    val y = Moving()
    val scale = Moving(1f)

    fun set(clock: IntroClock, alpha: Float, x: Float = 0f, y: Float = 0f, scale: Float = 1f) {
        clock.put(this.alpha, alpha)
        clock.put(this.x, x)
        clock.put(this.y, y)
        clock.put(this.scale, scale)
    }

    /** Comes to its place. When it is not on the screen it starts at [x], [y] from there; otherwise where it is. */
    fun come(clock: IntroClock, ms: Int, delay: Int = 0, x: Float = 0f, y: Float = 0f, scale: Float = 1f) {
        if (alpha.value <= SEEN) set(clock, alpha.value, x, y, scale)
        clock.to(alpha, 1f, (ms * 0.8f).toInt(), delay)
        clock.to(this.x, 0f, ms, delay)
        clock.to(this.y, 0f, ms, delay)
        clock.to(this.scale, 1f, ms, delay)
    }

    fun go(clock: IntroClock, ms: Int, delay: Int = 0, x: Float? = null, y: Float? = null) {
        clock.to(alpha, 0f, ms, delay)
        if (x != null) clock.to(this.x, x, (ms * 1.4f).toInt(), delay)
        if (y != null) clock.to(this.y, y, (ms * 1.4f).toInt(), delay)
    }

    private companion object {
        const val SEEN = 0.01f
    }
}
