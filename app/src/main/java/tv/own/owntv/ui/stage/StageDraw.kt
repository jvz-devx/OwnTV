package tv.own.owntv.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.remember
import tv.own.owntv.ui.theme.GlassPositionElement
import tv.own.owntv.ui.theme.GlassPositionState
import tv.own.owntv.ui.theme.LocalBackground
import tv.own.owntv.ui.theme.LocalBlurredBackdrop
import tv.own.owntv.ui.theme.LocalGlass
import tv.own.owntv.ui.theme.drawBackdropSlice
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.gradientWash
import tv.own.owntv.ui.theme.mpx

/*
 * What the Stage design draws by hand: rings, the page background, the panels and, for a few marks over
 * video, a `box-shadow`.
 */

private fun roundRect(bounds: Rect, inflate: Float, radius: Float, dy: Float = 0f) = RoundRect(
    left = bounds.left - inflate, top = bounds.top - inflate + dy,
    right = bounds.right + inflate, bottom = bounds.bottom + inflate + dy,
    cornerRadius = CornerRadius((radius + inflate).coerceAtLeast(0f)),
)

private fun roundRectPath(rect: RoundRect) = Path().apply { addRoundRect(rect) }

/**
 * CSS `box-shadow: 0 <dy> <blur> <spread> <color>` outside this element's rounded box. Like the browser,
 * nothing is drawn under the element itself, so a translucent fill never shows the glow through it.
 *
 * A browser blurs with sigma = blur / 2; Android's shadow layer takes a radius that Skia turns into
 * sigma = 0.57735 × radius + 0.5, hence the conversion. Hardware shadow layers need API 28, which every
 * TV this app supports has. [bounds] is the box, when it is not the element itself.
 */
fun DrawScope.drawBoxShadow(
    color: Color,
    blur: Float,
    radius: Float,
    dy: Float = 0f,
    spread: Float = 0f,
    bounds: Rect = size.toRect(),
) {
    if (color.alpha <= 0f) return
    val shadowRadius = ((blur / 2f - 0.5f) / 0.57735f).coerceAtLeast(0.1f)
    val box = roundRect(bounds, spread, radius, dy)
    clipPath(roundRectPath(roundRect(bounds, 0f, radius)), ClipOp.Difference) {
        drawIntoCanvas { canvas ->
            // The box itself must not show where spread or dy moves it past the element, so it is
            // painted at alpha 1/255. A non-opaque shadow colour keeps its own alpha (Paint docs),
            // and every Stage glow is non-opaque; a fully transparent paint could be skipped outright.
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color.copy(alpha = 1f / 255f).toArgb()
                setShadowLayer(shadowRadius, 0f, 0f, color.toArgb())
            }
            canvas.nativeCanvas.drawRoundRect(
                box.left, box.top, box.right, box.bottom, box.topLeftCornerRadius.x, box.topLeftCornerRadius.y, paint,
            )
        }
    }
}

/** CSS `box-shadow: 0 0 0 <width> <color>`: a solid ring just outside the element, starting at [inset] out. */
fun DrawScope.drawOuterRing(color: Color, width: Float, radius: Float, inset: Float = 0f) {
    val half = width / 2f
    val r = roundRect(size.toRect(), inset + half, radius)
    drawRoundRect(
        color = color,
        topLeft = Offset(r.left, r.top),
        size = Size(r.width, r.height),
        cornerRadius = r.topLeftCornerRadius,
        style = Stroke(width),
    )
}

/** CSS `box-shadow: inset 0 0 0 <width> <color>`: a ring inside the element's edge. */
fun DrawScope.drawInnerRing(color: Color, width: Float, radius: Float) {
    val half = width / 2f
    val r = roundRect(size.toRect(), -half, radius)
    drawRoundRect(
        color = color,
        topLeft = Offset(r.left, r.top),
        size = Size(r.width, r.height),
        cornerRadius = r.topLeftCornerRadius,
        style = Stroke(width),
    )
}

/**
 * The page behind a Stage screen: one flat colour. Over the user's own picture (MainActivity draws it under the
 * whole app) the page colour is a wash instead, strong enough to read text on without a panel under it.
 */
@Composable
fun Modifier.stageBackground(): Modifier {
    val page = LocalStagePalette.current.page
    return background(if (LocalBackground.current.showsPicture) page.copy(alpha = 0.74f) else page)
}

/**
 * The panel under a list or a card. Flat. Over the user's own picture, with Glass on, a blurred slice of that
 * picture shows through it: the picture is blurred once when it is chosen, never live.
 *
 * [overContent] is for whatever lies on top of other text: menus, sheets, popups. That is always opaque, one
 * step lighter and outlined, so nothing behind it can be read through it.
 */
@Composable
fun Modifier.stageGlass(radius: Dp, overContent: Boolean = false): Modifier {
    val palette = LocalStagePalette.current
    if (overContent) {
        val fill = palette.raised
        val line = palette.lineStrong
        return drawBehind {
            val r = radius.toPx()
            drawRoundRect(fill, cornerRadius = CornerRadius(r))
            drawInnerRing(line, 2.mpx.toPx(), r)
        }
    }
    val config = LocalGlass.current
    val blurred = if (config.enabled && LocalBackground.current.showsPicture) LocalBlurredBackdrop.current else null
    if (blurred == null) return background(palette.panel, RoundedCornerShape(radius))
    val fill = palette.panel.copy(alpha = (0.4f + 0.6f * config.alpha).coerceIn(0f, 1f))
    val frost = blurred.frostFor(0.9f) ?: return background(palette.panel, RoundedCornerShape(radius))
    val position = remember { GlassPositionState() }
    return this.then(GlassPositionElement(position)).drawWithCache {
        val shape = roundRectPath(roundRect(size.toRect(), 0f, radius.toPx()))
        onDrawBehind {
            clipPath(shape) { drawBackdropSlice(blurred, frost, position.bounds) }
            drawPath(shape, fill)
        }
    }
}

/**
 * The left wash a backdrop photo fades into the page with, at the dark theme's [darkStops] (position to
 * alpha). Light fades into the paper sooner (`.mine.light .fadeimg`: 0 → 25% at 30% → 100% at 62%), so a
 * dark title never sits on the middle of a photo.
 */
@Composable
fun Modifier.backdropLeftWash(vararg darkStops: Pair<Float, Float>): Modifier {
    val palette = LocalStagePalette.current
    val stops = if (palette.isLight) arrayOf(0f to 1f, 0.30f to 0.75f, 0.62f to 0f, 1f to 0f) else darkStops
    return gradientWash(false, *stops.map { (x, alpha) -> x to palette.wash.copy(alpha = alpha) }.toTypedArray())
}
