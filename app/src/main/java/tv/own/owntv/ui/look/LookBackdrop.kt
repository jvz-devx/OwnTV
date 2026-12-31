package tv.own.owntv.ui.look

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import org.koin.compose.koinInject
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.theme.LocalAnimationLevel
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.OwnTVTheme
import tv.own.owntv.ui.theme.StageColors

/**
 * The page behind a screen, in the look the user chose. It takes the place of stageBackground: the picture and the
 * page color never lie over each other, and with [LookPattern.NONE] it is that one flat color and nothing else.
 *
 * It goes on something as wide as the screen that ends at the bottom of it: the screen itself, or the control panel of
 * the player, which shows the bottom of its picture. Until the picture is made, or when it cannot be, there is the
 * flat page. A picture that comes later than the page fades in once, unless animations are off.
 *
 * When the picture may move (see LookMotion.kt), or while it changes into this one, this draws nothing: the surface under
 * the window shows through. In a popup and in the panel of the player it is always the still picture. While the page
 * lies over the light of the introduction (see [LookLightPanels]) that is behind it and this draws nothing either.
 */
@Composable
fun Modifier.lookBackdrop(
    screen: LookScreen,
    choice: LookChoice = LocalLook.current,
    page: LookPage = LookPage(screen),
): Modifier {
    // The control panel of the player has its own picture, over the video.
    if (screen != LookScreen.PLAYER && lookIsBehind()) return this
    val palette = LocalStagePalette.current
    val still = lookStillOf(screen, choice) ?: return background(palette.page)
    val pictures = koinInject<LookPictures>()
    val (request, spot, ground, fit) = still
    val menu = fit.menu
    val look = koinInject<LookMotion>()
    // Live looks stay on the still picture when movement is off, device memory is tight, or this GPU measured STILL.
    val maySurface = screen.canGlide && LocalLookOnSurface.current &&
        (look.mayOpenSurface(choice) || choice.moves && look.isClosingSurface(choice.pattern))
    val claim = if (maySurface) lookClaim(request, fit, stays = true, page) else null
    val first = remember(request) { pictures.ready(request) }
    val shown = remember { ShownLook(first?.let { ShownPicture(it, spot, ground) }) }
    val fadeMs by rememberUpdatedState(LocalAnimationLevel.current.scale(LOOK_FADE_MS))
    LaunchedEffect(request, spot, claim) {
        val motion = claim?.motion
        // Making it is a lot of work, and while the picture changes on the surface nobody sees it.
        if (first == null) motion?.glides?.awaitChanged(claim)
        pictures.use(request, first) { image ->
            shown.show(image?.let { ShownPicture(it, spot, ground) }, fadeMs)
            // From here on the moving picture may take over: it starts as exactly this one.
            claim?.isReady = image != null
            if (image == null) motion?.missing(claim)
        }
    }
    // The last screen may have had a panel over its picture. Then that stays until the picture has changed.
    val left = remember(request, spot) { look.panelNow() }
    val panel = LastPanel(spot, palette.panel.copy(alpha = left), fit)
    val tint = stillTint(request.choice, request.tokens)
    return drawBehind {
        val open = claim?.open ?: 0f
        if (open > 0f) {
            // The surface behind the window shows here: nothing is drawn over it.
            val surface = lookSurface(size.width, size.height)
            mirrored { ground(ground, listOf(surface)) }
            if (open < 1f) {
                // Fade the entire still composition (including page fill around partial stills like Glow/Ribbed).
                clipRect(
                    left = surface.left.toFloat(),
                    top = surface.top.toFloat(),
                    right = surface.right.toFloat(),
                    bottom = surface.bottom.toFloat(),
                ) {
                    mirrored { page(shown.now, ground, panel, menu, alpha = 1f - open, tint()) }
                }
            }
            return@drawBehind
        }
        val now = shown.now
        val fade = shown.fade
        mirrored {
            page(if (fade >= 1f) now else shown.before, ground, panel, menu, tint = tint())
            // Where the new picture leaves the page free, the old one goes as well.
            if (fade < 1f) page(now, ground, panel, menu, alpha = fade, tint())
        }
    }
}

