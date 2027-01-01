package tv.own.owntv.ui.look

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.Window
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.player.PlaybackVisibilityWatch
import tv.own.owntv.core.ui.findActivity
import tv.own.owntv.ui.stage.StageConfirm
import tv.own.owntv.ui.theme.LocalAnimationLevel
import tv.own.owntv.ui.theme.animationsOn
import tv.own.owntv.whenMemoryIsCritical

/*
 * The moving picture behind the screens.
 *
 * It lies on a surface of its own, under the window of the app and under every video. A screen first draws its still
 * picture as always. When it has been quiet for a second, the surface shows exactly that picture, the screen stops
 * drawing its own (it leaves that part of the window empty) and the surface starts to move. So the interface draws
 * nothing for the movement, and whenever the movement cannot be there, the still picture is.
 *
 * When the next screen has another picture of the same look, the one changes into the other: see LookGlide.kt. A look
 * that stands still has the surface only for that.
 */

/** A screen that has a live picture behind it which may move. */
internal class LookClaim(
    val request: LookRequest,
    val fit: LookFit,
    val stays: Boolean,
    val motion: LookMotion,
    val page: LookPage = LookPage(LookScreen.LISTS),
) : RememberObserver {
    val style = LookStyle(request.choice, request.tokens, fit.columnFrom, fit.columnTo)

    /** The still picture is on the screen, whole. Nothing may lie behind it before that. */
    var isReady by mutableStateOf(false)

    /** 0: the screen draws its still picture. 1: it leaves its place empty and the surface shows through. */
    var open by mutableFloatStateOf(0f)

    init {
        // The surface just goes on, with the same picture or on its way to this one.
        Snapshot.withoutReadObservation {
            if (motion.glides.takesOver(this)) open = 1f
        }
    }

    override fun onRemembered() = motion.enter(this)
    override fun onForgotten() = motion.leave(this)
    override fun onAbandoned() = Unit
}

/** Everything about the movement that outlives a screen. For the main thread. */
internal class LookMotion(val preferences: LookPreferences) {
    private val main = Handler(Looper.getMainLooper())
    private val claims = mutableStateListOf<LookClaim>()
    val glides = LookGlides(this)
    val tints = LookTints()

    /** Patterns known to be STILL on this device, mirrored for Compose reads without per-page collectors. */
    var stillPatterns by mutableStateOf(preferences.stillPatterns.value)
        private set

    fun updateStillPatterns(patterns: Set<LookPattern>) {
        stillPatterns = patterns
    }

    /** True when [choice] may open a live background surface on this device. */
    fun mayOpenSurface(choice: LookChoice): Boolean =
        choice.moves && !preferences.isSmall && choice.pattern !in stillPatterns && !preferences.isStill(choice.pattern)

    /** True while an open surface for [pattern] is still fading back to the still picture after a STILL verdict. */
    fun isClosingSurface(pattern: LookPattern): Boolean =
        claim?.let { it.style.choice.pattern == pattern && it.open > 0f } == true

    /** The screen in front; the last one that came. */
    val claim: LookClaim? get() = claims.lastOrNull()

    var show by mutableStateOf<LookShow?>(null)

    /** Goes up when the surface was taken away, so it is made again. */
    var lost by mutableIntStateOf(0)
        private set

    /** Reasons to have no surface at all, and reasons to stand still. */
    var closed by mutableIntStateOf(0)
    private var rests = 0

    private var failures by mutableIntStateOf(0)
    val isBroken get() = failures >= MOST_FAILURES

    /** What is known about the pattern of now, and whether to ask for a still picture. */
    val inquiry = LookInquiry()

    /** The columns on the screen that have a fill of their own: how much of it there is now. */
    val panels = ArrayList<() -> Float>(2)

    fun panelNow(): Float = Snapshot.withoutReadObservation { panels.maxOfOrNull { it() } ?: 0f }

    /** True while the open live surface draws the side column panel itself. */
    val drawsColumn: Boolean
        get() = claim?.let { it.open == 1f && it.style.choice.pattern.usesLive && it.style.choice.pattern != LookPattern.FLOW } == true

    private var columnCount = 0
    val hasColumn: Boolean get() = columnCount > 0

    fun columnChanged(present: Boolean) {
        columnCount = (columnCount + if (present) 1 else -1).coerceAtLeast(0)
        renderer?.liveColumn(hasColumn)
    }

    // -- the light of the introduction ----------------------------------------------------------------------------

