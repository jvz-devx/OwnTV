package tv.own.owntv.features.downloads

import android.content.Context
import android.os.storage.StorageManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.text.NumberFormat
import kotlin.math.ceil
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.DownloadEntity
import tv.own.owntv.core.database.entity.RecordingEntity
import tv.own.owntv.core.download.DownloadActivityTracker
import tv.own.owntv.core.download.DownloadQueue
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.model.DownloadStatus
import tv.own.owntv.core.model.RecordingStatus
import tv.own.owntv.core.recording.SeriesRecording
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.storage.MediaFolders
import tv.own.owntv.core.storage.StorageAccess
import tv.own.owntv.features.epg.guideDayLabel
import tv.own.owntv.features.epg.localMidnight
import tv.own.owntv.features.epg.programmeFacts
import tv.own.owntv.features.live.edgeScrollSpec
import tv.own.owntv.features.more.LibraryHeading
import tv.own.owntv.features.more.LibraryMenu
import tv.own.owntv.features.more.LibraryNote
import tv.own.owntv.features.more.LibraryPageFrame
import tv.own.owntv.features.more.LibraryRow
import tv.own.owntv.features.more.LibraryRowText
import tv.own.owntv.features.more.LibraryTab
import tv.own.owntv.features.more.LibraryTabs
import tv.own.owntv.features.more.libraryBackHint
import tv.own.owntv.features.recordings.RecordingsViewModel
import tv.own.owntv.features.recordings.recordingItems
import tv.own.owntv.features.recordings.shownTitle
import tv.own.owntv.features.shell.components.vodRuntime
import tv.own.owntv.features.vod.VodPosterArt
import tv.own.owntv.ui.components.BrowseMode
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.StorageBrowser
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/** Movies and Series hold downloads; Recordings is live TV saved by the recorder, a file of the user's all the same. */
enum class DownloadsTab(val labelRes: Int) {
    RECORDINGS(R.string.recording_title),
    MOVIES(R.string.common_nav_movies),
    SERIES(R.string.common_nav_series),
}

