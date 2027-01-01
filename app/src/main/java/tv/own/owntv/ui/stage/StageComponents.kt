package tv.own.owntv.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Text
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.theme.StageAccent
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StagePalette
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/*
 * The Stage component set. Idle = nothing, chosen = accent text and a flat bar, focused = one flat fill in
 * the focus colour with dark text on it. There is one focus look for everything; the styles only say where
 * the fill goes:
 *
 *  FX       rows and cards
 *  FILLED   menu items, sheet items, pills, tools, cells
 *  PRIMARY  buttons
 *  POSTER   pictures: the fill shows as a frame round the picture, which itself stays as it is.
 */
enum class StageFocus { FX, FILLED, PRIMARY, POSTER }

/**
 * A panel whose own buttons hold the focus: raised and outlined, so the focused button inside it is still the
 * one loud thing.
 */
@Composable
fun Modifier.stageFocusLook(@Suppress("UNUSED_PARAMETER") style: StageFocus, radius: Dp): Modifier {
    val fill = StageColors.Raised
    val line = StageColors.LineStrong
    return drawBehind {
        val r = radius.toPx()
        drawRoundRect(fill, cornerRadius = CornerRadius(r))
        drawInnerRing(line, 2.mpx.toPx(), r)
    }
}

/** How far the focus fill reaches past a picture. */
private const val PICTURE_FRAME = 8

/** The fill, which gives a little at OK and glides through a list that has a [FocusTrail]. */
private fun Modifier.stageFocusDecor(focused: Boolean, highlighted: Boolean, enabled: Boolean, style: StageFocus, radius: Dp, a: StageAccent, focusState: MutableState<Boolean>) = then(
    FocusFillElement(
        shown = focused, highlighted = highlighted, glides = style != StageFocus.POSTER, gives = enabled,
        radius = radius, out = if (style == StageFocus.POSTER) PICTURE_FRAME.mpx else 0.mpx, color = a.focus,
        focusState = focusState,
    ),
)

/** The fill of an idle button: a step up from both the page and a panel, so it reads as something to press. */
@Composable
fun Modifier.stageControl(radius: Dp): Modifier = background(StageColors.Raised, RoundedCornerShape(radius))

/**
 * The focusable base every Stage control is built on: D-pad focus and click wiring (a held OK calls
 * [onLongClick]), the focus fill while focused, [idle] otherwise. While focused, [content] gets the palette
 * that reads on that fill, so [StageColors] and [stageAccent] read inside it are right in both states.
 */
@Composable
fun StageSurface(
    onClick: () -> Unit,
    radius: Dp,
    modifier: Modifier = Modifier,
    focusStyle: StageFocus = StageFocus.FILLED,
    idle: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.CenterStart,
    /** Drawn as focused without holding focus: a pill whose menu is open over it. */
    highlighted: Boolean = false,
    /** The focus colours; the player's chrome passes its own. */
    accent: StageAccent = stageAccent,
    /** When false, [content] wraps its own texts in [StageFocusPalette] so pictures stay outside the provider. */
    providePalette: Boolean = true,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    // From the focus itself and not from an interaction source, which takes a coroutine for each surface on screen.
    val focusState = remember { mutableStateOf(false) }
    val focused = focusState.value || highlighted
    val palette = LocalStagePalette.current
    Box(
        modifier = modifier
            .stageFocusDecor(focused, highlighted, enabled, focusStyle, radius, accent, focusState)
            .then(if (focused) Modifier else idle)
            .stageClickable(enabled, onClick, onLongClick),
        contentAlignment = contentAlignment,
    ) {
        if (providePalette) {
            CompositionLocalProvider(
                LocalStagePalette provides if (focused && focusStyle != StageFocus.POSTER) palette.onFocus else palette,
            ) { content(focused) }
        } else {
            val pictureFocus = rememberUpdatedState(focused && focusStyle != StageFocus.POSTER)
            CompositionLocalProvider(LocalPictureFocus provides pictureFocus) { content(focused) }
        }
    }
}

/**
 * Live focus flag for artwork placed outside [StageFocusPalette].
 *
 * Providing a stable [State] holder via `staticCompositionLocalOf` avoids recomposing images or drawn
 * covers on focus steps; only untitled fallback icons and `drawBehind` backgrounds read `.value`.
 */
internal val LocalPictureFocus = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** Provides the focus palette around texts inside a [StageSurface] whose picture sits outside it. */
@Composable
fun StageFocusPalette(focused: Boolean, content: @Composable () -> Unit) {
    val palette = LocalStagePalette.current
    CompositionLocalProvider(
        LocalStagePalette provides if (focused) palette.onFocus else palette,
        content = content,
    )
}