    var light by mutableStateOf<LookLightHost?>(null)

    /** The introduction has gone. Whatever comes after it is there in the next turn of this thread. */
    fun lightLeft(host: LookLightHost) {
        main.post {
            if (light !== host) return@post
            claim?.takeIf { it.open == 1f }?.let(glides::go)
            pace()
        }
    }

    /** Its surface went away under the page after it. */
    fun lightLost() {
        if (light == null) return
        shut()
        lost++
    }

    fun endLight() {
        val old = light ?: return
        light = null
        old.end()
    }

    fun paceLight() = pace()

    fun enter(new: LookClaim) {
        if (show == null && light == null) new.open = 0f
        // While the picture changes the old screen leaves its place empty as well, for as long as it is there.
        claims.forEach { it.open = new.open }
        claims += new
        if (new.open == 1f) glides.go(new) else glides.stop()
        pace()
    }

    fun leave(old: LookClaim) {
        val wasInFront = claim === old
        claims -= old
        if (wasInFront) claim?.takeIf { it.open == 1f }?.let(glides::go)
        pace()
    }

    // -- the surface --------------------------------------------------------------------------------------------

    var renderer: LookRenderer? = null
        set(value) {
            field = value
            pace()
        }
    var hasFocus = false
        set(value) {
            field = value
            pace()
        }

    fun rest(on: Boolean) {
        rests += if (on) 1 else -1
        pace()
    }

    /** The surface shows something else than the still picture it began with. */
    var hasMoved = false
        private set

    private fun pace() {
        // Keys defer setup and measurement, but a warm background keeps its rhythm through focus changes.
        val go = hasFocus && rests == 0 && claim?.open == 1f && claim?.stays == true
        if (go) hasMoved = true
        renderer?.move(go)
        val light = light ?: return
        val goes = if (light.isLeft) go else !keys.value && hasFocus && rests == 0 && light.light.choice.moves
        if (goes) hasMoved = true
        light.renderer?.move(goes)
    }

    fun shown(show: LookShow) {
        if (this.show !== show || show.claim !== claim) return
        hasMoved = false
        show.isPresented = true
        if (!show.fadesIn) {
            show.claim.open = 1f
            pace()
        }
    }

    /** Completes a crossfaded live-surface reveal and starts resting motion if permitted. */
    fun revealed(show: LookShow) {
        if (this.show !== show || show.claim !== claim) return
        show.claim.open = 1f
        pace()
    }

    /** Back to the still picture. The surface goes after this. */
    suspend fun close(fadeMs: Int) {
        try {
            // Who goes on within half a second may come before the still picture: see LookGlides.awaitChanged.
            withTimeoutOrNull(STILL_MS) { snapshotFlow { claim?.let { it.open == 0f || it.isReady } != false }.first { it } }
            val claim = claim
            if (claim != null && claim.open > 0f && fadeMs > 0) {
                animate(claim.open, 0f, animationSpec = tween(fadeMs)) { value, _ -> claim.open = value }
            }
        } finally {
            shut()
        }
    }

    /** The still picture of [claim] cannot be made. Then it does not stay on the surface either. */
    fun missing(claim: LookClaim) {
        if (this.claim === claim) shut()
    }

    /** The surface was on its way out and is wanted after all. */
    fun again() {
        if (show == null) lost++
    }

    fun shut() {
        claims.forEach { it.open = 0f }
        show = null
        glides.stop()
        if (light?.isLeft == true) endLight()
    }

    fun surfaceLost() {
        if (show == null) return
        shut()
        lost++
    }

    fun failed() {
        Log.i(LOOK_TAG, "the picture stands still")
        shut()
        glides.letGo()
        failures++
        lost++
    }

    // -- the keys -----------------------------------------------------------------------------------------------

    private val keys = MutableStateFlow(false)
    private var lastKey = 0L

    private val quietCheck = Runnable { checkQuiet() }

    /** Waits for the current page’s quiet interval after the last key press. */
    suspend fun awaitQuiet() {
        keys.first { !it }
    }

    private val quietMs: Long get() = if (isTryingOut) TRIAL_QUIET_MS else QUIET_MS

    fun keyPressed(window: Window?) {
        lastKey = SystemClock.uptimeMillis()
        if (keys.value) return
        measure(window)
        keys.value = true
        if (light != null) pace()
        main.postDelayed(quietCheck, quietMs)
    }

