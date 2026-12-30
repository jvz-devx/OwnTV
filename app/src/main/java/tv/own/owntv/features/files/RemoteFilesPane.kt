package tv.own.owntv.features.files

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.download.DownloadServerProfile
import tv.own.owntv.core.files.FileListing
import tv.own.owntv.core.files.FilePlaceKind
import tv.own.owntv.core.files.FilePlaces
import tv.own.owntv.core.files.FileSort
import tv.own.owntv.core.files.FileViewMode
import tv.own.owntv.core.files.FilesDownload
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.core.files.LocalFileKind
import tv.own.owntv.core.files.LocalFileProgressStore
import tv.own.owntv.core.files.RemoteFiles
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.more.LibraryMenu
import tv.own.owntv.features.more.LibraryNote
import tv.own.owntv.features.more.PageFocus
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StagePopupButton
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** Where a server tab starts: an added folder, or a whole server when nothing was added for that kind. */
internal data class RemoteRoot(
    val name: String,
    val jellyfin: SourceEntity? = null,
    val webdav: DownloadServerProfile? = null,
    /** The Jellyfin folder's item id; null = the account's libraries. */
    val jellyfinFolder: String? = null,
    /** The WebDAV folder's path inside its server. */
    val webdavPath: List<String> = emptyList(),
) {
    /** Which one it is, wherever it stands in the list and whatever it is called. */
    val key: String get() = when {
        jellyfin != null -> "jellyfin:${jellyfin.id}:${jellyfinFolder.orEmpty()}"
        else -> "webdav:${webdav?.id}:${webdavPath.joinToString("/")}"
    }
}

/** The starting points of a server tab, from the profile's added folders on servers that are still there. */
internal fun remoteRoots(kind: FilePlaceKind, places: FilePlaces, jellyfin: List<SourceEntity>, webdav: List<DownloadServerProfile>): List<RemoteRoot> =
    if (kind == FilePlaceKind.JELLYFIN) {
        val added = places.of(kind).mapNotNull { place ->
            val source = jellyfin.firstOrNull { it.url == place.server && it.username == place.user } ?: return@mapNotNull null
            RemoteRoot(place.name, jellyfin = source, jellyfinFolder = place.location)
        }
        added.ifEmpty { jellyfin.map { RemoteRoot(it.name, jellyfin = it) } }
    } else {
        val added = places.of(kind).mapNotNull { place ->
            val server = webdav.firstOrNull { it.id == place.server } ?: return@mapNotNull null
            RemoteRoot(place.name, webdav = server, webdavPath = place.segments)
        }
        added.ifEmpty { webdav.map { RemoteRoot(it.title, webdav = it) } }
    }

private const val UP = "up:"
private const val ROOT = "root:"

/** A finished folder load: which starting point and folders it is for, and the listing (null for the starting points). */
private data class RemoteLoaded(
    val rootKey: String?,
    val trail: List<Pair<String, String>>,
    val result: Result<Pair<FileListing, List<LocalFile>>>?,
)

/**
 * [load]'s answer for [key], keeping the last key's answer on screen until the new one is in: a list
 * that emptied between two folders dropped focus to the top of the screen for a moment. The second
 * value says whether the answer shown is [key]'s own; null from [load] leaves the last one in place.
 */
@Composable
internal fun <T : Any> rememberLoaded(key: Any?, load: suspend () -> T?): Pair<T?, Boolean> {
    val loaded by produceState<Pair<Any?, T>?>(null, key) { load()?.let { value = key to it } }
    return loaded?.second to (loaded?.first == key)
}

/**
 * An invisible stop for focus while one folder's list is swapped for another. Without it the focused
 * card is removed with the old list and focus falls to the tabs above for a frame, then drops back
 * into the list. Only focusable while parked, so the D-pad never lands on it.
 */
internal class FocusPark {
    var on by mutableStateOf(false)
        private set
    val requester = FocusRequester()

    fun park() {
        on = true
        if (!runCatching { requester.requestFocus() }.getOrDefault(false)) on = false
    }

    fun release() {
        on = false
    }
}

/** Scroll positions of folders left behind, so coming back shows each list exactly where it was. */
private val folderScroll = object : LinkedHashMap<String, Pair<Int, Int>>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Int, Int>>?) = size > 200
}