/**
 * Downloads: the storage in the header, tabs for recordings, films and episodes, the list in groups, and a
 * panel about the row in focus with everything that can be done to it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    onFullscreen: () -> Unit,
    onChildFocused: () -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
    /** [StageFrame.Main] beside the Library's column, [StageFrame.Start] with the screen to itself. */
    contentStart: Dp = StageFrame.Start,
) {
    val titles = rememberShownTitles()
    val vm: DownloadsViewModel = koinViewModel()
    val recVm: RecordingsViewModel = koinViewModel()
    // The rows are followed for as long as the page exists, also under the player and with the app away. Once nobody
    // follows them the view model forgets them, and the page would come back empty for a moment and lose its focus.
    val loadedDownloads by vm.listed.collectAsState()
    val downloads = loadedDownloads.orEmpty()
    val details by vm.details.collectAsStateWithLifecycle()
    // Never mount the in-app player (it spins up mpv) when playback is handed to an external app.
    val externalPlayerOn by vm.externalPlayerOn.collectAsStateWithLifecycle()
    val localStorage by vm.storage.collectAsStateWithLifecycle()
    val downloadRoot by vm.downloadRoot.collectAsStateWithLifecycle()
    val loadedRecordings by recVm.rows.collectAsState()
    val loadedRules by recVm.seriesRules.collectAsState()
    val recordings = loadedRecordings.orEmpty()
    val seriesRules = loadedRules.orEmpty()
    val recExternal by recVm.externalPlayerOn.collectAsStateWithLifecycle()
    val recMissing by recVm.missingFiles.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tab by vm.tab.collectAsStateWithLifecycle()
    // Which tab holds which kind is core's rule: an episode download is EPISODE, which files under Series.
    val movies = remember(downloads) { downloads.filter { MediaFolders.folderFor(it.mediaType) == MediaFolders.MOVIES } }
    val series = remember(downloads) { downloads.filter { MediaFolders.folderFor(it.mediaType) == MediaFolders.SERIES } }
    val recorded = remember(recordings) { recordings.count { it.status == RecordingStatus.COMPLETED || it.status == RecordingStatus.RECORDING } }
    val shown = if (tab == DownloadsTab.SERIES) series else movies
    // DOWNLOADING in queue order (the running one first, so "starts after" reads downwards), then ON THIS TV.
    val downloading = remember(shown) {
        shown.filter { it.status != DownloadStatus.COMPLETED }
            .sortedWith(compareBy<DownloadEntity> { it.status != DownloadStatus.RUNNING }.thenBy { it.createdAt })
    }
    // Finished downloads split by where the file lives: a server copy is not "on this TV".
    val (onServer, onTv) = remember(shown) {
        shown.filter { it.status == DownloadStatus.COMPLETED }.partition { tv.own.owntv.core.download.isServerDownload(it.filePath) }
    }
    // The ids in the list, top to bottom, for focus: entry, restore after playing, the neighbour after a delete.
    val listIds: List<Long> = remember(tab, recordings, seriesRules, downloading, onTv, onServer) {
        if (tab == DownloadsTab.RECORDINGS) recordingIdsInOrder(recordings, seriesRules)
        else downloading.map { it.id } + onTv.map { it.id } + onServer.map { it.id }
    }
    val loaded = if (tab == DownloadsTab.RECORDINGS) loadedRecordings != null && loadedRules != null else loadedDownloads != null

    val rowFocus = remember { HashMap<Long, FocusRequester>() }
    fun focusOf(id: Long) = rowFocus.getOrPut(id) { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val optionsFocus = remember { FocusRequester() }
    val panel = remember(tab) { DownloadPanelState() }
    var showOptions by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    /** Focus the row for [id], scrolling near it first when it is not composed (the index counts no group labels, so it lands close). */
    suspend fun focusRow(id: Long) {
        if (runCatching { focusOf(id).requestFocus() }.getOrDefault(false)) return
        runCatching { listState.scrollToItem(listIds.indexOf(id).coerceAtLeast(0)) }
        withFrameNanos { }
        if (!runCatching { focusOf(id).requestFocus() }.getOrDefault(false)) runCatching { tabFocus.requestFocus() }
    }

    // Going into the page lands on the row it was left on, else on the first one, or on the tabs when this tab is
    // empty. A row that is scrolled off the page is brought back first. False until all rows are in: a part of them can
    // have another first row. The Library asks again on the next frame.
    var lastFocusedId by remember { mutableStateOf<Long?>(null) }
    val entry by rememberUpdatedState {
        val id = lastFocusedId?.takeIf { it in listIds } ?: listIds.firstOrNull()
        when {
            !loaded -> false
            id == null -> runCatching { tabFocus.requestFocus() }.getOrDefault(false)
            runCatching { focusOf(id).requestFocus() }.getOrDefault(false) -> true
            else -> { scope.launch { focusRow(id) }; true }
        }
    }
    DisposableEffect(onEntryHook) {
        onEntryHook?.invoke { entry() }
        onDispose { onEntryHook?.invoke(null) }
    }

    // Returning from the player: back on the recording or download that was played.
    LaunchedEffect(restoreFocus, loaded) {
        if (!restoreFocus || !loaded) return@LaunchedEffect
        val id = (if (tab == DownloadsTab.RECORDINGS) recVm.lastPlayedId else vm.lastPlayedId).value
        withFrameNanos { }
        if (id != null && id in listIds) focusRow(id) else entry()
        onRestored()
    }

    // A deleted row takes its focus with it: move to the row that now sits in its place.
    var actedId by remember { mutableStateOf<Long?>(null) }
    var actedIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(listIds) {
        val id = actedId
        if (id == null) {
            // A lock closed, or another profile: the panel does not go on about a row that was taken away.
            val about = panel.shown?.focus
            if (about != null && listIds.none { rowFocus[it] === about }) panel.shown = null
            return@LaunchedEffect
        }
        if (id in listIds) return@LaunchedEffect
        actedId = null
        withFrameNanos { }
        val neighbour = listIds.getOrNull(actedIndex.coerceAtMost(listIds.lastIndex))
        if (neighbour != null) focusRow(neighbour) else runCatching { tabFocus.requestFocus() }
    }
    val acted: (Long) -> Unit = { id -> actedId = id; actedIndex = listIds.indexOf(id) }

    // Delete takes the file off the drive for good, so it asks first; Cancel puts focus back on the row.
    var confirmDelete by remember { mutableStateOf<PendingDelete?>(null) }

    // A row that changes group (a download finishes, a recording ends) is laid out anew and drops focus, which
    // then falls to the tabs. Put it back on that row, only when focus left the list at that very moment.
    var listFocused by remember { mutableStateOf(false) }
    var listFocusLostAt by remember { mutableLongStateOf(0L) }
    val focusedGroup = lastFocusedId?.let { id ->
        if (tab == DownloadsTab.RECORDINGS) recordings.firstOrNull { it.id == id }?.status
        else downloads.firstOrNull { it.id == id }?.let { it.status == DownloadStatus.COMPLETED }
    }
    LaunchedEffect(focusedGroup) {
        val id = lastFocusedId ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (!listFocused && System.currentTimeMillis() - listFocusLostAt < 1_000 && id in listIds) focusRow(id)
    }
    val rowFocused: (Long) -> Unit = { lastFocusedId = it }

    // Back from an external player the window regains focus on the rail; return it to the row that was played.
    var externalPending by remember { mutableStateOf(false) }
    val wentExternal: () -> Unit = { externalPending = true }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        if (externalPending) {
            externalPending = false
            lastFocusedId?.let { id -> scope.launch { withFrameNanos { }; withFrameNanos { }; focusRow(id) } }
        }
    }

    var showFolderPicker by remember { mutableStateOf(false) }
    val destination = org.koin.compose.koinInject<tv.own.owntv.core.download.DownloadDestination>()
    val remoteLabel by destination.locationLabel.collectAsStateWithLifecycle(initialValue = null)
    val storage = localStorage.takeIf { remoteLabel == null }
    val watchChoice by vm.downloadWatchChoice.collectAsStateWithLifecycle()
    val missing by vm.missingFiles.collectAsStateWithLifecycle()

    // Where this tab's files go: the folder in use and core's fixed folder inside it.
    val tabFolder = storage?.let { info ->
        val root = remember(downloadRoot, info.usingFallback) {
            downloadRoot.takeUnless { info.usingFallback }?.let(StorageAccess::folderLabel) ?: StorageAccess.defaultRoot(context).absolutePath
        }
        root.trimEnd('/') + "/" + when (tab) {
            DownloadsTab.MOVIES -> MediaFolders.MOVIES
            DownloadsTab.SERIES -> MediaFolders.SERIES
            DownloadsTab.RECORDINGS -> MediaFolders.TV
        }
    }
    val storageText = remoteLabel?.let { it.ifEmpty { stringResource(R.string.files_folder_unavailable) } } ?: storage?.let { info ->
        val volume = remember(downloadRoot, info.usingFallback) { volumeName(context, downloadRoot.takeUnless { info.usingFallback }) }
        listOfNotNull(
            volume, stringResource(R.string.content_downloads_storage_free, gigabytes(info.freeBytes), gigabytes(info.totalBytes)),
        ).joinToString(stringResource(R.string.content_epg_bits_separator))
    }

    val selectedTab = tab.ordinal
    LibraryPageFrame(
        listTab = selectedTab,
        title = stringResource(R.string.content_downloads_title),
        count = storageText,
        contentStart = contentStart,
        modifier = modifier.onFocusChanged { if (it.hasFocus) onChildFocused() },
        hints = emptyList(),
        // Read only in the hint line: the row that records is another one twice a second.
        hintsOf = {
            // An empty list is gone before it can say that it lost the focus.
            val onRow = listFocused && listIds.isNotEmpty()
            listOfNotNull(
                stringResource(R.string.common_ok) to stringResource(
                    when {
                        !onRow -> R.string.content_key_select
                        panel.shown?.playable == true -> R.string.content_key_watch
                        // OK steps to the first of them on a row that cannot be played.
                        else -> R.string.settings_key_actions
                    },
                ),
                if (onRow && panel.shown?.actions?.isNotEmpty() == true) {
                    HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.settings_key_actions)
                } else null,
                libraryBackHint(contentStart),
            )
        },
        tools = {
            val tabs = listOf(
                DownloadsTab.RECORDINGS to recorded.takeIf { loadedRecordings != null },
                DownloadsTab.MOVIES to movies.size.takeIf { loadedDownloads != null },
                DownloadsTab.SERIES to series.size.takeIf { loadedDownloads != null },
            )
            LibraryTabs(
                tabs = tabs.map { (t, n) -> LibraryTab(stringResource(t.labelRes), n) },
                selected = selectedTab,
                onSelect = {
                    // A download can have the number of a recording.
                    if (tabs[it].first != tab) lastFocusedId = null
                    vm.openTab(tabs[it].first); scope.launch { runCatching { listState.scrollToItem(0) } }
                },
                focus = tabFocus,
            )
            Spacer(Modifier.weight(1f))
            if (tab == DownloadsTab.RECORDINGS) StageTool(stringResource(R.string.recording_open_guide), onClick = onOpenGuide, icon = OwnTVIcon.EPG)
            StageTool(
                stringResource(R.string.content_downloads_options), onClick = { showOptions = true }, icon = OwnTVIcon.GEAR,
                modifier = Modifier.focusRequester(optionsFocus),
            )
        },
        panel = if (listIds.isEmpty()) null else ({
            panel.shown?.let { row ->
                val recording = if (tab == DownloadsTab.RECORDINGS) recordings.firstOrNull { rowFocus[it.id] === row.focus } else null
                DownloadPanel(row, recording, panel)
            }
        }),
    ) {
        Column(Modifier.fillMaxSize()) {
            // The chosen folder is missing (USB stick out): new downloads go to the app's own folder until it is back.
            if (storage?.usingFallback == true) {
                Text(
                    stringResource(R.string.content_storage_folder_fallback),
                    style = stageText(24, 500), color = StageColors.Warn, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = StageFrame.RowInset, bottom = 14.mpx),
                )
            }
            if (listIds.isEmpty()) {
                if (!loaded) return@Column
                if (tab == DownloadsTab.RECORDINGS) LibraryNote(stringResource(R.string.recording_card_empty_title), stringResource(R.string.recording_card_body))
                else LibraryNote(stringResource(R.string.content_downloads_empty))
                return@Column
            }
            CompositionLocalProvider(LocalBringIntoViewSpec provides edgeScrollSpec, LocalDownloadPanel provides panel) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 24.mpx),
                    modifier = Modifier.fillMaxSize()
                        .onFocusChanged {
                            if (listFocused && !it.hasFocus) listFocusLostAt = System.currentTimeMillis()
                            listFocused = it.hasFocus
                        }
                        .focusGroup(),
                ) {
                    if (tab == DownloadsTab.RECORDINGS) {
                        recordingItems(
                            recordings = recordings,
                            seriesRules = seriesRules,
                            focusOf = ::focusOf,
                            onFocused = rowFocused,
                            onPlay = { r -> recVm.play(r); if (!recExternal) onFullscreen() else wentExternal() },
                            onStop = { r -> recVm.stop(r) },
                            onCancel = { r -> acted(r.id); recVm.cancel(r) },
                            onRetry = { r -> recVm.retry(r) },
                            onDelete = { r -> confirmDelete = PendingDelete(r.id, r.shownTitle(), recording = true,
                                remote = tv.own.owntv.core.download.RemoteFileRelay.isRemote(r.filePath) ||
                                    tv.own.owntv.core.download.isServerDownload(r.filePath)) { recVm.delete(r) } },
                            onStopSeries = { rule -> acted(tv.own.owntv.features.recordings.seriesRowId(rule)); recVm.stopSeries(rule) },
                            missing = recMissing,
                            running = recVm.running,
                        )
                    } else {
                        val askDelete: (DownloadEntity) -> Unit = { d ->
                            val serverFile = tv.own.owntv.core.download.isServerDownload(d.filePath)
                            val finished = d.status == DownloadStatus.COMPLETED
                            // A finished server file is kept; an unfinished one is removed from the server.
                            confirmDelete = PendingDelete(d.id, titles.of(details[d.id]?.title ?: d.title), recording = false,
                                remote = serverFile && !finished, server = serverFile && finished) { vm.delete(d) }
                        }
                        val row: @Composable (DownloadEntity) -> Unit = { d ->
                            DownloadItem(
                                d, details[d.id], downloading, vm, onFullscreen, externalPlayerOn,
                                focusOf(d.id), askDelete, rowFocused, wentExternal, gone = d.filePath in missing,
                            )
                        }
                        downloadGroup(R.string.content_downloads_group_downloading, downloading, first = true, row)
                        downloadGroup(R.string.content_downloads_group_on_tv, onTv, first = downloading.isEmpty(), row)
                        downloadGroup(R.string.download_servers, onServer, first = downloading.isEmpty() && onTv.isEmpty(), row)
                    }
                }
            }
        }
    }

    if (showOptions) {
        LibraryMenu(stringResource(R.string.content_downloads_options), onDismiss = { showOptions = false }) { first ->
            // What playing does to a download on a one-stream playlist; OK steps through the three answers.
            StagePopupOption(
                stringResource(R.string.content_download_watch_setting), value = stringResource(watchChoiceLabel(watchChoice)),
                onClick = { vm.setDownloadWatchChoice(nextWatchChoice(watchChoice)) }, modifier = first,
                leading = { StagePopupIcon(OwnTVIcon.PLAY) },
            )
            StagePopupOption(
                stringResource(R.string.settings_download_folder), subtitle = tabFolder ?: storageText,
                onClick = { showOptions = false; destination.chooseLocation { showFolderPicker = true } },
                leading = { StagePopupIcon(OwnTVIcon.FOLDER) },
            )
            StagePopupOption(
                stringResource(R.string.download_servers), onClick = { showOptions = false; destination.manage() },
                leading = { StagePopupIcon(OwnTVIcon.NETWORK) },
            )
        }
    }

    // The volume picker Settings used to open, unchanged, only its door moved. Closing it returns to the tool.
    if (showFolderPicker) {
        StorageBrowser(
            title = stringResource(R.string.settings_download_folder_title),
            mode = BrowseMode.FOLDER,
            onPick = { vm.setDownloadRoot(it.absolutePath); showFolderPicker = false },
            onDismiss = { showFolderPicker = false },
        )
    }
    // A folder that was refused, or replaced by the app's own on that drive, is said at once.
    val pickedFolder by vm.pickedFolder.collectAsStateWithLifecycle()
    pickedFolder?.message?.let { message ->
        val folder = downloadRoot.takeIf { pickedFolder == tv.own.owntv.core.storage.PickedFolder.APP_FOLDER }
        tv.own.owntv.ui.stage.StageNotice(
            title = stringResource(R.string.settings_download_folder),
            body = stringResource(message).let { if (folder == null) it else it + '\n' + folder },
            onDismiss = vm::folderNoticeRead,
        )
    }
    // The question goes with its row: a lock that shut meanwhile takes both away. A download can have the number of
    // a recording. The button that asked is gone then as well, so the focus goes to the tabs.
    val asked = confirmDelete?.takeIf { it.recording == (tab == DownloadsTab.RECORDINGS) && it.id in listIds }
    SideEffect {
        if (asked == null && confirmDelete != null) {
            confirmDelete = null
            scope.launch { withFrameNanos { }; runCatching { tabFocus.requestFocus() } }
        }
    }
    asked?.let { p ->
        tv.own.owntv.features.settings.ConfirmDialog(
            title = stringResource(R.string.content_downloads_delete_title, p.title),
            message = stringResource(when {
                p.remote -> R.string.files_delete_message
                p.server -> R.string.content_downloads_delete_message_server
                p.recording -> R.string.recording_delete_message
                else -> R.string.content_downloads_delete_message
            }),
            onConfirm = { confirmDelete = null; acted(p.id); p.delete() },
            onDismiss = { confirmDelete = null; scope.launch { withFrameNanos { }; focusRow(p.id) } },
        )
    }
    var pickerWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showFolderPicker) {
        if (showFolderPicker) pickerWasOpen = true
        else if (pickerWasOpen) { pickerWasOpen = false; withFrameNanos { }; runCatching { optionsFocus.requestFocus() } }
    }
}

