package tv.own.owntv.features.more

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.own.owntv.R
import tv.own.owntv.features.shell.components.playbackDisplayName
import tv.own.owntv.player.PlaybackErrorLog
import tv.own.owntv.player.displayText
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.displayText
import tv.own.owntv.ui.format.formatBestDateTime
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** What went wrong while playing. The panel tells everything about the entry in focus. */
@Composable
internal fun ErrorLogPage(setEntry: (() -> Boolean) -> Unit, onCountChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var exportPath by remember { mutableStateOf<String?>(null) }
    var exportFailed by remember { mutableStateOf(false) }
    val read by produceState<List<PlaybackErrorLog.Entry>?>(initialValue = null, refresh) {
        value = withContext(Dispatchers.IO) { PlaybackErrorLog.read(context) }
    }
    val entries = read.orEmpty()
    var chosen by remember(refresh) { mutableIntStateOf(0) }
    val exportFocus = remember { FocusRequester() }
    val rows = rememberRowFocus<Int>()
    SideEffect { setEntry { rows.enter(entries.indices.toList()) || runCatching { exportFocus.requestFocus() }.getOrDefault(false) } }

    LibraryPageFrame(
        title = stringResource(R.string.settings_playback_error_log),
        count = read?.size?.toString(),
        hints = listOf(stringResource(R.string.common_back) to stringResource(R.string.nav_library)),
        tools = {
            // Export also carries the live diagnostics ring, so it stays even when the list is empty.
            StageTool(stringResource(R.string.settings_export), boxed = true, icon = OwnTVIcon.DOWNLOADS, modifier = Modifier.focusRequester(exportFocus), onClick = {
                scope.launch {
                    val path = withContext(Dispatchers.IO) { PlaybackErrorLog.export(context) }
                    exportPath = path
                    exportFailed = path == null
                }
            })
            if (entries.isNotEmpty()) {
                StageTool(stringResource(R.string.settings_clear_log), icon = OwnTVIcon.TRASH, danger = true, onClick = {
                    runCatching { exportFocus.requestFocus() }
                    PlaybackErrorLog.clear(context)
                    exportPath = null
                    exportFailed = false
                    refresh++
                    onCountChanged()
                })
            }
            val note = exportPath?.let { stringResource(R.string.settings_backup_saved_to, it) }
                ?: if (exportFailed) stringResource(R.string.settings_backup_export_error) else null
            if (note != null) {
                Text(note, style = stageText(24, 500), color = if (exportFailed) StageColors.Danger else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        panel = entries.getOrNull(chosen)?.let { entry -> { ErrorDetails(entry) } },
    ) {
        if (entries.isEmpty()) {
            if (read != null) LibraryNote(stringResource(R.string.settings_no_playback_errors), stringResource(R.string.settings_playback_error_description_full))
            return@LibraryPageFrame
        }
        LazyColumn(Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(bottom = 24.mpx)) {
            itemsIndexed(entries) { i, e ->
                val focus = rows.modifier(i)
                LibraryRow(
                    onClick = {},
                    height = 92.mpx,
                    rowModifier = focus.onFocusChanged { if (it.isFocused) chosen = i },
                ) {
                    KindTag(e.kind)
                    LibraryRowText(errorTitle(e), errorSource(e))
                    Text(formatBestDateTime(context, "dMMM", e.atMs), style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun errorTitle(e: PlaybackErrorLog.Entry): String = e.reason?.displayText() ?: e.legacyReason ?: e.engine.playbackDisplayName()

/** "ExoPlayer · Live · 1080p HEVC". */
@Composable
private fun errorSource(e: PlaybackErrorLog.Entry): String = listOfNotNull(
    e.engine.playbackDisplayName(),
    stringResource(if (e.live) R.string.settings_live else R.string.settings_vod),
    e.mediaSpec()?.displayText() ?: e.spec,
).joinToString(stringResource(R.string.content_epg_bits_separator))

@Composable
private fun KindTag(kind: PlaybackErrorLog.Kind) {
    val (label, color) = when (kind) {
        PlaybackErrorLog.Kind.ERROR -> stringResource(R.string.settings_playback_kind_error) to StageColors.Danger
        PlaybackErrorLog.Kind.EVENT -> stringResource(R.string.settings_playback_kind_event) to StageColors.Muted
        PlaybackErrorLog.Kind.REPORT -> stringResource(R.string.settings_playback_kind_report) to StageColors.Warn
    }
    Text(label, style = stageText(22, 600), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.mpx))
}

@Composable
private fun ErrorDetails(e: PlaybackErrorLog.Entry) {
    Text(errorTitle(e), style = stageText(32, 700), color = StageColors.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Text(errorSource(e), style = stageText(24, 500), color = StageColors.Body, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.mpx))
    e.raw?.let {
        Text(it, style = stageText(22, 500), color = StageColors.Muted, maxLines = 12, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.mpx))
    }
    Text(
        stringResource(R.string.settings_device_details, e.model, e.android), style = stageText(22, 500), color = StageColors.Dim,
        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.mpx),
    )
}
