package tv.own.owntv.features.epg

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.headLineEnd
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/** The tools of the header, for the screen: where to put the focus, and where a tool's menu opens. */
@Stable
internal class GuideTools {
    val day = FocusRequester()
    val group = FocusRequester()
    val sort = FocusRequester()
    val searchField = FocusRequester()

    /** The start of the tools with a menu, in design pixels of the screen. */
    var dayX = 0f
    var sortX = 0f

    var searchOpen by mutableStateOf(false)

    /** The field says "not focused" as soon as it appears. It only closes after it has had the focus. */
    var searchHadFocus = false
}

/**
 * How the tools fit in the header line. Every tool stays on it. What has to give way is written out less: first the
 * order of the channels, which its icon says too, then the other words, and the name of the screen last.
 */
internal data class GuideHeaderFit(
    /** The widest the name of the group gets with its tool, in design pixels. */
    val group: Float,
    val sortLabel: Boolean,
    /** "Now" and "List view" with their words. */
    val labels: Boolean,
    val title: Boolean,
) {
    companion object {
        /**
         * [room] is what the line has up to the clock and what plays, in design pixels. A search needs a field to type in. Only the
         * words grow with the size of the text the user chose, [textScale].
         */
        fun of(room: Float, searching: Boolean, textScale: Float = 1f): GuideHeaderFit {
            val more = textScale - 1f
            val wide = WIDE + 600f * more
            val icons = ICONS + 130f * more
            val narrow = room < NARROW + 360f * more
            return when {
                narrow -> GuideHeaderFit(group = (room - icons).coerceIn(120f, 280f), sortLabel = false, labels = false, title = !searching)
                room < wide || searching -> GuideHeaderFit(group = 280f, sortLabel = false, labels = !(searching && room < wide), title = true)
                else -> GuideHeaderFit(group = 360f, sortLabel = true, labels = true, title = true)
            }
        }

        // In Dutch, which is longer than English here, everything with all its words takes 1452, and 1166 without the
        // words of the order. All other tools without their words take 520.
        private const val WIDE = 1480f
        private const val NARROW = 1180f
        private const val ICONS = 520f
    }
}

/** The header line: the name of the screen and everything that decides what the grid shows. */
@Composable
internal fun GuideHeader(
    tools: GuideTools,
    liveMode: Boolean,
    day: Long,
    group: String,
    sort: SettingsRepository.GuideSort,
    query: String,
    onQueryChange: (String) -> Unit,
    onDay: () -> Unit,
    onNow: () -> Unit,
    onGroup: () -> Unit,
    onSort: () -> Unit,
    onListView: () -> Unit,
    /** From the start of the header to the end of the screen, in design pixels. */
    width: Float,
    modifier: Modifier = Modifier,
) {
    val searching = tools.searchOpen || query.isNotEmpty()
    val end = headLineEnd()
    val fit = GuideHeaderFit.of(width - end / 1.mpx, searching, LocalDensity.current.fontScale)
    Row(
        modifier.padding(top = StageFrame.HeadTop, end = end).fillMaxWidth().height(StageFrame.HeadHeight),
        horizontalArrangement = Arrangement.spacedBy(8.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (fit.title) Text(
            stringResource(if (liveMode) R.string.common_nav_live_tv else R.string.content_epg_title),
            style = stageText(40, 700, (-0.8).mpxSp), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            // Without room for the words it gets what the tools leave over.
            modifier = (if (fit.labels) Modifier else Modifier.weight(1f, fill = false)).padding(end = 16.mpx),
        )
        StageTool(
            text = null, icon = OwnTVIcon.CALENDAR, value = guideDayLabel(day), trailingIcon = OwnTVIcon.CHEVRON_DOWN,
            onClick = onDay, modifier = Modifier.focusRequester(tools.day).menuStart { tools.dayX = it },
        )
        val now = stringResource(R.string.content_epg_now_short)
        StageTool(text = now.takeIf { fit.labels }, icon = OwnTVIcon.NOW, onClick = onNow, modifier = Modifier.semantics { contentDescription = now })
        StageTool(
            text = null, icon = OwnTVIcon.LIST, value = group, valueAccent = true, trailingIcon = OwnTVIcon.CHEVRON_DOWN,
            onClick = onGroup, modifier = Modifier.focusRequester(tools.group).widthIn(max = fit.group.mpx),
        )
        val order = guideSortLabel(sort)
        StageTool(
            text = null, icon = OwnTVIcon.SORT, value = order.takeIf { fit.sortLabel }, trailingIcon = OwnTVIcon.CHEVRON_DOWN,
            onClick = onSort, modifier = Modifier.focusRequester(tools.sort).widthIn(max = 320.mpx).menuStart { tools.sortX = it }.semantics { contentDescription = order },
        )
        if (searching) {
            StageSearchField(
                query = query, onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.content_epg_search_hint).trimEnd('…'),
                // Just asked for: start typing. A search that was still there only shows what it found.
                autoEdit = remember { query.isEmpty() },
                fieldModifier = Modifier.focusRequester(tools.searchField),
                // What the other tools leave over, so none of them is pushed off the line.
                modifier = Modifier.weight(1f, fill = false).widthIn(max = 380.mpx)
                    .onFocusChanged {
                        if (it.hasFocus) tools.searchHadFocus = true
                        else if (tools.searchHadFocus && query.isEmpty()) { tools.searchHadFocus = false; tools.searchOpen = false }
                    },
            )
        } else {
            val search = stringResource(R.string.common_search)
            StageTool(text = null, icon = OwnTVIcon.SEARCH, onClick = { tools.searchOpen = true }, modifier = Modifier.semantics { contentDescription = search })
        }
        if (liveMode) {
            val list = stringResource(R.string.content_live_list_view)
            StageTool(text = list.takeIf { fit.labels }, icon = OwnTVIcon.LIST, onClick = onListView, modifier = Modifier.semantics { contentDescription = list })
        }
    }
}