private fun watchChoiceLabel(c: SettingsRepository.DownloadWatchChoice): Int = when (c) {
    SettingsRepository.DownloadWatchChoice.ASK -> R.string.content_download_watch_ask
    SettingsRepository.DownloadWatchChoice.PAUSE -> R.string.content_download_watch_pause
    SettingsRepository.DownloadWatchChoice.KEEP -> R.string.content_download_watch_keep
}

private fun nextWatchChoice(c: SettingsRepository.DownloadWatchChoice): SettingsRepository.DownloadWatchChoice =
    SettingsRepository.DownloadWatchChoice.entries.let { it[(c.ordinal + 1) % it.size] }

/** A heading and its rows; nothing when the group is empty. */
private fun LazyListScope.downloadGroup(
    labelRes: Int,
    rows: List<DownloadEntity>,
    first: Boolean,
    row: @Composable (DownloadEntity) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "hdr_$labelRes") { StageListLabel(stringResource(labelRes), first) }
    items(rows, key = { "d_${it.id}" }) { row(it) }
}

/** The heading above a group of rows. */
@Composable
internal fun StageListLabel(text: String, first: Boolean) = LibraryHeading(text, first)

@Composable
private fun DownloadItem(
    d: DownloadEntity,
    info: DownloadDetails?,
    queue: List<DownloadEntity>,
    vm: DownloadsViewModel,
    onFullscreen: () -> Unit,
    externalPlayerOn: Boolean,
    focus: FocusRequester,
    onDelete: (DownloadEntity) -> Unit,
    onFocused: (Long) -> Unit,
    wentExternal: () -> Unit,
    /** Its file (finished or partial) is no longer on the drive. Finished: only Delete; stopped: Resume/Retry start over. */
    gone: Boolean = false,
) {
    val delete = StageAction(stringResource(R.string.common_delete), OwnTVIcon.TRASH) { onDelete(d) }
    val server = tv.own.owntv.core.download.isServerDownload(d.filePath)
    val actions = if ((gone || server) && d.status == DownloadStatus.COMPLETED) listOf(delete) else when (d.status) {
        DownloadStatus.COMPLETED -> listOf(StageAction(stringResource(R.string.content_downloads_external), OwnTVIcon.EXTERNAL) { wentExternal(); vm.playExternal(d) }, delete)
        DownloadStatus.FAILED -> listOf(StageAction(stringResource(R.string.common_retry), OwnTVIcon.REFRESH) { vm.retry(d) }, delete)
        DownloadStatus.PAUSED -> listOf(StageAction(stringResource(R.string.common_resume), OwnTVIcon.PLAY) { vm.resume(d) }, delete)
        DownloadStatus.RUNNING, DownloadStatus.QUEUED -> listOf(StageAction(stringResource(R.string.content_downloads_pause), OwnTVIcon.PAUSE) { vm.pause(d) }, delete)
    }
    StageDownloadRow(
        title = rememberShownTitles().of(info?.title ?: d.title),
        line = downloadLine(d, info),
        // A server download's stored path is a sealed reference, not a place anyone can read.
        path = d.filePath.takeUnless { server },
        onFocused = { onFocused(d.id) },
        focus = focus,
        actions = actions,
        // OK plays a finished download; on any other row it steps to the row's first action.
        onClick = if (d.status == DownloadStatus.COMPLETED && !gone && !server) ({
            vm.play(d)
            if (!externalPlayerOn || tv.own.owntv.core.jellyfin.isJellyfinCatalogItem(d.streamUrl)) onFullscreen() else wentExternal()
        }) else null,
        art = {
            VodPosterArt(info?.artUrl?.takeIf { it.isNotBlank() } ?: d.posterUrl, OwnTVIcon.MOVIES, title = rememberShownTitles().of(info?.title ?: d.title))
        },
    ) {
        if (gone) StatusLine(stringResource(R.string.content_downloads_file_missing), StageColors.Danger) else DownloadStatusText(d, vm.active, queue)
    }
}

