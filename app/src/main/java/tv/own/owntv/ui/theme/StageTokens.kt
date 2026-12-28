package tv.own.owntv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design tokens of the Stage design.
 *
 * The design is drawn at 1920×1080 and is matched at the default UI Zoom of 90%. The TV runs
 * 320 dpi with a 1920×1080 override, so density = 2.0 × zoom = 1.8 px per dp there, and one
 * design pixel is 1 / 1.8 dp. Every value is then written in design pixels: an 84 px row
 * is `84.mpx`. At other zooms Stage scales with the setting like everything else.
 */
private const val DP_PER_MPX = 1f / 1.8f

/** A design pixel as dp (see the file comment). */
val Number.mpx: Dp get() = (toFloat() * DP_PER_MPX).dp

/** A design pixel as sp, so the user's font size still scales Stage type. */
val Number.mpxSp: TextUnit get() = (toFloat() * DP_PER_MPX).sp

/**
 * Stage's neutrals for one theme. The user's accent, from [OwnTVTheme.colors], says one thing only: this
 * is the open or chosen item. Focus has its own colour ([focusFill]), so the two are never confused.
 */
@Immutable
data class StagePalette(
    val isLight: Boolean,
    val text: Color,
    val muted: Color,
    val dim: Color,
    /** Idle text of menu items, sheet items and category rows (`--item`). */
    val itemText: Color,
    val menuItemText: Color,
    val tagText: Color,
    /** `--ink-rgb`: the base of every flat surface, used at the alphas the dark theme uses for white. */
    val ink: Color,
    /** The page behind everything. */
    val page: Color,
    /** The panel beside the menu: the group column, a list of settings. */
    val panel: Color,
    /** Anything that lies on top (menus, sheets, popups) and idle buttons: always opaque. */
    val raised: Color,
    /** A hairline between parts, and the stronger outline round a menu or a key cap. */
    val line: Color,
    val lineStrong: Color,
    /** The one focus look everywhere: a flat fill, with its own two text colours. */
    val focusFill: Color,
    val focusInk: Color,
    val focusInk2: Color,
    /** The heart of a favourite; also as it reads on [focusFill]. */
    val favorite: Color,
    val favoriteOnFocus: Color,
    val ok: Color,
    val warn: Color,
    val danger: Color,
    /** `--body`: plots, descriptions and panel text. */
    val body: Color,
    /** `--navtxt`: idle rail labels. */
    val navText: Color,
    /** `.scrim`: the wash behind a sheet or popup. */
    val scrim: Color,
    /** `--wash-rgb`: what a backdrop photo fades into. */
    val wash: Color,
    /** The tint of every drop shadow on the page; light shadows are a third as strong ([shadow]). */
    val shadowTint: Color,
    val shadowScale: Float,
    /** The chosen part of a segmented control. */
    val segmentOn: Color,
    /** A switch's knob when off. */
    val knobOff: Color,
    /** The amber "score" chip (auto-match). */
    val chipWarnText: Color,
    val chipWarnFill: Color,
    /** True for the palette [onFocus] returns. */
    val focused: Boolean = false,
) {
    /** Title and second line of a focused row. */
    val fxText: Color get() = focusInk
    val fxLine: Color get() = focusInk2

    /**
     * This palette as it reads on [focusFill]. A focused surface hands it to its content, so text, icons and
     * tracks written with [StageColors] turn by themselves.
     */
    val onFocus: StagePalette by lazy {
        if (focused) this else copy(
            isLight = !isLight, focused = true,
            text = focusInk, muted = focusInk2, dim = focusInk2, itemText = focusInk, menuItemText = focusInk,
            tagText = focusInk2, ink = focusInk, body = focusInk2, navText = focusInk, favorite = favoriteOnFocus,
            ok = if (isLight) Dark.ok else Light.ok,
            warn = if (isLight) Dark.warn else Light.warn,
            danger = if (isLight) Dark.danger else Light.danger,
            chipWarnText = if (isLight) Dark.chipWarnText else Light.chipWarnText,
            chipWarnFill = if (isLight) Dark.chipWarnFill else Light.chipWarnFill,
        )
    }

    /** The one "idle control fill" everywhere: tools, search fields, segmented. */
    val controlFill: Color get() = ink.copy(alpha = 0.06f)

    /** A drop shadow of the dark theme's [alpha], in this palette. */
    fun shadow(alpha: Float): Color = shadowTint.copy(alpha = alpha * shadowScale)

    companion object {
        val Dark = StagePalette(
            isLight = false,
            text = Color(0xFFF1EEE6),
            muted = Color(0xFFA6AFAC),
            dim = Color(0xFF86908D),
            itemText = Color(0xFFE4E2DA),
            menuItemText = Color(0xFFF1EEE6),
            tagText = Color(0xFFA6AFAC),
            ink = Color.White,
            page = Color(0xFF0A0D0D),
            panel = Color(0xFF111616),
            raised = Color(0xFF1D2424),
            line = Color(0xFF2A3333),
            lineStrong = Color(0xFF3A4543),
            focusFill = Color(0xFFF3E8D0),
            focusInk = Color(0xFF15130D),
            focusInk2 = Color(0xFF5A5341),
            favorite = Color(0xFFFF6A55),
            favoriteOnFocus = Color(0xFFC9341F),
            ok = Color(0xFF7BE3A4),
            warn = Color(0xFFFFB86B),
            danger = Color(0xFFFF8A7A),
            body = Color(0xFFCDD2CC),
            navText = Color(0xFFA6AFAC),
            scrim = Color(4, 6, 6).copy(alpha = 0.55f),
            wash = Color(10, 13, 13),
            shadowTint = Color.Black,
            shadowScale = 1f,
            segmentOn = Color.White.copy(alpha = 0.13f),
            knobOff = Color(0xFFCFD8D4),
            chipWarnText = Color(0xFFFFD27A),
            chipWarnFill = Color(255, 200, 80).copy(alpha = 0.14f),
        )
        val Light = StagePalette(
            isLight = true,
            text = Color(0xFF17201C),
            muted = Color(0xFF55605B),
            dim = Color(0xFF6B7671),
            itemText = Color(0xFF1C2824),
            menuItemText = Color(0xFF1C2824),
            tagText = Color(0xFF3D4B45),
            ink = Color(0xFF0C1814),
            page = Color(0xFFF3F4EE),
            panel = Color(0xFFE8EAE2),
            raised = Color(0xFFFFFFFF),
            line = Color(0xFFD3D8CF),
            lineStrong = Color(0xFFAFB8AF),
            focusFill = Color(0xFF1B2723),
            focusInk = Color(0xFFF7F2E6),
            focusInk2 = Color(0xFFB9C2BC),
            favorite = Color(0xFFC9341F),
            favoriteOnFocus = Color(0xFFFF8A78),
            ok = Color(0xFF2B8A3E),
            // The light amber (`.rv .sc`); the design names no separate warn colour.
            warn = Color(0xFF9A5A08),
            danger = Color(0xFFD23B2E),
            body = Color(0xFF38443F),
            navText = Color(0xFF55635D),
            scrim = Color(20, 28, 25).copy(alpha = 0.40f),
            wash = Color(243, 244, 238),
            // 0 24 60 rgb(20,40,32) 16% where dark has black 45%.
            shadowTint = Color(20, 40, 32),
            shadowScale = 0.36f,
            segmentOn = Color.White,
            knobOff = Color.White,
            chipWarnText = Color(0xFF9A5A08),
            chipWarnFill = Color(184, 100, 10).copy(alpha = 0.12f),
        )
    }
}

