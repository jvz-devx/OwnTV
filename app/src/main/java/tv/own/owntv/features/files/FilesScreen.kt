package tv.own.owntv.features.files

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.files.FileListing
import tv.own.owntv.core.files.FilePlaceKind
import tv.own.owntv.core.files.FilePlacePicker
import tv.own.owntv.core.files.FilePlaces
import tv.own.owntv.core.files.FileSort
import tv.own.owntv.core.files.FileViewMode
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.core.files.LocalFileKind
import tv.own.owntv.core.files.LocalFileProgressStore
import tv.own.owntv.core.files.LocalFiles
import tv.own.owntv.core.files.labelRes
import tv.own.owntv.core.player.ExternalPlayerLauncher
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.storage.StorageAccess
import tv.own.owntv.features.more.LibraryMenu
import tv.own.owntv.features.more.LibraryNote
import tv.own.owntv.features.more.PageFocus
import tv.own.owntv.features.more.neighbourOf
import tv.own.owntv.player.OwnTVPlayer
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageConfirm
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StagePopupButton
import tv.own.owntv.ui.stage.StagePopupDivider
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.stage.StagePopupRadio
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

private data class FolderContents(
    val listing: FileListing,
    val entries: List<LocalFile>,
    val subtitleTitles: Set<String>,
)
private data class SavedFolder(val path: String?)

/** A finished folder load: the folder it is for (null = the starting points) and its listing. */
private data class DeviceLoaded(val folder: File?, val result: Result<FolderContents>?)

/**
 * Item counts of folders already counted, for the whole app session. Keyed by the folder entry itself, whose
 * modified time changes when something is added to or removed from it, so a changed folder is counted again.
 */
private val folderCounts = android.util.LruCache<LocalFile, Int>(512)