    private fun checkQuiet() {
        val left = lastKey + quietMs - SystemClock.uptimeMillis()
        if (left > 0) {
            main.postDelayed(quietCheck, left)
            return
        }
        keys.value = false
        // Not over a popup that the last key opened: then it waits for the next quiet moment.
        if (hasFocus && rests == 0 && trials == 0) inquiry.quiet()
        if (light != null) pace()
    }

    // -- is it too much for this device ---------------------------------------------------------------------------

    private val watch by lazy { LookWatch(main) }

    private fun measure(window: Window?) {
        val claim = claim ?: return
        val choice = preferences.choice.value
        // Only what the user has chosen, not what the settings page shows for a moment.
        if (window == null || trials > 0 || preferences.isAnswered || !choice.moves || claim.request.choice.pattern != choice.pattern) return
        inquiry.turnTo(choice)
        val judge = inquiry.judge
        if (judge.isDone || watch.isRunning) return
        // The stretch must be what it says it is: open and moving, or closed with no surface left.
        if (if (judge.wantsStill) renderer != null || !claim.isReady else claim.open != 1f) return
        val step = judge.step
        val pictureMs = renderer?.pictureMs ?: 0f
        watch.start(window) { frames, late ->
            // The user may have gone somewhere else in this second.
            if (inquiry.judge !== judge || judge.step != step || (renderer == null) != judge.wantsStill) return@start
            inquiry.burst(frames, late, pictureMs)
            if (judge.step != step) Log.i(LOOK_TAG, "moving picture: $step, then ${judge.step} ($pictureMs ms a picture)")
            if (judge.isDone) watch.end()
        }
    }

    /** Pages that try looks out: what they do says nothing about how fast the app is, and the picture moves on them. */
    private var trials by mutableIntStateOf(0)

    /** True while actively previewing looks in the Appearance chooser (not during the onboarding intro). */
    val isTryingOut: Boolean get() = trials > 0 && light == null

    fun tryOut(on: Boolean) {
        trials += if (on) 1 else -1
        if (on) {
            watch.end()
            // The key opening Appearance scheduled the longer, normal-page timeout.
            if (trials == 1 && isTryingOut && keys.value) {
                main.removeCallbacks(quietCheck)
                checkQuiet()
            }
        }
        // What was found out before says nothing about another pattern that was chosen there.
        if (!on && trials == 0) inquiry.turnTo(preferences.choice.value)
    }

    /** The picture has to stand still for the comparison. */
    val standsForComparing get() = inquiry.isComparing && trials == 0

    fun answer(movement: LookMovement) {
        inquiry.answered()
        preferences.answer(movement)
    }

    /** Nothing moves for now, so there is nothing to measure either; unless that is what is being compared. */
    fun stopWatching() {
        if (!inquiry.isComparing) watch.end()
    }

    /** No screen with a moving picture is left. */
    fun allGone() {
        shut()
        watch.end()
    }

    private companion object {
        const val QUIET_MS = 1000L
        const val TRIAL_QUIET_MS = 220L
        const val STILL_MS = 500L
        const val MOST_FAILURES = 2
    }
}

/**
 * The surface for the moving picture. It must be the first thing in the root of the app: what comes after it lies on
 * top. Without a pattern, or with a still one, there is no surface and no thread.
 */
@Composable
fun LookMotionSurface() {
    val motion = koinInject<LookMotion>()
    val light = motion.light
    LookMemory(motion)
    if (light != null) key(light) { LookLightSurface(motion, light) }
    if (motion.claim != null && light?.isLeft != false) MotionSurface(motion)
}

/**
 * How long the pictures stay on the graphics chip: over a visit to the player, so the picture moves again as soon as that
 * closes, but not longer than some minutes, and not when Android needs the memory or when nothing may move.
 */
@Composable
private fun LookMemory(motion: LookMotion) {
    val context = LocalContext.current
    LaunchedEffect(motion) { motion.preferences.stillPatterns.collect { motion.updateStillPatterns(it) } }
    LaunchedEffect(motion) { whenMemoryIsCritical { motion.glides.trim(critical = true) } }
    DisposableEffect(motion) {
        val app = context.applicationContext
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                @Suppress("DEPRECATION")
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) motion.glides.trim(critical = true)
                else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) motion.glides.trim()
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = motion.glides.trim(critical = true)
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
        }
        app.registerComponentCallbacks(callbacks)
        onDispose {
            app.unregisterComponentCallbacks(callbacks)
            motion.glides.letGo()
        }
    }
    if (!motion.glides.isParked) return
    val look = LocalLook.current
    val comesBack = lookStillness() == null && lookIsSeen() && motion.light == null && motion.mayOpenSurface(look)
    LaunchedEffect(comesBack) {
        if (comesBack) delay(KEPT_MS)
        motion.glides.letGo()
    }
}