/** Wraps card artwork in either [StageFocusPalette] (arbitrary artwork) or [LocalPictureFocus] (skip-safe artwork). */
@Composable
internal fun PictureFocusScope(
    focused: Boolean,
    usesFocusPalette: Boolean,
    content: @Composable () -> Unit,
) {
    if (usesFocusPalette) {
        StageFocusPalette(focused, content)
    } else {
        val pictureFocus = rememberUpdatedState(focused)
        CompositionLocalProvider(LocalPictureFocus provides pictureFocus, content = content)
    }
}

private fun Modifier.stageClickable(
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) = if (onLongClick != null) {
    then(if (enabled) HoldProgress else Modifier)
        .combinedClickable(null, null, enabled, onLongClick = onLongClick, onClick = onClick)
} else {
    clickable(null, null, enabled, onClick = onClick)
}

/** The dot that marks the chosen item in a sheet. */
@Composable
fun StageSelectedDot() {
    val accent = stageAccent.accent
    Box(Modifier.size(8.mpx).background(accent, CircleShape))
}

/** The flat bar at the left edge of the chosen group or settings page, [verticalInset] short of both ends. */
fun Modifier.stageSelectedBar(accent: Color, verticalInset: Dp) = drawBehind {
    val inset = verticalInset.toPx()
    if (size.height <= inset * 2f) return@drawBehind
    drawRoundRect(
        accent, topLeft = Offset(0f, inset), size = Size(6.mpx.toPx(), size.height - inset * 2f),
        cornerRadius = CornerRadius(3.mpx.toPx()),
    )
}

@Composable
private fun StageIcon(icon: OwnTVIcon, tint: Color, size: Dp, filled: Boolean = false) =
    OwnTVIcon(icon, tint, Modifier.size(size), filled = filled)

// ---------------------------------------------------------------------------------------------
// Buttons, pills, tools, segmented
// ---------------------------------------------------------------------------------------------

/**
 * A button: 64 high in 26 px. [round] is the square icon-only button (ⓘ, ♥), [trailing] the muted count in
 * "All versions 3". [tinted] marks the main answer of a popup with an accent-20% fill.
 */
