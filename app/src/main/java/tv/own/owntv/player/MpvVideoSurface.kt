package tv.own.owntv.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.round
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.settings.SubtitleStyle
import tv.own.owntv.ui.stage.holeInPage
import tv.own.owntv.ui.theme.asAndroidTypeface

private const val SURFACE_LAYOUT_NUDGES = 30
private const val SURFACE_LAYOUT_NUDGE_MS = 100L

/**
 * After the engine asked for a new surface ([generation] moved): ask the window for layout until it has one.
 *
 * A new SurfaceView gets its surface only once the window lays it out, and on a still screen nothing else
 * asks for a frame: with no key pressed the screen sat idle and the stream waited, or played its sound
 * without a picture, until the next remote press. Bounded, and gone with the composable that hosts the view.
 */
@Composable
private fun LayoutUntilSurface(generation: Int, hasSurface: () -> Boolean) {
    val hostView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(generation) {
        if (generation == 0) return@LaunchedEffect
        repeat(SURFACE_LAYOUT_NUDGES) {
            hostView.requestLayout()
            hostView.invalidate()
            kotlinx.coroutines.delay(SURFACE_LAYOUT_NUDGE_MS)
            if (hasSurface()) return@LaunchedEffect
        }
    }
}

/**
 * Puts a video one step above the moving picture behind the screens (LookMotion.kt), which is a surface under the
 * window too. Two surfaces on the same step lie in the order they were made in, and the picture may be the newer one.
 * It is still under the window, so what the app draws over a video stays over it.
 */
private fun SurfaceView.overLook() = setZOrderMediaOverlay(true)

/**
 * Whether a preview stops now because its page is left for a page without one, and not because the full-screen player
 * or another preview takes the stream over. See [LivePreviewView].
 */
internal val LocalPreviewEnds = androidx.compose.runtime.compositionLocalOf<() -> Boolean> { { false } }

/**
 * The one video view of Live TV, for the pane beside the channels and for the whole screen.
 *
 * A player that gets another view has to let go of the first, and the screen waits for that: opening a channel and
 * going back from it each had that wait in their first frame. With one view that only becomes larger or smaller, as
 * the mini player has always done it, nothing changes for the player and the picture goes on.
 *
 * The shell holds the view, because it outlives the page. While a pane shows the video the view lies under the page,
 * at [rect], and the pane leaves a hole for it ([PaneVideo]).
 */
@androidx.compose.runtime.Stable
class LiveVideoPlace internal constructor() {
    /** Where the pane is on the screen, in pixels. The last place stays, for the way back from the whole screen. */
    var rect by androidx.compose.runtime.mutableStateOf<androidx.compose.ui.unit.IntRect?>(null)
        internal set
    private var panes by androidx.compose.runtime.mutableIntStateOf(0)
    private var surfaces by androidx.compose.runtime.mutableIntStateOf(0)

    /** Whether a pane shows the video now. */
    val isWanted: Boolean get() = panes > 0 && rect != null

    /** Whether there is a surface under the hole. Without one the pane stays black. */
    internal val hasSurface: Boolean get() = surfaces > 0

    internal fun pane(shows: Boolean) { panes += if (shows) 1 else -1 }
    internal fun surface(exists: Boolean) { surfaces += if (exists) 1 else -1 }
}

/** Set around the pages whose panes show the video of the shell. */
internal val LocalLiveVideoPlace = androidx.compose.runtime.staticCompositionLocalOf<LiveVideoPlace?> { null }

/** Lays the video of the shell out at the pane of [place]. */
internal fun Modifier.atPane(place: LiveVideoPlace): Modifier = layout { measurable, constraints ->
    val rect = place.rect ?: androidx.compose.ui.unit.IntRect.Zero
    val video = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(rect.width, rect.height))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val own = coordinates?.positionInRoot()?.round() ?: androidx.compose.ui.unit.IntOffset.Zero
        video.place(rect.topLeft - own)
    }
}

