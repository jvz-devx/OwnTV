package tv.own.owntv.ui.look

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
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

/**
 * The page behind a screen, in the look the user chose. It takes the place of stageBackground: the picture and the
 * page color never lie over each other, and with [LookPattern.NONE] it is that one flat color and nothing else.
 *
 * It goes on something as wide as the screen that ends at the bottom of it: the screen itself, or the control panel of
 * the player, which shows the bottom of its picture. Until the picture is made, or when it cannot be, there is the
 * flat page. A picture that comes later than the page fades in once, unless animations are off.
 *
 * When the picture may move (see LookMotion.kt) this draws nothing where the moving one shows through. In a popup and in
 * the panel of the player it is always the still picture.
 */
@Composable
fun Modifier.lookBackdrop(screen: LookScreen, choice: LookChoice = LocalLook.current): Modifier {
    val palette = LocalStagePalette.current
    val spot = choice.pattern.spotOn(screen) ?: return background(palette.page)

    val pictures = koinInject<LookPictures>()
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
        )
    }
    val claim = if (screen.canMove && LocalLookOnSurface.current) lookClaim(choice, request, LookFit(spot, menu)) else null
    val first = remember(request) { pictures.ready(request) }
    val shown = remember {
        // Nothing fades when the picture is there at once.
        if (first != null) claim?.before = null
        ShownLook(first?.let { ShownPicture(it, spot) })
    }
    val fadeMs by rememberUpdatedState(LocalAnimationLevel.current.scale(LOOK_FADE_MS))
    LaunchedEffect(request, spot, claim) {
        pictures.use(request, first) { image ->
            shown.show(image?.let { ShownPicture(it, spot) }, fadeMs)
            claim?.before = null
            // From here on the moving picture may take over: it starts as exactly this one.
            claim?.isReady = image != null
        }
    }
    val ground = LookGround(palette.page, columnColor, request.columnFrom, request.columnTo)
    return drawBehind {
        val open = claim?.open ?: 0f
        val scene = claim?.scene
        if (open > 0f && scene != null) {
            // The surface behind the window shows here: nothing is drawn over it but the rest of the page.
            mirrored { ground(ground, claim.fit.boxOf(scene, size.width, size.height)) }
            if (open < 1f) shown.now?.let { mirrored { picture(it, menu, alpha = 1f - open) } }
            return@drawBehind
        }
        val now = shown.now
        val fade = shown.fade
        val before = claim?.before
        if (before != null) {
            // The last screen left its picture somewhere in its movement. From there to the new one, without a jump.
            mirrored {
                ground(ground, before.claim.fit.boxOf(before.scene, size.width, size.height))
                if (shown.isFading) page(now, ground, menu, alpha = fade)
            }
            return@drawBehind
        }
        mirrored {
            page(if (fade >= 1f) now else shown.before, ground, menu)
            // Where the new picture leaves the page free, the old one goes as well.
            if (fade < 1f) page(now, ground, menu, alpha = fade)
        }
    }
}

private class ShownPicture(val image: ImageBitmap, val spot: LookSpot) {
    fun isSame(other: ShownPicture?) = other != null && image === other.image && spot === other.spot
}

/** What is on screen, and what it was during the one short fade. */
private class ShownLook(first: ShownPicture?) {
    var now by mutableStateOf(first)
        private set
    var before by mutableStateOf<ShownPicture?>(null)
        private set
    var fade by mutableFloatStateOf(1f)
        private set
    var isFading by mutableStateOf(false)
        private set

    suspend fun show(next: ShownPicture?, ms: Int) {
        if (next == null && now == null || next?.isSame(now) == true) return
        if (ms <= 0) {
            now = next
            return
        }
        try {
            fade = 0f
            isFading = true
            before = now
            now = next
            animate(0f, 1f, animationSpec = tween(ms)) { value, _ -> fade = value }
        } finally {
            fade = 1f
            isFading = false
            before = null
        }
    }
}

/** The page without a picture. In some looks the column beside the menu is in it; places are 1920ths of the screen. */
private class LookGround(val page: Color, val column: Color?, val columnFrom: Int, val columnTo: Int)

/** In a right-to-left language the menu is at the other side, and the picture goes with it. */
private inline fun DrawScope.mirrored(draw: DrawScope.() -> Unit) {
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f) { draw() } else draw()
}

