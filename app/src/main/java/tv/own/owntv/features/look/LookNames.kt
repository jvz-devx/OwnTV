package tv.own.owntv.features.look

import androidx.annotation.StringRes
import tv.own.owntv.R
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookMovement
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookStrength

/** What the choices of a look are called. */
@get:StringRes
internal val LookPattern.labelRes: Int
    get() = when (this) {
        LookPattern.NONE -> R.string.settings_look_none
        LookPattern.SILK -> R.string.settings_look_silk
        LookPattern.GLOW -> R.string.settings_look_glow
        LookPattern.RIBBED -> R.string.settings_look_ribbed
        LookPattern.FLOW -> R.string.settings_look_flow
        LookPattern.RINGS -> R.string.settings_look_rings
    }

@get:StringRes
internal val LookMovement.labelRes: Int
    get() = when (this) {
        LookMovement.MOVING -> R.string.settings_look_moving
        LookMovement.STILL -> R.string.settings_look_still
    }

@get:StringRes
internal val LookStrength.labelRes: Int
    get() = when (this) {
        LookStrength.CALM -> R.string.settings_look_calm
        LookStrength.NORMAL -> R.string.settings_look_normal
        LookStrength.STRONG -> R.string.settings_look_strong
    }

@get:StringRes
internal val LookHue.labelRes: Int
    get() = when (this) {
        LookHue.RED -> R.string.settings_look_red
        LookHue.ORANGE -> R.string.settings_look_orange
        LookHue.YELLOW -> R.string.settings_look_yellow
        LookHue.LIME -> R.string.settings_look_lime
        LookHue.GREEN -> R.string.settings_look_green
        LookHue.TEAL -> R.string.settings_look_teal
        LookHue.CYAN -> R.string.settings_look_cyan
        LookHue.SKY -> R.string.settings_look_sky
        LookHue.BLUE -> R.string.settings_look_blue
        LookHue.VIOLET -> R.string.settings_look_violet
        LookHue.MAGENTA -> R.string.settings_look_magenta
        LookHue.PINK -> R.string.settings_look_pink
    }

@get:StringRes
internal val LookOption.labelRes: Int
    get() = when (this) {
        LookOption.PATTERN -> R.string.settings_look_row_pattern
        LookOption.HUE -> R.string.settings_look_row_color
        LookOption.SECOND -> R.string.settings_look_second
        LookOption.STRENGTH -> R.string.settings_look_strength
        LookOption.MOVEMENT -> R.string.settings_look_motion
    }

/** What finds the page that chooses a look, besides its own name: its rows, and the patterns and the movement by name. */
internal val LOOK_SEARCH_NAMES: List<Int> =
    LookOption.entries.map { it.labelRes } + (LookPattern.entries - LookPattern.NONE).map { it.labelRes } + LookMovement.entries.map { it.labelRes }

/** The names of the values of this option, in the order of their places. */
internal val LookOption.valueRes: List<Int>
    get() = when (this) {
        LookOption.PATTERN -> LookPattern.entries.map { it.labelRes }
        LookOption.HUE -> listOf(R.string.settings_look_accent) + LookHue.entries.map { it.labelRes }
        LookOption.SECOND -> listOf(R.string.settings_look_automatic) + LookHue.entries.map { it.labelRes }
        LookOption.STRENGTH -> LookStrength.entries.map { it.labelRes }
        LookOption.MOVEMENT -> LookMovement.entries.map { it.labelRes }
    }