/** Reports where this starts, in design pixels from the start of the screen, so a menu can open under it. */
@Composable
private fun Modifier.menuStart(onX: (Float) -> Unit): Modifier {
    val screen = LocalWindowInfo.current.containerSize.width
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return onGloballyPositioned {
        val left = it.positionInWindow().x
        val start = if (rtl) screen - left - it.size.width else left
        if (screen > 0) onX(start / screen * 1920f)
    }
}

/**
 * The band under the header: what is under the cursor. Without the video it is two lines, the name with its times
 * and one line of the description. With the video beside it there is room for the facts and more of the text.
 */
@Composable
internal fun GuideBand(
    title: String,
    /** When it is on, and for how long or how much longer. Always shown in full. */
    times: String,
    /** The channel, where [title] is a program. */
    channel: String?,
    facts: String?,
    description: String?,
    tall: Boolean,
    modifier: Modifier = Modifier,
) {
    val titleStyle = stageText(40, 700).copy(lineHeight = 48.mpxSp)
    val metaStyle = stageText(26, 500).copy(lineHeight = 34.mpxSp)
    val textStyle = stageText(26, 400).copy(lineHeight = 36.mpxSp)
    if (tall) {
        Column(modifier) {
            Text(title, style = titleStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(times, channel).joinToString(" · "), style = metaStyle, color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (facts != null) Text(facts, style = metaStyle, color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!description.isNullOrBlank()) {
                Text(
                    description, style = textStyle, color = StageColors.Body, maxLines = if (facts != null) 1 else 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.mpx),
                )
            }
        }
    } else {
        Column(modifier) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.mpx)) {
                Text(
                    title, style = titleStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
                // The title gets what these leave over, so a long channel name may not take it all.
                Row(Modifier.alignByBaseline()) {
                    Text(times, style = metaStyle, color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (channel != null) {
                        Text(" · $channel", style = metaStyle, color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 340.mpx))
                    }
                }
            }
            val line = listOfNotNull(facts, description?.takeIf { it.isNotBlank() }).joinToString(" · ")
            Text(line, style = textStyle, color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Why the grid is empty, and what OK does about it. */
internal class GuideNothing(
    val title: String,
    val help: String? = null,
    val action: String? = null,
    val icon: OwnTVIcon? = null,
    val run: () -> Unit = {},
)

/**
 * The empty grid. Its one button is drawn with the focus while the grid has it, because the grid itself is what
 * holds the focus: OK runs it, and Left still goes to the groups.
 */
@Composable
internal fun GuideNothingView(nothing: GuideNothing, focused: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            nothing.title, style = stageText(40, 700), color = StageColors.Text, textAlign = TextAlign.Center,
            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 1000.mpx),
        )
        if (nothing.help != null) {
            Text(
                nothing.help, style = stageText(26, 400).copy(lineHeight = 36.mpxSp), color = StageColors.Muted, textAlign = TextAlign.Center,
                maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 900.mpx).padding(top = 14.mpx),
            )
        }
        if (nothing.action != null) GuideNothingButton(nothing.action, nothing.icon, focused, Modifier.padding(top = 32.mpx))
    }
}

@Composable
private fun GuideNothingButton(text: String, icon: OwnTVIcon?, focused: Boolean, modifier: Modifier) {
    val palette = LocalStagePalette.current
    val ink = if (focused) palette.focusInk else palette.text
    Row(
        modifier
            .height(64.mpx)
            .background(if (focused) palette.focusFill else palette.raised, RoundedCornerShape(StageRadii.Button))
            .padding(horizontal = 26.mpx),
        horizontalArrangement = Arrangement.spacedBy(12.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) OwnTVIcon(icon, ink, Modifier.size(26.mpx))
        Text(text, style = stageText(26, 600), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
