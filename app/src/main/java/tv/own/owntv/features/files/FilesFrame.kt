package tv.own.owntv.features.files

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import tv.own.owntv.R
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.features.more.LibraryPageFrame
import tv.own.owntv.features.more.libraryBackHint
import tv.own.owntv.ui.stage.ArrivingPage
import tv.own.owntv.ui.theme.mpx

/**
 * Files' page, the same for this device and for a server: the folder in the header with the way to it beside
 * it, a line with the tabs and [tools], the folder's list, and a panel about the file in focus.
 */
@Composable
internal fun FilesFrame(
    title: String,
    /** From the starting point down to the folder that is open; empty at the starting points. */
    path: List<String>,
    folderKey: Any?,
    park: FocusPark,
    contentStart: Dp,
    modifier: Modifier = Modifier,
    tools: @Composable RowScope.() -> Unit,
    panel: (@Composable ColumnScope.() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    LibraryPageFrame(
        title = title,
        contentStart = contentStart,
        modifier = modifier,
        // The last part is the title already.
        headerTools = { FolderPath(path.dropLast(1), park, Modifier.weight(1f)) },
        hints = listOf(
            stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
            stringResource(R.string.content_key_hold_ok) to stringResource(R.string.content_key_options),
            if (path.isEmpty()) libraryBackHint(contentStart)
            else stringResource(R.string.common_back) to stringResource(R.string.library_key_folder_up),
        ),
        tools = tools,
        panel = panel,
    ) {
        ArrivingPage(folderKey, path.size, Modifier.fillMaxSize(), content)
    }
}

/**
 * The entries of a folder as rows or as a grid of three. The entry at [focusedIndex] is where focus comes in,
 * and the end key goes on to [panelFocus] from a row or from the last column.
 */
@Composable
internal fun FilesList(
    entries: List<LocalFile>,
    grid: Boolean,
    listState: LazyListState,
    gridState: LazyGridState,
    focusedIndex: () -> Int,
    fileFocus: FocusRequester,
    panelFocus: FocusRequester,
    onFocused: (LocalFile) -> Unit,
    card: @Composable (Int, LocalFile, Boolean, Modifier) -> Unit,
) {
    val entry: @Composable (Int, LocalFile) -> Unit = { index, file ->
        val selected by remember(index, focusedIndex) { derivedStateOf { focusedIndex() == index } }
        card(
            index, file, selected,
            (if (selected) Modifier.focusRequester(fileFocus) else Modifier)
                .focusProperties { if (!grid || index % GRID_COLUMNS == GRID_COLUMNS - 1 || index == entries.lastIndex) end = panelFocus }
                .onFocusChanged { if (it.isFocused) onFocused(file) },
        )
    }
    val group = Modifier.fillMaxSize().focusProperties { onEnter = { runCatching { fileFocus.requestFocus() } } }.focusGroup()
    if (grid) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(GRID_COLUMNS), state = gridState, modifier = group,
            contentPadding = PaddingValues(bottom = 24.mpx),
            horizontalArrangement = Arrangement.spacedBy(8.mpx), verticalArrangement = Arrangement.spacedBy(8.mpx),
        ) { gridItemsIndexed(entries, key = { _, it -> it.location }) { index, file -> entry(index, file) } }
    } else {
        LazyColumn(group, state = listState, contentPadding = PaddingValues(bottom = 24.mpx)) {
            itemsIndexed(entries, key = { _, it -> it.location }) { index, file -> entry(index, file) }
        }
    }
}

private const val GRID_COLUMNS = 3