/**
 * The list and grid scroll states of the folder known as [key]: a folder seen before opens where it was
 * left, a new one at [start]. A new state per folder means the first frame of a folder is already in place.
 */
@Composable
internal fun rememberFolderScroll(key: String, start: () -> Int): Pair<LazyListState, LazyGridState> {
    val list = remember(key) { folderScroll["$key|list"].let { LazyListState(it?.first ?: start(), it?.second ?: 0) } }
    val grid = remember(key) { folderScroll["$key|grid"].let { LazyGridState(it?.first ?: start(), it?.second ?: 0) } }
    DisposableEffect(list, grid) {
        onDispose {
            folderScroll["$key|list"] = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
            folderScroll["$key|grid"] = grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
        }
    }
    return list to grid
}

/** Scrolls to [index] only when it is off screen; a card already in view is focused where it stands. */
internal suspend fun revealFile(index: Int, grid: Boolean, listState: LazyListState, gridState: LazyGridState) {
    if (index < 0) return
    val visible = if (grid) gridState.layoutInfo.visibleItemsInfo.map { it.index } else listState.layoutInfo.visibleItemsInfo.map { it.index }
    if (index in visible) return
    if (grid) gridState.scrollToItem(index) else listState.scrollToItem(index)
    withFrameNanos { }
}

/**
 * Where the shown folder is, as one quiet line: "Internal storage › Movies › 2024". Not focusable:
 * the remote's Back goes up. A long path loses its start, never the folder you are in. Also holds
 * [park]'s invisible focus stop.
 */
@Composable
internal fun FolderPath(segments: List<String>, park: FocusPark, modifier: Modifier = Modifier) {
    val separator = if (LocalLayoutDirection.current == LayoutDirection.Ltr) "  ›  " else "  ‹  "
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(1.mpx).focusRequester(park.requester).focusProperties { canFocus = park.on }.focusable())
        if (segments.isEmpty()) return@Row
                val path = buildAnnotatedString {
            segments.forEachIndexed { index, name ->
                if (index > 0) withStyle(SpanStyle(color = StageColors.Muted.copy(alpha = 0.6f))) { append(separator) }
                withStyle(SpanStyle(color = StageColors.Muted)) { append(name) }
            }
        }
        Text(path, style = stageText(24, 500), maxLines = 1, overflow = TextOverflow.StartEllipsis)
    }
}

/** A folder that could not be read, and another try. */
@Composable
internal fun FilesUnavailable(retryFocus: FocusRequester, onRetry: () -> Unit) {
    Column {
        LibraryNote(stringResource(R.string.files_folder_unavailable))
        StageButton(stringResource(R.string.common_retry), onRetry, Modifier.padding(start = StageFrame.RowInset, top = 20.mpx).focusRequester(retryFocus))
    }
}

/**
 * Files' Jellyfin and WebDAV tabs: the starting points, then a server's folders laid out exactly like
 * a device folder, the same cards, details, sort and view. Jellyfin items play and report like films
 * from Movies; WebDAV files play with the server's sign-in and keep their place like device files.
 */