/** The palette of the resolved Theme, provided by [OwnTVTheme]. */
val LocalStagePalette = staticCompositionLocalOf { StagePalette.Dark }

/** Stage's neutrals, read from the current [StagePalette]. */
object StageColors {
    val Text: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.text
    val Muted: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.muted
    val Dim: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.dim
    val ItemText: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.itemText
    val MenuItemText: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.menuItemText
    val TagText: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.tagText
    val ControlFill: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.controlFill
    /** Rating chips are unchanged in light. */
    val RatingStar = Color(0xFFFFCC4D)
    /** `.ok`: "✓ Ready to watch". */
    val Ok: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.ok
    /** The amber of "⚠ Never" and the Never-backed-up card. */
    val Warn: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.warn
    /** `.danger`: Clear watch history, Clear log. */
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.danger
    val Body: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.body
    val NavText: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.navText
    val FxText: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.fxText
    val FxLine: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.fxLine
    /** Flat surfaces: the dark theme's white, at the same alphas. */
    val Ink: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.ink
    val Scrim: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.scrim
    val Wash: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.wash
    val Page: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.page
    val Panel: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.panel
    val Raised: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.raised
    val Line: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.line
    val LineStrong: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.lineStrong
    /** The heart of a favourite. */
    val Favorite: Color @Composable @ReadOnlyComposable get() = LocalStagePalette.current.favorite
}

