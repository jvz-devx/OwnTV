package tv.own.owntv.features.live

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.settings.SettingsRepository.SortMode
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.onDpadLeft
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.headLineEnd
import tv.own.owntv.ui.theme.mpx

/**
 * "55,118 channels", grouped as the counts in the group column are. The shared text takes a plain number, which
 * would come out without the separator, so the grouped one is put in its place.
 */
internal fun Resources.channelCount(count: Int): String =
    withGroupedCount(getQuantityText(R.plurals.content_live_channel_count, count).toString(), count)

internal fun withGroupedCount(pattern: String, count: Int): String = pattern.replace("%1\$d", formatCount(count))

/**
 * The search in the header is a small tool until it is used. The tool and the field are both on screen while
 * the focus goes from one to the other, because the one that has it cannot be taken away.
 */
private enum class SearchTool { CLOSED, OPENING, OPEN, CLOSING }

/**
 * What the header of Live TV writes out. Every tool stays on the line. What gives way first is the order of the channels,
 * which its icon says too, then how many there are, and the words of the guide view last.
 */
internal data class LiveHeaderFit(val sortLabel: Boolean, val count: Boolean, val guideLabel: Boolean) {
    companion object {
        /** [room] is what the line has, in design pixels. Only the words grow with the size of the text, [textScale]. */
        fun of(room: Float, searching: Boolean, textScale: Float = 1f): LiveHeaderFit {
            // The name of the group, the three icons with their gaps, and the field in the place of its icon.
            var left = room - 180f * textScale - 228f - if (searching) 344f else 0f
            fun fits(gap: Float, words: Float) = (left >= gap + words * textScale).also { if (it) left -= gap + words * textScale }
            // The words are as wide as in Dutch, which is longer than English here.
            val guide = fits(9f, 165f)
            val count = searching || guide && fits(20f, 190f)
            return LiveHeaderFit(sortLabel = guide && count && fits(9f, 130f), count = count, guideLabel = guide)
        }
    }
}

/**
 * The header of Live TV: the open group, how many channels it has, and the quiet tools search, sort and guide
 * view. [toolFocus] is on the search, which is the first of them, whichever form it has. Down goes to the list
 * ([onDown]) and Left from the search to the groups ([onStart], null where there are none).
 */
@Composable
internal fun LiveHeader(
    title: String,
    count: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    sort: SortMode,
    /** Favorites and the recently watched channels have an order of their own, which cannot be changed. */
    fixedOrder: Boolean,
    onSort: () -> Unit,
    onGuide: () -> Unit,
    toolFocus: FocusRequester,
    onDown: () -> Unit,
    onStart: (() -> Unit)?,
    onFocus: (Boolean) -> Unit,
    /** From the start of the header to the end of the screen, in design pixels. */
    width: Float,
    modifier: Modifier = Modifier,
) {
    var search by remember { mutableStateOf(if (query.isBlank()) SearchTool.CLOSED else SearchTool.OPEN) }
    var typing by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    val buttonFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(search) {
        withFrameNanos { }
        when (search) {
            SearchTool.OPENING -> { runCatching { fieldFocus.requestFocus() }; search = SearchTool.OPEN }
            SearchTool.CLOSING -> { if (fieldFocused) runCatching { buttonFocus.requestFocus() }; search = SearchTool.CLOSED }
            else -> Unit
        }
    }
    // Left without a search, or the search was emptied from elsewhere: back to the small tool. The wait covers
    // the focus moving between the field and its microphone.
    LaunchedEffect(search, query.isBlank(), fieldFocused) {
        if (search == SearchTool.CLOSED && query.isNotBlank()) search = SearchTool.OPEN
        if (search == SearchTool.OPEN && query.isBlank() && !fieldFocused) { delay(500); search = SearchTool.CLOSING }
    }
    BackHandler(enabled = fieldFocused && !typing) {
        onQueryChange("")
        search = SearchTool.CLOSING
    }
    val button = search != SearchTool.OPEN
    val fit = LiveHeaderFit.of(width - headLineEnd() / 1.mpx, searching = search != SearchTool.CLOSED, LocalDensity.current.fontScale)
    val toStart = Modifier.onDpadLeft({ onStart != null && !typing }) { onStart?.invoke() }
    StageHeader(
        title = title,
        // The count is of the whole group, which is not what a search shows.
        count = count.takeIf { search == SearchTool.CLOSED && fit.count },
        modifier = modifier
            .onFocusChanged { onFocus(it.hasFocus) }
            .onPreviewKeyEvent { e ->
                if (typing || e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) onDown()
                true
            },
        tools = {
            if (button) {
                val label = stringResource(R.string.common_search)
                StageTool(
                    text = null,
                    icon = OwnTVIcon.SEARCH,
                    onClick = { search = SearchTool.OPENING },
                    modifier = Modifier
                        .focusRequester(buttonFocus)
                        .then(if (search != SearchTool.OPENING) Modifier.focusRequester(toolFocus) else Modifier)
                        .then(toStart)
                        .semantics { contentDescription = label },
                )
            }
            if (search != SearchTool.CLOSED) {
                StageSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    placeholder = stringResource(R.string.content_search_in, title),
                    onEditingChange = { typing = it },
                    // Just asked for: start typing. A search that was still there only shows what it found.
                    autoEdit = remember { query.isBlank() },
                    modifier = Modifier.width(400.mpx).onFocusChanged { fieldFocused = it.hasFocus },
                    fieldModifier = Modifier
                        .focusRequester(fieldFocus)
                        .then(if (button) Modifier else Modifier.focusRequester(toolFocus))
                        .then(toStart),
                )
            }
            val order = when {
                fixedOrder -> stringResource(R.string.content_newest_first)
                sort == SortMode.ALPHA -> stringResource(R.string.settings_sort_alpha)
                else -> stringResource(R.string.content_epg_sort_provider)
            }
            StageTool(
                text = null,
                icon = OwnTVIcon.SORT,
                value = order.takeIf { fit.sortLabel },
                onClick = onSort,
                enabled = !fixedOrder,
                modifier = Modifier.semantics { contentDescription = order },
            )
            val guide = stringResource(R.string.content_live_guide_view)
            StageTool(text = guide.takeIf { fit.guideLabel }, icon = OwnTVIcon.GRID, onClick = onGuide, modifier = Modifier.semantics { contentDescription = guide })
        },
    )
}