/** "2026 · 1 h 38 min · 1080p · 3.1 GB" for a film, "Season 1 · Episode 3 · 2.4 GB" for an episode. */
@Composable
private fun downloadLine(d: DownloadEntity, info: DownloadDetails?): String = buildList {
    info?.year?.let { add(it.toString()) }
    info?.season?.let { add(stringResource(R.string.content_season, it)) }
    info?.episode?.let { add(stringResource(R.string.player_episode_number, it)) }
    if (info?.season == null) info?.runtimeSecs?.takeIf { it >= 60 }?.let { add(vodRuntime(it)) }
    info?.quality?.let { add(it) }
    if (d.totalBytes > 0) add(fileSize(d.totalBytes))
}.joinToString(stringResource(R.string.content_epg_bits_separator))

/** What a row says at its end: how far the download is, what it waits for, that it is ready, or why it failed. */
@Composable
private fun DownloadStatusText(d: DownloadEntity, active: StateFlow<DownloadActivityTracker.ActiveDownload?>, queue: List<DownloadEntity>) {
    val titles = rememberShownTitles()
    val sep = stringResource(R.string.content_epg_bits_separator)
    // Why it failed, waits or was paused: core's wording, the same on the phone.
    val reason = tv.own.owntv.core.download.DownloadReasons.displayTextOf(d, androidx.compose.ui.platform.LocalResources.current)
    when (d.status) {
        DownloadStatus.COMPLETED -> if (tv.own.owntv.core.download.isServerDownload(d.filePath)) {
            StatusLine(stringResource(R.string.settings_metadata_server_label), StageColors.Text)
        } else StageReady()
        DownloadStatus.FAILED -> StatusLine(
            listOfNotNull(stringResource(R.string.content_downloads_failed_group), reason).joinToString(sep), StageColors.Danger,
        )
        DownloadStatus.QUEUED -> StatusLine(
            reason
                ?: DownloadQueue.startsAfter(queue, d.id)?.let { stringResource(R.string.content_downloads_starts_after, titles.of(it.title)) }
                ?: stringResource(R.string.content_downloads_queued),
        )
        DownloadStatus.RUNNING, DownloadStatus.PAUSED -> {
            // Read here, so that only this text is drawn again for it, twice a second.
            val live = active.collectAsStateWithLifecycle().value?.takeIf { it.id == d.id }
            val done = live?.downloadedBytes ?: d.downloadedBytes
            val total = live?.totalBytes?.takeIf { it > 0 } ?: d.totalBytes
            val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
            val rest = buildList {
                if (d.status == DownloadStatus.PAUSED) add(reason ?: stringResource(R.string.content_downloads_paused))
                live?.bytesPerSecond?.takeIf { it > 0 }?.let { add(stringResource(R.string.content_downloads_speed, decimal(it / 1_048_576.0))) }
                live?.secondsLeft?.let { add(stringResource(R.string.home_time_left, vodRuntime(maxOf(60, (ceil(it / 60.0) * 60).toInt())))) }
                if (fraction == null) add(fileSize(done))
            }
            Text(
                buildAnnotatedString {
                    fraction?.let { withStyle(SpanStyle(color = StageColors.Text, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)) { append(stringResource(R.string.content_progress_percent, (it * 100).toInt())) } }
                    rest.forEachIndexed { i, s -> if (i > 0 || fraction != null) append(sep); append(s) }
                },
                style = stageText(22, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.mpx),
            )
            StageProgress(fraction ?: 0f, Modifier.fillMaxWidth(), flat = true)
        }
    }
}