/*
 * The player's chrome over video. Dark: white ink on black shades, exactly as before. Light: the text
 * colour on paper-white shades, a little stronger than the black ones so dark text reads over any picture.
 * Text drawn straight on the video with no panel behind it (status, subtitles) stays white in both.
 */

/** Text and icons of the player chrome. */
val hudInk: Color
    @Composable @ReadOnlyComposable
    get() = if (LocalStagePalette.current.isLight) LocalStagePalette.current.text else Color.White

/** A player panel or scrim of the dark theme's black [alpha]. */
@Composable
@ReadOnlyComposable
fun hudShade(alpha: Float): Color =
    if (LocalStagePalette.current.isLight) Color(244, 247, 245).copy(alpha = (alpha * 1.15f).coerceAtMost(0.92f)) else Color.Black.copy(alpha = alpha)

/** The accent on player chrome: dark keeps the brightened on-video accent, light uses the accent itself. */
val hudAccent: Color
    @Composable @ReadOnlyComposable
    get() = LocalStagePalette.current.let { if (it.focused) it.text else if (it.isLight) OwnTVTheme.colors.primary else OwnTVTheme.colors.accentOnVideo }
val hudOnAccent: Color
    @Composable @ReadOnlyComposable
    get() = LocalStagePalette.current.let { if (it.focused) it.text else if (it.isLight) OwnTVTheme.colors.onPrimary else OwnTVTheme.colors.onAccentOnVideo }

/** A one-off dark shade kept exactly as it is, with its [light] counterpart: dark stays pixel-identical. */
@Composable
@ReadOnlyComposable
fun stageTone(dark: Color, light: Color): Color = if (LocalStagePalette.current.isLight) light else dark

/** A drop shadow of the dark theme's [alpha] in the current palette (black → a soft green-grey in light). */
@Composable
@ReadOnlyComposable
fun stageShadow(alpha: Float): Color = LocalStagePalette.current.shadow(alpha)

/** Corner radii, in design pixels (rail, video, guide cell…). */
object StageRadii {
    val Sheet = 18.mpx
    val Menu = 18.mpx
    val Nav = 16.mpx
    val Button = 14.mpx
    val Row = 12.mpx
    val Pill = 12.mpx
    val Poster = 10.mpx
    val SheetItem = 12.mpx
    val Tool = 12.mpx
    val MenuItem = 12.mpx
    val Plate = 8.mpx
    val Tag = 6.mpx
}

/**
 * The colours of "chosen" and "focused". [accent] marks the open or chosen item. [focus] is the fill of the
 * focused one and [onAccent] the text on that fill. [onFill] is the text on a fill of the accent itself.
 */
data class StageAccent(val accent: Color, val onAccent: Color, val focus: Color, val onFill: Color = onAccent)

val stageAccent: StageAccent
    @Composable
    @ReadOnlyComposable
    get() {
        val p = LocalStagePalette.current
        // On a focused surface there is no room for a third colour: bars and marks take its text colour.
        return if (p.focused) StageAccent(p.focusInk, p.focusInk, p.focusFill, p.focusFill)
        else OwnTVTheme.colors.let { StageAccent(it.primary, p.focusInk, p.focusFill, it.onPrimary) }
    }

/**
 * Stage type: a design size and weight in the user's main font (Plus Jakarta Sans by default).
 * Line height is left to the font.
 *
 * 22 is the smallest size that reads from the sofa. A smaller one is drawn halfway back up to 22, so a label
 * meant for a tight spot still fits it.
 */
@Composable
@ReadOnlyComposable
fun stageText(size: Number, weight: Int, letterSpacing: TextUnit = TextUnit.Unspecified) = TextStyle(
    fontFamily = LocalMainFontFamily.current,
    fontSize = size.toFloat().let { if (it < 22f) 22f - (22f - it) * 0.5f else it }.mpxSp,
    fontWeight = FontWeight(weight),
    letterSpacing = letterSpacing,
)
