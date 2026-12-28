package tv.own.owntv.features.more

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.features.settings.LocalBesideSettingsColumn
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTab
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** The measures the Library's pages share inside [StageFrame]. */
object LibraryFrame {
    /** The line of tabs and tools under the header. */
    val ToolsTop = 112.mpx
    val ToolsHeight = 60.mpx

    /** Where the body starts under that line. */
    val BodyUnderTools = 188.mpx

    /** The panel beside a list, about the row in focus. */
    val PanelWidth = 364.mpx
    val PanelGap = 32.mpx
    val RowHeight = 78.mpx
}

/** True while focus is in the Library's own column, so the hint line can say what the keys do there. */
val LocalLibraryColumnFocused = compositionLocalOf { false }

/**
 * One page of the Library: the header line, a line of tabs and tools, the body, and the hint line. Downloads,
 * Files and Customize use it as well, so a page looks the same however it was reached. [contentStart] is
 * [StageFrame.Main] beside the column and [StageFrame.Start] when the page has the screen to itself, or stands
 * beside the column of Settings, which has already taken its room.
 *
 * The body starts [StageFrame.RowInset] before the header text, so the text in a row lines up with the
 * header while its focus fill reaches past it.
 */
@Composable
fun LibraryPageFrame(
    title: String,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    contentStart: Dp = StageFrame.Main,
    count: String? = null,
    headerTools: (@Composable RowScope.() -> Unit)? = null,
    tools: (@Composable RowScope.() -> Unit)? = null,
    panel: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.fillMaxSize().focusGroup()) {
        StageHeader(title, Modifier.padding(start = contentStart), count = count, large = contentStart == StageFrame.Start && !LocalBesideSettingsColumn.current, tools = headerTools)
        if (tools != null) {
            Row(
                Modifier
                    .padding(start = contentStart - StageFrame.RowInset, top = LibraryFrame.ToolsTop, end = StageFrame.End)
                    .fillMaxWidth()
                    .height(LibraryFrame.ToolsHeight),
                horizontalArrangement = Arrangement.spacedBy(12.mpx),
                verticalAlignment = Alignment.CenterVertically,
                content = tools,
            )
        }
        Row(
            Modifier
                .padding(
                    start = contentStart - StageFrame.RowInset, end = StageFrame.End,
                    top = if (tools != null) LibraryFrame.BodyUnderTools else StageFrame.BodyTop,
                    bottom = StageFrame.BodyBottom,
                )
                .fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(LibraryFrame.PanelGap),
        ) {
            Box(Modifier.weight(1f).fillMaxHeight(), content = content)
            if (panel != null) Column(Modifier.width(LibraryFrame.PanelWidth).fillMaxHeight(), content = panel)
        }
        LibraryHintLine(hints, Modifier.padding(start = contentStart))
    }
}

/** [hints], or what the keys do in the Library's column while focus is there. */
@Composable
fun BoxScope.LibraryHintLine(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val column = listOf(
        stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
        HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.content_key_enter),
        stringResource(R.string.common_back) to stringResource(R.string.content_key_menu),
    )
    StageHintLine(if (LocalLibraryColumnFocused.current) column else hints, modifier)
}

/** What Back does in a page: to the Library's column, or to the menu when the page has the screen to itself. */
@Composable
fun libraryBackHint(contentStart: Dp): Pair<String, String> =
    stringResource(R.string.common_back) to stringResource(if (contentStart == StageFrame.Start) R.string.content_key_menu else R.string.nav_library)

/** One tab of [LibraryTabs]; [count] is left out while it is not known. */
data class LibraryTab(val label: String, val count: Int? = null)

/** The tabs of a page. Coming in from above, below or the side lands on the open one. */
@Composable
fun LibraryTabs(
    tabs: List<LibraryTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Attached to the open tab, for a page that has nothing else to focus. */
    focus: FocusRequester? = null,
) {
    val own = remember { FocusRequester() }
    val open = focus ?: own
    Row(
        modifier
            .focusProperties { onEnter = { runCatching { open.requestFocus() } } }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { i, tab ->
            StageTab(
                tab.label, tab.count?.toString().orEmpty(), selected = i == selected, onClick = { onSelect(i) },
                modifier = if (i == selected) Modifier.focusRequester(open) else Modifier,
            )
        }
    }
}