@Composable
internal fun StatusLine(text: String, color: Color = StageColors.Muted) {
    Text(text, style = stageText(22, 500), color = color, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
}

/** "✓ Ready to watch". */
@Composable
internal fun StageReady() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.mpx), verticalAlignment = Alignment.CenterVertically) {
        tv.own.owntv.ui.components.OwnTVIcon(OwnTVIcon.CHECK, StageColors.Ok, Modifier.size(22.mpx))
        Text(stringResource(R.string.content_downloads_ready), style = stageText(22, 600), color = StageColors.Ok, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A delete waiting for its answer: the row it came from, the name the question shows, and what Delete does. */
private class PendingDelete(
    val id: Long, val title: String, val recording: Boolean, val remote: Boolean = false,
    /** A finished download on a server: only the entry goes, the file stays there. */
    val server: Boolean = false,
    val delete: () -> Unit,
)

/** One thing that can be done to a row, as a button in the panel. */
internal data class StageAction(val text: String, val icon: OwnTVIcon, val onClick: () -> Unit)

/** What the panel shows about one row. [focus] is the row's own, and tells the rows apart. */
internal class DownloadPanelRow(
    val focus: FocusRequester, val title: String, val line: String, val path: String?, val actions: List<StageAction>,
    /** OK plays it. */
    val playable: Boolean,
)

/** The row the panel is about: the one that had focus last, and before that the first in the list. */
internal class DownloadPanelState {
    var shown by mutableStateOf<DownloadPanelRow?>(null)
    val firstAction = FocusRequester()
}

private val LocalDownloadPanel = staticCompositionLocalOf<DownloadPanelState?> { null }

/**
 * A download or recording: the picture, its title over a muted line, and its status at the end. What can be done
 * to it is in the panel beside the list, one press to the side, so rows keep one height and nothing moves while
 * walking through them.
 */
@Composable
internal fun StageDownloadRow(
    title: String,
    line: String,
    /** Where the file is, or will be, on disk: the whole path, because the disk is the part worth reading. */
    path: String?,
    focus: FocusRequester,
    actions: List<StageAction>,
    onClick: (() -> Unit)?,
    onFocused: () -> Unit,
    art: @Composable () -> Unit,
    status: @Composable () -> Unit,
) {
    val panel = LocalDownloadPanel.current
    val row = DownloadPanelRow(focus, title, line, path, actions, playable = onClick != null)
    // The status of a row changes while it is shown, and with it what can be done.
    SideEffect { if (panel != null && (panel.shown == null || panel.shown?.focus === focus)) panel.shown = row }
    LibraryRow(
        onClick = { if (onClick != null) onClick() else runCatching { panel?.firstAction?.requestFocus() } },
        height = 104.mpx,
        rowModifier = Modifier
            .focusRequester(focus)
            .focusProperties { if (panel != null && actions.isNotEmpty()) end = panel.firstAction }
            .onFocusChanged { if (it.isFocused) { panel?.shown = row; onFocused() } },
    ) {
        Box(Modifier.size(142.mpx, 80.mpx).clip(RoundedCornerShape(StageRadii.Plate))) { art() }
        LibraryRowText(title, line)
        Column(Modifier.width(270.mpx), horizontalAlignment = Alignment.End) { status() }
    }
}

/** The panel beside the list: the row in focus in full, and its actions. */
@Composable
private fun DownloadPanel(row: DownloadPanelRow, recording: RecordingEntity?, state: DownloadPanelState) {
    Text(row.title, style = stageText(32, 700), color = StageColors.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Text(row.line, style = stageText(24, 500), color = StageColors.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.mpx))
    Column(Modifier.padding(top = 20.mpx).focusGroup(), verticalArrangement = Arrangement.spacedBy(10.mpx)) {
        row.actions.forEachIndexed { i, action ->
            StageButton(
                action.text, onClick = action.onClick, icon = action.icon,
                modifier = Modifier.fillMaxWidth()
                    .then(if (i == 0) Modifier.focusRequester(state.firstAction) else Modifier)
                    .focusProperties { start = row.focus },
            )
        }
    }
    val details = recording?.details
    val length = details?.lengthMin?.let { stringResource(R.string.player_duration_minutes, it) }
    val facts = details?.let { it.categoryList + programmeFacts(it, length) }.orEmpty()
    if (facts.isNotEmpty()) {
        Text(
            facts.joinToString(stringResource(R.string.content_epg_bits_separator)), style = stageText(22, 500), color = StageColors.Muted,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 22.mpx),
        )
    }
    recording?.description?.takeIf { it.isNotBlank() }?.let {
        Text(
            it, style = stageText(24, 400).copy(lineHeight = 34.mpxSp), color = StageColors.Body,
            maxLines = 8, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.mpx),
        )
    }
    row.path?.takeIf { it.isNotBlank() }?.let {
        Text(
            StorageAccess.folderLabel(it) ?: it, style = stageText(22, 500), color = StageColors.Dim,
            maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.mpx),
        )
    }
}

