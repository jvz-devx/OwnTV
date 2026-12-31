package tv.own.owntv.ui.look

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

/** The pattern behind the screens. [NONE] is the flat page color and costs nothing. */
enum class LookPattern { NONE, SILK, GLOW, RIBBED, FLOW, RINGS }

/** True for patterns the light of the introduction can form. The others show their still picture there. */
internal val LookPattern.formsFromLight: Boolean get() = this != LookPattern.FLOW && this != LookPattern.RINGS

/** True for patterns rendered by a live procedural GPU engine ([LookLive]) rather than baked `.look` patterns. */
internal val LookPattern.usesLive: Boolean get() = this == LookPattern.GLOW || this == LookPattern.FLOW || this == LookPattern.RINGS

/**
 * Which screen is open and where it stands in the menu, for live looks that move in the menu step's direction
 * and vary per page. Callers that only pass a [LookScreen] receive a neutral default.
 */
@Immutable
data class LookPage(
    val screen: LookScreen,
    val id: Int = screen.ordinal,
    val place: Int = screen.ordinal,
    val originY: Float = 540f,
    val isGuide: Boolean = false,
)

/** The hues to choose from. Only a hue: how light a color is stays with the pattern, so text stays readable. */
enum class LookHue(internal val degrees: Float) {
    RED(25f), ORANGE(50f), YELLOW(85f), LIME(120f), GREEN(150f), TEAL(180f),
    CYAN(210f), SKY(235f), BLUE(262f), VIOLET(295f), MAGENTA(325f), PINK(355f),
}

/**
 * How far the colors go from the page in lightness, and how full they are. Strong is mostly fuller: much lighter in
 * the dark theme, or darker in the light one, and text on it is no longer readable. LookColorsTest guards that.
 */
enum class LookStrength(private val dark: Float, private val light: Float, internal val chroma: Float) {
    CALM(0.6f, 0.6f, 1f), NORMAL(1f, 1f, 1f), STRONG(1.1f, 1.02f, 1.15f);

    internal fun factor(isLight: Boolean) = if (isLight) light else dark
}

/** Whether the pattern moves slowly or is a still picture. A still picture is also what a device that cannot move it shows. */
enum class LookMovement { MOVING, STILL }

/** What the user chose. No [hue] follows the accent; no [second] is what the pattern does by itself. */
@Immutable
data class LookChoice(
    val pattern: LookPattern = LookPattern.NONE,
    val hue: LookHue? = null,
    val second: LookHue? = null,
    val strength: LookStrength = LookStrength.NORMAL,
    val movement: LookMovement = LookMovement.MOVING,
) {
    /** True when there is something that moves. */
    val moves: Boolean get() = pattern != LookPattern.NONE && movement == LookMovement.MOVING

    internal fun stored(): Map<String, String?> = mapOf(
        PATTERN to pattern.name, HUE to hue?.name, SECOND to second?.name, STRENGTH to strength.name, MOVEMENT to movement.name,
    )

    internal companion object {
        private const val PATTERN = "pattern"
        private const val HUE = "hue"
        private const val SECOND = "second"
        private const val STRENGTH = "strength"
        private const val MOVEMENT = "movement"

        /** A name this version does not know is the default of that one choice; the others stay. */
        fun of(stored: (String) -> String?) = LookChoice(
            pattern = named<LookPattern>(stored(PATTERN)) ?: LookPattern.NONE,
            hue = named<LookHue>(stored(HUE)),
            second = named<LookHue>(stored(SECOND)),
            strength = named<LookStrength>(stored(STRENGTH)) ?: LookStrength.NORMAL,
            movement = named<LookMovement>(stored(MOVEMENT)) ?: LookMovement.MOVING,
        )

        private inline fun <reified T : Enum<T>> named(name: String?): T? = enumValues<T>().firstOrNull { it.name == name }
    }
}

/**
 * The screen the shell draws the picture for, so its column knows whether it lies in the picture. Null where the
 * flat page is, as over a video.
 */
val LocalLookScreen = staticCompositionLocalOf<LookScreen?> { null }

/**
 * True in the main window, which has the surface of the moving picture under it. A popup is a window of its own on top:
 * leaving its page empty would show the screen behind it, so it always draws the still picture.
 */
val LocalLookOnSurface = staticCompositionLocalOf { true }

/**
 * The look of the app, provided by OwnTVTheme. Not a static one: that would compose the whole app again for every color
 * the user tries, and only a few places read this.
 */
val LocalLook = compositionLocalOf { LookChoice() }
