package tv.own.owntv.features.look

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.color
import tv.own.owntv.ui.stage.StageKeyHints
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The room the strip takes, in pixels of the design. */
internal const val STRIP_WIDTH = 1200

/** Free under the strip and under the bar. */
internal const val STRIP_BOTTOM = 20

private const val ROW = 44
private const val NAME = 204
private const val FIRST = 204
private const val DOT_PLACE = 46
private const val FADED = 0.45f

/**
 * All the choices of a look over an example: a row for each of [options], with its values beside it. It only shows:
 * [look] has the values, and [option] is the row the keys are on, or null when they are somewhere else. Whoever shows it
 * has the focus and the keys, for example with [LookChooser]; [lookOptionName] and [lookOptionValue] are for the screen
 * reader there.
 *
 * [hints] stand at the end of the last row, [still] after its values. The text does not grow with the text size of the
 * user: the row with the colors has no room left.
 */
@Composable
fun LookStrip(
    look: LookChoice,
    option: LookOption?,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    still: String? = null,
    options: List<LookOption> = LookOption.entries,
) = OverExample(modifier) {
    Box(Modifier.width(STRIP_WIDTH.mpx).lies().padding(start = 28.mpx, end = 26.mpx, top = 12.mpx, bottom = 12.mpx)) {
        Column {
            options.forEach { row ->
                val isOpen = row.isOpen(look)
                Row(
                    Modifier.fillMaxWidth().height(ROW.mpx).then(if (isOpen) Modifier else Modifier.alpha(FADED)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(row.labelRes), style = stageText(24, if (row == option) 600 else 500),
                        color = if (row == option) StageColors.Text else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(NAME.mpx).padding(end = 12.mpx),
                    )
                    Values(row, row.placeIn(look), row == option)
                    if (row == options.last() && still != null && isOpen) Name(still)
                }
            }
        }
        // They belong to the whole strip, so they stay when the row fades.
        StageKeyHints(hints, Modifier.align(Alignment.BottomEnd).padding(bottom = 3.mpx), maxLines = 1)
    }
}

/** The keys while an example fills the screen, in the place of the strip. */
@Composable
fun LookBar(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) = OverExample(modifier) {
    Box(Modifier.height(60.mpx).lies().padding(horizontal = 24.mpx), contentAlignment = Alignment.CenterStart) { StageKeyHints(hints, maxLines = 1) }
}

/** The keys of [LookBar]: another example, and back to choosing. */
@Composable
fun lookBarHints(): List<Pair<String, String>> {
    val direction = LocalLayoutDirection.current
    // The two arrows stand on the cap as they lie on the remote.
    val arrows = listOf(HorizontalDirection.START, HorizontalDirection.END).map { it.arrow(direction) }.let { if (direction == LayoutDirection.Rtl) it.reversed() else it }
    return listOf(
        arrows.joinToString(" ") to stringResource(R.string.settings_look_other),
        stringResource(R.string.common_ok) to stringResource(R.string.settings_look_continue),
    )
}

/** What a screen reader calls a row. */
@Composable
fun lookOptionName(option: LookOption): String = stringResource(option.labelRes)

/** The value of a row and its place, as a screen reader says it: "Orange, 3 of 13". */
@Composable
fun lookOptionValue(option: LookOption, look: LookChoice): String {
    val place = option.placeIn(look)
    return stringResource(R.string.settings_look_place, stringResource(option.valueRes[place]), formatCount(place + 1), formatCount(option.size))
}

/** The strip is opaque, so nothing on it has to stand out from the picture; and its text has one size. */
@Composable
private fun OverExample(modifier: Modifier, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLook provides LookChoice(), LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
        Box(modifier) { content() }
    }
}

@Composable
private fun Modifier.lies(): Modifier {
    val shape = RoundedCornerShape(18.mpx)
    return background(StageColors.Raised, shape).border(2.mpx, StageColors.LineStrong, shape)
}

@Composable
private fun Values(option: LookOption, chosen: Int, hasKeys: Boolean) {
    val names = option.valueRes
    val isColor = option == LookOption.HUE || option == LookOption.SECOND
    if (!isColor) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.mpx)) { names.forEachIndexed { i, name -> Value(name, i == chosen, hasKeys) } }
        return
    }
    Value(names[0], chosen == 0, hasKeys, width = FIRST.mpx, dot = option == LookOption.HUE)
    Spacer(Modifier.width(8.mpx))
    Dots(chosen - 1, hasKeys)
    if (chosen > 0) Name(stringResource(names[chosen]))
}

@Composable
private fun Name(text: String) =
    Text(text, style = stageText(24, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.mpx))

/** One value in words. With [dot] the accent of the app stands before it. */
@Composable
private fun Value(name: Int, isChosen: Boolean, hasKeys: Boolean, width: Dp = Dp.Unspecified, dot: Boolean = false) {
    val palette = LocalStagePalette.current
    val accent = stageAccent.accent
    Row(
        (if (width == Dp.Unspecified) Modifier else Modifier.width(width)).height(40.mpx)
            .then(if (isChosen) Modifier.background(chosenFill(hasKeys), RoundedCornerShape(11.mpx)) else Modifier)
            .padding(horizontal = if (width == Dp.Unspecified) 18.mpx else 8.mpx),
        horizontalArrangement = Arrangement.spacedBy(10.mpx, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) Box(Modifier.size(22.mpx).background(accent, CircleShape))
        Text(
            stringResource(name), style = stageText(24, 600), color = if (!isChosen) palette.muted else if (hasKeys) palette.focusInk else palette.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun chosenFill(hasKeys: Boolean) = LocalStagePalette.current.let { if (hasKeys) it.focusFill else it.ink.copy(alpha = 0.12f) }

/** The twelve colors, painted at once. */
@Composable
private fun Dots(chosen: Int, hasKeys: Boolean) {
    val isLight = LocalStagePalette.current.isLight
    val fill = chosenFill(hasKeys)
    val hues = LookHue.entries
    Box(
        Modifier.size((DOT_PLACE * hues.size).mpx, 40.mpx).drawBehind {
            val place = size.width / hues.size
            hues.forEachIndexed { i, hue ->
                val left = place * if (layoutDirection == LayoutDirection.Rtl) hues.size - 1 - i else i
                if (i == chosen) drawRoundRect(fill, Offset(left, 0f), Size(place, size.height), CornerRadius(11.mpx.toPx()))
                drawCircle(hue.color(isLight), 15.mpx.toPx(), Offset(left + place / 2, size.height / 2))
            }
        },
    )
}
