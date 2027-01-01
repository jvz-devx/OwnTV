package tv.own.owntv.features.shell.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.features.settings.LocalSettingsPanel
import tv.own.owntv.features.settings.SettingHelp
import tv.own.owntv.features.settings.SettingValue
import tv.own.owntv.features.settings.hintsBesideColumn
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageSwitch
import tv.own.owntv.ui.theme.*

/** Use the same actions, help and pin order as the settings rows, including conditional video pins. */
@Composable
internal fun QuickTiles(
    rows: List<RootRow>, extras: Map<String, RowExtra>, ui: SettingsUi, onMenu: (RootRow) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = StageGap)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = ((maxWidth + StageGap) / (360.mpx * scale + StageGap)).toInt().coerceIn(1, 3)
        val tile = Modifier.width((maxWidth - StageGap * (columns - 1)) / columns - 1.mpx)
        Column(verticalArrangement = Arrangement.spacedBy(StageGap)) {
            rows.chunked(columns).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(StageGap)) {
                    line.forEach { row ->
                        key(row.key) {
                            RootRowStage(row, pinned = false, inQuick = true, extra = extras[row.key],
                                onLongClick = { onMenu(row) }, focus = ui.rowFocus(row.key), modifier = tile)
                        }
                    }
                }
            }
        }
    }
}

private val StageGap = 18.mpx

@Composable
internal fun QuickTile(
    icon: OwnTVIcon, title: String, value: SettingValue?, focus: FocusRequester, modifier: Modifier,
    onClick: () -> Unit, onLongClick: () -> Unit, helpOf: @Composable () -> SettingHelp,
) {
    val panel = LocalSettingsPanel.current
    val accent = stageAccent
    val on = (value as? SettingValue.Switch)?.on
    val lit = on != false
    val surface = StageColors.Raised
    val shape = RoundedCornerShape(24.mpx)
    val wash = remember(surface, accent, lit) {
        Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(surface, accent.accent, if (lit) .14f else .035f), surface))
    }
    var held by remember { mutableLongStateOf(-1000L) }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    StageSurface(
        onClick = {
            if (SystemClock.uptimeMillis() - held > 800) {
                panel?.opener = focus
                onClick()
            }
        },
        onLongClick = { held = SystemClock.uptimeMillis(); onLongClick() },
        modifier = modifier.height(236.mpx * scale),
        radius = 24.mpx,
        idle = Modifier.background(wash, shape),
    ) { focused ->
        if (focused && panel != null) {
            val help = helpOf()
            val ok = stringResource(R.string.common_ok)
            SideEffect { panel.show(help.copy(hints = hintsBesideColumn(help.hints, ok)), null, focus) }
        }
        val ink = if (focused) StageColors.Text else if (lit) accent.accent else StageColors.Muted
        Column(Modifier.fillMaxSize().padding(24.mpx)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OwnTVIcon(icon, ink, Modifier.size(44.mpx))
                Spacer(Modifier.weight(1f))
                if (on != null) StageSwitch(on)
                else OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(28.mpx))
            }
            Spacer(Modifier.weight(1f))
            Text(title, style = stageText(29, 650), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.mpx))
            val caption = when (value) {
                is SettingValue.Switch -> stringResource(if (value.on) R.string.common_on else R.string.common_off)
                is SettingValue.Choice -> value.text
                is SettingValue.Opens -> value.text
                is SettingValue.Stepper -> value.text
                is SettingValue.Segmented -> value.options.getOrNull(value.selected)
                is SettingValue.Saved -> value.text
                is SettingValue.Action -> value.text
                is SettingValue.Custom, null -> null
            }
            Text(caption?.takeIf { it.isNotBlank() } ?: stringResource(R.string.settings_key_open),
                style = stageText(23, 550), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