/** The still picture of [choice] on [screen], and everything around it. Null when there is only the flat page. */
@Composable
internal fun lookStillOf(screen: LookScreen, choice: LookChoice): LookStill? {
    val palette = LocalStagePalette.current
    val spot = choice.pattern.spotOn(screen) ?: return null
    val density = LocalDensity.current
    val menu = with(density) { StageFrame.Nav.toPx() }
    val side = with(density) { (StageFrame.Nav + StageFrame.Column).toPx() }
    val accent = OwnTVTheme.colors.primary
    val screenWidth = LocalWindowInfo.current.containerSize.width.takeIf { it > 0 } ?: DESIGN_WIDTH
    val inColumn = spot.picture.column > 0f
    // Where the picture ends and the column goes on: the column draws no panel of its own then.
    val columnColor = if (inColumn) lerp(palette.page, palette.panel, spot.picture.column) else null
    val request = remember(spot, choice, palette, accent, menu, side, screenWidth) {
        LookRequest(
            picture = spot.picture,
            // The colors are the same whether it moves or not.
            choice = choice.copy(movement = LookMovement.MOVING),
            // The accent only counts when it is used: another one must not make the same picture again.
            tokens = LookTokens(palette, if (choice.hue == null) accent else Color.Black),
            columnFrom = if (inColumn) (menu * DESIGN_WIDTH / screenWidth).roundToInt() else 0,
            columnTo = if (inColumn) (side * DESIGN_WIDTH / screenWidth).roundToInt() else 0,
            lower = spot.lower,
            menu = (menu * DESIGN_WIDTH / screenWidth).roundToInt(),
        )
    }
    val ground = LookGround(palette.page, columnColor, request.columnFrom, request.columnTo)
    return LookStill(request, spot, ground, LookFit(spot, menu, (menu * DESIGN_WIDTH / screenWidth).roundToInt(), (side * DESIGN_WIDTH / screenWidth).roundToInt()))
}

internal data class LookStill(val request: LookRequest, val spot: LookSpot, val ground: LookGround, val fit: LookFit)

internal class ShownPicture(val image: LookImage, val spot: LookSpot, val ground: LookGround) {
    fun isSame(other: ShownPicture?) = other != null && image === other.image && spot === other.spot
}

/** What is on screen, and what it was during the one short fade. */
internal class ShownLook(first: ShownPicture?) {
    var now by mutableStateOf(first)
        private set
    var before by mutableStateOf<ShownPicture?>(null)
        private set
    var fade by mutableFloatStateOf(1f)
        private set

    suspend fun show(next: ShownPicture?, ms: Int) {
        if (next == null && now == null || next?.isSame(now) == true) return
        if (ms <= 0) {
            now = next
            return
        }
        try {
            fade = 0f
            before = now
            now = next
            animate(0f, 1f, animationSpec = tween(ms)) { value, _ -> fade = value }
        } finally {
            fade = 1f
            before = null
        }
    }
}

/** The page without a picture. In some looks the column beside the menu is in it; places are 1920ths of the screen. */
internal class LookGround(val page: Color, val column: Color?, val columnFrom: Int, val columnTo: Int)

/** What the screen before the one with [next] had over the column of its picture. */
internal class LastPanel(val next: LookSpot, val color: Color, val fit: LookFit)

/** In a right-to-left language the menu is at the other side, and the picture goes with it. */
internal inline fun DrawScope.mirrored(draw: DrawScope.() -> Unit) {
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f) { draw() } else draw()
}

