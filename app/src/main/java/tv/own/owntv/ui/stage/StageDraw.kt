package tv.own.owntv.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.mpx

/*
 * What the Stage design draws by hand: rings, the page and the panels. All of it is flat.
 */

private fun roundRect(bounds: Rect, inflate: Float, radius: Float) = RoundRect(
    left = bounds.left - inflate, top = bounds.top - inflate,
    right = bounds.right + inflate, bottom = bounds.bottom + inflate,
    cornerRadius = CornerRadius((radius + inflate).coerceAtLeast(0f)),
)

/** A solid ring just outside the element, starting at [inset] out. */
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

/** A ring inside the element's edge. */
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

/** The page behind a Stage screen: one flat colour. */
@Composable
fun Modifier.stageBackground(): Modifier = background(LocalStagePalette.current.page)

/**
 * The panel under a list or a card: one flat fill.
 *
 * [overContent] is for whatever lies on top of other text: menus, sheets, popups. That is one step lighter and
 * outlined, so it stands apart from the page behind it.
 */
@Composable
fun Modifier.stageGlass(radius: Dp, overContent: Boolean = false): Modifier {
    val palette = LocalStagePalette.current
    if (!overContent) return background(palette.panel, RoundedCornerShape(radius))
    val fill = palette.raised
    val line = palette.lineStrong
    return drawBehind {
        val r = radius.toPx()
        drawRoundRect(fill, cornerRadius = CornerRadius(r))
        drawInnerRing(line, 2.mpx.toPx(), r)
    }
}
