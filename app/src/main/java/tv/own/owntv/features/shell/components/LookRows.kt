package tv.own.owntv.features.shell.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.features.settings.PickerDialog
import tv.own.owntv.features.settings.SettingValue
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookMovement
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookPreferences
import tv.own.owntv.ui.look.LookStrength
import tv.own.owntv.ui.look.color
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.animationsOn
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The rows for the picture behind the screens. Without a pattern there is no color to choose. */
@Composable
internal fun lookRows(ui: SettingsUi, prefs: LookPreferences = koinInject()): List<RootRow> {
    val look by prefs.choice.collectAsStateWithLifecycle()
    val pattern = RootRow(
        "look_pattern", OwnTVIcon.IMAGE,
        title = stringResource(R.string.settings_look_pattern), desc = stringResource(R.string.settings_look_pattern_line),
        chip = stringResource(look.pattern.labelRes),
        onClick = { prefs.set(look.copy(pattern = LookPattern.entries.after(look.pattern))) },
    )
    if (look.pattern == LookPattern.NONE) return listOf(pattern)
    return listOf(
        pattern,
        RootRow(
            "look_motion", OwnTVIcon.MOTION,
            title = stringResource(R.string.settings_look_motion),
            desc = stringResource(if (animationsOn) R.string.settings_look_motion_line else R.string.settings_look_motion_line_off),
            chip = stringResource(look.movement.labelRes),
            onClick = { prefs.set(look.copy(movement = LookMovement.entries.after(look.movement))) },
        ),
        RootRow(
            "look_color", OwnTVIcon.PALETTE,
            title = stringResource(R.string.settings_look_color), desc = stringResource(R.string.settings_look_color_line),
            chip = stringResource(look.hue?.labelRes ?: R.string.settings_look_accent),
            onClick = { ui.open(SettingsDialog.LOOK_COLOR, "look_color") },
        ),
        RootRow(
            "look_second", OwnTVIcon.PALETTE,
            title = stringResource(R.string.settings_look_second), desc = stringResource(R.string.settings_look_second_line),
            chip = stringResource(look.second?.labelRes ?: R.string.settings_look_automatic),
            onClick = { ui.open(SettingsDialog.LOOK_SECOND, "look_second") },
        ),
        RootRow(
            "look_strength", OwnTVIcon.GLOW,
            title = stringResource(R.string.settings_look_strength), desc = stringResource(R.string.settings_look_strength_line),
            chip = stringResource(look.strength.labelRes),
            onClick = { prefs.set(look.copy(strength = LookStrength.entries.after(look.strength))) },
        ),
    )
}

/** How those rows draw their value: segments for the pattern, the motion and the strength, a dot and a name for a color. */
@Composable
internal fun lookExtras(prefs: LookPreferences = koinInject()): Map<String, RowExtra> {
    val look by prefs.choice.collectAsStateWithLifecycle()
    return mapOf(
        "look_pattern" to RowExtra(SettingValue.Segmented(LookPattern.entries.map { stringResource(it.labelRes) }, look.pattern.ordinal)),
        "look_motion" to RowExtra(SettingValue.Segmented(LookMovement.entries.map { stringResource(it.labelRes) }, look.movement.ordinal)),
        "look_strength" to RowExtra(SettingValue.Segmented(LookStrength.entries.map { stringResource(it.labelRes) }, look.strength.ordinal)),
        "look_color" to RowExtra(SettingValue.Custom {
            HueValue(look.hue?.swatch() ?: stageAccent.accent, stringResource(look.hue?.labelRes ?: R.string.settings_look_accent))
        }),
        "look_second" to RowExtra(SettingValue.Custom {
            HueValue(look.second?.swatch(), stringResource(look.second?.labelRes ?: R.string.settings_look_automatic))
        }),
    )
}

@Composable
private fun HueValue(color: Color?, name: String) {
    if (color != null) Box(Modifier.size(32.mpx).background(color, CircleShape).border(2.mpx, StageColors.LineStrong, CircleShape))
    Text(name, style = stageText(26, 500), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.mpx))
}

/** The color, or with [second] the second color. The first choice is the one that needs no choosing. */
@Composable
internal fun LookHueDialog(second: Boolean, onClose: () -> Unit, prefs: LookPreferences = koinInject()) {
    val look by prefs.choice.collectAsStateWithLifecycle()
    val accent = stageAccent.accent
    PickerDialog(
        title = stringResource(if (second) R.string.settings_look_second else R.string.settings_look_color),
        subtitle = stringResource(if (second) R.string.settings_look_second_line else R.string.settings_look_color_line),
        options = listOf("" to stringResource(if (second) R.string.settings_look_automatic else R.string.settings_look_accent)) +
            LookHue.entries.map { it.name to stringResource(it.labelRes) },
        selected = (if (second) look.second else look.hue)?.name.orEmpty(),
        onSelect = { name ->
            val hue = LookHue.entries.firstOrNull { it.name == name }
            prefs.set(if (second) look.copy(second = hue) else look.copy(hue = hue))
            onClose()
        },
        onDismiss = onClose,
        optionPreview = { name ->
            val color = LookHue.entries.firstOrNull { it.name == name }?.swatch() ?: accent.takeIf { !second }
            if (color != null) Box(Modifier.padding(top = 8.mpx).width(160.mpx).height(12.mpx).background(color, CircleShape))
        },
    )
}

@Composable
private fun LookHue.swatch(): Color = color(LocalStagePalette.current.isLight)

private fun <T> List<T>.after(now: T): T = this[(indexOf(now) + 1) % size]

@get:StringRes
private val LookPattern.labelRes: Int
    get() = when (this) {
        LookPattern.NONE -> R.string.settings_look_none
        LookPattern.SILK -> R.string.settings_look_silk
        LookPattern.GLOW -> R.string.settings_look_glow
        LookPattern.RIBBED -> R.string.settings_look_ribbed
    }

@get:StringRes
private val LookMovement.labelRes: Int
    get() = when (this) {
        LookMovement.MOVING -> R.string.settings_look_moving
        LookMovement.STILL -> R.string.settings_look_still
    }

@get:StringRes
private val LookStrength.labelRes: Int
    get() = when (this) {
        LookStrength.CALM -> R.string.settings_look_calm
        LookStrength.NORMAL -> R.string.settings_look_normal
        LookStrength.STRONG -> R.string.settings_look_strong
    }

@get:StringRes
private val LookHue.labelRes: Int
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