/**
 * A row of a list, with an optional [cell] as a stop of its own at the end (the heart, or ✕ in History). The
 * cell is told whether focus is somewhere on the row, so it can stay out of the way of the other rows.
 */
@Composable
fun LibraryRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = LibraryFrame.RowHeight,
    onLongClick: (() -> Unit)? = null,
    /** On the row itself, not on the cell. */
    rowModifier: Modifier = Modifier,
    cell: (@Composable RowScope.(rowFocused: Boolean) -> Unit)? = null,
    content: @Composable RowScope.(focused: Boolean) -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().height(height).onFocusChanged { hasFocus = it.hasFocus },
        horizontalArrangement = Arrangement.spacedBy(8.mpx),
    ) {
        StageSurface(
            onClick = onClick, radius = StageRadii.Row, onLongClick = onLongClick,
            modifier = rowModifier.weight(1f).fillMaxHeight(),
        ) { focused ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = StageFrame.RowInset),
                horizontalArrangement = Arrangement.spacedBy(20.mpx),
                verticalAlignment = Alignment.CenterVertically,
            ) { content(focused) }
        }
        cell?.invoke(this, hasFocus)
    }
}

/** The title and the muted second line of a row. */
@Composable
fun RowScope.LibraryRowText(title: String, line: String?, modifier: Modifier = Modifier, below: @Composable () -> Unit = {}) {
    Column(modifier.weight(1f)) {
        Text(title, style = stageText(30, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line != null) Text(line, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        below()
    }
}

/** The cell of [LibraryRow] with one plain action in it, drawn like the heart beside a channel. */
@Composable
fun LibraryCell(icon: OwnTVIcon, label: String, visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    StageSurface(
        onClick = onClick, radius = StageRadii.Row, contentAlignment = Alignment.Center,
        modifier = modifier.width(80.mpx).fillMaxHeight().semantics { contentDescription = label },
    ) { focused -> if (focused || visible) OwnTVIcon(icon, StageColors.Text, Modifier.size(34.mpx)) }
}

/** What a page says when there is nothing in it. */
@Composable
fun LibraryNote(title: String, body: String? = null) {
    Column(Modifier.padding(start = StageFrame.RowInset, top = 24.mpx).widthIn(max = 860.mpx)) {
        Text(title, style = stageText(32, 700), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (body != null) {
            Text(body, style = stageText(26, 500), color = StageColors.Muted, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx))
        }
    }
}

/** A heading between the parts of one list ("Movies and series"). */
@Composable
fun LibraryHeading(text: String, first: Boolean = false) {
    Text(
        text, style = stageText(26, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = StageFrame.RowInset, top = if (first) 0.dp else 28.mpx, bottom = 10.mpx),
    )
}

/**
 * The menu of one row, opened by holding OK. The first option takes focus through the modifier [content] gets.
 * The guard keeps the repeats of the held OK off it.
 */
@Composable
fun LibraryMenu(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.(first: Modifier) -> Unit) {
    val first = remember { FocusRequester() }
    StagePopup(onDismiss = onDismiss, title = title, modifier = Modifier.longPressMenuGuard(), width = 640.mpx) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
        }
        content(Modifier.focusRequester(first))
    }
}

/**
 * The focus of a list's rows by key. Remembers the row that had it last, so entering the list again lands
 * there; when that row is gone, or scrolled out of the list, on the first one that is on screen.
 */
class RowFocus<K> {
    private val targets = HashMap<K, FocusRequester>()
    private var last: K? = null

    fun of(key: K): FocusRequester = targets.getOrPut(key) { FocusRequester() }

    fun modifier(key: K): Modifier = Modifier.focusRequester(of(key)).onFocusChanged { if (it.hasFocus) last = key }

    fun request(key: K): Boolean = runCatching { of(key).requestFocus() }.getOrDefault(false)

    fun enter(keys: List<K>): Boolean {
        val previous = last
        if (previous != null && previous in keys && request(previous)) return true
        return keys.any(::request)
    }

    fun forget() { last = null }
}

@Composable
fun <K> rememberRowFocus(): RowFocus<K> = remember { RowFocus() }

/**
 * Whether the focus is on a page of the Library. A page's own Back (one folder up) counts only then: with the
 * focus in the column or the menu, Back belongs to those.
 */
class PageFocus {
    var here by mutableStateOf(false)
        private set
    val modifier: Modifier = Modifier.onFocusChanged { here = it.hasFocus }
}
