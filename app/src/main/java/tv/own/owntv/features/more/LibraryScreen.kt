package tv.own.owntv.features.more

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.BuildConfig
import tv.own.owntv.R
import tv.own.owntv.core.categorylock.PinDoor
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.settings.guardsPage
import tv.own.owntv.features.customize.CustomizeScreen
import tv.own.owntv.features.profiles.PinPrompt
import tv.own.owntv.features.settings.BackupScreen
import tv.own.owntv.features.settings.DeveloperScreen
import tv.own.owntv.features.settings.LocalSyncScreen
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.settings.lock.SettingsPinViewModel
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.player.PlaybackErrorLog
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.ArrivingPage
import tv.own.owntv.ui.stage.InTurn
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageGroupItem
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.rememberFocusTrail
import tv.own.owntv.ui.theme.mpx

/**
 * The Library: the place for what is yours. A column with its pages beside the menu, and the open page in the
 * main part. Moving onto a page in the column shows it; OK or the end key goes into it. Back in a page returns
 * to its place in the column, Back in the column to the menu.
 *
 * Downloads and Files are sections of the shell ([MainSection]), drawn by it through [downloads] and [files].
 * The shell calls this screen for all three sections from one place, so moving between their pages keeps the
 * column and its focus.
 */
@Composable
fun LibraryScreen(
    section: MainSection,
    onSection: (MainSection) -> Unit,
    /** Downloads is only offered while the user has it switched on. */
    visibleSections: Set<MainSection>,
    onPlayChannel: (Long) -> Unit,
    onPlayMovie: (Long, Long) -> Unit,
    onPlayEpisode: (seriesId: Long, episodeId: Long, positionMs: Long) -> Unit,
    onOpenSeries: (Long) -> Unit,
    onChildFocused: () -> Unit,
    modifier: Modifier = Modifier,
    /** The two pages the shell draws. Each hands over what going into it does; null leaves the page out. */
    downloads: (@Composable (onEntryHook: ((() -> Boolean)?) -> Unit) -> Unit)? = null,
    files: (@Composable (onEntryHook: ((() -> Boolean)?) -> Unit) -> Unit)? = null,
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
    /** Back from something a page opened: go into the page again instead of leaving focus on the menu. */
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
    vm: MoreCountsViewModel = koinViewModel(),
    settingsVm: SettingsViewModel = koinViewModel(),
    pinVm: SettingsPinViewModel = koinViewModel(),
) {
    // One right PIN opens every page that asks for it until the Library is left.
    val pinLock by pinVm.lock.collectAsStateWithLifecycle()
    var pinPagesUnlocked by remember(pinLock.profileId, pinLock.pin) { mutableStateOf(false) }
    var askPinFor by remember(pinLock.profileId, pinLock.pin) { mutableStateOf<LibraryPage?>(null) }
    val page = libraryPageFor(section, vm.place.page)
    val guarded = pinLock.guardsPage(pinPagesUnlocked)
    val shut = page in LibraryPinPages && guarded

    val layoutDirection = LocalLayoutDirection.current
    val itemFocus = remember { LibraryPage.entries.associateWith { FocusRequester() } }
    // What going into the page focuses: a fixed target, or the page's own choice (its first row).
    val pageTarget = remember { FocusRequester() }
    var pageEntry by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var pageFocused by remember { mutableStateOf(false) }
    var columnFocused by remember { mutableStateOf(false) }
    var focusedItem by remember { mutableStateOf<LibraryPage?>(null) }
    // Going into a page that was only just chosen has to wait until it is drawn.
    var entering by remember { mutableStateOf(false) }
    // The user pressed something since the focus was put back after the player. Not drawn, so no state.
    val walkedOn = remember { booleanArrayOf(false) }

    val open: (LibraryPage) -> Unit = { item ->
        if (item != page) {
            pageEntry = null
            if (item.section() == MainSection.MORE) vm.place.page = item
            if (item.section() != section) onSection(item.section())
        }
    }
    val enter: (LibraryPage) -> Unit = { item ->
        open(item)
        when {
            item !in LibraryPinPages || !pinLock.guardsPage(pinPagesUnlocked) -> entering = true
            pinLock.loaded -> askPinFor = item
        }
    }
    val enterPage: () -> Boolean = { !shut && (pageEntry?.invoke() ?: runCatching { pageTarget.requestFocus() }.getOrDefault(false)) }
    val toColumn: () -> Boolean = { runCatching { itemFocus.getValue(page).requestFocus() }.getOrDefault(false) }

    // Resting on an item shows its page. The pause keeps a fast walk through the column from drawing them all.
    LaunchedEffect(focusedItem) {
        val item = focusedItem ?: return@LaunchedEffect
        if (item == page) return@LaunchedEffect
        delay(PREVIEW_DELAY_MS)
        open(item)
    }
    LaunchedEffect(entering, page) {
        if (!entering) return@LaunchedEffect
        for (frame in 1..ENTER_FRAMES) {
            withFrameNanos { }
            // After a longer wait only while the focus is still on this page in the column: the user can have gone on.
            if (frame > SETTLE_FRAMES && focusedItem != page || enterPage()) break
        }
        entering = false
    }
    DisposableEffect(onEntryHook, page) {
        onEntryHook?.invoke(toColumn)
        onDispose { onEntryHook?.invoke(null) }
    }
    val restore by rememberUpdatedState { if (!enterPage()) toColumn() }
    LaunchedEffect(restoreFocus) {
        // Downloads and Files find the row that was played by themselves.
        if (!restoreFocus || section != MainSection.MORE) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        restore()
        walkedOn[0] = false
        // The shell can still be putting the screen together, and a focus that got lost in that is asked for again.
        // Not once the user pressed a key here: the focus can be in the menu then because they went there.
        for (check in 1..RESTORE_CHECKS) {
            delay(RESTORE_CHECK_MS)
            if (walkedOn[0]) break
            if (!pageFocused && !columnFocused) restore()
        }
        onRestored()
    }
    // Composed before the page, so a page's own Back (an open folder, a popup) still wins over it.
    BackHandler(enabled = pageFocused) {
        // Back does not come past the page as a key on every version of Android.
        walkedOn[0] = true
        toColumn()
    }

    var logVersion by remember { mutableIntStateOf(0) }

    Box(
        modifier.fillMaxSize()
            .onFocusChanged { if (it.hasFocus) onChildFocused() }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) walkedOn[0] = true
                false
            },
    ) {
        StageColumn(
            stringResource(R.string.nav_library),
            Modifier
                .onFocusChanged {
                    columnFocused = it.hasFocus
                    if (!it.hasFocus) focusedItem = null
                }
                // Coming back from the page, or in from the menu, lands on the open page.
                .focusProperties { onEnter = { toColumn() } }
                .onPreviewKeyEvent { e ->
                    val into = e.type == KeyEventType.KeyDown && e.key.horizontalDirection(layoutDirection) == HorizontalDirection.END
                    if (into) enter(focusedItem ?: page)
                    into
                }
                .focusGroup(),
        ) {
            val scroll = rememberScrollState()
            val trail = rememberFocusTrail { scroll.isScrollInProgress }
            CompositionLocalProvider(LocalFocusTrail provides trail) {
            Column(Modifier.padding(horizontal = 12.mpx).fillMaxSize().focusTrail(trail).verticalScroll(scroll).padding(bottom = 24.mpx)) {
                val item = @Composable { it: LibraryPage, icon: OwnTVIcon, label: String, value: String?, warn: Boolean ->
                    StageGroupItem(
                        text = label, icon = icon, value = value, warn = warn,
                        selected = page == it,
                        onClick = { enter(it) },
                        modifier = Modifier.focusRequester(itemFocus.getValue(it)).onFocusChanged { f -> if (f.isFocused) focusedItem = it },
                    )
                }
                StageGroupLabel(stringResource(R.string.more_group_your_things), sheet = true)
                OwnValues {
                    val count = shownTotal(vm.favorites, vm.view)
                    item(LibraryPage.FAVORITES, OwnTVIcon.FAVORITE, stringResource(R.string.content_category_favorites), count.toString(), false)
                }
                OwnValues {
                    val count = shownTotal(vm.history, vm.view)
                    item(LibraryPage.HISTORY, OwnTVIcon.HISTORY, stringResource(R.string.content_category_history), count.toString(), false)
                }
                if (downloads != null && MainSection.DOWNLOADS in visibleSections) {
                    item(LibraryPage.DOWNLOADS, OwnTVIcon.DOWNLOADS, stringResource(R.string.content_downloads_title), null, false)
                }
                if (files != null) item(LibraryPage.FILES, OwnTVIcon.FOLDER, stringResource(R.string.files_title), null, false)
                item(LibraryPage.CUSTOMIZE, OwnTVIcon.SORT, stringResource(R.string.settings_customize_short_mobile), null, false)
                // Last in the column, so nothing above moves when they come a frame later.
                InTurn(enabled = remember { page !in LaterLibraryPages }) {
                    Column {
                        StageGroupLabel(stringResource(R.string.more_group_keep_safe), sheet = true)
                        OwnValues {
                            val lastBackup by vm.lastBackup.collectAsStateWithLifecycle()
                            item(
                                // The short name: with the date of the last one behind it there is no room for both words.
                                LibraryPage.BACKUP, OwnTVIcon.BACKUP, stringResource(R.string.settings_sources_backup),
                                lastBackup?.let { relativeShort(it.at) } ?: stringResource(R.string.common_never), lastBackup == null,
                            )
                        }
                        OwnValues {
                            val sync by vm.sync.collectAsStateWithLifecycle()
                            item(LibraryPage.LOCAL_SYNC, OwnTVIcon.PHONE, stringResource(R.string.local_sync_title), stringResource(if (sync.listening) R.string.common_on else R.string.common_off), false)
                        }
                        StageGroupLabel(stringResource(R.string.settings_app_group), sheet = true)
                        OwnValues {
                            val context = LocalContext.current
                            val logCount by produceState(0, logVersion) { value = withContext(Dispatchers.IO) { PlaybackErrorLog.count(context) } }
                            item(LibraryPage.ERROR_LOG, OwnTVIcon.WARNING, stringResource(R.string.settings_playback_error_log), logCount.toString(), false)
                        }
                        item(LibraryPage.ABOUT, OwnTVIcon.INFO, stringResource(R.string.settings_about), BuildConfig.VERSION_NAME, false)
                        // Maintainer-only; DEV_TOOLS is a compile-time constant, so R8 removes it from published APKs.
                        if (BuildConfig.DEV_TOOLS) item(LibraryPage.DEVELOPER, OwnTVIcon.GEAR, "Developer", null, false)
                    }
                }
            }
            }
        }

        CompositionLocalProvider(LocalLibraryColumnFocused provides columnFocused) {
            // A protected page can still be fading out after the selection has changed. Drop its
            // drawing on lock, without restarting unrelated pages when the initial PIN lookup finishes.
            val drawings = remember { LibraryDrawings() }
            val discard = drawings.protectedProfile?.let { guarded || it != pinLock.profileId } == true
            val host = if (discard) Any() else drawings.host
            SideEffect {
                drawings.host = host
                if (discard) drawings.protectedProfile = null
                if (!shut && page in LibraryPinPages) drawings.protectedProfile = pinLock.profileId
            }
            key(host) {
                ArrivingPage(page to shut, page.ordinal, Modifier.fillMaxSize().onFocusChanged { pageFocused = it.hasFocus }) {
                    val setEntry: (() -> Boolean) -> Unit = { pageEntry = it }
                    when {
                        shut -> LockedPage(page)
                        page == LibraryPage.FAVORITES -> FavoritesPage(
                            vm = vm, setEntry = setEntry,
                            onPlayChannel = onPlayChannel, onPlayMovie = { onPlayMovie(it, 0L) }, onOpenSeries = onOpenSeries,
                        )
                        page == LibraryPage.HISTORY -> HistoryPage(
                            vm = vm, setEntry = setEntry,
                            onClearHistory = { settingsVm.clearWatchHistory(it) },
                            onPlayChannel = onPlayChannel, onPlayMovie = onPlayMovie, onPlayEpisode = onPlayEpisode, onOpenSeries = onOpenSeries,
                        )
                        page == LibraryPage.DOWNLOADS -> downloads?.invoke { pageEntry = it }
                        page == LibraryPage.FILES -> files?.invoke { pageEntry = it }
                        page == LibraryPage.CUSTOMIZE -> CustomizeScreen(onBack = { toColumn() }, contentStart = StageFrame.Main, setEntry = setEntry)
                        page == LibraryPage.BACKUP -> BackupScreen(entry = pageTarget)
                        page == LibraryPage.LOCAL_SYNC -> LocalSyncScreen(entry = pageTarget)
                        page == LibraryPage.ERROR_LOG -> ErrorLogPage(setEntry = setEntry, onCountChanged = { logVersion++ })
                        page == LibraryPage.ABOUT -> AboutPage(vm = vm, entry = pageTarget)
                        page == LibraryPage.DEVELOPER -> DeveloperScreen(entry = pageTarget)
                    }
                }
            }
        }
    }
    val pinPage = askPinFor
    val pin = pinLock.pin
    if (pinPage != null && pin != null) {
        PinPrompt(
            pin = pin,
            door = PinDoor.SETTINGS,
            onUnlock = { pinPagesUnlocked = true; askPinFor = null; enter(pinPage) },
            onDismiss = { askPinFor = null },
        )
    }
}