@Composable
fun StageButton(
    text: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: OwnTVIcon? = null,
    iconFilled: Boolean = false,
    trailing: String? = null,
    round: Boolean = false,
    height: Dp = 64.mpx,
    textSize: Int = 26,
    tinted: Boolean = false,
    /** A glyph after the label: the ▾ of "● Record ▾". */
    trailingIcon: OwnTVIcon? = null,
) {
    val a = stageAccent
    val r = StageRadii.Button
    StageSurface(
        onClick = onClick,
        radius = r,
        modifier = modifier.height(height).then(if (round) Modifier.width(height) else Modifier),
        focusStyle = StageFocus.PRIMARY,
        idle = if (tinted) Modifier.background(a.accent.copy(alpha = 0.2f), RoundedCornerShape(r)) else Modifier.stageControl(r),
        contentAlignment = Alignment.Center,
    ) { focused ->
        val color = if (focused) a.onAccent else if (tinted) a.accent else StageColors.Text
        Row(
            Modifier.then(if (round) Modifier else Modifier.padding(horizontal = 26.mpx)),
            horizontalArrangement = Arrangement.spacedBy(12.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) StageIcon(icon, color, textSize.mpx, iconFilled)
            if (text != null) Text(text, style = stageText(textSize, 600), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (trailing != null) {
                // On a tinted button the trailing part is the label's accent at 70% ("· 12 min left").
                val idle = if (tinted) a.accent.copy(alpha = 0.7f) else StageColors.Muted
                Text(trailing, style = stageText(textSize, 600), color = if (focused) a.onAccent else idle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (trailingIcon != null) StageIcon(trailingIcon, color, textSize.mpx)
        }
    }
}

/**
 * A pill in the top-right cluster: 54 high, an icon, an optional small label before the text
 * ("Resume · Toy Story 5"), capped at 470 wide.
 */
@Composable
fun StagePill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: OwnTVIcon? = null,
    iconFilled: Boolean = false,
    small: String? = null,
    trailingIcon: OwnTVIcon? = null,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    /** Idle text in the dim colour: a choice that is currently off. */
    dimmed: Boolean = false,
) {
    val a = stageAccent
    val r = StageRadii.Pill
    StageSurface(
        onClick = onClick,
        radius = r,
        modifier = modifier.height(54.mpx).widthIn(max = 470.mpx),
        idle = Modifier.stageControl(r),
        enabled = enabled,
        highlighted = highlighted,
    ) { focused ->
        Row(
            Modifier.padding(horizontal = 18.mpx),
            horizontalArrangement = Arrangement.spacedBy(10.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = if (focused) a.onAccent else null
            if (icon != null) StageIcon(icon, on ?: StageColors.Muted, 24.mpx, iconFilled)
            if (small != null) Text(small, style = stageText(22, 500), color = on ?: StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text,
                style = stageText(22, 600),
                color = on ?: if (dimmed) StageColors.Dim else StageColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (trailingIcon != null) StageIcon(trailingIcon, on ?: StageColors.Muted, 24.mpx)
        }
    }
}

/**
 * A quiet 52-high text button in a tool row; [boxed] gives it an idle fill. [value] is the bold part of "Sort: **Date added** ▾", [trailingIcon] its ▾. Focused = FILLED.
 */
@Composable
fun StageTool(
    text: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: OwnTVIcon? = null,
    value: String? = null,
    trailingIcon: OwnTVIcon? = null,
    boxed: Boolean = false,
    /** The value in accent (the guide's category, "**Sky Cinema** ▾"). */
    valueAccent: Boolean = false,
    /** `.danger`: a destructive action in red ("Clear watch history"). */
    danger: Boolean = false,
    /** Off: drawn dim and skipped by the D-pad (a sort that does not apply to the open list). */
    enabled: Boolean = true,
) {
    val a = stageAccent
    val r = StageRadii.Tool
    StageSurface(
        onClick = onClick,
        radius = r,
        modifier = modifier.height(52.mpx),
        idle = if (boxed) Modifier.stageControl(r) else Modifier,
        enabled = enabled,
    ) { focused ->
        Row(
            Modifier.padding(horizontal = 16.mpx),
            horizontalArrangement = Arrangement.spacedBy(9.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val color = if (focused) a.onAccent else if (!enabled) StageColors.Dim else if (danger) StageColors.Danger else StageColors.Muted
            if (icon != null) StageIcon(icon, color, 24.mpx)
            if (text != null) Text(text, style = stageText(24, 500), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value != null) Text(value, style = stageText(24, 600), color = if (focused) a.onAccent else if (!enabled) StageColors.Dim else if (valueAccent) a.accent else StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                // A long value leaves the arrow its place. Not a weight, because tools also stand in rows that scroll.
                modifier = if (trailingIcon != null) Modifier.leaveRoom(33.mpx) else Modifier)
            if (trailingIcon != null) StageIcon(trailingIcon, color, 24.mpx)
        }
    }
}

/**
 * A tab: "Season 1 12", "Movies 3". The open one is in full text colour with a 4 px accent underline.
 */
@Composable
fun StageTab(label: String, count: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val underline = selectionProgress(selected)
    val a = stageAccent
    StageSurface(onClick = onClick, radius = 12.mpx, modifier = modifier) { focused ->
        Row(
            Modifier
                .padding(horizontal = 12.mpx)
                .padding(top = 6.mpx)
                .drawBehind {
                    val amount = underline.value
                    if (amount > 0f) {
                        val h = 4.mpx.toPx()
                        val inset = (1f - amount) * size.width * 0.5f
                        drawRoundRect(
                            if (focused) a.onAccent else a.accent,
                            topLeft = Offset(inset, size.height - h), size = Size(size.width * amount, h),
                            cornerRadius = CornerRadius(h / 2f), alpha = amount,
                        )
                    }
                }
                .padding(bottom = 12.mpx),
            horizontalArrangement = Arrangement.spacedBy(10.mpx),
            verticalAlignment = Alignment.Bottom,
        ) {
            val on = if (focused) a.onAccent else null
            Text(label, style = stageText(26, 600), color = on ?: if (selected) StageColors.Text else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
            Text(count, style = stageText(22, 500), color = if (focused) StageColors.Muted else StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
        }
    }
}

/**
 * Two or more options in one capsule; the chosen one sits on a lighter part in full text colour.
 */
@Composable
fun StageSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<OwnTVIcon?> = emptyList(),
) {
    val a = stageAccent
    val optionFocus = remember(options.size) { List(options.size) { FocusRequester() } }
    Row(
        modifier
            // Coming in from above or below lands on the chosen option, not the nearest one.
            .focusProperties { onEnter = { optionFocus.getOrNull(selected)?.let { runCatching { it.requestFocus() } } } }
            .focusGroup()
            .background(StageColors.ControlFill, RoundedCornerShape(15.mpx))
            .padding(4.mpx),
        horizontalArrangement = Arrangement.spacedBy(2.mpx),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            StageSurface(
                onClick = { onSelect(i) },
                radius = 11.mpx,
                modifier = Modifier.height(48.mpx).focusRequester(optionFocus[i]),
                idle = if (on) Modifier.background(LocalStagePalette.current.segmentOn, RoundedCornerShape(11.mpx)) else Modifier,
            ) { focused ->
                val color = when {
                    focused -> a.onAccent
                    on -> StageColors.Text
                    else -> StageColors.Muted
                }
                Row(
                    Modifier.padding(horizontal = 14.mpx),
                    horizontalArrangement = Arrangement.spacedBy(8.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    icons.getOrNull(i)?.let { StageIcon(it, color, 22.mpx) }
                    Text(label, style = stageText(22, 600), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Tags and playlist marks
// ---------------------------------------------------------------------------------------------

/**
 * A provider or quality tag after a name ("HD", "4K"): small muted text and nothing round it. [tint] makes it
 * a coloured badge ("IN USE", "UP TO DATE"). [onAccent] is its colour inside a focused item.
 */
@Composable
fun StageTag(text: String, onAccent: Color? = null, tint: Color? = null) {
    Text(
        text,
        style = if (tint == null) stageText(22, 500) else stageText(20, 700),
        color = if (onAccent != null) StageColors.Muted else tint ?: StageColors.TagText,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = if (tint == null) Modifier else {
            Modifier.background(tint.copy(alpha = 0.2f), RoundedCornerShape(StageRadii.Tag)).padding(horizontal = 9.mpx, vertical = 3.mpx)
        },
    )
}

/** `.pm`: which playlist a row comes from, outlined in that playlist's colour (see [PlaylistMark]). */
@Composable
fun StagePlaylistMark(mark: PlaylistMark) {
    val shape = RoundedCornerShape(7.mpx)
    val color = mark.shownColor
    Box(
        Modifier
            .height(28.mpx)
            .defaultMinSize(minWidth = 34.mpx)
            .drawBehind { drawPlaylistMarkRing(color) }
            .clip(shape)
            .padding(horizontal = 6.mpx),
        contentAlignment = Alignment.Center,
    ) {
        Text(mark.text, style = stageText(20, 700), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The outline of a [StagePlaylistMark], around what it is drawn in. */
internal fun DrawScope.drawPlaylistMarkRing(color: Color) = drawInnerRing(color, 1.5f * 1.mpx.toPx(), 7.mpx.toPx())

/** The mark's colour as shown: the pastel marks are darkened in light (`.mine.light .pm`, brightness .72) to read on white. */
val PlaylistMark.shownColor: Color
    @Composable
    @androidx.compose.runtime.ReadOnlyComposable
    get() = shownOn(LocalStagePalette.current)

internal fun PlaylistMark.shownOn(palette: StagePalette): Color =
    if (palette.isLight) Color(color.red * 0.72f, color.green * 0.72f, color.blue * 0.72f, color.alpha) else color

// ---------------------------------------------------------------------------------------------
// Rows, menus, sheets
// ---------------------------------------------------------------------------------------------

/**
 * A Stage list row: nothing when idle, FX when focused. Channel rows are 84 high with 20 px padding,
 * settings rows 84 with 22, Movies list rows 118 with 16 — the caller passes its own.
 */
@Composable
fun StageRow(
    onClick: () -> Unit,
    height: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 20.mpx,
    gap: Dp = 18.mpx,
    onLongClick: (() -> Unit)? = null,
    /** The episode list's `.dl` rows are 24. */
    radius: Dp = StageRadii.Row,
    /** Leading artwork kept outside the focus palette provider so focus steps do not recompose it. */
    picture: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable RowScope.(focused: Boolean) -> Unit,
) {
    StageSurface(
        onClick = onClick,
        radius = radius,
        modifier = modifier.height(height),
        focusStyle = StageFocus.FX,
        onLongClick = onLongClick,
        providePalette = picture == null,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (picture == null) {
                content(focused)
            } else {
                picture()
                StageFocusPalette(focused) { content(focused) }
            }
        }
    }
}

/** `.menu`: the options / picker panel (☰ menus, sort pickers, the playlist switcher). */
@Composable
fun StageMenu(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .stageGlass(StageRadii.Menu, overContent = true)
            .padding(start = 12.mpx, end = 12.mpx, top = 22.mpx, bottom = 14.mpx),
        content = content,
    )
}

/** The menu's heading: optional leading art, the title and a muted line. */
@Composable
fun StageMenuHeader(title: String, subtitle: String?, leading: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.padding(start = 14.mpx, end = 14.mpx, bottom = 14.mpx),
        horizontalArrangement = Arrangement.spacedBy(14.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column {
            Text(title, style = stageText(32, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Spacer(Modifier.height(2.mpx))
                Text(subtitle, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * `.menu .mg` / `.sheet .grp`: a dim group label ("WATCH", "GROUPS · DE"). The text is passed in
 * capitals; upper-casing in code would break Turkish (i → İ).
 */
@Composable
fun StageGroupLabel(text: String, sheet: Boolean = false) {
    Text(
        text,
        style = stageText(20, 700, 0.06.em),
        color = StageColors.Dim,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = if (sheet) {
            Modifier.padding(start = 16.mpx, end = 16.mpx, top = 14.mpx, bottom = 6.mpx)
        } else {
            Modifier.padding(start = 14.mpx, end = 14.mpx, top = 12.mpx, bottom = 5.mpx)
        },
    )
}

/**
 * A menu item: 60 high in 26 px, an icon, an optional dim value on the right ("7 days") or an accent ✓ when
 * [checked]. [enabled] = false dims it to 45% ("Record from catch-up").
 */
@Composable
fun StageMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: OwnTVIcon? = null,
    iconFilled: Boolean = false,
    value: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    /** Drawn where the icon goes, for rows that lead with something else (a playlist mark). */
    leading: (@Composable () -> Unit)? = null,
) {
    val a = stageAccent
    StageSurface(
        onClick = onClick,
        radius = StageRadii.MenuItem,
        modifier = modifier.fillMaxWidth().height(60.mpx).alpha(if (enabled) 1f else 0.45f),
        enabled = enabled,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.mpx),
            horizontalArrangement = Arrangement.spacedBy(18.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = if (focused) a.onAccent else null
            if (icon != null) StageIcon(icon, on ?: StageColors.Muted, 28.mpx, iconFilled)
            leading?.invoke()
            Text(text, style = stageText(26, 500), color = on ?: StageColors.MenuItemText, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (value != null) Text(value, style = stageText(22, 500), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (checked) StageIcon(OwnTVIcon.CHECK, on ?: a.accent, 28.mpx)
        }
    }
}

/**
 * A row of a sheet: 56 high in 26 px. The chosen one has accent text and a dot before it. [tags] follow the name; [count] and then [trailing] (the playlist mark) sit on the right.
 */
@Composable
fun StageSheetItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: OwnTVIcon? = null,
    count: String? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    /** 2 lets a long name wrap instead of being cut; the row then grows past 56. */
    maxLines: Int = 1,
    tags: (@Composable RowScope.(focused: Boolean) -> Unit)? = null,
    trailing: (@Composable RowScope.(focused: Boolean) -> Unit)? = null,
) {
    val a = stageAccent
    StageSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        radius = StageRadii.SheetItem,
        modifier = modifier.fillMaxWidth().then(if (maxLines > 1) Modifier.heightIn(min = 56.mpx) else Modifier.height(56.mpx)),
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.mpx, vertical = if (maxLines > 1) 8.mpx else 0.mpx),
            horizontalArrangement = Arrangement.spacedBy(14.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = if (focused) a.onAccent else null
            // The dot has `margin-right: -4px`: a 3 px slot it overflows, so it sits 10 px from the text.
            if (selected && !focused) {
                Box(Modifier.width(3.mpx).wrapContentWidth(Alignment.Start, unbounded = true)) { StageSelectedDot() }
            }
            if (icon != null) StageIcon(icon, on ?: if (selected) a.accent else StageColors.Muted, 26.mpx)
            val label = @Composable { m: Modifier ->
                Text(
                    text,
                    style = stageText(26, 500),
                    color = on ?: if (selected) a.accent else StageColors.ItemText,
                    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
                    modifier = m,
                )
            }
            if (maxLines > 1) {
                // Wrapping names get the full width: the tags move to their own line underneath.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.mpx)) {
                    label(Modifier)
                    if (tags != null) Row(horizontalArrangement = Arrangement.spacedBy(8.mpx)) { tags(this, focused) }
                }
            } else {
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    label(Modifier.weight(1f, fill = false))
                    tags?.invoke(this, focused)
                }
            }
            if (count != null) Text(count, style = stageText(22, 500), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing?.invoke(this, focused)
        }
    }
}

/**
 * A page in the list beside Library and Settings: 60 high, an icon, the name, the [value] dim on the right
 * ([warn] = amber with a ⚠). The open one has accent text and the bar.
 */
@Composable
fun StageGroupItem(
    text: String,
    icon: OwnTVIcon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    selected: Boolean = false,
    warn: Boolean = false,
) {
    val a = stageAccent
    StageSurface(
        onClick = onClick,
        radius = StageRadii.Row,
        modifier = modifier.fillMaxWidth().height(60.mpx),
        idle = if (selected) Modifier.stageSelectedBar(a.accent, 11.mpx) else Modifier,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.mpx),
            horizontalArrangement = Arrangement.spacedBy(16.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = if (focused) a.onAccent else null
            StageIcon(icon, on ?: if (selected) a.accent else StageColors.Muted, 28.mpx)
            Text(text, style = stageText(26, 500), color = on ?: if (selected) a.accent else StageColors.ItemText,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (value != null) {
                val c = if (warn) StageColors.Warn else StageColors.Dim
                Row(horizontalArrangement = Arrangement.spacedBy(5.mpx), verticalAlignment = Alignment.CenterVertically) {
                    if (warn) StageIcon(OwnTVIcon.WARNING, c, 22.mpx)
                    Text(value, style = stageText(22, 500), color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * A card on the panel colour, padding 24 (Library's pages, Settings' group cards). With [onClick] it is
 * focusable; without, a plain card. [focusedLook] outlines a card whose own buttons hold the focus
 * (Back up now).
 */
@Composable
fun StageTile(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    focusedLook: Boolean = false,
    padding: Dp = 24.mpx,
    content: @Composable ColumnScope.(focused: Boolean) -> Unit,
) {
    val r = StageRadii.Sheet
    val idle = Modifier.background(StageColors.Panel, RoundedCornerShape(r))
    if (onClick == null) {
        Column(
            modifier.then(if (focusedLook) Modifier.stageFocusLook(StageFocus.FX, r) else idle).padding(padding),
        ) { content(focusedLook) }
    } else {
        StageSurface(onClick = onClick, radius = r, modifier = modifier, focusStyle = StageFocus.FX, idle = idle, contentAlignment = Alignment.TopStart) { focused ->
            Column(Modifier.padding(padding)) { content(focused) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Posters, stepper, switch
// ---------------------------------------------------------------------------------------------

/** How far the focus fill reaches past a picture card on every side. Lists leave at least this much room. */
val PictureCardOutset = 10.mpx

/** The room beside a small card: a row of them starts this close to the edge that cuts it off. */
private val SmallCardSide = 12.mpx

/** As far as the fill may come to the next card. */
private val CardSide = 20.mpx

private val PosterShape = RoundedCornerShape(StageRadii.Poster)
private val IdlePosterFrame = Modifier.clip(PosterShape)

/**
 * The base of every picture card: the focus fill lies behind the picture and its title as one card. In focus the
 * picture comes forward and the fill with it; the title stands still. [picture] and [overlay] sit outside the focus
 * palette provider so focus moves recompose only the texts below the picture, not the artwork.
 */
@Composable
private fun PictureCard(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    width: Dp,
    height: Dp,
    modifier: Modifier,
    side: Dp = CardSide,
    pictureUsesFocusPalette: Boolean = true,
    picture: @Composable BoxScope.() -> Unit,
    overlay: (@Composable BoxScope.(focused: Boolean, lift: PictureLift) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val lift = rememberPictureLift(focused)
    // One layer for both, and round the picture as a whole: the rating, the heart and the bar come along.
    val frame = if (!lift.isTouched) IdlePosterFrame else remember(lift) {
        Modifier.posterFrame(lift, PosterShape)
    }
    val palette = LocalStagePalette.current
    Column(
        modifier
            .width(width)
            .then(
                if (focused) {
                    val fill = palette.focusFill
                    Modifier.drawBehind {
                        val out = PictureCardOutset.toPx()
                        val grown = PictureLift.GROWS * lift.up
                        val beside = (out + width.toPx() * grown / 2).coerceAtMost(side.toPx())
                        val above = out + height.toPx() * grown * PictureLift.STILL
                        drawRoundRect(
                            fill, topLeft = Offset(-beside, -above), size = Size(size.width + beside * 2, size.height + above + out),
                            cornerRadius = CornerRadius(StageRadii.Poster.toPx() + out * 0.6f),
                        )
                    }
                } else Modifier,
            )
            .onFocusChanged { focused = it.isFocused }
            .stageClickable(true, onClick, onLongClick),
    ) {
        Box(Modifier.size(width, height).then(frame)) {
            PictureFocusScope(focused, pictureUsesFocusPalette) { picture() }
            overlay?.invoke(this, focused, lift)
        }
        CompositionLocalProvider(LocalStagePalette provides if (focused) palette.onFocus else palette) { content() }
    }
}

/** What lies on a picture: near-black in both themes, so it reads over any artwork. */
private val PictureBadge = Color(10, 13, 13).copy(alpha = 0.92f)

/** How far a title has been watched, along its picture's bottom. */
@Composable
private fun BoxScope.PictureProgress(progress: Float?, accent: Color) {
    if (progress == null || progress <= 0f) return
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(8.mpx).background(Color.Black.copy(alpha = 0.6f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(8.mpx).background(accent))
    }
}

/** The ✓ of something watched to the end. */
@Composable
private fun PictureWatched(accent: Color, modifier: Modifier) {
    Box(modifier.size(36.mpx).background(PictureBadge, CircleShape), contentAlignment = Alignment.Center) {
        StageIcon(OwnTVIcon.CHECK, accent, 24.mpx)
    }
}

/** The heart on the picture of a favourite. */
@Composable
private fun PictureHeart(modifier: Modifier) {
    Box(modifier.size(44.mpx).background(PictureBadge, PosterShape), contentAlignment = Alignment.Center) {
        StageIcon(OwnTVIcon.FAVORITE, StagePalette.Dark.favorite, 28.mpx, filled = true)
    }
}

/**
 * A poster card: the artwork, with the focus the rating chip in its corner, and the title below it on two lines, so
 * "The Lord of the Rings: The Two Towers" can be told from the next one. [width] and [height] are the
 * artwork's; the focus fill reaches [PictureCardOutset] further.
 */
@Composable
fun StagePoster(
    title: String,
    onClick: () -> Unit,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    rating: String? = null,
    onLongClick: (() -> Unit)? = null,
    /** Smaller posters: a 24 px title and the smaller chip. */
    compact: Boolean = false,
    /** A muted line under a one-line title ("Movie"). */
    line: String? = null,
    /** How far the title has been watched. */
    progress: Float? = null,
    /** A finished title: the ✓ badge in the top corner instead of a bar. */
    watched: Boolean = false,
    /** A favourite: the red heart in the bottom corner. */
    favorite: Boolean = false,
    /** Something new about the title ("3 new"), in the corner across from the heart. */
    label: PosterLabel? = null,
    /** Set false when [artwork] handles its own focus tinting (e.g. VodPosterArt) so focus steps do not recompose it. */
    artworkUsesFocusPalette: Boolean = true,
    artwork: @Composable BoxScope.() -> Unit,
) {
    val accent = stageAccent.accent
    PictureCard(
        onClick, onLongClick, width, height, modifier,
        side = if (compact) SmallCardSide else CardSide,
        pictureUsesFocusPalette = artworkUsesFocusPalette,
        picture = artwork,
        overlay = { focused, lift ->
            // A title that gets its heart in the menu it was opened from, not one that comes in with it.
            val heart = if (lift.isTouched) Modifier.popsWith(favorite, plays = true) else Modifier
            // Only on the one in focus: on all of them the numbers are louder than the pictures.
            if (rating != null) StageRatingChip(rating, Modifier.padding(8.mpx), small = compact, focused = focused)
            if (watched) PictureWatched(accent, Modifier.align(Alignment.TopEnd).padding(8.mpx))
            if (favorite) PictureHeart(Modifier.align(Alignment.BottomEnd).padding(start = 8.mpx, top = 8.mpx, end = 8.mpx, bottom = 14.mpx).then(heart))
            // It leaves the heart its corner, also with large text, and flips to focus ink/fill on focus.
            if (label != null) {
                StageFocusPalette(focused) {
                    StagePosterLabel(
                        label,
                        Modifier.align(Alignment.BottomStart).padding(start = 8.mpx, end = if (favorite) 60.mpx else 8.mpx, bottom = 14.mpx),
                    )
                }
            }
            if (!watched) PictureProgress(progress, accent)
        },
    ) {
        Spacer(Modifier.height(10.mpx))
        val lines = if (line == null) 2 else 1
        Text(
            title,
            style = stageText(if (compact) 24 else 26, 600).copy(lineHeight = (if (compact) 29 else 31).mpxSp),
            color = StageColors.Text,
            minLines = lines,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
        )
        if (line != null) Text(line, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** `.ep.w`: a watched episode's still at saturate(.55) brightness(.72). */
private val WatchedFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply {
        setToSaturation(0.55f)
        timesAssign(ColorMatrix().apply { setToScale(0.72f, 0.72f, 0.72f, 1f) })
    },
)

/**
 * An episode: the 16:9 still with its number in the corner, a ✓ for a watched one (its still dimmed), the bar
 * for one in progress, then the title and the muted line ("Jan 21, 2024 · 24 min · 12 min left"). [artwork]
 * gets the watched filter to apply to its image.
 */
@Composable
fun StageEpisode(
    title: String,
    line: String?,
    number: String,
    watched: Boolean,
    progress: Float?,
    onClick: () -> Unit,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    artworkUsesFocusPalette: Boolean = true,
    artwork: @Composable BoxScope.(ColorFilter?) -> Unit,
) {
    val accent = stageAccent.accent
    PictureCard(
        onClick, onLongClick, width, height, modifier,
        pictureUsesFocusPalette = artworkUsesFocusPalette,
        picture = {
            artwork(if (watched) WatchedFilter else null)
            Text(
                number,
                style = stageText(22, 700),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .padding(8.mpx)
                    .height(36.mpx)
                    .defaultMinSize(minWidth = 36.mpx)
                    .background(PictureBadge, RoundedCornerShape(StageRadii.Plate))
                    .padding(horizontal = 9.mpx)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
            if (watched) PictureWatched(accent, Modifier.align(Alignment.TopEnd).padding(8.mpx)) else PictureProgress(progress, accent)
        },
    ) {
        Spacer(Modifier.height(10.mpx))
        Text(title, style = stageText(26, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line != null) Text(line, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Two choices side by side in a menu ("Oldest first | Newest first"). The current one has accent text on an
 * accent-18% fill.
 */
@Composable
fun StageMenuChoice(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Attached to the current choice, so a menu can open on it. */
    focusRequester: FocusRequester? = null,
) {
    val a = stageAccent
    Row(
        modifier.fillMaxWidth().padding(start = 8.mpx, end = 8.mpx, top = 4.mpx, bottom = 8.mpx),
        horizontalArrangement = Arrangement.spacedBy(8.mpx),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val r = StageRadii.MenuItem
            StageSurface(
                onClick = { onSelect(i) },
                radius = r,
                modifier = Modifier.weight(1f).height(54.mpx).then(if (on && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
                idle = Modifier.background(if (on) a.accent.copy(alpha = 0.18f) else StageColors.ControlFill, RoundedCornerShape(r)),
                contentAlignment = Alignment.Center,
            ) { focused ->
                Text(
                    label,
                    style = stageText(22, 600),
                    color = if (focused) a.onAccent else if (on) a.accent else StageColors.Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "★ 7.8" on near-black in the poster's top corner. Shown only while [focused]. */
@Composable
fun StageRatingChip(rating: String, modifier: Modifier = Modifier, small: Boolean = false, focused: Boolean = true) {
    if (!focused) return
    Row(
        modifier
            .height(if (small) 32.mpx else 36.mpx)
            .defaultMinSize(minWidth = if (small) 66.mpx else 76.mpx)
            .background(PictureBadge, RoundedCornerShape(StageRadii.Plate))
            .padding(horizontal = 10.mpx),
        horizontalArrangement = Arrangement.spacedBy(6.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StageIcon(OwnTVIcon.STAR, StageColors.RatingStar, 18.mpx, filled = true)
        Text(rating, style = stageText(if (small) 20 else 22, 600), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * `.stp`: "− 90% +" inside a settings row. The row owns focus and ◀ ▶ change the value ("controls
 * inside the rows"). With [onStep], a touch or air-mouse tap on "−" / "+" steps that way: the buttons
 * take no focus, so the D-pad still treats the row as one control, and the tap is consumed here, so
 * the row's own click (which steps up) does not fire as well.
 */
@Composable
fun StageStepper(value: String, onStep: ((Int) -> Unit)? = null) {
    val step by rememberUpdatedState(onStep)
    fun tap(dir: Int) = if (onStep == null) Modifier else Modifier.pointerInput(dir) {
        detectTapGestures { step?.invoke(dir) }
    }
    Row(
        Modifier
            .background(StageColors.ControlFill, RoundedCornerShape(13.mpx))
            .padding(4.mpx),
        horizontalArrangement = Arrangement.spacedBy(4.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.mpx).then(tap(-1)), contentAlignment = Alignment.Center) {
            Text("−", style = stageText(26, 600), color = StageColors.Muted)
        }
        Text(
            value,
            style = stageText(24, 600),
            color = StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(min = 72.mpx),
        )
        Box(Modifier.size(38.mpx).then(tap(1)), contentAlignment = Alignment.Center) {
            Text("+", style = stageText(26, 600), color = StageColors.Muted)
        }
    }
}

/** `.sw2`: 56×32 switch, display only like [StageStepper]. */
@Composable
fun StageSwitch(on: Boolean) {
    val progress = selectionProgress(on)
    val accent = stageAccent.accent
    val off = StageColors.Ink.copy(alpha = 0.14f)
    val palette = LocalStagePalette.current
    Box(Modifier.size(56.mpx, 32.mpx).drawBehind {
        val t = progress.value
        val r = size.height / 2f
        drawRoundRect(lerp(off, accent, t), cornerRadius = CornerRadius(r))
        val travel = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 1f - t else t
        val x = r + (size.width - 2f * r) * travel
        // Stretch the knob in the direction of travel, then round it off at either stop.
        val ry = 12.mpx.toPx()
        val rx = ry + 3.mpx.toPx() * (4f * t * (1f - t))
        val knob = if (palette.focused) palette.focusFill else lerp(palette.knobOff, Color.White, t)
        drawRoundRect(knob, Offset(x - rx, r - ry), Size(2f * rx, 2f * ry), CornerRadius(ry))
    })
}

/** Only a change of value moves. A row first entering the viewport is already settled. */
@Composable
internal fun selectionProgress(on: Boolean): State<Float> =
    androidx.compose.animation.core.animateFloatAsState(
        if (on) 1f else 0f,
        androidx.compose.animation.core.tween(pageMotionMs(195), easing = PageMotion.Ease),
        label = "selection",
    )

/** The tile behind a channel logo or a missing picture (`#0f1518`); ink 6% on the light page. */
val stageStillBack: Color
    @Composable
    @androidx.compose.runtime.ReadOnlyComposable
    get() = stageStillBackOf(LocalStagePalette.current, focused = false)

internal fun stageStillBackOf(palette: StagePalette, focused: Boolean): Color {
    val p = if (focused) palette.onFocus else palette
    return if (p.isLight) p.ink.copy(alpha = 0.06f) else Color(0xFF0F1518)
}

/** Draws [stageStillBackOf] in the draw phase so focus moves tint the still fill without recomposing artwork. */
@Composable
internal fun Modifier.stageStillBackground(): Modifier {
    val palette = LocalStagePalette.current
    val focused = LocalPictureFocus.current
    return drawBehind { drawRect(stageStillBackOf(palette, focused.value)) }
}

/** Muted placeholder glyph ink for untitled missing artwork, matching [StagePalette.onFocus] on focus. */
internal fun placeholderIconColor(palette: StagePalette, focused: Boolean): Color =
    (if (focused) palette.onFocus else palette).dim

/** Measures at most so wide that [room] is left for what comes after it in the row. */
internal fun Modifier.leaveRoom(room: Dp) = layout { measurable, constraints ->
    val width = if (constraints.hasBoundedWidth) (constraints.maxWidth - room.roundToPx()).coerceAtLeast(constraints.minWidth) else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(maxWidth = width))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}