private const val KEPT_MS = 300_000L

/** Track input bursts for warm-up and frame measurements at the root. */
@Composable
fun Modifier.lookKeys(): Modifier {
    val motion = koinInject<LookMotion>()
    if (motion.claim == null && motion.light == null) return this
    val context = LocalContext.current
    val window = remember(context) { context.findActivity()?.window }
    return onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) {
            motion.keyPressed(window)
            motion.renderer?.direction(it.nativeKeyEvent.keyCode, it.nativeKeyEvent.eventTime)
        }
        false
    }
}

/** While this is there: it is not measured whether the movement makes the app slow. For a page where looks are tried out. */
@Composable
fun LookNotMeasured() {
    val motion = koinInject<LookMotion>()
    DisposableEffect(motion) {
        motion.tryOut(true)
        onDispose { motion.tryOut(false) }
    }
}

/** While [on]: no moving picture and no surface for it. For video that fills the screen. */
@Composable
fun LookMotionOff(on: Boolean) {
    if (!on) return
    val motion = koinInject<LookMotion>()
    DisposableEffect(motion) {
        motion.closed++
        onDispose { motion.closed-- }
    }
}

/**
 * While [on]: the picture stands still where it is. For something that covers the screen but is part of the same
 * window. A popup is a window of its own and does this by itself.
 */
@Composable
fun LookMotionRest(on: Boolean) {
    if (!on) return
    val motion = koinInject<LookMotion>()
    DisposableEffect(motion) {
        motion.rest(true)
        onDispose { motion.rest(false) }
    }
}

/**
 * The question whether a still picture is better, when the movement turned out to make the app slow. It comes once.
 * [enabled] is false while a video fills the screen or another question is open; it waits for that.
 */
@Composable
fun LookMotionQuestion(enabled: Boolean) {
    val motion = koinInject<LookMotion>()
    if (!enabled || !motion.inquiry.isAsking || !LocalLook.current.moves) return
    StageConfirm(
        title = stringResource(R.string.look_motion_slow_title),
        body = stringResource(R.string.look_motion_slow_body),
        cancel = stringResource(R.string.look_motion_slow_keep),
        confirm = stringResource(R.string.look_motion_slow_still),
        onConfirm = { motion.answer(LookMovement.STILL) },
        // Back changes nothing, and it was an answer: the question does not come again.
        onCancel = { motion.answer(LookMovement.MOVING) },
        eyebrow = null,
    )
}

/** Why no picture moves on this device, for as long as that is not changed. */
enum class LookStillness {
    /** Those of the app or those of the system are off. */
    ANIMATIONS,

    /** Battery saver, or a device that cannot draw it. */
    OTHER,
}

