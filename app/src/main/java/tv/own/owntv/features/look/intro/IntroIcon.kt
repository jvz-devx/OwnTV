package tv.own.owntv.features.look.intro

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import tv.own.owntv.R
import tv.own.owntv.core.brand.AppIcon
import tv.own.owntv.ui.components.LitBrandMark
import tv.own.owntv.ui.components.accentTriangle
import tv.own.owntv.ui.components.rememberAppliedIcon
import tv.own.owntv.ui.theme.mpx

/** The icon in a launch image is a drawing of 108 units in 288 dp, and the mark is 56 of those. */
internal const val LAUNCH_ICON_DP = 288f * 56 / 108

/** The hinge line and the shadow under it, which only the launch image has: it ends with them. */
private fun hingeOf(icon: AppIcon): Pair<Color, Color>? = when (icon) {
    AppIcon.EGGSHELL -> Color(0xFF4A3D2A) to Color(0xFFCBB795)
    AppIcon.BOARD -> Color(0xFF0E1013) to Color(0xFF1B1F25)
    AppIcon.COBALT -> Color(0xFF1C3386) to Color(0xFF2F50BD)
    AppIcon.OLIVE -> Color(0xFF3A4F10) to Color(0xFF56741A)
    AppIcon.OLIVE_CREAM -> Color(0xFF3E4A1C) to Color(0xFFC9C09F)
    AppIcon.PETROL -> Color(0xFF0B3B39) to Color(0xFF155653)
    AppIcon.SUNFLOWER -> Color(0xFF7A5406) to Color(0xFFB7820F)
    AppIcon.TOMATO -> Color(0xFF822819) to Color(0xFFBF412D)
    AppIcon.PIXEL -> null
}

@DrawableRes
private fun nameOf(icon: AppIcon): Int = when (icon) {
    AppIcon.EGGSHELL -> R.drawable.owntv_splash_name_eggshell
    AppIcon.BOARD -> R.drawable.owntv_splash_name_board
    AppIcon.COBALT -> R.drawable.owntv_splash_name_cobalt
    AppIcon.OLIVE -> R.drawable.owntv_splash_name_olive
    AppIcon.OLIVE_CREAM -> R.drawable.owntv_splash_name_olive_cream
    AppIcon.PETROL -> R.drawable.owntv_splash_name_petrol
    AppIcon.SUNFLOWER -> R.drawable.owntv_splash_name_sunflower
    AppIcon.TOMATO -> R.drawable.owntv_splash_name_tomato
    AppIcon.PIXEL -> R.drawable.owntv_splash_name_pixel
}

/**
 * The icon on its way from the launch image to the strip and the menu. It is there in three sizes and the nearest one is
 * on the screen: one drawing made five times as small gets rough edges.
 */
@Composable
internal fun IntroIcon(intro: Introduction) {
    val icon = rememberAppliedIcon()
    val accent = accentTriangle()
    val stage = intro.stage
    val hinge = hingeOf(icon)
    val towardsEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    // The large one is only in the opening.
    val sizes = listOfNotNull(intro.places.launchIcon.takeIf { intro.mode <= Introduction.Mode.PATTERN && intro.situation != IntroSituation.SETTINGS }, 96f, 60f)
    sizes.forEach { own ->
        LitBrandMark(
            icon, own.mpx, accent, { stage.iconLit.value },
            Modifier.graphicsLayer {
                val size = stage.iconSize.value
                val isNearest = own == (if (size > LARGE) sizes.first() else if (size > MIDDLE) 96f else 60f)
                alpha = if (isNearest) stage.iconAlpha.value else 0f
                if (!isNearest) return@graphicsLayer
                val pixel = 1.mpx.toPx()
                translationX = (stage.iconX.value - own / 2) * pixel * towardsEnd
                translationY = (stage.iconY.value - own / 2) * pixel
                scaleX = size / own
                scaleY = size / own
            }.then(if (hinge == null || own != intro.places.launchIcon) Modifier else Modifier.drawWithContent {
                drawContent()
                val shown = stage.launch.value
                if (shown > 0f) hinge(hinge, shown)
            }),
        )
    }
}

private fun DrawScope.hinge(colors: Pair<Color, Color>, alpha: Float) {
    val unit = size.width / 56f
    drawRect(colors.second, Offset(6f, 28.85f) * unit, Size(44f, 2.2f) * unit, alpha = alpha * 0.22f)
    drawRect(colors.first, Offset(6f, 27.15f) * unit, Size(44f, 1.7f) * unit, alpha = alpha)
}

/** The name at the bottom of the launch image, where Android had it: it knows nothing of the UI zoom. */
@Composable
internal fun BoxScope.IntroName(intro: Introduction) {
    if (intro.situation == IntroSituation.SETTINGS || intro.mode != Introduction.Mode.OPENING && intro.mode != Introduction.Mode.ENDING) return
    val system = LocalResources.current.displayMetrics.density / LocalDensity.current.density
    Image(
        painterResource(nameOf(rememberAppliedIcon())), contentDescription = null,
        modifier = Modifier.align(Alignment.BottomCenter).offset(y = -60.dp * system).size(200.dp * system, 80.dp * system)
            .graphicsLayer { alpha = intro.stage.launch.value },
    )
}

private const val LARGE = 110f
private const val MIDDLE = 70f
