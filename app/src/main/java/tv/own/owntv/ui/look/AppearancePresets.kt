package tv.own.owntv.ui.look

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import tv.own.owntv.R

internal enum class AppearancePreset(@StringRes val title: Int, val look: LookChoice) {
    NORTH(R.string.ap_north, LookChoice(LookPattern.FLOW, LookHue.TEAL, LookHue.VIOLET)),
    VELVET(R.string.ap_velvet, LookChoice(LookPattern.SILK, LookHue.VIOLET, LookHue.PINK)),
    SUNSET(R.string.ap_sunset, LookChoice(LookPattern.GLOW, LookHue.ORANGE, LookHue.RED)),
    ICE(R.string.ap_ice, LookChoice(LookPattern.RIBBED, LookHue.SKY, LookHue.BLUE)),
    COPPER(R.string.ap_copper, LookChoice(LookPattern.RINGS, LookHue.YELLOW, LookHue.ORANGE)),
    BLACK(R.string.ap_black, LookChoice(LookPattern.NONE, movement = LookMovement.STILL)),
}

/** Resolve from the user's choice, never the transient film tint or a frame of the animation. */
internal fun LookChoice.accentSeed(): String? = when {
    this == AppearancePreset.BLACK.look -> "#C2D3E5"
    hue == null || pattern == LookPattern.NONE -> null
    else -> "#%06X".format(java.util.Locale.ROOT, colorOf(0.80, 0.145, hue.degrees.toDouble()).toArgb() and 0xffffff)
}

internal fun LookChoice.previewColor(): Color = accentSeed()?.let { Color(android.graphics.Color.parseColor(it)) } ?: Color(0xff84e4cf)
