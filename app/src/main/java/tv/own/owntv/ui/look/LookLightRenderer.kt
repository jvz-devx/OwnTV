package tv.own.owntv.ui.look

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Draws a [LookLight] on its surface. It has a thread and a graphics context of its own, for as long as the introduction
 * is there: nothing of the pictures behind the other screens knows about it or waits for it.
 *
 * Before the first picture it measures what the device can do, see [paceOf]. What the page wants to have ready is made one
 * at a time and never goes to the graphics chip while something is on its way, unless that is what everybody waits for.
 */
internal class LookLightRenderer(
    context: Context,
    private val light: LookLight,
    private val isSmall: Boolean,
    private val preferences: LookPreferences,
    /** Everything for the first picture is there, and the surface has to have this size. Null: this device cannot do it. */
    private val onReady: (LookPace?) -> Unit,
    private val onShown: () -> Unit,
    /** Nothing is on its way any more. */
    private val onArrived: () -> Unit,
    onFailed: () -> Unit,
) : LookThread("look light", hasMask = true, onFailed) {
    private val app = context.applicationContext
    private val makers = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // From here on only used by the thread.
    private val drawing by lazy { LookLightDrawing(app) }
    private val making = HashSet<Any>()
    private var wanted: List<LookStyle>? = null

    /** Made while something was on its way: it goes to the chip after that. */
    private val waiting = ArrayDeque<() -> Unit>()
    private var pace: LookPace? = null
    private var tempo = LookTempo()
    private var go = false
    private var isShown = false
    private var isRunning = false
    private var isSkipped = false
    private var lastMs = 0L
    private val stride = LookStride()
    private val next = Choreographer.FrameCallback { nanos -> guarded { picture(nanos / 1_000_000) } }
    private val nextOfScreen = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            // As in LookRenderer: half as many, evenly, when they take too long.
            isSkipped = (stride.isHalf || pace == LookPace.CALM) && !isSkipped
            if (isSkipped) screen.postFrameCallback(this) else guarded { picture(nanos / 1_000_000) }
        }
    }

    init {
        light.has = { drawing.has(it) }
        light.onAsked = { post { wake() } }
        post {
            egl.open()
            (light.used + light.sampleStyle).forEach(::make)
        }
    }

    /** What may be asked for next, the most likely first. What is not in it and not on the screen goes. */
    fun prepare(styles: List<LookStyle>) = post {
        wanted = styles
        makeNext()
    }

    /** Whether the waves move. */
    fun move(go: Boolean) = post {
        if (this.go == go) return@post
        this.go = go
        if (!isRunning) plan()
    }

    /** Lets go of everything. */
    fun end() {
        light.has = { true }
        light.onAsked = {}
        makers.cancel()
        release()
    }

    // -- what is made ------------------------------------------------------------------------------------------------

    private fun make(style: LookStyle) {
        if (style.choice.pattern == LookPattern.FLOW || drawing.has(style) || !making.add(style)) return
        // Another color of a pattern that is there, or that somebody is making already, is only a list of colors.
        val hasShape = drawing.hasShape(style.cut) || !making.add(style.cut)
        makers.launch {
            val made = prepared { check ->
                fun read(name: String) = lookFile(app, name)
                val paint = LookPaint.of(style.choice, style.tokens, ::read)
                check()
                paint to if (hasShape) null else LookKit.make(style, paint, ::read, style.choice.pattern.lightSpots, check)
            }
            post {
                if (made == null) throw LookGraphicsException("nothing to draw", 0)
                val put = {
                    drawing.put(made.second, style, made.first)
                    making -= style
                    if (!hasShape) making -= style.cut
                    if (isShown && !hasShape) rehearse(style)
                }
                if (isRunning && style !in light.used) waiting += put else put()
                if (pace == null) measure() else if (isShown) wake()
                makeNext()
            }
        }
    }

    private fun makeNext() {
        val wanted = wanted ?: return
        if (isRunning || pace == null || making.isNotEmpty()) return
        val style = wanted.firstOrNull { it.choice.pattern != LookPattern.FLOW && !drawing.has(it) }
        if (style != null) make(style) else drawing.keep(wanted + light.used)
    }

    private fun rehearse(style: LookStyle) = drawing.rehearse(light.trials(style), tempo)

    /** The heaviest picture there is, a few times where nobody sees it. */
    private fun measure() {
        if (!(light.used + light.sampleStyle).filter { it.choice.pattern != LookPattern.FLOW }.all(drawing::has)) return
        val passes = light.sample()
        fun msOf(pace: LookPace) = drawing.time(passes, tempo, widthOf(pace), heightOf(pace))
        // Only a good result is kept: a poor one may be of a moment in which the device had a lot to do.
        val device = drawing.deviceOf(widthOf(LookPace.WHOLE), heightOf(LookPace.WHOLE))
        val known = if (isSmall) 0f else preferences.speedOf(SPEED, device)
        val whole = if (isSmall) Float.MAX_VALUE else if (known > 0f) known else msOf(LookPace.WHOLE)
        if (known == 0f && whole <= WHOLE_MS) preferences.keepSpeed(SPEED, device, whole)
        val half = if (whole <= WHOLE_MS) 0f else msOf(LookPace.HALF)
        val pace = paceOf(whole, half)
        Log.i(LOOK_TAG, "the light: ${pace ?: "not here"} (${if (isSmall) "" else "$whole and "}$half ms a picture)")
        if (pace != null) light.pace = pace
        this.pace = pace
        main.post { onReady(pace) }
        begin()
    }

    // -- the pictures ------------------------------------------------------------------------------------------------

    override fun begin() {
        val pace = pace ?: return
        if (!egl.hasSurface || width != widthOf(pace) || height != heightOf(pace)) return
        rest()
        // The still picture is on the screen, with the waves as they are at rest.
        tempo = LookTempo()
        // A surface that comes back shows what was asked for in the meantime.
        light.arrive()
        val passes = light.step(0f)
        if (!passes.mapNotNull { it.style }.filter { it.choice.pattern != LookPattern.FLOW }.all(drawing::has)) return light.used.forEach(::make)
        first { draw(passes, isFast = false) }
        LookChip.check("first")
        isShown = true
        passes.mapNotNull { it.style }.plus(light.used).distinctBy { it.cut }.forEach(::rehearse)
        handler.postDelayed({ if (!isEnded && isShown) main.post(onShown) }, SHOWN_MS)
        makeNext()
    }

    private fun wake() {
        light.wished?.let(::make)
        if (!isShown) {
            if (!isRunning && egl.hasSurface) begin()
            return
        }
        if (isRunning) return
        isRunning = true
        screen.removeFrameCallback(next)
        lastMs = SystemClock.uptimeMillis()
        isSkipped = false
        screen.postFrameCallback(nextOfScreen)
    }

    private fun picture(now: Long) {
        if (!isShown) return
        val passed = (now - lastMs).coerceAtLeast(0)
        lastMs = now
        if (tempo.isMoving(go)) tempo.step(passed.coerceAtMost(2 * PICTURE_MS) / 1000f, go)
        draw(light.step(passed.toFloat()), isFast = isRunning)
        if (isRunning && light.isMoving) {
            screen.postFrameCallback(nextOfScreen)
            return
        }
        if (isRunning) {
            isRunning = false
            stride.decide()
            LookChip.check("light")
            main.post(onArrived)
            while (waiting.isNotEmpty()) waiting.removeFirst()()
            makeNext()
        }
        if (tempo.isMoving(go)) slowly(next, now)
    }

    private fun plan() {
        screen.removeFrameCallback(next)
        if (!tempo.isMoving(go) || !isShown) return
        lastMs = SystemClock.uptimeMillis()
        slowly(next, lastMs)
    }

    private fun draw(passes: List<LookPass>, isFast: Boolean) {
        val ms = present { drawing.draw(passes, tempo, if (light.isRtl) -1f else 1f, width, height) }
        if (isFast && !ms.isNaN()) stride.took(ms)
    }

    override fun rest() {
        screen.removeFrameCallback(next)
        screen.removeFrameCallback(nextOfScreen)
        isShown = false
        isRunning = false
    }

    override fun left() = Unit

    companion object {
        fun widthOf(pace: LookPace) = if (pace.isHalf) SCREEN_WIDTH / 2 else SCREEN_WIDTH
        fun heightOf(pace: LookPace) = if (pace.isHalf) SCREEN_HEIGHT / 2 else SCREEN_HEIGHT

        const val SPEED = "light"

        /** So long the heaviest picture may take: half of what there is for one, because the interface draws as well. */
        const val WHOLE_MS = 8f

        /** So long it may take when every other picture is left out. More, and there is no light. */
        const val CALM_MS = 20f

        /** [whole] and [half]: how long the heaviest picture takes on a surface of that size. */
        fun paceOf(whole: Float, half: Float): LookPace? = when {
            whole <= WHOLE_MS -> LookPace.WHOLE
            half <= WHOLE_MS -> LookPace.HALF
            half <= CALM_MS -> LookPace.CALM
            else -> null
        }
    }
}
