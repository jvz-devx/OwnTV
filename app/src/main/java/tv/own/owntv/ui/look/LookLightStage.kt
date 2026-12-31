package tv.own.owntv.ui.look

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.ui.findActivity
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.OwnTVTheme
import tv.own.owntv.ui.theme.StagePalette
import tv.own.owntv.ui.theme.animationsOn

/*
 * The light of the introduction on the screen: its surface, what is there without one, and how it hands over to the
 * picture of the real page. LookLight.kt has the movements.
 *
 * There is only one surface at a time. While the page is there it is that of the light. When the page goes and the next
 * one has the same look, the light stays under that and goes along with it as the surface of LookMotion.kt would, until
 * the first quiet second. Then the still picture covers it, everything of the light goes, and from there on it is as if
 * it had never been there. Another look, or none, covers it at once.
 */

/**
 * The light for the page of the introduction, for as long as that page is there. It begins to load at once, so call this
 * as early as possible.
 *
 * [fromLaunch]: it begins in the color of the launch image and waits for [LookLight.open]. Otherwise [choice] stands on
 * its place on [screen] from the first picture on. Both only count the first time.
 */
@Composable
fun rememberLookLight(choice: LookChoice, screen: LookScreen, fromLaunch: Boolean = false): LookLight {
    val context = LocalContext.current
    val motion = koinInject<LookMotion>()
    val palette = LocalStagePalette.current
    val theme = OwnTVTheme.colors
    val launch = colorResource(R.color.owntv_window_bg)
    val width = LocalWindowInfo.current.containerSize.width.takeIf { it > 0 } ?: SCREEN_WIDTH
    val (from, to) = with(LocalDensity.current) {
        listOf(StageFrame.Nav, StageFrame.Nav + StageFrame.Column).map { (it.toPx() * SCREEN_WIDTH / width).roundToInt() }
    }
    val colors = LookLightColors(
        LookTokens(palette, theme.primary), if (palette.isLight) LookTokens(StagePalette.Dark, theme.accentOnVideo) else null,
        launch.toArgb(), from, to,
    )
    val can = lookStillness() == null
    val last = remember { arrayOfNulls<LookLight>(1) }
    val host = remember(colors) {
        val before = last[0]
        // The theme or the size changed under it: the same look, in the new colors.
        val light = LookLight(colors, before?.choice ?: choice, before?.screen ?: screen, fromLaunch && before == null)
        LookLightHost(context, light, motion, can).also { last[0] = light }
    }
    LaunchedEffect(host, can) { if (!can) host.stop() }
    return host.light
}

/**
 * Puts [light] on the screen. It takes the place of lookBackdrop, on the same thing: as wide as the screen, in the main
 * window, under everything of the page. Nothing else may paint the page.
 *
 * As long as the light is not there, and when it does not come, this draws the still picture of [LookLight.choice] on
 * [LookLight.screen], and another one comes in a short fade.
 */
@Composable
fun Modifier.lookLight(light: LookLight): Modifier {
    // What is slow here says nothing about the rest of the app.
    LookNotMeasured()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    SideEffect { light.isRtl = isRtl }
    val pictures = koinInject<LookPictures>()
    val still = lookStillOf(light.screen, light.choice)
    val ground = still?.ground ?: LookGround(LocalStagePalette.current.page, null, 0, 0)
    val shown = remember(light) { ShownLook(still?.let { now -> pictures.ready(now.request)?.let { ShownPicture(it, now.spot, now.ground) } }) }
    val launch = colorResource(R.color.owntv_window_bg)
    var night by remember(light) { mutableFloatStateOf(if (light.isDark) 1f else 0f) }
    val onSurface = light.state == LookLightState.ON && light.choice.pattern != LookPattern.FLOW
    val animates = animationsOn
    LaunchedEffect(light, still?.request, still?.spot, onSurface) {
        // Nobody sees it, and making it would take time from what is on its way.
        if (onSurface) return@LaunchedEffect
        val fadeMs = if ((light.state == LookLightState.STILL || light.choice.pattern == LookPattern.FLOW) && night == 0f && animates) STILL_FADE_MS else 0
        if (still == null) return@LaunchedEffect shown.show(null, fadeMs)
        pictures.use(still.request, pictures.ready(still.request)) { image -> shown.show(image?.let { ShownPicture(it, still.spot, still.ground) }, fadeMs) }
    }
    LaunchedEffect(light, light.isDark, onSurface) {
        if (light.isDark || night == 0f) return@LaunchedEffect
        if (!onSurface && animates) {
            // It comes out of the dark as a whole, not in two steps.
            if (still != null) withTimeoutOrNull(STILL_WAIT_MS) { snapshotFlow { shown.now }.first { it != null } }
            animate(1f, 0f, animationSpec = tween(NIGHT_FADE_MS)) { value, _ -> night = value }
        }
        night = 0f
    }
    val menu = still?.fit?.menu ?: 0f
    return onSizeChanged { light.size = it }.drawBehind {
        // The surface behind the window shows (except for Flow, which uses its procedural still preview here).
        if (onSurface) return@drawBehind
        if (night >= 1f) return@drawBehind drawRect(launch)
        mirrored {
            page(if (shown.fade >= 1f) shown.now else shown.before, ground, null, menu)
            if (shown.fade < 1f) page(shown.now, ground, null, menu, alpha = shown.fade)
        }
        if (night > 0f) drawRect(launch, alpha = night)
    }
}

/**
 * Around the pages that lie over [light]; null is the same as without this. In the light the panel of a column is part of the picture, because it comes
 * and goes with that; in here the columns draw it themselves only when the light is not there.
 */