@Composable
internal fun FilesScreen(
    contentStart: Dp,
    active: Boolean,
    restoreFocus: Boolean,
    lastPlayedPath: String?,
    onRestored: () -> Unit,
    onChildFocused: () -> Unit,
    onEntryHook: ((() -> Boolean)?) -> Unit,
    player: OwnTVPlayer,
    onPlay: (FileListing, List<LocalFile>, LocalFile, Long, Long?) -> Unit,
    onMusicPlay: suspend (Long, List<tv.own.owntv.core.jellyfin.JellyfinMusicItem>, tv.own.owntv.core.jellyfin.JellyfinMusicItem, Long) -> Unit,
    onPlayJellyfin: (tv.own.owntv.core.database.entity.SourceEntity, List<LocalFile>, LocalFile, Long) -> Unit,
    onPlayWebdav: (tv.own.owntv.core.download.DownloadServerProfile, FileListing, List<LocalFile>, LocalFile, Long, Long?) -> Unit,
    onAddPlaylist: () -> Unit,
    settings: SettingsRepository = koinInject(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile by settings.activeProfileId.collectAsStateWithLifecycle(null)
    val sources = koinInject<tv.own.owntv.core.database.dao.SourceDao>()
    val musicSources by remember(profile) { profile?.let(sources::observeForProfile) ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val filePlaces by settings.activeFilePlaces.collectAsStateWithLifecycle(null)
    // Held above the early returns, so they survive while the music browser is shown in place of the files.
    val musicFocus = remember { FocusRequester() }
    var musicClosed by remember { mutableStateOf(false) }
    var musicOpened by remember { mutableStateOf(false) }
    // Which tabs and folders there are is known a moment later. Drawn before that, the screen would open on This
    // device for want of the others, and take the focus there.
    val activeProfile = profile ?: return
    LaunchedEffect(activeProfile) { FilesMediaPreviewStore.shared.syncProfile(activeProfile) }
    val spots = FilesSpots.of(activeProfile)
    val rawMusicSources = musicSources ?: return
    val jellyfinSources = remember(rawMusicSources) {
        rawMusicSources.filter { it.type == tv.own.owntv.core.model.SourceType.JELLYFIN && !it.password.isNullOrBlank() }
    }
    val places = filePlaces ?: return
    if (spots.music.isOpen && jellyfinSources.isNotEmpty()) {
        JellyfinMusicScreen(
            jellyfinSources, spots.music, active,
            focusOnOpen = musicOpened,
            restoreFocus = restoreFocus,
            onRestored = onRestored,
            player = player,
            onClose = { musicOpened = false; spots.music.close(); musicClosed = true },
            onPlay = onMusicPlay,
            onEntryHook = onEntryHook,
            contentStart = contentStart,
            modifier = Modifier.onFocusChanged { if (it.hasFocus) onChildFocused() },
        )
        return
    }
    LaunchedEffect(musicClosed) {
        if (!musicClosed) return@LaunchedEffect
        withFrameNanos { }
        runCatching { musicFocus.requestFocus() }
        musicClosed = false
    }
    // Tabs: This device always; Jellyfin with a signed-in Jellyfin playlist; WebDAV with a saved server.
    val webdavServers by koinInject<tv.own.owntv.core.download.DownloadServerProfileStore>().profiles.collectAsStateWithLifecycle()
    val picker = koinInject<FilePlacePicker>()
    FilePlacesPanel(onAddJellyfin = onAddPlaylist, picker = picker)
    val tabs = listOfNotNull(FilePlaceKind.DEVICE, FilePlaceKind.JELLYFIN.takeIf { jellyfinSources.isNotEmpty() },
        FilePlaceKind.WEBDAV.takeIf { webdavServers.isNotEmpty() })
    val tab = spots.tab.takeIf { it in tabs } ?: FilePlaceKind.DEVICE
    val tabFocus = remember { FilePlaceKind.entries.associateWith { FocusRequester() } }
    var tabChosen by remember { mutableStateOf(false) }
    // The chosen tab's button belongs to the new layout; without this, focus falls back to the side menu.
    LaunchedEffect(tab, tabChosen) {
        if (!tabChosen) return@LaunchedEffect
        for (attempt in 1..10) {
            withFrameNanos { }
            if (runCatching { tabFocus.getValue(tab).requestFocus() }.getOrDefault(false)) break
        }
        tabChosen = false
    }
    val header: @Composable () -> Unit = { FilesTabs(tabs, tab, { spots.tab = it; tabChosen = true }, tabFocus) }
    if (tab != FilePlaceKind.DEVICE) {
        val remoteTabRoots = remember(tab, places, jellyfinSources, webdavServers) {
            remoteRoots(tab, places, jellyfinSources, webdavServers)
        }
        RemoteFilesPane(
            kind = tab,
            spot = spots.remote(tab),
            roots = remoteTabRoots,
            header = header,
            contentStart = contentStart,
            onManage = picker::open,
            active = active,
            restoreFocus = restoreFocus,
            onRestored = onRestored,
            onEntryHook = onEntryHook,
            onOpenMusic = if (tab == FilePlaceKind.JELLYFIN) { { musicOpened = true; spots.music.open() } } else null,
            musicFocus = musicFocus,
            onPlayJellyfin = onPlayJellyfin,
            onPlayWebdav = onPlayWebdav,
            modifier = Modifier.onFocusChanged { if (it.hasFocus) onChildFocused() },
        )
        return
    }
    val folderFlow = remember(settings) { settings.filesFolder.map(::SavedFolder) }
    val savedFolder by folderFlow.collectAsStateWithLifecycle(null)
    val sort by settings.filesSort.collectAsStateWithLifecycle(FileSort.NAME to false)
    val view by settings.filesViewMode.collectAsStateWithLifecycle(FileViewMode.LIST)
    val onlineCovers by settings.onlineCovers.collectAsStateWithLifecycle(false)
    var refresh by remember { mutableIntStateOf(0) }
    val progressStore = koinInject<LocalFileProgressStore>()
    val progressFlow = remember(profile) { profile?.let(progressStore::observe) ?: flowOf(emptyMap()) }
    val progress by progressFlow.collectAsStateWithLifecycle(emptyMap())
    val playingPath by player.activeLocalFile.collectAsStateWithLifecycle()
    LaunchedEffect(progressStore) { progressStore.prune() }
    val storage by produceState<Pair<Boolean, List<StorageAccess.StorageRoot>>?>(null, refresh) {
        value = withContext(Dispatchers.IO) {
            val access = StorageAccess.hasStorageAccess(context)
            access to StorageAccess.storageRoots(context).filter { access || it.kind == StorageAccess.RootKind.APP }
        }
    }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    val internalLabel = stringResource(R.string.content_storage_internal)
    val removableLabel = stringResource(R.string.content_storage_removable)
    val appLabel = stringResource(R.string.content_storage_app)
    // This device's storage, then the folders the profile added (paths; readable only with storage access).
    val roots = remember(storage, places, internalLabel, removableLabel, appLabel) {
        val access = storage?.first == true
        val deviceRoots = storage?.second.orEmpty().map { storageRoot ->
            val label = when (storageRoot.kind) {
                StorageAccess.RootKind.INTERNAL -> internalLabel
                StorageAccess.RootKind.REMOVABLE -> storageRoot.volumeName ?: removableLabel
                StorageAccess.RootKind.APP -> appLabel
            }
            DeviceRoot(storageRoot.file.normalize(), label)
        }
        val addedRoots = if (!access) emptyList() else {
            places.of(FilePlaceKind.DEVICE)
                .filter { it.location.startsWith('/') }
                .map { DeviceRoot(File(it.location).normalize(), it.name) }
        }
        deviceRoots + addedRoots
    }
    val previousRoots = remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(roots) {
        val currentPaths = roots.mapTo(HashSet(roots.size)) { it.file.path }
        val removed = previousRoots.value - currentPaths
        for (prefix in removed) forgetFilesMediaPreviewsUnder(prefix)
        previousRoots.value = currentPaths
    }
    val candidate = remember(savedFolder) { savedFolder?.path?.let { File(it).normalize() } }
    val root = remember(candidate, roots) { rootOf(candidate, roots) }
    val folder = candidate.takeIf { root != null }
    val (contents, contentsFresh) = rememberLoaded(listOf(folder, sort, refresh)) {
        DeviceLoaded(folder, folder?.let { directory ->
            try {
                val listing = LocalFiles.list(directory)
                val (visible, subtitleTitles) = withContext(Dispatchers.IO) {
                    listing.visible(sort.first, sort.second) to subtitleTitlesIn(directory)
                }
                Result.success(FolderContents(listing, visible, subtitleTitles))
            } catch (e: IOException) {
                Result.failure(e)
            } catch (e: SecurityException) {
                Result.failure(e)
            }
        })
    }
    // What is on screen: the last folder that finished loading, so the title, path and list change together.
    val shown = if (contentsFresh || contents == null) folder else contents.folder
    val shownRoot = remember(shown, roots) { rootOf(shown, roots) }
    val listing = contents?.result?.getOrNull()
    val folderCover = remember(listing?.listing) { listing?.listing?.audioCover() }
    var query by rememberSaveable(folder?.path) { mutableStateOf("") }
    val entries = remember(shown, roots, listing, query) {
        if (shown == null) {
            roots.map { LocalFile(it.file.path, it.label, LocalFileKind.FOLDER) }.distinctBy { it.location }
        } else {
            val all = listing?.entries.orEmpty()
            val q = query.trim()
            if (q.isEmpty()) all else all.filter { it.name.contains(q, ignoreCase = true) }
        }
    }
    val indexByLocation = remember(entries) {
        HashMap<String, Int>(entries.size).apply {
            entries.forEachIndexed { index, entry -> putIfAbsent(entry.location, index) }
        }
    }
    val http = koinInject<okhttp3.OkHttpClient>()
    val media = remember(http) { FilesMediaPreview(http) }
    LaunchedEffect(refresh) { if (refresh > 0) media.clearVisitFailures() }
    val integerFormat = remember { java.text.NumberFormat.getIntegerInstance() }
    var focusedPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showSort by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<LocalFile?>(null) }
    var info by remember { mutableStateOf<LocalFile?>(null) }
    var resume by remember { mutableStateOf<Pair<LocalFile, Long>?>(null) }
    var pendingDelete by remember { mutableStateOf<LocalFile?>(null) }
    var deleteError by remember { mutableStateOf(false) }
    val headerFocus = remember { FocusRequester() }
    val fileFocus = remember { FocusRequester() }
    val previewOpenFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val park = remember { FocusPark() }
    var pendingFolderFocus by remember { mutableStateOf<Pair<String?, String?>?>(null) }
    // A folder being opened is focused only once its own list is on screen.
    val folderFocus = pendingFolderFocus?.takeIf { it.first == shown?.path }
    // Derived so moving focus only recomposes the affected rows and details panel, not the whole screen.
    val focusedIndexState = remember(entries, indexByLocation, folderFocus, restoreFocus, lastPlayedPath) {
        derivedStateOf {
            val wantedPath = when {
                folderFocus != null -> folderFocus.second
                restoreFocus -> lastPlayedPath ?: focusedPath
                else -> focusedPath
            }
            (if (wantedPath != null) indexByLocation[wantedPath] else null) ?: if (entries.isEmpty()) -1 else 0
        }
    }
    val selectedArtwork = remember(folderCover, onlineCovers) { mutableStateOf<Pair<LocalFile, Bitmap>?>(null) }
    val (listState, gridState) = rememberFolderScroll("device:${shown?.path}") { (focusedIndexState.value - 2).coerceAtLeast(0) }

    fun openFolder(path: String?, focusEntry: String? = null) {
        park.park()
        pendingFolderFocus = path to focusEntry
        scope.launch { settings.setFilesFolder(path) }
    }

    fun goUp() {
        openFolder(folder?.parentFile?.path?.takeIf { folder != root?.file }, focusEntry = folder?.path)
    }

    suspend fun scrollToFile(index: Int) {
        if (view == FileViewMode.GRID) gridState.scrollToItem(index) else listState.scrollToItem(index)
    }

    val pageFocus = remember { PageFocus() }
    BackHandler(enabled = active && pageFocus.here && folder != null && !showSort && menu == null && info == null && resume == null && pendingDelete == null) {
        if (query.isNotBlank()) query = "" else goUp()
    }
    val failed = contents?.result?.isFailure == true
    val entryFocus = when {
        failed -> retryFocus
        entries.isNotEmpty() && storage?.first == true -> fileFocus
        else -> headerFocus
    }
    val currentEntryFocus by rememberUpdatedState(entryFocus)
    DisposableEffect(onEntryHook, headerFocus) {
        onEntryHook {
            runCatching { currentEntryFocus.requestFocus() }.getOrDefault(false) ||
                runCatching { headerFocus.requestFocus() }.getOrDefault(false)
        }
        onDispose { onEntryHook(null) }
    }
    LaunchedEffect(view) {
        val index = focusedIndexState.value
        if (index >= 0) scrollToFile(index)
    }
    LaunchedEffect(active, restoreFocus, folderFocus, contents, contentsFresh, folder, savedFolder, storage, view) {
        if (!active || (!restoreFocus && folderFocus == null) || !contentsFresh) return@LaunchedEffect
        if (savedFolder == null || storage == null) return@LaunchedEffect
        withFrameNanos { }
        val index = focusedIndexState.value
        revealFile(index, view == FileViewMode.GRID, listState, gridState)
        val target = if (failed) retryFocus else if (index >= 0) fileFocus else headerFocus
        if (!runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        park.release()
        if (folderFocus != null) pendingFolderFocus = null
        if (restoreFocus) onRestored()
    }
    fun start(file: LocalFile, position: Long) {
        listing?.let { onPlay(it.listing, it.entries, file, position, profile) }
    }
    fun play(file: LocalFile) {
        val position = progressStore.resumePosition(progress, file)
        if (position == null) start(file, 0) else resume = file to position
    }
    fun open(file: LocalFile) {
        if (file.kind == LocalFileKind.FOLDER) openFolder(file.location) else play(file)
    }

    val grid = view == FileViewMode.GRID
    // The storage volume, then every folder below it down to the one shown.
    val path = remember(shown, shownRoot) {
        if (shown == null || shownRoot == null) emptyList() else {
            val top = shownRoot.file
            listOf(shownRoot.label) + generateSequence(shown) { it.parentFile }.takeWhile { it != top }.map { it.name }.toList().asReversed()
        }
    }
    FilesFrame(
        title = path.lastOrNull() ?: stringResource(R.string.files_title),
        path = path,
        park = park,
        contentStart = contentStart,
        modifier = pageFocus.modifier.onFocusChanged { if (it.hasFocus) onChildFocused() },
        tools = {
            header()
            Spacer(Modifier.weight(1f))
            if (shown == null) {
                val locked = storage?.first == false
                if (locked) {
                    StageTool(
                        stringResource(R.string.setup_grant_storage_access), { StorageAccess.openStoragePermissionSettings(context) },
                        Modifier.focusRequester(headerFocus), icon = OwnTVIcon.LOCK, boxed = true,
                    )
                }
                // Also while storage access is still being checked, so entering the page always has somewhere to land.
                StageTool(stringResource(R.string.files_manage), picker::open, if (locked) Modifier else Modifier.focusRequester(headerFocus), icon = OwnTVIcon.GEAR)
            } else {
                // Inside a folder the remote's Back goes up; an empty folder's focus waits here.
                StageSearchField(query, { query = it }, stringResource(R.string.common_search),
                    fieldModifier = Modifier.widthIn(max = 260.mpx).focusRequester(headerFocus))
                StageTool(
                    stringResource(R.string.content_epg_sort_button, stringResource(sort.first.labelRes)), { showSort = true },
                    trailingIcon = if (sort.second) OwnTVIcon.CHEVRON_DOWN else OwnTVIcon.CHEVRON_UP,
                )
            }
            val viewLabel = stringResource(if (grid) R.string.library_files_show_list else R.string.library_files_show_grid)
            StageTool(
                null, { scope.launch { settings.setFilesViewMode(if (grid) FileViewMode.LIST else FileViewMode.GRID) } },
                Modifier.semantics { contentDescription = viewLabel }, icon = if (grid) OwnTVIcon.LIST else OwnTVIcon.GRID,
            )
        },
        panel = if (entries.isEmpty()) null else {
            {
                val file = entries.getOrNull(focusedIndexState.value)
                if (file != null) {
                    FilesDetails(
                        file, media,
                        sidecarSubtitles = hasSubtitleTitle(file, listing?.subtitleTitles.orEmpty()),
                        audioArtwork = selectedArtwork.value?.takeIf { it.first == file }?.second,
                        onOpen = { open(file) },
                        onActions = { menu = file },
                        openFocus = previewOpenFocus,
                        fileFocus = fileFocus,
                    )
                }
            }
        },
    ) {
        when {
            failed -> FilesUnavailable(retryFocus) {
                media.clearVisitFailures()
                park.park()
                pendingFolderFocus = shown?.path to null
                refresh++
            }
            listing != null && entries.isEmpty() ->
                LibraryNote(if (query.isBlank()) stringResource(R.string.files_empty) else stringResource(R.string.search_nothing_found, query))
            entries.isNotEmpty() -> FilesList(
                entries, grid, listState, gridState, { focusedIndexState.value }, fileFocus, previewOpenFocus,
                onFocused = { focusedPath = it.location; if (folderFocus != null) pendingFolderFocus = null },
            ) { _, file, selected, focus ->
                val folderCount by produceState(folderCounts.get(file), file) {
                    if (value == null && shown != null && file.kind == LocalFileKind.FOLDER) {
                        kotlinx.coroutines.delay(150)
                        value = try {
                            LocalFiles.list(File(file.location)).itemCount().also { folderCounts.put(file, it) }
                        } catch (_: IOException) { null } catch (_: SecurityException) { null }
                    }
                }
                FilesCard(
                    file, media, grid, selected = selected,
                    badge = if (progressStore.resumePosition(progress, file) != null) stringResource(R.string.common_resume)
                        else folderCount?.let { integerFormat.format(it) },
                    folderCover = folderCover, onlineCovers = onlineCovers,
                    onSelectedArtwork = { selectedArtwork.value = file to it },
                    onClick = { open(file) },
                    onLongClick = if (file.kind == LocalFileKind.FOLDER) null else { { menu = file } },
                    modifier = focus,
                )
            }
        }
    }
    if (showSort) LibraryMenu(
        stringResource(R.string.content_epg_sort_button, stringResource(sort.first.labelRes)), onDismiss = { showSort = false },
    ) { first ->
        FileSort.entries.forEach { option ->
            StagePopupOption(
                title = stringResource(option.labelRes),
                modifier = if (sort.first == option) first else Modifier,
                onClick = {
                    scope.launch { settings.setFilesSort(option, sort.second) }
                    showSort = false
                },
                leading = { focused -> StagePopupRadio(sort.first == option, focused) },
            )
        }
        StagePopupDivider()
        val directions = listOf(R.string.files_sort_ascending, R.string.files_sort_descending)
        directions.forEachIndexed { index, label ->
            val descending = index == 1
            StagePopupOption(
                title = stringResource(label),
                onClick = {
                    scope.launch { settings.setFilesSort(sort.first, descending) }
                    showSort = false
                },
                leading = { focused -> StagePopupRadio(sort.second == descending, focused) },
            )
        }
    }
    menu?.let { file ->
        LibraryMenu(file.name, onDismiss = { menu = null }) { first ->
            StagePopupOption(
                title = stringResource(R.string.content_play),
                onClick = { menu = null; play(file) },
                modifier = first,
                leading = { StagePopupIcon(OwnTVIcon.PLAY) },
            )
            StagePopupOption(
                title = stringResource(R.string.content_epg_external_player),
                onClick = { menu = null; ExternalPlayerLauncher(context).launchLocal(file) },
                leading = { StagePopupIcon(OwnTVIcon.SHARE) },
            )
            StagePopupOption(
                title = stringResource(R.string.player_tool_info),
                onClick = { menu = null; info = file },
                leading = { StagePopupIcon(OwnTVIcon.INFO) },
            )
            if (file.location != playingPath) StagePopupOption(
                title = stringResource(R.string.common_delete),
                onClick = { menu = null; pendingDelete = file },
                leading = { StagePopupIcon(OwnTVIcon.TRASH) },
            )
        }
    }
    resume?.let { (file, position) ->
        StagePopup(
            onDismiss = { resume = null },
            title = stringResource(R.string.common_resume_prompt),
            width = 720.mpx,
            buttons = {
                StagePopupButton(stringResource(R.string.common_resume), { resume = null; start(file, position) })
                StagePopupButton(stringResource(R.string.common_start_over), { resume = null; start(file, 0) })
            },
        ) { Text(file.name, color = StageColors.Text, style = stageText(24, 500)) }
    }
    pendingDelete?.let { file ->
        StageConfirm(
            title = stringResource(R.string.content_downloads_delete_title, file.name),
            body = stringResource(R.string.files_delete_message),
            confirm = stringResource(R.string.common_delete),
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    val deleted = player.deleteLocalFile(file) { LocalFiles.delete(context.contentResolver, file) }
                    if (deleted) {
                        forgetFilesMediaPreview(file)
                        profile?.let { progressStore.deleted(it, file) }
                        // Its row goes, and the focus with it: wait on the row beside it until the list is read again.
                        val next = neighbourOf(entries, entries.indexOf(file))
                        park.park()
                        pendingFolderFocus = shown?.path to next?.location
                        refresh++
                    } else deleteError = true
                }
            },
            onCancel = { pendingDelete = null },
            focusCancel = true,
        )
    }
    if (deleteError) StagePopup(
        onDismiss = { deleteError = false },
        title = stringResource(R.string.files_delete_failed),
        width = 720.mpx,
        buttons = { StagePopupButton(stringResource(R.string.common_ok), { deleteError = false }) },
    ) { }
    info?.let { file ->
        StagePopup(
            onDismiss = { info = null },
            title = file.name,
            width = 720.mpx,
            buttons = { StagePopupButton(stringResource(R.string.common_done), { info = null }) },
        ) {
            Text(file.location, color = StageColors.Text, style = stageText(24, 500))
            file.sizeBytes?.let { Text(Formatter.formatFileSize(context, it), color = StageColors.Muted, style = stageText(24, 500)) }
        }
    }
}