@Composable
internal fun RemoteFilesPane(
    kind: FilePlaceKind,
    spot: RemoteSpot,
    roots: List<RemoteRoot>,
    header: @Composable () -> Unit,
    contentStart: Dp,
    onManage: () -> Unit,
    active: Boolean,
    restoreFocus: Boolean,
    onRestored: () -> Unit,
    onEntryHook: ((() -> Boolean)?) -> Unit,
    onOpenMusic: (() -> Unit)?,
    /** Put on the Jellyfin music button, so closing music lands back on it. */
    musicFocus: FocusRequester,
    onPlayJellyfin: (SourceEntity, List<LocalFile>, LocalFile, Long) -> Unit,
    onPlayWebdav: (DownloadServerProfile, FileListing, List<LocalFile>, LocalFile, Long, Long?) -> Unit,
    modifier: Modifier = Modifier,
    settings: SettingsRepository = koinInject(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val remote = koinInject<RemoteFiles>()
    val downloads = koinInject<FilesDownload>()
    val downloadsAllowed by settings.activeDownloadsAllowed.collectAsStateWithLifecycle(true)
    val sort by settings.filesSort.collectAsStateWithLifecycle(FileSort.NAME to false)
    val view by settings.filesViewMode.collectAsStateWithLifecycle(FileViewMode.LIST)
    val profile by settings.activeProfileId.collectAsStateWithLifecycle(null)
    val progressStore = koinInject<LocalFileProgressStore>()
    val progressFlow = remember(profile) { profile?.let(progressStore::observe) ?: flowOf(emptyMap()) }
    val progress by progressFlow.collectAsStateWithLifecycle(emptyMap())
    val http = koinInject<okhttp3.OkHttpClient>()
    val jellyfinClient = koinInject<tv.own.owntv.core.jellyfin.JellyfinClient>()
    val media = remember(http, jellyfinClient) { FilesMediaPreview(http) { jellyfinClient.albumArt(it) } }
    val remoteServerSignature = remember(roots) {
        roots.mapTo(HashSet(roots.size)) { it.key + '\u0000' + (it.jellyfin?.url ?: it.webdav?.root.orEmpty()) }
    }
    LaunchedEffect(kind, remoteServerSignature) {
        FilesMediaPreviewStore.shared.syncRemoteServers(kind, remoteServerSignature)
    }

    // Where the tab is: a starting point and the folders opened inside it (id, name), or the list of starting points.
    var rootKey by spot::rootKey
    var trail by spot::trail
    val root = spot.rootIn(roots)
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) { if (refresh > 0) media.clearVisitFailures() }
    val (contents, contentsFresh) = rememberLoaded(listOf(root, trail, sort, refresh)) {
        val result = root?.let { at ->
            try {
                val listing = when {
                    at.jellyfin != null -> remote.jellyfin(at.jellyfin, trail.lastOrNull()?.first ?: at.jellyfinFolder)
                    at.webdav != null -> remote.webdav(at.webdav, at.webdavPath + trail.map { it.first })
                    else -> throw IOException("No server")
                }
                Result.success(listing to listing.visible(sort.first, sort.second))
            } catch (e: IOException) {
                Result.failure(e)
            }
        }
        RemoteLoaded(root?.key, trail, result)
    }
    // What is on screen: the last folder that finished loading, so the title, path and list change together.
    val shownRoot = if (contentsFresh || contents == null) root else roots.firstOrNull { it.key == contents.rootKey }
    val shownTrail = if (contentsFresh || contents == null) trail else contents.trail
    val listing = contents?.result?.getOrNull()
    var query by rememberSaveable(rootKey, trail.size) { mutableStateOf("") }
    val entries = remember(shownRoot, roots, listing, query) {
        if (shownRoot == null) {
            roots.map { LocalFile(ROOT + it.key, it.name, LocalFileKind.FOLDER) }.distinctBy { it.location }
        } else {
            val all = listing?.second.orEmpty()
            val q = query.trim()
            if (q.isEmpty()) all else all.filter { it.name.contains(q, ignoreCase = true) }
        }
    }
    // Leaving a folder focuses it in its parent; a remote folder is known there by its id, not its address.
    val indexByKey = remember(entries) { remoteEntryIndex(entries) }
    val sidecarCache = remember(listing?.first) { HashMap<String, Boolean>() }
    var pendingFocus by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<LocalFile?>(null) }
    var info by remember { mutableStateOf<LocalFile?>(null) }
    var resume by remember { mutableStateOf<Pair<LocalFile, Long>?>(null) }
    val headerFocus = remember { FocusRequester() }
    val fileFocus = remember { FocusRequester() }
    val previewOpenFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val park = remember { FocusPark() }
    // Derived so moving focus only recomposes the affected rows and details panel, not the whole pane.
    val focusedIndexState = remember(entries, indexByKey, pendingFocus, contentsFresh, spot) {
        derivedStateOf {
            val wanted = pendingFocus?.takeIf { contentsFresh } ?: spot.focusedPath
            (if (wanted != null) indexByKey[wanted] else null) ?: if (entries.isEmpty()) -1 else 0
        }
    }
    val selectedArtwork = remember { mutableStateOf<Pair<LocalFile, Bitmap>?>(null) }
    val (listState, gridState) = rememberFolderScroll(
        "${kind.name}:${shownRoot?.key}:${shownTrail.joinToString("/") { it.first }}",
    ) { (focusedIndexState.value - 2).coerceAtLeast(0) }

    fun goUp() {
        park.park()
        if (trail.isNotEmpty()) {
            pendingFocus = UP + trail.last().first
            trail = trail.dropLast(1)
        } else {
            pendingFocus = ROOT + rootKey
            rootKey = null
        }
    }

    fun start(file: LocalFile, position: Long) {
        val at = root ?: return
        val shown = listing?.second ?: return
        at.jellyfin?.let { onPlayJellyfin(it, shown, file, position) }
        at.webdav?.let { onPlayWebdav(it, listing.first, shown, file, position, profile) }
    }

    fun play(file: LocalFile) {
        val position = file.resumeMs ?: progressStore.resumePosition(progress, file)
        if (position == null || position <= 0) start(file, 0) else resume = file to position
    }

    fun open(file: LocalFile) {
        when {
            shownRoot == null -> { park.park(); pendingFocus = ""; rootKey = file.location.removePrefix(ROOT); trail = emptyList() }
            file.kind == LocalFileKind.FOLDER -> {
                val id = RemoteFiles.jellyfinId(file) ?: file.name
                park.park()
                pendingFocus = ""
                trail = trail + (id to file.name)
            }
            else -> play(file)
        }
    }

    val pageFocus = remember { PageFocus() }
    BackHandler(enabled = active && pageFocus.here && root != null && menu == null && info == null && resume == null) {
        if (query.isNotBlank()) query = "" else goUp()
    }
    val entryFocus = when {
        contents?.result?.isFailure == true -> retryFocus
        entries.isNotEmpty() -> fileFocus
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
    // Back from the player: Jellyfin's resume points may have moved, so the folder is read again.
    LaunchedEffect(restoreFocus) { if (restoreFocus && root?.jellyfin != null) refresh++ }
    // A folder opened or left, or playback closed: focus lands on the remembered entry once the list is there.
    LaunchedEffect(active, restoreFocus, pendingFocus, contents, contentsFresh, rootKey, view) {
        if (!active || !contentsFresh) return@LaunchedEffect
        if (!restoreFocus && pendingFocus == null) return@LaunchedEffect
        withFrameNanos { }
        revealFile(focusedIndexState.value, view == FileViewMode.GRID, listState, gridState)
        if (runCatching { entryFocus.requestFocus() }.getOrDefault(false)) {
            park.release()
            pendingFocus = null
            if (restoreFocus) onRestored()
        }
    }

    val path = remember(shownRoot, shownTrail) {
        if (shownRoot == null) emptyList() else listOf(shownRoot.name) + shownTrail.map { it.second }
    }
    FilesFrame(
        title = when {
            shownRoot == null -> stringResource(R.string.files_title)
            shownTrail.isEmpty() -> shownRoot.name
            else -> shownTrail.last().second
        },
        path = path,
        park = park,
        contentStart = contentStart,
        modifier = modifier.then(pageFocus.modifier),
        tools = {
            header()
            Spacer(Modifier.weight(1f))
            if (shownRoot == null) {
                if (onOpenMusic != null) {
                    StageTool(
                        stringResource(R.string.jellyfin_music), onOpenMusic, Modifier.focusRequester(headerFocus).focusRequester(musicFocus),
                        icon = OwnTVIcon.EQ, boxed = true,
                    )
                }
                // Without music there still has to be something to land on when no server folder is there.
                StageTool(stringResource(R.string.files_manage), onManage, if (onOpenMusic == null) Modifier.focusRequester(headerFocus) else Modifier, icon = OwnTVIcon.GEAR)
            } else {
                // Inside a server the remote's Back goes up; an empty folder's focus waits here.
                StageSearchField(query, { query = it }, stringResource(R.string.common_search),
                    fieldModifier = Modifier.widthIn(max = 260.mpx).focusRequester(headerFocus))
            }
        },
        panel = if (entries.isEmpty()) null else {
            {
                val file = entries.getOrNull(focusedIndexState.value)
                if (file != null) {
                    val currentListing = listing?.first
                    val cachedSubtitles = if (kind == FilePlaceKind.JELLYFIN) false else sidecarCache[file.location]
                    FilesDetails(
                        file, media,
                        sidecarSubtitles = cachedSubtitles == true,
                        audioArtwork = selectedArtwork.value?.takeIf { it.first == file }?.second,
                        onOpen = { open(file) },
                        onActions = { menu = file },
                        openFocus = previewOpenFocus,
                        fileFocus = fileFocus,
                        checkSidecarSubtitles = if (cachedSubtitles != null || currentListing == null || file.kind != LocalFileKind.VIDEO) {
                            null
                        } else {
                            {
                                withContext(Dispatchers.Default) {
                                    currentListing.subtitlesFor(file).isNotEmpty()
                                }.also { sidecarCache[file.location] = it }
                            }
                        },
                    )
                }
            }
        },
    ) {
        when {
            contents?.result?.isFailure == true -> FilesUnavailable(retryFocus) {
                media.clearVisitFailures()
                park.park()
                pendingFocus = ""
                refresh++
            }
            shownRoot != null && listing != null && entries.isEmpty() ->
                LibraryNote(if (query.isBlank()) stringResource(R.string.files_empty) else stringResource(R.string.search_nothing_found, query))
            entries.isNotEmpty() -> FilesList(
                entries, view == FileViewMode.GRID, listState, gridState, { focusedIndexState.value }, fileFocus, previewOpenFocus,
                onFocused = { spot.focusedPath = it.location },
            ) { _, file, selected, focus ->
                val resumes = file.kind != LocalFileKind.FOLDER && (file.resumeMs ?: progressStore.resumePosition(progress, file)) != null
                FilesCard(
                    file, media, view == FileViewMode.GRID, selected = selected,
                    badge = if (resumes) stringResource(R.string.common_resume) else null,
                    folderCover = null, onlineCovers = false,
                    onSelectedArtwork = { selectedArtwork.value = file to it },
                    onClick = { open(file) },
                    onLongClick = if (file.kind == LocalFileKind.FOLDER) null else { { menu = file } },
                    modifier = focus,
                )
            }
        }
    }
    menu?.let { file ->
        LibraryMenu(file.title, onDismiss = { menu = null }) { first ->
            StagePopupOption(stringResource(R.string.content_play), { menu = null; play(file) }, modifier = first, leading = { StagePopupIcon(OwnTVIcon.PLAY) })
            if (downloadsAllowed) StagePopupOption(stringResource(R.string.content_download), {
                menu = null
                val at = root
                scope.launch {
                    at?.jellyfin?.let { downloads.jellyfin(it, file) }
                    at?.webdav?.let { downloads.webdav(it, file) }
                }
            }, leading = { StagePopupIcon(OwnTVIcon.DOWNLOADS) })
            StagePopupOption(stringResource(R.string.player_tool_info), { menu = null; info = file }, leading = { StagePopupIcon(OwnTVIcon.INFO) })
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
        ) { Text(file.title, color = StageColors.Text, style = stageText(24, 500)) }
    }
    info?.let { file ->
        StagePopup(
            onDismiss = { info = null },
            title = file.title,
            width = 720.mpx,
            buttons = { StagePopupButton(stringResource(R.string.common_done), { info = null }) },
        ) {
            // A Jellyfin entry has no address worth showing; a WebDAV file's has no sign-in in it.
            if (!file.isJellyfin) Text(file.location, color = StageColors.Text, style = stageText(24, 500))
            file.sizeBytes?.let { Text(Formatter.formatFileSize(context, it), color = StageColors.Muted, style = stageText(24, 500)) }
        }
    }
}

/** Maps remote entry locations and folder up-navigation keys to their first list index. */
internal fun remoteEntryIndex(entries: List<LocalFile>): Map<String, Int> =
    HashMap<String, Int>(entries.size).apply {
        entries.forEachIndexed { index, entry ->
            putIfAbsent(entry.location, index)
            if (entry.kind == LocalFileKind.FOLDER) {
                putIfAbsent(UP + (RemoteFiles.jellyfinId(entry) ?: entry.name), index)
            }
        }
    }