/** A whole page: the picture, and the ground only where that is not, so no pixel is painted twice. */
internal fun DrawScope.page(shown: ShownPicture?, ground: LookGround, panel: LastPanel?, menu: Float, alpha: Float = 1f, tint: StillTint? = null) {
    ground(shown?.ground ?: ground, shown?.placesOn(size, menu).orEmpty(), alpha, tint)
    if (shown == null) return
    picture(shown, menu, alpha, tint)
    if (panel == null || panel.color.alpha == 0f || shown.spot === panel.next) return
    val toScreen = size.width / DESIGN_WIDTH
    drawRect(panel.color, Offset(panel.fit.columnFrom * toScreen, 0f), Size((panel.fit.columnTo - panel.fit.columnFrom) * toScreen, size.height), alpha = alpha)
}

/** Where the pieces of the picture lie. The bottom of the screen is the bottom of what this is drawn on, also for a lower panel. */
private fun ShownPicture.placesOn(size: Size, menu: Float): List<IntRect> = spot.picture.pieces.map { picture ->
    val toScreen = size.width / DESIGN_WIDTH
    val left = picture.left * toScreen
    val top = size.height - (DESIGN_HEIGHT - picture.top - spot.lower) * toScreen
    val width = if (picture.fillsMenu) menu else picture.width * toScreen
    IntRect(IntOffset(left.roundToInt(), top.roundToInt()), IntSize(width.roundToInt(), (picture.height * toScreen).roundToInt()))
}

private fun DrawScope.picture(shown: ShownPicture, menu: Float, alpha: Float, tint: StillTint?) {
    // The panel of the player shows only the bottom of a picture that is higher: over it is the video.
    clipRect {
        shown.image.pieces.zip(shown.placesOn(size, menu)) { image, place ->
            val exact = image.width == place.width && image.height == place.height
            drawImage(
                image, IntOffset.Zero, IntSize(image.width, image.height), place.topLeft, place.size, alpha = alpha, colorFilter = tint?.filter,
                filterQuality = if (exact) FilterQuality.None else FilterQuality.Low,
            )
        }
    }
}

/** Everything around [holes]: the page, and the column in its own color where it is part of the picture. */
private fun DrawScope.ground(ground: LookGround, holes: List<IntRect>, alpha: Float = 1f, tint: StillTint? = null) {
    val toScreen = size.width / DESIGN_WIDTH
    val from = (ground.columnFrom * toScreen).roundToInt().toFloat()
    val to = (ground.columnTo * toScreen).roundToInt().toFloat()
    // The picture has the column in it as well, and there it turns along.
    val columnColor = ground.column?.let { tint?.on(it) ?: it }

    fun fill(color: Color, left: Float, top: Float, right: Float, bottom: Float) {
        if (right > left && bottom > top) drawRect(color, Offset(left, top), Size(right - left, bottom - top), alpha = alpha)
    }

    fun band(left: Float, top: Float, right: Float, bottom: Float) {
        if (columnColor == null) return fill(ground.page, left, top, right, bottom)
        fill(ground.page, left, top, minOf(right, from), bottom)
        fill(columnColor, maxOf(left, from), top, minOf(right, to), bottom)
        fill(ground.page, maxOf(left, to), top, right, bottom)
    }

    // The first hole leaves up to four parts, and the others are cut out of those.
    fun around(next: Int, left: Float, top: Float, right: Float, bottom: Float) {
        if (right <= left || bottom <= top) return
        val hole = holes.getOrNull(next) ?: return band(left, top, right, bottom)
        val from = hole.top.toFloat().coerceIn(top, bottom)
        val to = hole.bottom.toFloat().coerceIn(from, bottom)
        around(next + 1, left, top, right, from)
        around(next + 1, left, from, hole.left.toFloat().coerceIn(left, right), to)
        around(next + 1, hole.right.toFloat().coerceIn(left, right), from, right, to)
        around(next + 1, left, to, right, bottom)
    }
    around(0, 0f, 0f, size.width, size.height)
}

/** Where a picture lies on the screen, with the menu [menu] pixels wide as it is now; the column in 1920ths. */
internal data class LookFit(val spot: LookSpot, val menu: Float, val columnFrom: Int, val columnTo: Int)