/** The live video in a pane of a page: a hole in the page, with the one view of the shell under it ([LiveVideoPlace]). */
@Composable
internal fun PaneVideo(engine: LivePreviewEngine, playing: Boolean, modifier: Modifier = Modifier) {
    val place = LocalLiveVideoPlace.current
    // Its place is gone with the page, and not when the video stops: under the player the pane only waits.
    if (place != null) DisposableEffect(place) { onDispose { place.rect = null } }
    if (!playing) return
    if (place == null) return ExoPreviewSurface(engine, modifier)
    if (!tv.own.owntv.ui.stage.rememberPageArrived()) return
    DisposableEffect(place) {
        place.pane(true)
        onDispose { place.pane(false) }
    }
    BoxWithConstraints(
        modifier
            .onGloballyPositioned { place.rect = androidx.compose.ui.unit.IntRect(it.positionInRoot().round(), it.size) }
            .holeInPage()
            .background(Color.Black).clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val aspect by engine.videoAspect.collectAsStateWithLifecycle()
        val videoSize by engine.videoSize.collectAsStateWithLifecycle()
        val zoom by engine.zoomMode.collectAsStateWithLifecycle()
        val videoModifier = Modifier.videoZoom(zoom, aspect, videoSize, maxWidth, maxHeight)
        // Only as large as the picture: the bars beside it stay black.
        Box(videoModifier.drawBehind { if (place.hasSurface) drawRect(Color.Black, blendMode = BlendMode.Clear) })
        LiveSubtitles(engine, videoModifier)
    }
}

/**
 * Subtitle overlay — mounted ONLY while subs are on, so 4K live keeps its direct hardware-overlay path.
 * Sized like the video, not like the screen: at any zoom other than Fit the two differ, and
 * mounting this full-screen put the same subtitle in a different place depending on which engine
 * happened to be running. The picture is the reference, so a line stays inside the frame the user
 * is actually looking at.
 */
@Composable
private fun LiveSubtitles(engine: LivePreviewEngine, modifier: Modifier) {
    val subOn by engine.subtitleOn.collectAsStateWithLifecycle()
    val cues by engine.cues.collectAsStateWithLifecycle()
    if (subOn) StyledSubtitleView(cues = cues, modifier = modifier)
}

/** Long enough for a decoder to stop, and for the new page to have come in. */
private const val PREVIEW_VIEW_STAYS_MS = 500L

/**
 * The video of the preview beside the channels.
 *
 * A view that goes takes its surface away, and then the screen has to wait until the player has let go of it. On a
 * change of page that wait was in the first frame of the new page. So this view can stay in the window after Compose
 * has taken it out, the way a view does that still plays a closing animation: it is not drawn any more, which hides
 * its surface, and the surface goes when the player has long stopped.
 */
private class LivePreviewView(context: Context, private val engine: LivePreviewEngine, private val place: LiveVideoPlace?) :
    SurfaceView(context), SurfaceHolder.Callback {

    init {
        overLook()
        holder.addCallback(this)
        // Between the pane and the whole screen a surface that takes the size of its view has to be made again: the pane
        // was black for a few frames, and on the way up the video lay large over the page before that was drawn. One
        // that keeps the size of the screen is only scaled, in the same frame as the page. The video fills it either way.
        // Android 8 and 9 keep what they had: it was not tried there.
        if (place != null && android.os.Build.VERSION.SDK_INT >= 29) {
            val screen = context.resources.displayMetrics
            holder.setFixedSize(screen.widthPixels, screen.heightPixels)
        }
    }

    /** The view Compose wraps this one in, and the one that holds all of those. Both take their child out. */
    private var wrapper: android.view.ViewGroup? = null
    private var host: android.view.ViewGroup? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        letGo()
        wrapper = (parent as? android.view.ViewGroup)?.also { it.startViewTransition(this) }
        host = (wrapper?.parent as? android.view.ViewGroup)?.also { it.startViewTransition(wrapper) }
    }

    /** Compose has taken the view out. */
    fun leave(playerStops: Boolean) {
        // Before Android 10 a surface may stay in sight when its view is no longer drawn.
        if (playerStops && android.os.Build.VERSION.SDK_INT >= 29) {
            hidePicture()
            postDelayed(::letGo, PREVIEW_VIEW_STAYS_MS)
        } else {
            letGo()
        }
    }

    /** Without its place in the page the picture would be on screen in its own size, until the surface goes. */
    @androidx.annotation.RequiresApi(29)
    private fun hidePicture() {
        val picture = surfaceControl?.takeIf { it.isValid } ?: return
        runCatching { android.view.SurfaceControl.Transaction().setVisibility(picture, false).apply() }
    }

    private fun letGo() {
        val from = wrapper ?: return
        wrapper = null
        from.endViewTransition(this)
        host?.endViewTransition(from)
        host = null
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        engine.setSurface(holder.surface)
        place?.surface(true)
    }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        place?.surface(false)
        engine.detachSurface(holder.surface)
    }
}