/** A whole page: the picture, and the ground only where that is not, so no pixel is painted twice. */
private fun DrawScope.page(shown: ShownPicture?, ground: LookGround, menu: Float, alpha: Float = 1f) {
    ground(ground, shown?.placeOn(size, menu) ?: IntRect.Zero, alpha)
    if (shown != null) picture(shown, menu, alpha)
}

/** Where the picture lies. The bottom of the screen is the bottom of what this is drawn on, also for a lower panel. */
private fun ShownPicture.placeOn(size: Size, menu: Float): IntRect {
    val picture = spot.picture
    val toScreen = size.width / DESIGN_WIDTH
    val left = picture.left * toScreen
    val top = size.height - (DESIGN_HEIGHT - spot.top) * toScreen
    val width = if (spot.area == LookArea.MENU) menu else picture.width * toScreen
    return IntRect(IntOffset(left.roundToInt(), top.roundToInt()), IntSize(width.roundToInt(), (picture.height * toScreen).roundToInt()))
}

private fun DrawScope.picture(shown: ShownPicture, menu: Float, alpha: Float) {
    val image = shown.image
    val place = shown.placeOn(size, menu)
    val exact = image.width == place.width && image.height == place.height
    drawImage(
        image, IntOffset.Zero, IntSize(image.width, image.height), place.topLeft, place.size, alpha = alpha,
        filterQuality = if (exact) FilterQuality.None else FilterQuality.Low,
    )
}

/** Everything around [hole]: the page, and the column in its own color where it is part of the picture. */
private fun DrawScope.ground(ground: LookGround, hole: IntRect, alpha: Float = 1f) {
    val toScreen = size.width / DESIGN_WIDTH
    val from = (ground.columnFrom * toScreen).roundToInt().toFloat()
    val to = (ground.columnTo * toScreen).roundToInt().toFloat()

    fun fill(color: Color, left: Float, top: Float, right: Float, bottom: Float) {
        if (right > left && bottom > top) drawRect(color, Offset(left, top), Size(right - left, bottom - top), alpha = alpha)
    }

    fun band(left: Float, top: Float, right: Float, bottom: Float) {
        if (ground.column == null) return fill(ground.page, left, top, right, bottom)
        fill(ground.page, left, top, minOf(right, from), bottom)
        fill(ground.column, maxOf(left, from), top, minOf(right, to), bottom)
        fill(ground.page, maxOf(left, to), top, right, bottom)
    }

    if (hole.isEmpty) return band(0f, 0f, size.width, size.height)
    val top = hole.top.toFloat().coerceIn(0f, size.height)
    val bottom = hole.bottom.toFloat().coerceIn(top, size.height)
    band(0f, 0f, size.width, top)
    band(0f, top, hole.left.toFloat(), bottom)
    band(hole.right.toFloat(), top, size.width, bottom)
    band(0f, bottom, size.width, size.height)
}

/** Where a picture lies on the screen, with the menu [menu] pixels wide as it is now. */
internal data class LookFit(val spot: LookSpot, val menu: Float) {

    /** The place of the moving part, on something [width] wide that ends at the bottom of the screen. */
    fun boxOf(scene: LookScene, width: Float, height: Float): IntRect {
        val picture = spot.picture
        val toScreen = width / DESIGN_WIDTH
        val across = if (spot.area == LookArea.MENU) menu / picture.width else toScreen
        val top = height - (DESIGN_HEIGHT - spot.top - scene.top) * toScreen
        val left = picture.left * toScreen + scene.left * across
        return IntRect(
            left.roundToInt(), top.roundToInt(),
            (left + scene.width * across).roundToInt(), (top + scene.height * toScreen).roundToInt(),
        )
    }
}

/** Null when the picture stands still. When that was only just chosen, the moving one first fades out. */
@Composable
private fun lookClaim(choice: LookChoice, request: LookRequest, fit: LookFit): LookClaim? {
    val motion = koinInject<LookMotion>()
    if (!choice.moves && motion.show == null) return null
    return remember(motion, request, fit) { LookClaim(request, fit, motion) }
}

private const val DESIGN_WIDTH = 1920
private const val DESIGN_HEIGHT = 1080
internal const val LOOK_FADE_MS = 220
