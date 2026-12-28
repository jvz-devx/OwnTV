package tv.own.owntv.features.more

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.stageControl
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** One of the actions beside a row ("Sync now", "Unpair"). */
data class RowAction(val text: String, val icon: OwnTVIcon, val onClick: () -> Unit)

/**
 * A row with [actions] beside it (paired devices). OK goes to the row itself; the actions are drawn only while
 * focus is on this row, so the end key reaches them and up and down keep moving between rows.
 */
@Composable
internal fun StageActionRow(
    height: Dp,
    focus: FocusRequester?,
    onClick: () -> Unit,
    leading: @Composable (focused: Boolean) -> Unit,
    title: String,
    line: String?,
    modifier: Modifier = Modifier,
    actions: List<RowAction> = emptyList(),
) {
    var hasFocus by remember { mutableStateOf(false) }
    Row(
        modifier.padding(bottom = 6.mpx).fillMaxWidth().height(height).onFocusChanged { hasFocus = it.hasFocus }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StageSurface(
            onClick = onClick, radius = StageRadii.Row,
            modifier = Modifier.weight(1f).fillMaxHeight().then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
        ) { focused ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.mpx),
                horizontalArrangement = Arrangement.spacedBy(20.mpx),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading(focused)
                LibraryRowText(title, line)
            }
        }
        if (hasFocus) actions.forEach { action ->
            StageSurface(
                onClick = action.onClick, radius = StageRadii.Button,
                modifier = Modifier.height(64.mpx), idle = Modifier.stageControl(StageRadii.Button),
            ) {
                Row(Modifier.padding(horizontal = 20.mpx), horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalAlignment = Alignment.CenterVertically) {
                    OwnTVIcon(action.icon, StageColors.Text, Modifier.size(24.mpx))
                    Text(action.text, style = stageText(24, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
