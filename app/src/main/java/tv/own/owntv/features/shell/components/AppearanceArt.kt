package tv.own.owntv.features.shell.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.lookPreview
import tv.own.owntv.ui.look.mirrored
import tv.own.owntv.ui.theme.LocalAutomaticAccent
import tv.own.owntv.ui.theme.LocalOwnTVColors
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.OwnTVColors
import tv.own.owntv.ui.theme.OwnTVTheme
import tv.own.owntv.ui.theme.StagePalette
import tv.own.owntv.ui.theme.appearancePalette
import tv.own.owntv.ui.theme.appliedSeed
import tv.own.owntv.ui.theme.ownTvColors

/** [choice] with the colors the whole app gets from it once it is applied. */
@Immutable
internal data class AppliedLook(val choice: LookChoice, val colors: OwnTVColors, val palette: StagePalette)

/** The same steps as OwnTVTheme, for a look that is not applied. [accent] and [customAccent] are the user's fixed ones. */
@Composable
internal fun rememberAppliedLook(choice: LookChoice, accent: AccentColor, customAccent: String): AppliedLook {
    val isDark = OwnTVTheme.colors.isDark
    val follows = LocalAutomaticAccent.current
    return remember(choice, accent, customAccent, isDark, follows) {
        val colors = ownTvColors(isDark, accent, appliedSeed(choice, customAccent, follows))
        AppliedLook(choice, colors, appearancePalette(colors, choice))
    }
}

/** Everything in [content] has the accent, the focus color and the neutrals of [look]. */
@Composable
internal fun InAppliedLook(look: AppliedLook, content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalOwnTVColors provides look.colors,
    LocalStagePalette provides look.palette,
    content = content,
)

/** Home in [look], very small: its real background, and shapes for the menu, the list and a row with the focus on its first tile. */
@Composable
internal fun AppearanceArt(look: AppliedLook, modifier: Modifier, hasHeading: Boolean = false) = InAppliedLook(look) {
    Spacer(modifier.lookPreview(look.choice).drawBehind { mirrored { homeShapes(look, hasHeading) } })
}

/** In pixels of a screen of 1920 by 1080 that ends at the bottom of this, like the background. */
private fun DrawScope.homeShapes(look: AppliedLook, hasHeading: Boolean) {
    val palette = look.palette
    val accent = look.colors.primary
    val scale = size.width / 1920f
    val up = size.height - 1080f * scale
    fun shape(color: Color, x: Int, y: Int, width: Int, height: Int, radius: Int) = drawRoundRect(
        color, Offset(x * scale, up + y * scale), Size(width * scale, height * scale), CornerRadius(radius * scale),
    )

    shape(accent, 0, 300, 10, 72, 5)
    repeat(5) { i -> shape(if (i == 0) accent else palette.navText.copy(alpha = 0.6f), 54, 316 + i * 112, 40, 40, 12) }
    GROUPS.forEachIndexed { i, width -> shape(if (i == 0) accent else palette.itemText.copy(alpha = 0.45f), 184, 600 + i * 66, width, 20, 10) }
    if (hasHeading) {
        shape(palette.text, 628, 140, 430, 38, 12)
        shape(palette.muted, 628, 206, 560, 22, 11)
        shape(palette.muted, 628, 246, 380, 22, 11)
    }
    repeat(4) { i ->
        val x = 620 + i * 328
        if (i == 0) shape(palette.focusFill, x, 592, 308, 214, 22)
        shape(palette.raised, x + 12, 604, 284, 142, 12)
        shape(if (i == 0) palette.focusInk else palette.itemText, x + 16, 764, 170, 20, 10)
    }
}

private val GROUPS = intArrayOf(210, 280, 170, 250, 200)