/** A starting point of the This device tab: a storage volume or a folder the profile added ([file] is already normalized). */
private data class DeviceRoot(val file: File, val label: String)

private fun rootOf(file: File?, roots: List<DeviceRoot>): DeviceRoot? {
    if (file == null) return null
    var best: DeviceRoot? = null
    for (storageRoot in roots) {
        var cur: File? = file
        while (cur != null) {
            if (cur == storageRoot.file) {
                if (best == null || storageRoot.file.path.length > best.file.path.length) best = storageRoot
                break
            }
            cur = cur.parentFile
        }
    }
    return best
}

private val SUBTITLE_EXTENSIONS = setOf("srt", "ass", "ssa", "sub", "vtt")

/**
 * Case-insensitive set of sidecar subtitle titles in [directory], matching [LocalFiles.classify]
 * so moving focus through videos checks subtitle presence in O(1) instead of scanning the folder.
 */
internal fun subtitleTitlesIn(directory: File): Set<String> {
    val names = directory.list() ?: return emptySet()
    val titles = HashSet<String>()
    for (name in names) {
        if (name.startsWith('.') || name.isBlank()) continue
        val dot = name.lastIndexOf('.')
        if (dot <= 0) continue
        val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
        if (ext in SUBTITLE_EXTENSIONS && File(directory, name).isFile) {
            titles += name.substring(0, dot).lowercase(Locale.ROOT)
        }
    }
    return titles
}

internal fun hasSubtitleTitle(file: LocalFile, subtitleTitles: Set<String>): Boolean =
    file.kind == LocalFileKind.VIDEO && subtitleTitles.isNotEmpty() && file.title.lowercase(Locale.ROOT) in subtitleTitles