/** Null when a picture can move. */
@Composable
fun lookStillness(): LookStillness? {
    val motion = koinInject<LookMotion>()
    val context = LocalContext.current
    fun animators() = ValueAnimator.areAnimatorsEnabled()
    fun saves() = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    var animators by remember { mutableStateOf(animators()) }
    var saves by remember { mutableStateOf(saves()) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        animators = animators()
        saves = saves()
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                saves = saves()
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return if (!animationsOn || !animators) LookStillness.ANIMATIONS else if (saves || motion.isBroken) LookStillness.OTHER else null
}

/** Whether a picture may move now: the user's animations, those of the system, battery saver, and somebody watching. */
@Composable
internal fun lookMayMove(motion: LookMotion): Boolean {
    val can = lookStillness() == null
    val visible = lookIsSeen()
    return can && visible && motion.closed == 0 && !motion.standsForComparing
}

/** False when the television is switched off while the app keeps running, and when another app is in front. */
@Composable
private fun lookIsSeen(): Boolean {
    val visibility = koinInject<PlaybackVisibilityWatch>()
    var visible by remember { mutableStateOf(visibility.visible) }
    DisposableEffect(visibility) {
        val listener: (Boolean) -> Unit = { visible = it }
        visibility.addListener(listener)
        visible = visibility.visible
        onDispose { visibility.removeListener(listener) }
    }
    return visible
}

@Composable
private fun MotionSurface(motion: LookMotion) {
    val context = LocalContext.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val claim = motion.claim
    val verdictStill = claim != null && !motion.mayOpenSurface(claim.style.choice)
    val may = lookMayMove(motion) && !verdictStill
    val watches = may && LocalLook.current.moves
    val fadeMs by rememberUpdatedState(LocalAnimationLevel.current.scale(LOOK_FADE_MS))
    var isPresent by remember { mutableStateOf(false) }
    LaunchedEffect(may, verdictStill) {
        motion.glides.isAllowed = may
        if (!may) {
            motion.close(fadeMs)
            // After a STILL verdict and once the still picture is up, release the renderer at once.
            // Window format stays until the next start: switching back to OPAQUE triggers a visible relayout flash.
            if (verdictStill) motion.glides.letGo()
        } else if (isPresent) {
            motion.again()
        }
        isPresent = may
    }
    LaunchedEffect(watches) { if (!watches) motion.stopWatching() }
    DisposableEffect(motion) { onDispose { motion.allGone() } }
    if (!isPresent) return
    DisposableEffect(motion) {
        motion.glides.unpark()
        onDispose { motion.glides.park() }
    }

    // Asked for once, before the first surface: changing it when that comes would show as a flash.
    LaunchedEffect(context) { context.findActivity()?.window?.setFormat(PixelFormat.TRANSLUCENT) }
    LaunchedEffect(claim, motion.lost, motion.glides.isGliding, isRtl) {
        if (claim != null && !motion.glides.isGliding) motion.glides.settle(context, claim, fadeMs)
    }
    val style = claim?.style
    val hue = motion.tints.hue
    LaunchedEffect(style, hue) { if (style != null) motion.glides.tint(context, style, hue) }

    val show = motion.show ?: return
    AndroidView(
        factory = { LookSurfaceView(it, motion) },
        update = { it.show(show, isRtl) },
        onRelease = { it.release() },
        modifier = Modifier.fillMaxSize().onLookSurface(isRtl),
    )
}

/** The place of a surface on something as wide as the screen that ends at the bottom of it. */
internal fun Modifier.onLookSurface(isRtl: Boolean): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val box = lookSurface(width.toFloat(), height.toFloat())
    val surface = measurable.measure(Constraints.fixed(box.width, box.height))
    layout(width, height) {
        surface.place(if (isRtl) width - box.right else box.left, box.top)
    }
}

/** What [make] gives, away from the main thread and after the interface. Null when it cannot be made. */
internal suspend fun <T> prepared(make: (check: () -> Unit) -> T?): T? = withContext(Dispatchers.Default) {
    val thread = Process.myTid()
    val priority = Process.getThreadPriority(thread)
    Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 5)
    try {
        make { ensureActive() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(LOOK_TAG, "nothing to move", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w(LOOK_TAG, "no memory to move", e)
        null
    } finally {
        Process.setThreadPriority(priority)
    }
}

/**
 * The surface itself. It keeps the place every surface starts with: under the window and, because they ask for one
 * step higher, under the video of the player and the preview.
 */
private class LookSurfaceView(context: Context, private val motion: LookMotion) : SurfaceView(context), SurfaceHolder.Callback {
    private var renderer: LookRenderer? = null
    private var show: LookShow? = null
    private var isRtl = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // Without transparency, so the display has nothing to mix it with.
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
    }

    fun show(show: LookShow, isRtl: Boolean) {
        if (this.show === show && this.isRtl == isRtl) return
        this.show = show
        this.isRtl = isRtl
        holder.setFixedSize(SCREEN_WIDTH, SCREEN_HEIGHT)
        renderer?.show(show, isRtl, goesOn = show.claim.open == 1f)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val new = motion.glides.engine(context)
        renderer = new
        new.attach(holder.surface)
        show?.let { new.show(it, isRtl, goesOn = false) }
        motion.hasFocus = hasWindowFocus()
        motion.renderer = new
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        renderer?.resized(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        end()
        motion.surfaceLost()
    }

    /** A popup, a menu of the system or another app in front takes the focus of the window. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        motion.hasFocus = hasWindowFocus
    }

    fun release() {
        holder.removeCallback(this)
        end()
    }

    private fun end() {
        val old = renderer ?: return
        renderer = null
        if (motion.renderer === old) motion.renderer = null
        old.detach()
    }
}
