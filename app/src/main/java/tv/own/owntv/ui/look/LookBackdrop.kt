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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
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
    val moves = choice.moves && screen != LookScreen.PLAYER && LocalLookOnSurface.current
    val claim = if (moves) lookClaim(request, LookFit(spot, menu, side, screenWidth)) else null
    val first = remember(request) { pictures.ready(request) }
    val shown = remember { ShownLook(first?.let { ShownPicture(it, spot) }) }
    val fadeMs by rememberUpdatedState(LocalAnimationLevel.current.scale(LOOK_FADE_MS))
    LaunchedEffect(request, spot, claim) {
        pictures.use(request, first) { image ->
            shown.show(image?.let { ShownPicture(it, spot) }, fadeMs)
            // From here on the moving picture may take over: it starts as exactly this one.
            claim?.isReady = image != null
        }
    }
    val page = palette.page
    return drawBehind {
        val open = claim?.open ?: 0f
        val scene = claim?.scene
        if (open > 0f && scene != null) {
            // The surface behind the window shows here: nothing is drawn over it but the rest of the page.
            drawAround(scene, claim.fit, page)
            if (open < 1f) shown.now?.let { drawPicture(it, page, menu, side, alpha = 1f - open, onlyPicture = true) }
            return@drawBehind
        }
        val now = shown.now
        val fade = shown.fade
        if (fade >= 1f) {
            if (now == null) drawRect(page) else drawPicture(now, page, menu, side)
        } else {
            val before = shown.before
            if (before == null) drawRect(page) else drawPicture(before, page, menu, side)
            // Where the new picture leaves the page free, the old one goes as well.
            if (now == null) drawRect(page, alpha = fade)
            else drawPicture(now, page, menu, side, alpha = fade)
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

private fun DrawScope.drawPicture(
    shown: ShownPicture, page: Color, menu: Float, side: Float, alpha: Float = 1f, onlyPicture: Boolean = false,
) {
    val (image, spot) = shown.image to shown.spot
    val picture = spot.picture
    val toScreen = size.width / DESIGN_WIDTH
    val left = picture.left * toScreen
    // The bottom of the screen is the bottom of what this is drawn on, also for a panel that is not as high.
    val top = size.height - (DESIGN_HEIGHT - picture.top) * toScreen
    val width = if (spot.area == LookArea.MENU) menu else picture.width * toScreen
    val height = picture.height * toScreen
    val drawnWidth = if (spot.area == LookArea.SIDE) side.coerceAtMost(width) else width
    val source = IntSize((image.width * (drawnWidth / width)).roundToInt().coerceIn(1, image.width), image.height)
    val place = IntOffset(left.roundToInt(), top.roundToInt())
    val target = IntSize(drawnWidth.roundToInt(), height.roundToInt())
    val exact = source.width == target.width && source.height == target.height

    fun DrawScope.draw() {
        // The page only where the picture is not: no pixel is painted twice.
        if (place.y > 0 && !onlyPicture) drawRect(page, size = Size(size.width, place.y.toFloat()), alpha = alpha)
        val end = (place.x + target.width).toFloat()
        if (end < size.width && !onlyPicture) drawRect(page, Offset(end, 0f), Size(size.width - end, size.height), alpha = alpha)
        drawImage(
            image, IntOffset.Zero, source, place, target, alpha = alpha,
            filterQuality = if (exact) FilterQuality.None else FilterQuality.Low,
        )
    }
    // In a right-to-left language the menu is at the other side, and the picture goes with it.
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f) { draw() } else draw()
}

/** The page where the moving picture is not: around the part that has something in it. */
private fun DrawScope.drawAround(scene: LookScene, fit: LookFit, page: Color) {
    val box = fit.boxOf(scene, size.width, size.height)
    val (left, right) = box.left.toFloat() to box.right.toFloat()
    val (top, bottom) = box.top.coerceAtLeast(0).toFloat() to box.bottom.toFloat()

    fun DrawScope.fill(color: Color, from: Float, to: Float) {
        if (top > 0f) drawRect(color, Offset(from, 0f), Size(to - from, top))
        if (bottom < size.height) drawRect(color, Offset(from, bottom), Size(to - from, size.height - bottom))
    }

    fun DrawScope.draw() {
        fill(page, 0f, size.width)
        if (left > 0f) drawRect(page, Offset(0f, top), Size(left, bottom - top))
        if (right < size.width) drawRect(page, Offset(right, top), Size(size.width - right, bottom - top))
        if (scene.hasColumn) {
            val toScreen = size.width / DESIGN_WIDTH
            fill(Color(scene.columnPage), scene.columnFrom * toScreen, scene.columnTo * toScreen)
        }
    }
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f) { draw() } else draw()
}

/** Where a picture lies on a screen [screenWidth] pixels wide, with the menu and the column at their size of now. */
internal data class LookFit(val spot: LookSpot, val menu: Float, val side: Float, val screenWidth: Int) {

    /** How much of the width of the picture is on the screen, in its own pixels. */
    val visibleWidth: Int
        get() = if (spot.area != LookArea.SIDE) spot.picture.width
        else ceil(side * DESIGN_WIDTH / screenWidth).toInt().coerceIn(1, spot.picture.width)

    /** The place of the moving part, on something [width] wide that ends at the bottom of the screen. */
    fun boxOf(scene: LookScene, width: Float, height: Float): IntRect {
        val picture = spot.picture
        val toScreen = width / DESIGN_WIDTH
        val across = if (spot.area == LookArea.MENU) menu / picture.width else toScreen
        val top = height - (DESIGN_HEIGHT - picture.top - scene.top) * toScreen
        val left = picture.left * toScreen + scene.left * across
        return IntRect(
            left.roundToInt(), top.roundToInt(),
            (left + scene.width * across).roundToInt(), (top + scene.height * toScreen).roundToInt(),
        )
    }
}

@Composable
private fun lookClaim(request: LookRequest, fit: LookFit): LookClaim {
    val motion = koinInject<LookMotion>()
    return remember(motion, request, fit) { LookClaim(request, fit, motion) }
}

private const val DESIGN_WIDTH = 1920
private const val DESIGN_HEIGHT = 1080
internal const val LOOK_FADE_MS = 220