private class MpvSurfaceView(context: Context, private val player: OwnTVPlayer) :
    SurfaceView(context), SurfaceHolder.Callback {

    private var pendingFps = 0f

    init {
        overLook()
        holder.addCallback(this)
    }

    /** Ask the display to switch to a refresh rate matching the video (TVs that support it drop the
     *  3:2-pulldown judder of 24fps content on a fixed 60Hz panel). Re-applied on each fps change and
     *  on surface (re)create. No-op below Android 11, or where the panel can't switch (harmless). */
    fun applyVideoFrameRate(fps: Float) {
        pendingFps = fps
        val surface = holder.surface ?: return
        SurfaceFrameRate.apply(surface, fps, seamlessOnly = false) // a TV may do a real mode switch
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val surface = holder.surface
        if (surface != null) mpvSurface.attach(surface)
        player.attachSurface(surface)
        if (pendingFps > 0f) applyVideoFrameRate(pendingFps) // re-assert after a surface recreate
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        player.setSurfaceSize(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        mpvSurface.detach(holder.surface)
        player.detachSurface()
    }
}

/**
 * Hosts the mpv video output (a [SurfaceView]) in Compose.
 *
 * The decoder always fills the surface edge-to-edge (mpv is told, via [OwnTVPlayer.setZoomMode], to
 * never letterbox/crop/override internally), so zoom/aspect is done entirely by **sizing the view
 * itself** — see [Modifier.videoZoom] for the shared sizing math (also used by the ExoPlayer live path,
 * so Live TV and VOD zoom behave identically).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun MpvVideoSurface(
    player: OwnTVPlayer,
    modifier: Modifier = Modifier,
    // Settings › Picture › Frame rate: one switch for films and series, one for Live TV.
    autoFrameRateFilms: Boolean = true,
    autoFrameRateLive: Boolean = true,
    // Auto frame rate's two film extras (Settings › Picture › Frame rate). Ignored on live.
    afrMatchResolution: Boolean = false,
    afrHoldSecs: Int = 0,
) {
    val aspect by player.videoAspect.collectAsStateWithLifecycle()
    val videoSize by player.videoSize.collectAsStateWithLifecycle()
    val zoom by player.zoomMode.collectAsStateWithLifecycle()
    val fps by player.videoFps.collectAsStateWithLifecycle()

    // Auto frame rate, mechanism 2: window-level display-mode switch. Complements the per-surface
    // setFrameRate() hint below, which is a no-op before Android 11 (e.g. Fire OS 7 boxes). Read per
    // composition, and a new item always recomposes (its size arrives), so live vs film is current.
    val engine = androidx.compose.runtime.remember(player) { MpvPlaybackEngine(player) }
    val film = engine.takeIf { !player.isLiveContent }
    val autoFrameRate = if (film != null) autoFrameRateFilms else autoFrameRateLive
    AutoFrameRateEffect(fps, autoFrameRate, film = film, videoSize = videoSize, matchResolution = afrMatchResolution, holdSecs = afrHoldSecs)

    BoxWithConstraints(modifier.background(Color.Black).clipToBounds(), contentAlignment = Alignment.Center) {
        val viewModifier = Modifier.videoZoom(zoom, aspect, videoSize, maxWidth, maxHeight)
        // key(surfaceResetToken): when the player bumps the token, this whole AndroidView is disposed and
        // recreated — destroying the old Surface and making a FRESH one. The Realtek decoder needs a clean
        // Surface for a back-to-back 4K-class session (reusing the dirty one throws 0x80001000).
        val surfaceResetToken by player.surfaceResetToken.collectAsStateWithLifecycle()
        LayoutUntilSurface(surfaceResetToken) { player.hasAttachedSurface }
        androidx.compose.runtime.key(surfaceResetToken) {
            AndroidView(
                modifier = viewModifier,
                factory = { ctx -> MpvSurfaceView(ctx, player) },
                // The surface-level hint is part of AFR too. Previously this stayed active when the
                // setting was Off, so Android 11+ TVs could still perform the exact HDMI handshake the
                // user had disabled AFR to avoid.
                update = { it.applyVideoFrameRate(if (autoFrameRate) fps ?: 0f else 0f) },
            )
        }
        // Image-subtitle (PGS/VOBSUB/DVB) overlay for the ExoPlayer handoff. Mounted ONLY while ExoPlayer
        // owns playback — putting ANY view over the SurfaceView (even an empty one) knocks it off the
        // hardware-overlay / direct scan-out path, which stutters 4K to a ~2 fps slideshow under GPU
        // composition. During normal mpv playback this isn't composed, so the surface scans out directly.
        // And only while a subtitle track is actually on, as the live path already does with
        // `subOn`: a film on ExoPlayer with subtitles off would otherwise keep an empty view over it.
        val exoActive by player.exoActiveState.collectAsStateWithLifecycle()
        val exoSubOn by player.exoSubtitleOn.collectAsStateWithLifecycle()
        if (exoActive && exoSubOn) {
            val cues by player.exoCues.collectAsStateWithLifecycle()
            StyledSubtitleView(cues = cues, modifier = viewModifier)
        }
        // Freeze-frame: the last mpv frame, shown over the surface during the mpv→ExoPlayer swap so the
        // decoder switch doesn't flash black. Same geometry as the surface; cleared on Exo's first frame.
        val freeze by player.freezeFrame.collectAsStateWithLifecycle()
        freeze?.let { bmp ->
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = viewModifier,
                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
            )
        }
    }
}

/**
 * Hosts the [LivePreviewEngine]'s ExoPlayer video (a [SurfaceView]) for the Live preview pane AND the
 * promoted full-screen live player. Zoom/aspect is done by sizing the view itself via [Modifier.videoZoom]
 * — the same math as the mpv path, so a Live channel zooms identically whether it plays on ExoPlayer
 * (the default live engine) or mpv (a "compatibility mode" pin). The surface is handed to the engine on
 * create and released on destroy. [keepAwake] holds the screen on (TV screensaver off) while actively
 * watching full-screen/PiP.
 */
@Composable
fun ExoPreviewSurface(
    engine: LivePreviewEngine,
    modifier: Modifier = Modifier,
    keepAwake: Boolean = false,
    autoFrameRate: Boolean = false,
    /**
     * Draw through a [TextureView] instead of a [SurfaceView].
     *
     * A SurfaceView is a hole punched in the app's window that the display hardware fills directly.
     * It is the right thing for one full-screen picture — it is what keeps 4K and HDR on their
     * hardware path — but a television has only so many of those hardware video planes, and several
     * have exactly one. A second SurfaceView asking for a plane that does not exist gets no picture,
     * while its audio, which needs no plane at all, carries on. That is precisely the Multiview
     * symptom: one tile with sound and no image.
     *
     * A TextureView is an ordinary view composited by the GPU, so any number of them can draw at
     * once. It costs some GPU and gives up the hardware-overlay path, which is a fair trade for a
     * quarter-screen tile and a bad one for full screen — hence a parameter rather than a change.
     */
    useTextureView: Boolean = false,
    /** Of the shell: the view is told to it, and a pane draws its own subtitles because this lies under the page. */
    place: LiveVideoPlace? = null,
) {
    // A page that is still coming in would move and fade the picture as well, and a video surface cannot do either.
    if (!tv.own.owntv.ui.stage.rememberPageArrived()) return
    // Only the full-screen live player passes autoFrameRate = true — the in-pane preview must never
    // reconfigure the display while the user is just scrolling the channel list.
    val fps by engine.videoFps.collectAsStateWithLifecycle()
    // Media3 has its own Surface.setFrameRate path, independent of FrameRateController. Keep it off in
    // previews/mini-player and make the full-screen path obey the same AFR setting.
    val previewEnds = LocalPreviewEnds.current
    LaunchedEffect(engine, autoFrameRate) { engine.setAutoFrameRateEnabled(autoFrameRate) }
    AutoFrameRateEffect(fps, autoFrameRate)
    BoxWithConstraints(modifier.holeInPage().background(Color.Black).clipToBounds(), contentAlignment = Alignment.Center) {
        val aspect by engine.videoAspect.collectAsStateWithLifecycle()
        val videoSize by engine.videoSize.collectAsStateWithLifecycle()
        val zoom by engine.zoomMode.collectAsStateWithLifecycle()
        // Keyed on the engine's surface generation: when it releases a 4K decoder it bumps the counter,
        // which drops this SurfaceView and builds a new one. Some hardware decoders only ever accept one
        // 4K codec per Surface — see LivePreviewEngine.recreateSurface.
        val surfaceGeneration by engine.surfaceGeneration.collectAsStateWithLifecycle()
        val viewModifier = Modifier.videoZoom(zoom, aspect, videoSize, maxWidth, maxHeight)
        LayoutUntilSurface(surfaceGeneration) { engine.hasAttachedSurface }
        key(surfaceGeneration) {
            if (useTextureView) {
                AndroidView(
                    modifier = viewModifier,
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            // The Surface is ours to make and ours to release: a TextureView hands out
                            // a SurfaceTexture, not a Surface, and leaking one keeps a decoder alive.
                            var surface: Surface? = null
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                                    surface = Surface(texture).also { engine.setSurface(it) }
                                }

                                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

                                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                                    surface?.let { engine.detachSurface(it); it.release() }
                                    surface = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                            }
                        }
                    },
                    update = { it.keepScreenOn = keepAwake },
                )
            } else {
                AndroidView(
                    modifier = viewModifier,
                    factory = { ctx -> LivePreviewView(ctx, engine, place) },
                    onRelease = { it.leave(playerStops = previewEnds()) },
                    update = { it.keepScreenOn = keepAwake },
                )
            }
        }
        LiveSubtitles(engine, viewModifier)
    }
}

