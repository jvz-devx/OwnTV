package tv.own.owntv.features.customize

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.features.more.LibraryRow
import tv.own.owntv.features.more.LibraryRowText
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.stageControl
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** One thing that can be done to a row. A held OK on some of them starts a span. */
internal class CustomizeAction(
    val icon: OwnTVIcon,
    val label: String,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null,
    val danger: Boolean = false,
)

/** What the panel shows: the row that had focus last. */
internal class CustomizePanelRow(val title: String, val line: String?, val actions: List<CustomizeAction>, val back: FocusRequester)

internal class CustomizePanelState {
    var shown by mutableStateOf<CustomizePanelRow?>(null)
    val firstAction = FocusRequester()
}

/**
 * A group or an item: its name, what was changed about it, and the cell at its end. The row the panel is about
 * ([current]) hands its actions over, also when they change while focus is on them.
 */
@Composable
internal fun CustomizeRow(
    icon: OwnTVIcon,
    title: String,
    line: String?,
    hidden: Boolean,
    /** Part of the span that is being picked. */
    marked: Boolean,
    current: Boolean,
    panel: CustomizePanelState,
    actions: List<CustomizeAction>,
    focus: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    rowModifier: Modifier = Modifier,
    cell: (@Composable RowScope.(rowFocused: Boolean) -> Unit)? = null,
) {
    val content = CustomizePanelRow(title, line, actions, focus)
    SideEffect { if (current) panel.shown = content }
    val shape = RoundedCornerShape(StageRadii.Row)
    LibraryRow(
        onClick = onClick,
        modifier = Modifier
            .onFocusChanged { if (it.hasFocus) { onFocused(); panel.shown = content } }
            .then(if (marked) Modifier.background(stageAccent.accent.copy(alpha = 0.16f), shape) else Modifier),
        rowModifier = Modifier.focusRequester(focus)
            .then(if (cell == null) Modifier.focusProperties { end = panel.firstAction } else Modifier)
            .then(rowModifier),
        cell = cell,
    ) {
        OwnTVIcon(if (hidden) OwnTVIcon.EYE_OFF else icon, StageColors.Muted, Modifier.size(30.mpx))
        LibraryRowText(title, line)
    }
}

/** The panel beside the list: everything that can be done to the row in focus, and how to pick more than one. */
@Composable
internal fun CustomizePanel(row: CustomizePanelRow, state: CustomizePanelState) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(row.title, style = stageText(32, 700), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (row.line != null) {
            Text(row.line, style = stageText(24, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx))
        }
        Column(Modifier.padding(top = 18.mpx).focusGroup(), verticalArrangement = Arrangement.spacedBy(6.mpx)) {
            row.actions.forEachIndexed { i, action ->
                var heldAt by remember { mutableLongStateOf(0L) }
                StageSurface(
                    // Letting go of a held OK is reported as a click as well.
                    onClick = { if (SystemClock.uptimeMillis() - heldAt > HELD_CLICK_MS) action.onClick() },
                    onLongClick = action.onLongClick?.let { held -> { heldAt = SystemClock.uptimeMillis(); held() } },
                    radius = StageRadii.Button,
                    idle = Modifier.stageControl(StageRadii.Button),
                    modifier = Modifier
                        .fillMaxWidth().height(56.mpx)
                        .then(if (i == 0) Modifier.focusRequester(state.firstAction) else Modifier)
                        .focusProperties { start = row.back }
                        .onPreviewKeyEvent { e ->
                            if (e.key != Key.Back) return@onPreviewKeyEvent false
                            if (e.type == KeyEventType.KeyUp) runCatching { row.back.requestFocus() }
                            true
                        },
                ) { focused ->
                    val color = if (action.danger && !focused) StageColors.Danger else StageColors.Text
                    Row(Modifier.padding(horizontal = 18.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically) {
                        OwnTVIcon(action.icon, color, Modifier.size(26.mpx))
                        Text(action.label, style = stageText(24, 600), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Text(
            stringResource(R.string.settings_span_help), style = stageText(22, 500), color = StageColors.Dim,
            maxLines = 8, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.mpx),
        )
    }
}

private const val HELD_CLICK_MS = 800L

/** Above the list while a span is being picked: what is being done, and the way out of it. */
@Composable
internal fun SpanBanner(text: String, onCancel: () -> Unit) {
    Row(
        Modifier.padding(start = StageFrame.RowInset, bottom = 12.mpx).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.mpx), verticalAlignment = Alignment.CenterVertically,
    ) {
        OwnTVIcon(OwnTVIcon.LAYERS, stageAccent.accent, Modifier.size(28.mpx))
        Text(text, style = stageText(26, 600), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        StageTool(stringResource(R.string.common_cancel), onClick = onCancel, boxed = true)
    }
}

/** "Filter: Hidden". */
@Composable
internal fun filterLabel(filter: CustomizeVisibilityFilter): String = stringResource(
    R.string.settings_customize_filter_button,
    stringResource(
        when (filter) {
            CustomizeVisibilityFilter.ALL -> R.string.settings_customize_filter_all
            CustomizeVisibilityFilter.VISIBLE -> R.string.settings_customize_filter_visible
            CustomizeVisibilityFilter.HIDDEN -> R.string.settings_customize_filter_hidden
        },
    ),
)