/** A part that reads its values itself: the first ones come one after another, and each draws only its own part again. */
@Composable
private fun OwnValues(content: @Composable () -> Unit) = content()

/** How many there are for this viewer: none of another profile. */
@Composable
private fun shownTotal(counts: StateFlow<TypeCounts>, view: StateFlow<LibraryView?>): Int {
    val seen by view.collectAsStateWithLifecycle()
    return counts.collectAsStateWithLifecycle().value.visibleIn(seen).total
}

/** Column items below the first group, deferred by one frame when none of them is the open page. */
private val LaterLibraryPages = setOf(
    LibraryPage.BACKUP, LibraryPage.LOCAL_SYNC, LibraryPage.ERROR_LOG, LibraryPage.ABOUT, LibraryPage.DEVELOPER,
)

private const val PREVIEW_DELAY_MS = 150L

/** How often, and how far apart, coming back from the player looks whether the page really has the focus. */
private const val RESTORE_CHECKS = 4
private const val RESTORE_CHECK_MS = 100L

/** How long going into a page may wait for its rows, in frames: about ten seconds. */
private const val ENTER_FRAMES = 600

/** In this many frames a page that was just chosen is drawn. The column can be without the focus for a moment then. */
private const val SETTLE_FRAMES = 30

private class LibraryDrawings {
    var host = Any()
    var protectedProfile: Long? = null
}

/** Stands in for a page the Settings PIN still keeps shut. */
@Composable
private fun LockedPage(page: LibraryPage) {
    val title = when (page) {
        LibraryPage.CUSTOMIZE -> stringResource(R.string.settings_customize_title)
        LibraryPage.BACKUP -> stringResource(R.string.settings_backup_restore)
        LibraryPage.LOCAL_SYNC -> stringResource(R.string.local_sync_title)
        else -> stringResource(R.string.nav_library)
    }
    LibraryPageFrame(title, hints = emptyList()) {
        LibraryNote(stringResource(R.string.library_locked), stringResource(R.string.library_locked_body))
    }
}

/** "2 days ago": Android's own relative time, so it is translated without a string of ours. */
private fun relativeShort(at: Long): String =
    DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
