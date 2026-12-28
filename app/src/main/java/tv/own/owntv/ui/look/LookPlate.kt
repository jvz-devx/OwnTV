package tv.own.owntv.ui.look

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx

/** From here on, in 1920ths of the screen, the ribs in the corner are too bright for text on the line of the key hints. */
internal const val LOOK_BRIGHT_FROM = 1640f

/**
 * For text on the line of the key hints: a piece of the page behind it, but only when it reaches the bright ribs in the
 * corner. The body of a page ends higher, and there the picture itself is calm.
 */
@Composable
internal fun Modifier.clearOfRibs(): Modifier {
    val pattern = LocalLook.current.pattern
    val screen = LocalLookScreen.current
    if (pattern != LookPattern.RIBBED || screen == null || pattern.spotOn(screen)?.picture?.pieces?.contains(LookRecipes.ribbedFoot) != true) return this
    val page = LocalStagePalette.current.page
    val isMirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    var reaches by remember { mutableStateOf(false) }
    return onGloballyPositioned { reaches = it.endOnScreen(isMirrored) > LOOK_BRIGHT_FROM }
        .drawBehind {
            if (!reaches) return@drawBehind
            val aside = PLATE_ASIDE.mpx.toPx()
            val over = PLATE_OVER.mpx.toPx()
            drawRoundRect(
                page, Offset(-aside, -over), Size(size.width + 2 * aside, size.height + 2 * over),
                CornerRadius(StageRadii.Plate.toPx()),
            )
        }
}

/** How far this goes from the side of the menu, in 1920ths of the screen. */
private fun LayoutCoordinates.endOnScreen(isMirrored: Boolean): Float {
    val screen = findRootCoordinates().size.width.coerceAtLeast(1)
    val left = positionInRoot().x
    return (if (isMirrored) screen - left else left + size.width) * 1920f / screen
}

private const val PLATE_ASIDE = 14f
private const val PLATE_OVER = 3f