/** Where the surface lies on something of this size that ends at the bottom of the screen: over all of it. */
internal fun lookSurface(width: Float, height: Float): IntRect =
    IntRect(0, (height - DESIGN_HEIGHT * width / DESIGN_WIDTH).roundToInt(), width.roundToInt(), height.roundToInt())

/** True when a live background surface may open for the current look on this device. */
@Composable
private fun lookCanMove(): Boolean {
    val choice = LocalLook.current
    return choice.moves && LocalLookOnSurface.current && koinInject<LookMotion>().mayOpenSurface(choice)
}

/** Tells the picture behind the page how much of the panel color lies over its column, so that it can go on from that. */
@Composable
internal fun LookPanelOnScreen(share: () -> Float) {
    if (LocalLook.current.pattern == LookPattern.NONE || !LocalLookOnSurface.current) return
    val motion = koinInject<LookMotion>()
    DisposableEffect(motion) {
        motion.panels += share
        onDispose { motion.panels -= share }
    }
}

/**
 * The fill of a column that is not in the picture. It is a layer of its own: while it comes up after a change of the
 * picture, nothing else is drawn again.
 */
@Composable
internal fun BoxScope.LookColumnFill() {
    val motion = koinInject<LookMotion>()
    val panel = remember { LookPanel() }
    LookPanelOnScreen { panel.share }
    DisposableEffect(motion, panel) {
        // This runs before the column is drawn for the first time.
        if (Snapshot.withoutReadObservation { motion.glides.isChanging }) panel.begin()
        onDispose { }
    }
    LaunchedEffect(panel) {
        var last = 0L
        while (panel.share < 1f) withFrameMillis {
            if (last != 0L) panel.step((it - last).toFloat())
            last = it
        }
    }
    Box(
        Modifier.matchParentSize().graphicsLayer {
            alpha = panel.share
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.background(StageColors.Panel),
    )
}

/**
 * The other way around: the panel color of the column before this one, over a column that is in the picture. The surface
 * goes on with that color by itself, but only from its next picture on, and until then there was no column at all.
 */
@Composable
internal fun BoxScope.LookColumnLeaves() {
    if (!lookCanMove()) return
    val motion = koinInject<LookMotion>()
    // While this is composed for the first time the column before it is still there. Without the surface the still
    // picture takes care of this: see LastPanel.
    val from = remember { Snapshot.withoutReadObservation { if (motion.claim?.open == 1f) motion.panelNow() else 0f } }
    if (from == 0f) return
    var share by remember { mutableFloatStateOf(from) }
    LaunchedEffect(motion) { animate(from, 0f, animationSpec = tween(LookPanel.LENGTH_MS.toInt())) { value, _ -> share = value } }
    Box(
        Modifier.matchParentSize().graphicsLayer {
            alpha = share
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.background(StageColors.Panel),
    )
}

/** True while an open live surface draws the side column panel itself (so Compose yields its opaque fill). */
@Composable
internal fun lookDrawsColumn(): Boolean = lookCanMove() && koinInject<LookMotion>().drawsColumn

/** Tells the live background whether the current screen displays a side column beside the menu. */
@Composable
internal fun LookReportColumn(present: Boolean) {
    if (!present || !lookCanMove()) return
    val motion = koinInject<LookMotion>()
    DisposableEffect(motion) {
        motion.columnChanged(true)
        onDispose { motion.columnChanged(false) }
    }
}

@Composable
private fun lookClaim(request: LookRequest, fit: LookFit, stays: Boolean, page: LookPage): LookClaim {
    val motion = koinInject<LookMotion>()
    return remember(motion, request, fit, stays, page) { LookClaim(request, fit, stays, motion, page) }
}

private const val DESIGN_WIDTH = 1920
private const val DESIGN_HEIGHT = 1080
internal const val LOOK_FADE_MS = 220
