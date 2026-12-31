package tv.own.owntv.ui.look

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import tv.own.owntv.ui.theme.LocalStagePalette

/**
 * The colors of what is drawn where a picture is missing: the logo of a channel, the poster of a film. The hue comes
 * from a name, so it is the same every time and everywhere; how light it is comes from the theme.
 */
@Immutable
internal class NameTint(
    val fill: Color,
    /** The second, slightly stronger tone of a cover. */
    val second: Color,
    /** The text on both. */
    val ink: Color,
    /** A small mark in the hue itself. */
    val accent: Color,
)

/** Yellow and lime are left out: dark enough for a quiet plate they are mud. */
internal val NameHues = LookHue.entries - LookHue.YELLOW - LookHue.LIME

/** The hue of [name]. The multiplier only spreads names that look alike ("npo", "rtl", "sbs") over the wheel. */
internal fun hueOf(name: String): LookHue {
    val hash = (name.hashCode() * 351).let { it xor (it ushr 15) }
    return NameHues[Math.floorMod(hash, NameHues.size)]
}

internal fun nameTint(name: String, isLight: Boolean): NameTint = (if (isLight) lightTints else darkTints)[hueOf(name).ordinal]

/** As the theme of the page is, also inside a row with the focus: a plate does not change color when it is walked over. */
@Composable
@ReadOnlyComposable
internal fun nameTint(name: String): NameTint = nameTint(name, LocalStagePalette.current.let { it.isLight != it.focused })

/** Computes both tint tables off the main thread at start so the first cover or channel plate does not. */
internal fun warmNameTints() {
    darkTints
    lightTints
}

private val darkTints by lazy { LookHue.entries.map { tintOf(it, 0.39, 0.45, 0.96, 0.78, 0.09) } }
private val lightTints by lazy { LookHue.entries.map { tintOf(it, 0.87, 0.82, 0.32, 0.58, 0.065) } }

private fun tintOf(hue: LookHue, fill: Double, second: Double, ink: Double, accent: Double, chroma: Double): NameTint {
    fun color(light: Double, chroma: Double) = Color(colorOf(light, chroma, hue.degrees.toDouble()).toArgb())
    return NameTint(color(fill, chroma), color(second, chroma * 1.1), color(ink, chroma * 0.4), color(accent, 0.12))
}