@Composable
fun LookLightPanels(light: LookLight?, content: @Composable () -> Unit) = CompositionLocalProvider(LocalLookLight provides light, content = content)

/** What reads this is composed again when the light goes, and nothing else. */
private val LocalLookLight = compositionLocalOf<LookLight?> { null }

/** True when the page is drawn by [lookLight] behind this, so a page here paints nothing. */
@Composable
internal fun lookIsBehind(): Boolean = LocalLookLight.current != null

/** True when the panel of a column is in the light, so nothing may be drawn there. */
@Composable
fun lookPanelIsInLight(): Boolean = LocalLookLight.current?.let { it.state == LookLightState.ON && it.choice.pattern != LookPattern.FLOW } == true

/** The light and everything that belongs to it, from the first moment until the still picture of a real page covers it. For the main thread. */
internal class LookLightHost(private val context: Context, val light: LookLight, private val motion: LookMotion, can: Boolean) : RememberObserver {
    private val main = Handler(Looper.getMainLooper())

    var renderer by mutableStateOf<LookLightRenderer?>(null)
        private set

    /** What the surface has to be like. A guess at first, so that it can come while everything for it is made. */
    var pace by mutableStateOf(LookPace.WHOLE)
        private set

    /** The page is gone. The light is still there for the one after it. */
    var isLeft by mutableStateOf(false)
        private set

    private val giveUp = Runnable {
        if (light.state != LookLightState.COMING) return@Runnable
        Log.i(LOOK_TAG, "the light takes too long")
        stop()
    }

    init {
        if (can) {
            val isSmall = isSmallDevice(context)
            pace = if (isSmall) LookPace.HALF else LookPace.WHOLE
            renderer = LookLightRenderer(context, light, isSmall, motion.preferences, ::ready, ::shown, motion.glides::lightArrived, ::failed)
            main.postDelayed(giveUp, START_MS)
        } else {
            light.state = LookLightState.STILL
        }
        light.onPrepare = { styles -> renderer?.prepare(styles) }
        light.onChosen = motion::paceLight
    }

    override fun onRemembered() {
        // Asked for before the first surface: changing it when that comes would show as a flash.
        if (renderer != null) context.findActivity()?.window?.setFormat(PixelFormat.TRANSLUCENT)
        motion.light?.let { if (it !== this) motion.endLight() }
        motion.light = this
    }

    override fun onForgotten() {
        isLeft = true
        motion.lightLeft(this)
    }

    override fun onAbandoned() = end()

    private fun ready(pace: LookPace?) {
        if (pace == null) stop() else this.pace = pace
    }

    private fun shown() {
        if (renderer == null || isLeft) return
        main.removeCallbacks(giveUp)
        light.state = LookLightState.ON
        motion.paceLight()
    }

    fun surfaceLost() {
        if (isLeft) motion.lightLost() else if (light.state == LookLightState.ON) light.state = LookLightState.COMING
    }

    private fun failed() {
        if (isLeft) motion.lightLost() else stop()
    }

    /** From here on there are only still pictures. */
    fun stop() {
        if (isLeft) return
        light.state = LookLightState.STILL
        end()
    }

    fun end() {
        main.removeCallbacks(giveUp)
        renderer?.end()
        renderer = null
    }

    private companion object {
        /** Longer nobody waits for the first picture. */
        const val START_MS = 2500L
    }
}

/** The surface of the light. It lies where that of LookMotionSurface lies, and never together with it. */
@Composable
internal fun LookLightSurface(motion: LookMotion, host: LookLightHost) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val may = lookMayMove(motion)
    if (host.isLeft) LaunchedEffect(host) {
        while (true) {
            snapshotFlow { motion.claim.let { it == null || it.open == 0f } }.first { it }
            // What covers it has to be on the screen first.
            repeat(COVER_FRAMES) { withFrameNanos {} }
            if (motion.claim.let { it == null || it.open == 0f }) return@LaunchedEffect motion.endLight()
        }
    }
    DisposableEffect(host) { onDispose { if (motion.light === host) motion.endLight() } }
    val renderer = host.renderer
    if (renderer == null || !may && !host.isLeft) return
    AndroidView(
        factory = { LookLightView(it, motion, host, renderer) },
        update = { it.show(host.pace) },
        onRelease = { it.release() },
        modifier = Modifier.fillMaxSize().onLookSurface(isRtl),
    )
}

private class LookLightView(context: Context, private val motion: LookMotion, private val host: LookLightHost, private val renderer: LookLightRenderer) :
    SurfaceView(context), SurfaceHolder.Callback {
    private var isThere = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
    }

    fun show(pace: LookPace) = holder.setFixedSize(LookLightRenderer.widthOf(pace), LookLightRenderer.heightOf(pace))

    override fun surfaceCreated(holder: SurfaceHolder) {
        isThere = true
        renderer.attach(holder.surface)
        motion.hasFocus = hasWindowFocus()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = renderer.resized(width, height)

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        end()
        host.surfaceLost()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        motion.hasFocus = hasWindowFocus
    }

    fun release() {
        holder.removeCallback(this)
        end()
        // For as long as somebody would see it.
        host.surfaceLost()
    }

    private fun end() {
        if (isThere) renderer.detach()
        isThere = false
    }
}

/** Frames in which the window is drawn over the surface before that goes. */
internal const val COVER_FRAMES = 3

private const val STILL_FADE_MS = 200
private const val NIGHT_FADE_MS = 400
private const val STILL_WAIT_MS = 1000L
