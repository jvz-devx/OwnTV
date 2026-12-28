package tv.own.owntv.ui.look

import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Decides whether the moving picture makes the interface slow on this device. Plain numbers, no clock and no Android.
 *
 * One slow stretch proves nothing: the app may be loading, or be just as slow with a still picture. So a slow stretch
 * is followed by one with the still picture and then by one with the moving picture again. Only when both moving ones
 * are clearly worse than the still one in between, the movement is the cause.
 *
 * It is fed in bursts: what the interface drew in the first second of pressing keys after a pause. That is when the
 * picture still moves, and every burst starts the same way, so the stretches can be compared.
 */
internal class LookJudge {
    enum class Step {
        /** Watching while the picture moves. */
        WATCH,

        /** It was slow. Now the same with the still picture. */
        COMPARE,

        /** That went better. Is it slow again when the picture moves again? */
        WATCH_AGAIN,

        /** The movement makes the app slow. */
        SLOWED,

        /** Fast enough, or slow for another reason. Nothing is measured any more. */
        FINE,
    }

    var step = Step.WATCH
        private set
    val isDone get() = step == Step.SLOWED || step == Step.FINE

    /** Whether the picture has to stand still for the comparison. */
    val wantsStill get() = step == Step.COMPARE

    private var bursts = 0
    private var frames = 0
    private var late = 0
    private var first = 0f
    private var still = 0f
    private var limit = 0f
    private var goodStretches = 0

    /**
     * @param frames how many frames the interface drew in this burst, and [late] how many of them came too late.
     * @param pictureMs what one picture of the movement takes, 0 when that is not known.
     */
    fun burst(frames: Int, late: Int, pictureMs: Float) {
        if (isDone || frames <= 0) return
        bursts++
        this.frames += frames
        this.late += late.coerceIn(0, frames)
        if (this.frames < FRAMES || bursts < BURSTS) return
        val share = this.late.toFloat() / this.frames
        bursts = 0
        this.frames = 0
        this.late = 0
        when (step) {
            Step.WATCH -> {
                // Pictures that take this long hold up the graphics chip, so fewer late frames are enough to look closer.
                limit = if (pictureMs >= SLOW_PICTURE_MS) SUSPECT_WHEN_HEAVY else SUSPECT
                if (share >= limit) {
                    first = share
                    step = Step.COMPARE
                } else if (++goodStretches == GOOD_STRETCHES) {
                    step = Step.FINE
                }
            }
            Step.COMPARE -> {
                still = share
                step = if (isWorse(first)) Step.WATCH_AGAIN else Step.FINE
            }
            Step.WATCH_AGAIN -> step = if (share >= limit && isWorse(share)) Step.SLOWED else Step.FINE
            else -> Unit
        }
    }

    private fun isWorse(moving: Float) = moving - still >= GAP && moving >= still * TIMES

    companion object {
        /** A stretch is at least this many frames and this many bursts: two to four seconds of moving around. */
        const val FRAMES = 120
        const val BURSTS = 4

        /** The share of late frames from which it is worth a closer look. */
        const val SUSPECT = 0.2f
        const val SUSPECT_WHEN_HEAVY = 0.1f
        const val SLOW_PICTURE_MS = 33f

        /** How much worse than the still picture the moving one has to be. */
        const val GAP = 0.1f
        const val TIMES = 1.5f

        /** After this many good stretches it is good for as long as the app runs. */
        const val GOOD_STRETCHES = 8
    }
}

/**
 * What [LookJudge] finds out about the look of the app, and whether the user has to be asked for a still picture. It is
 * about one pattern: for another one everything starts again, so nobody is asked about a pattern that was not measured.
 */
internal class LookInquiry {
    var judge = LookJudge()
        private set
    private var pattern = LookPattern.NONE
    private var wantsToAsk = false

    /** The still picture is wanted, to see whether the app is faster with it. */
    var isComparing by mutableStateOf(false)
        private set

    /** Ask whether a still picture is better. */
    var isAsking by mutableStateOf(false)
        private set

    /** The look of the app is [choice] now. */
    fun turnTo(choice: LookChoice) {
        val next = if (choice.moves) choice.pattern else LookPattern.NONE
        if (next == pattern) return
        pattern = next
        judge = LookJudge()
        wantsToAsk = false
        isComparing = false
        isAsking = false
    }

    /** See [LookJudge.burst]. */
    fun burst(frames: Int, late: Int, pictureMs: Float) {
        judge.burst(frames, late, pictureMs)
        isComparing = judge.wantsStill
        if (judge.step == LookJudge.Step.SLOWED) wantsToAsk = true
    }

    /** A moment in which a question does not get in the way. */
    fun quiet() {
        if (!wantsToAsk) return
        wantsToAsk = false
        isAsking = true
    }

    fun answered() {
        isAsking = false
    }
}

/**
 * Counts the frames of the interface that come late, in the first second of a burst of keys. Between bursts nothing is
 * registered with the window, and Android then measures nothing for it.
 */
internal class LookWatch(private val main: Handler) : Window.OnFrameMetricsAvailableListener {
    private var thread: HandlerThread? = null
    private var window: Window? = null
    private var limitNs = 0L

    @Volatile private var frames = 0
    @Volatile private var late = 0

    val isRunning get() = window != null

    /** Watches [window] for a second. [report] gets the number of frames and how many of them were late. */
    fun start(window: Window, report: (frames: Int, late: Int) -> Unit) {
        if (isRunning) return
        @Suppress("DEPRECATION")
        val rate = window.windowManager.defaultDisplay.refreshRate.takeIf { it >= 24f } ?: 60f
        // Up to two frames of time is how a smooth screen works as well: one is drawn while the other is shown.
        limitNs = (2_000_000_000L / rate).toLong()
        frames = 0
        late = 0
        val thread = thread ?: HandlerThread("look-watch").also { it.start(); thread = it }
        this.window = window
        window.addOnFrameMetricsAvailableListener(this, Handler(thread.looper))
        main.postDelayed({
            if (this.window === window) {
                stop()
                report(frames, late)
            }
        }, BURST_MS)
    }

    private fun stop() {
        // The window may be gone, and then so is the listener.
        window?.let { runCatching { it.removeOnFrameMetricsAvailableListener(this) } }
        window = null
    }

    fun end() {
        stop()
        thread?.quitSafely()
        thread = null
    }

    // One thread writes; the main thread only reads after it has stopped listening.
    @Suppress("NonAtomicOperationOnVolatileField")
    override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropped: Int) {
        // The first frame of a window is always slow.
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        frames++
        if (metrics.getMetric(FrameMetrics.TOTAL_DURATION) > limitNs) late++
    }

    companion object {
        const val BURST_MS = 1000L
    }
}