/**
 * Media3's [androidx.media3.ui.SubtitleView] with the user's subtitle appearance applied —
 * shared by Live TV (the default live engine) and the VOD image-subtitle handoff, so a subtitle
 * looks the same on both.
 *
 * Every option is independent, and each one that's left on "Default" (or the whole thing while the
 * master toggle is off) leaves this the plain, unstyled view it has always been. In particular
 * `applyEmbeddedStyles` is only switched off once a color or a background transparency is actually
 * chosen: that discards broadcaster CEA-608/teletext styling, which is the only way an override can
 * take effect — and exactly what is wanted, since the opaque black box comes from the broadcaster.
 * Whichever of the two is still on "Default" falls back to [androidx.media3.ui.CaptionStyleCompat]'s
 * own value rather than to the (now discarded) embedded one.
 *
 * **Position** re-anchors each cue. `bottomPaddingFraction` can't do it: it only moves cues without
 * an explicit `line`, which is precisely what embedded live captions *do* carry. Bitmap cues
 * (PGS/VOBSUB/DVB) are passed through untouched — they're pre-rendered images whose placement is
 * part of the picture.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun StyledSubtitleView(cues: List<androidx.media3.common.text.Cue>, modifier: Modifier = Modifier) {
    val settings = org.koin.compose.koinInject<SettingsRepository>()
    val styleOn by settings.subtitleStyleEnabled.collectAsStateWithLifecycle(initialValue = false)
    // Media3 cues, so this is the ExoPlayer size — both the live ExoPlayer path and the VOD
    // image-subtitle handoff render through here.
    val scale by settings.subtitleScaleExo.collectAsStateWithLifecycle(initialValue = SubtitleStyle.SCALE_DEFAULT)
    val font by settings.subtitleFont.collectAsStateWithLifecycle(initialValue = null)
    val colorHex by settings.subtitleColor.collectAsStateWithLifecycle(initialValue = SubtitleStyle.COLOR_DEFAULT)
    val position by settings.subtitlePosition.collectAsStateWithLifecycle(initialValue = SubtitleStyle.Position.DEFAULT)
    val bgOpacity by settings.subtitleBgOpacity.collectAsStateWithLifecycle(initialValue = SubtitleStyle.OPACITY_DEFAULT)

    val customColor = styleOn && SubtitleStyle.hasColor(colorHex)
    val customBackground = styleOn && SubtitleStyle.hasOpacity(bgOpacity)
    val customFont = styleOn && font != null
    val customPosition = if (styleOn) position else SubtitleStyle.Position.DEFAULT
    val textScale = if (styleOn) scale else SubtitleStyle.SCALE_DEFAULT

    AndroidView(
        modifier = modifier,
        factory = { ctx -> androidx.media3.ui.SubtitleView(ctx) },
        update = { view ->
            val stock = androidx.media3.ui.CaptionStyleCompat.DEFAULT
            if (customColor || customBackground || customFont) {
                view.setApplyEmbeddedStyles(false)
                view.setStyle(
                    androidx.media3.ui.CaptionStyleCompat(
                        if (customColor) SubtitleStyle.colorArgb(colorHex) else stock.foregroundColor,
                        if (customBackground) SubtitleStyle.backgroundArgb(bgOpacity) else stock.backgroundColor,
                        android.graphics.Color.TRANSPARENT,
                        androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                        android.graphics.Color.BLACK,
                        if (customFont) font?.asAndroidTypeface(view.context) else null,
                    ),
                )
            } else {
                view.setApplyEmbeddedStyles(true)
                view.setStyle(stock)
            }
            view.setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * textScale)
            view.setCues(
                if (customPosition == SubtitleStyle.Position.DEFAULT) cues else cues.map { anchor(it, customPosition) },
            )
        },
    )
}

/** Re-anchor a text cue to one of the six fixed screen positions; bitmap cues pass through as-is. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun anchor(cue: androidx.media3.common.text.Cue, position: SubtitleStyle.Position): androidx.media3.common.text.Cue {
    if (cue.bitmap != null) return cue
    return cue.buildUpon()
        .setLine(SubtitleStyle.lineFraction(position), androidx.media3.common.text.Cue.LINE_TYPE_FRACTION)
        .setLineAnchor(
            if (position.isTop) androidx.media3.common.text.Cue.ANCHOR_TYPE_START
            else androidx.media3.common.text.Cue.ANCHOR_TYPE_END,
        )
        .setPosition(SubtitleStyle.positionFraction(position))
        .setPositionAnchor(
            when {
                position.isLeft -> androidx.media3.common.text.Cue.ANCHOR_TYPE_START
                position.isRight -> androidx.media3.common.text.Cue.ANCHOR_TYPE_END
                else -> androidx.media3.common.text.Cue.ANCHOR_TYPE_MIDDLE
            },
        )
        // Let the box wrap its text: a cue carrying an explicit width would otherwise still span the
        // screen, and left/right would look identical to center.
        .setSize(androidx.media3.common.text.Cue.DIMEN_UNSET)
        .setTextAlignment(
            when {
                position.isLeft -> android.text.Layout.Alignment.ALIGN_NORMAL
                position.isRight -> android.text.Layout.Alignment.ALIGN_OPPOSITE
                else -> android.text.Layout.Alignment.ALIGN_CENTER
            },
        )
        .build()
}