/** "Today 21:10", "Tomorrow 06:00", "Thu 2 Oct 20:15", the guide's own day words. */
@Composable
internal fun recordingWhen(atMs: Long): String =
    guideDayLabel(localMidnight(atMs)) + " " + tv.own.owntv.ui.format.rememberBestDateFormatter("jm")(atMs)

/** The recordings tab's rows, top to bottom, in the order [recordingItems] draws them. */
private fun recordingIdsInOrder(recordings: List<RecordingEntity>, seriesRules: List<SeriesRecording>): List<Long> =
    seriesRules.map { tv.own.owntv.features.recordings.seriesRowId(it.rule) } +
        tv.own.owntv.features.recordings.recordingGroups(recordings).flatMap { (_, list) -> list.map { it.id } }

/** 3.1 GB from a gigabyte up, 840.2 MB below it. */
@Composable
internal fun fileSize(bytes: Long): String =
    if (bytes >= 1_073_741_824L) stringResource(R.string.common_size_gb, decimal(bytes / 1_073_741_824.0))
    else stringResource(R.string.common_size_mb, decimal(bytes / 1_048_576.0))

private fun gigabytes(bytes: Long): String = decimal(bytes.coerceAtLeast(0) / 1_073_741_824.0)

private fun decimal(value: Double): String = NumberFormat.getNumberInstance().apply {
    minimumFractionDigits = 1
    maximumFractionDigits = 1
}.format(value)

/**
 * The volume's own name as Android words it, in the user's language, "USB drive", "Internal shared
 * storage", a stick's label. [root] is the download folder (a path or a document-tree URI); blank or null = the
 * app's own folder. Null when the system cannot say, and the crumb then shows the free space alone.
 */
private fun volumeName(context: Context, root: String?): String? = runCatching {
    val sm = context.getSystemService(StorageManager::class.java)
    val volume = if (root != null && root.startsWith("content://")) {
        val id = android.net.Uri.decode(root.substringAfterLast('/')).substringBefore(':')
        sm.storageVolumes.firstOrNull { if (id == "primary") it.isPrimary else it.uuid.equals(id, ignoreCase = true) }
    } else {
        sm.getStorageVolume(java.io.File(root?.takeIf { it.isNotBlank() } ?: StorageAccess.defaultRoot(context).absolutePath))
    }
    volume?.getDescription(context)
}.getOrNull()
