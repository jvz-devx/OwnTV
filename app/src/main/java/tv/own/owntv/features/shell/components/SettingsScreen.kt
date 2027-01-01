package tv.own.owntv.features.shell.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.sports.FollowedTeam
import tv.own.owntv.features.customize.CustomizeScreen
import tv.own.owntv.features.groups.GroupLanguagesViewModel
import tv.own.owntv.features.settings.BrowsingListsSettingsScreen
import tv.own.owntv.features.settings.ChNavSettingsScreen
import tv.own.owntv.features.settings.ContentMenuSettingsScreen
import tv.own.owntv.features.settings.DnsSettingsScreen
import tv.own.owntv.features.settings.EpgSourcesScreen
import tv.own.owntv.features.settings.FontSettingsScreen
import tv.own.owntv.features.settings.HomeSettingsScreen
import tv.own.owntv.features.settings.LanguageSettingsScreen
import tv.own.owntv.features.settings.LocalBesideSettingsColumn
import tv.own.owntv.features.settings.LocalOpenSubtitleStyle
import tv.own.owntv.features.settings.LocalSettingsFocused
import tv.own.owntv.features.settings.LocalSettingsPanel
import tv.own.owntv.features.settings.LocalSubtitleStyleRowFocus
import tv.own.owntv.features.settings.ManageSourcesScreen
import tv.own.owntv.features.settings.MetadataSettingsScreen
import tv.own.owntv.features.settings.NetworkSettingsScreen
import tv.own.owntv.features.settings.SubtitleSourceScreen
import tv.own.owntv.features.settings.ProfileSettingsRows
import tv.own.owntv.features.settings.ProfileWatchingRows
import tv.own.owntv.features.settings.RecordingSettingsRows
import tv.own.owntv.features.settings.SettingValue
import tv.own.owntv.features.settings.SettingsBackHandler
import tv.own.owntv.features.settings.SettingsPanelState
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.settings.StageSearchResultRow
import tv.own.owntv.features.settings.StageSettingRow
import tv.own.owntv.features.settings.StageSettingsHeading
import tv.own.owntv.features.settings.StageSettingsNote
import tv.own.owntv.features.settings.StageSettingsPage
import tv.own.owntv.features.settings.SubtitleStylePage
import tv.own.owntv.features.settings.TheIntroDbSettingsScreen
import tv.own.owntv.features.settings.VideoGroup
import tv.own.owntv.features.settings.VideoPlayerGroupRows
import tv.own.owntv.features.settings.WeatherSettingsScreen
import tv.own.owntv.features.settings.lock.SettingsLockDialogHost
import tv.own.owntv.features.settings.lock.SettingsPinViewModel
import tv.own.owntv.features.settings.lock.rememberSettingsLockState
import tv.own.owntv.features.settings.profileCount
import tv.own.owntv.features.settings.settingHelp
import tv.own.owntv.features.settings.videoGroupCount
import tv.own.owntv.features.sports.SportsSettingsScreen
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.restoreAfterDialogClose
import tv.own.owntv.ui.stage.ArrivingPage
import tv.own.owntv.ui.stage.InTurn
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.RowsAreComing
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageGroupItem
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.rememberFocusTrail
import tv.own.owntv.ui.stage.rememberIsFirstVisit
import tv.own.owntv.ui.theme.mpx

/**
 * Settings, in the frame every screen has: the search field and the groups in the column, the rows of the
 * chosen group in the main part, and a page a row opens in that same place. Back goes from a page to its row,
 * from the rows to the column, and from the column to the menu ([onBack]).
 */
@Composable
internal fun SettingsScreen(
    look: SettingsLook,
    /** Back in the column. */
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** The way in from the menu, null while this is not on screen. */
    onEntryHook: ((() -> Boolean)?) -> Unit = {},
    /** Open EPG sources with its add form up (the Guide's "Add EPG"). */
    openEpgAdd: Boolean = false,
    onEpgAddConsumed: () -> Unit = {},
    /** Open Playlists with its add form up (Files' "Add Jellyfin server"). */
    openSourceAdd: Boolean = false,
    onSourceAddConsumed: () -> Unit = {},
    /** Open at a group, or in the search field. */
    start: SettingsStart? = null,
    onStartConsumed: () -> Unit = {},
    /** Open as it was left for a page that took its place, on the row that opened it. */
    place: SettingsPlace? = null,
    onPlaceConsumed: () -> Unit = {},
    /** Sports, My teams: OK on a followed team opens its page in the Sports section. */
    onOpenSportsTeam: (FollowedTeam) -> Unit = {},
) {
    val vm: SettingsViewModel = koinViewModel()
    val ui = rememberSettingsUi(start, place)
    val lock = rememberSettingsLockState()
    val autoStart = rememberAutoStartSettingsState()
    val lockVm: SettingsPinViewModel = koinViewModel()
    val app = remember(autoStart, lock, lockVm) { SettingsAppState(autoStart, lock, lockVm) }
    val panel = remember { SettingsPanelState().apply { isComingBack = place != null } }
    val firstVisit = rememberIsFirstVisit(SettingsTurnKey)
    var focused by remember { mutableStateOf(false) }
    // The keyboard opens with the field when the search was asked for from another screen.
    var typeAtOnce by remember { mutableStateOf(false) }
    var addEpg by remember { mutableStateOf(false) }
    var addSource by remember { mutableStateOf(false) }

    LaunchedEffect(start) {
        if (start == null) return@LaunchedEffect
        start.group?.let(SettingsGroup.entries::getOrNull)?.let(ui::openGroup)
        if (start.search) {
            typeAtOnce = true
            ui.focus = SettingsFocus.Search
        }
        onStartConsumed()
    }
    LaunchedEffect(Unit) { onPlaceConsumed() }
    // Asks for every decoder of the device, which the first group with a video setting would wait for.
    LaunchedEffect(vm) { withContext(Dispatchers.Default) { vm.tunnelingSupported } }
    LaunchedEffect(ui.focus) { if (ui.focus == null) panel.isComingBack = false }
    LaunchedEffect(openEpgAdd) {
        if (openEpgAdd) { addEpg = true; ui.openFromOutside(SettingsTab.EPG); onEpgAddConsumed() }
    }
    LaunchedEffect(openSourceAdd) {
        if (openSourceAdd) { addSource = true; ui.openFromOutside(SettingsTab.SOURCES); onSourceAddConsumed() }
    }
    if (ui.appearance != null && ui.tab == SettingsTab.ROOT && !ui.searching) {
        AppearancePage(vm, ui, look, modifier, onEntryHook)
        SettingsDialogHost(vm, ui, look)
        return
    }
    DisposableEffect(ui) {
        onEntryHook { runCatching { ui.columnFocus.requestFocus() }.getOrDefault(false) }
        onDispose { onEntryHook(null) }
    }
    SettingsFocusEffects(ui, popupOpen = ui.dialog != null || lock.open, hasFocus = { focused })

    Row(modifier.fillMaxSize().onFocusChanged { focused = it.hasFocus }) {
        SettingsColumn(ui, panel, firstVisit, typeAtOnce, onTyping = { typeAtOnce = false }, onBack = onBack)
        CompositionLocalProvider(LocalBesideSettingsColumn provides true, LocalSettingsFocused provides focused) {
            val root = ui.tab == SettingsTab.ROOT
            // A page a row opens comes after the groups, so Back from it goes up.
            ArrivingPage(
                page = if (root && !ui.searching) ui.group else ui.tab,
                place = when {
                    !root -> SettingsGroup.entries.size + ui.tab.ordinal
                    ui.searching -> -1
                    else -> ui.group.ordinal
                },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                if (root) {
                    SettingsBackHandler { ui.backFromRows() }
                    SettingsGroupPage(vm, ui, look, app, panel)
                } else {
                    SettingsTabPage(ui, look, onOpenSportsTeam, addEpg = addEpg, addSource = addSource) {
                        addEpg = false
                        addSource = false
                        ui.closeTab()
                    }
                }
            }
        }
    }
    // Back on the row that opened the page before this one, before the first frame. What follows here asks again and
    // holds the scroll, for a row that comes later.
    DisposableEffect(ui) {
        if (panel.isComingBack) (ui.focus as? SettingsFocus.Row)?.let { row -> runCatching { ui.rowFocus(row.key).requestFocus() } }
        onDispose { }
    }
    // The page's own panel, so a list or a number opens in its sheet and not in a popup.
    CompositionLocalProvider(LocalSettingsPanel provides panel, LocalBesideSettingsColumn provides true) {
        SettingsDialogHost(vm, ui, look)
        SettingsLockDialogHost(app.lock, app.lockVm)
    }
}

/** Moves focus where [SettingsUi.focus] says once that is on screen, and back to the row a popup came from. */
@Composable
private fun SettingsFocusEffects(ui: SettingsUi, popupOpen: Boolean, hasFocus: () -> Boolean) {
    LaunchedEffect(popupOpen) { if (!popupOpen) ui.returnToOpener() }
    LaunchedEffect(ui.focus) {
        val to = ui.focus ?: return@LaunchedEffect
        when (to) {
            SettingsFocus.Search -> requestWhenPlaced(ui.searchField)
            SettingsFocus.Column -> requestWhenPlaced(ui.columnFocus)
            SettingsFocus.Rows -> {
                ui.scroll.scrollTo(0)
                requestWhenPlaced(ui.rows)
            }
            is SettingsFocus.Row -> {
                val row = ui.rowFocus(to.key)
                if (to.scroll != null) restoreAfterDialogClose(row, ui.scroll, to.scroll) else requestWhenPlaced(row)
                // The row can be gone by now (a playlist taken away its catch-up row): any row will do then.
                if (!hasFocus()) requestWhenPlaced(ui.rows)
            }
        }
        ui.focus = null
    }
}

/** Asks for focus until the part it belongs to has been drawn, for about ten frames. */
private suspend fun requestWhenPlaced(target: FocusRequester) {
    repeat(10) {
        withFrameNanos { }
        if (runCatching { target.requestFocus() }.getOrDefault(false)) return
    }
}

/** The column: search, then the groups with Languages near the top. */
@Composable
private fun SettingsColumn(ui: SettingsUi, panel: SettingsPanelState, firstVisit: Boolean, typeAtOnce: Boolean, onTyping: () -> Unit, onBack: () -> Unit) {
    val direction = LocalLayoutDirection.current
    val focusManager = LocalFocusManager.current
    fun ask(target: FocusRequester?) = target != null && runCatching { target.requestFocus() }.getOrDefault(false)
    // The row it came from, or the first one.
    val toRows = { ask(panel.lastRow.takeIf { !ui.searching }) || ask(ui.rows) }
    // Back is acted on when the key comes up, and only if it went down here too: the release of the Back that
    // closed a popup arrives in the column as well.
    var backDown by remember { mutableStateOf(false) }
    StageColumn(
        title = stringResource(R.string.common_nav_settings),
        modifier = Modifier
            .focusProperties { onEnter = { runCatching { ui.columnFocus.requestFocus() } } }
            .focusGroup()
            .onKeyEvent { e ->
                if (e.key != Key.Back) return@onKeyEvent false
                if (e.type == KeyEventType.KeyDown) backDown = true
                else if (backDown) { backDown = false; if (!ui.backFromColumn()) onBack() }
                true
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.mpx)) {
            // Not the first thing anyone uses here, and the most work of all.
            InTurn(Modifier.fillMaxWidth().padding(bottom = 16.mpx).height(60.mpx), enabled = !ui.searching) {
                StageSearchField(
                    query = ui.query,
                    onQueryChange = ui::type,
                    placeholder = stringResource(R.string.common_search),
                    modifier = Modifier.fillMaxWidth(),
                    height = 60.mpx,
                    autoEdit = typeAtOnce,
                    onEditingChange = { ui.typing = it; if (it) onTyping() },
                    onEnd = {
                        if (ui.tab != SettingsTab.ROOT || !toRows()) focusManager.moveFocus(if (direction == LayoutDirection.Rtl) FocusDirection.Left else FocusDirection.Right)
                    },
                    fieldModifier = Modifier
                        .focusRequester(ui.searchField)
                        // With something typed the results are what comes next, not the groups.
                        .onPreviewKeyEvent { e -> e.key == Key.DirectionDown && ui.searching && (e.type != KeyEventType.KeyDown || toRows()) },
                )
            }
            val scroll = rememberScrollState()
            val trail = rememberFocusTrail { scroll.isScrollInProgress }
            CompositionLocalProvider(LocalFocusTrail provides trail) {
            Column(
                Modifier.weight(1f).focusTrail(trail).verticalScroll(scroll).padding(bottom = 40.mpx),
                verticalArrangement = Arrangement.spacedBy(2.mpx),
            ) {
                FirstGroups.forEach { group ->
                    GroupItem(ui, group, toRows)
                    if (group == SettingsGroup.QUICK) LanguagesItem(ui)
                }
                // Last in the column, so nothing moves when they come. Warm on later visits.
                InTurn(enabled = remember { firstVisit && ui.columnInTurns }) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.mpx)) { LaterGroups.forEach { GroupItem(ui, it, toRows) } }
                }
            }
            }
        }
    }
}

private data object SettingsTurnKey

/** What of the column is there at once when Settings opens, and what comes a frame or two later. */
private val FirstGroups = SettingsGroup.entries.take(4)
private val LaterGroups = SettingsGroup.entries.drop(4)

/** The marked group gets the focus and has to be there. An open page is there again after another language was chosen. */
internal val SettingsUi.columnInTurns: Boolean get() = tab == SettingsTab.ROOT && markedGroup in FirstGroups

/** Settings opens on Quick with the focus in the column. Not when that is on its way to a row, or after a search. */
internal val SettingsUi.quickInTurns: Boolean get() = focus == null && !typing

@Composable
private fun GroupItem(ui: SettingsUi, group: SettingsGroup, toRows: () -> Boolean) {
    val direction = LocalLayoutDirection.current
    StageGroupItem(
        text = stringResource(group.titleRes),
        icon = group.icon,
        selected = ui.markedGroup == group,
        onClick = { ui.openGroup(group) },
        modifier = Modifier.focusRequester(ui.rowFocus(group.itemKey)).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || e.key.horizontalDirection(direction) != HorizontalDirection.END) return@onPreviewKeyEvent false
            when {
                ui.markedGroup != group || group == SettingsGroup.APPEARANCE -> { ui.openGroup(group); true }
                // Back to the row it came from. A page that is open keeps its own place.
                ui.tab == SettingsTab.ROOT -> toRows()
                else -> false
            }
        },
    )
}

/** The languages you watch, right under Quick: the choice that decides which groups every list starts with. */
@Composable
private fun LanguagesItem(ui: SettingsUi) {
    val chosen by koinViewModel<GroupLanguagesViewModel>().chosen.collectAsStateWithLifecycle()
    StageGroupItem(
        text = stringResource(R.string.settings_languages_item),
        icon = OwnTVIcon.LANGUAGE,
        value = languagesValue(chosen, LocalConfiguration.current.locales[0]),
        onClick = { ui.open(SettingsDialog.LANGUAGES, LANGUAGES_ITEM) },
        modifier = Modifier.focusRequester(ui.rowFocus(LANGUAGES_ITEM)),
    )
}

/** The same choice as a row on Live TV: that is where people look for it when they think of the group list. */
@Composable
private fun LanguagesRow(ui: SettingsUi) {
    val chosen by koinViewModel<GroupLanguagesViewModel>().chosen.collectAsStateWithLifecycle()
    val title = stringResource(R.string.groups_languages_title)
    val line = stringResource(R.string.groups_languages_body)
    val value = SettingValue.Opens(languagesValue(chosen, LocalConfiguration.current.locales[0]))
    StageSettingsHeading(stringResource(R.string.content_live_groups), 1, first = true)
    StageSettingRow(
        icon = OwnTVIcon.LANGUAGE,
        title = title,
        desc = line,
        value = value,
        onClick = { ui.open(SettingsDialog.LANGUAGES, LANGUAGES_ROW) },
        help = settingHelp(null, title, line, value, pinnable = false),
        modifier = Modifier.focusRequester(ui.rowFocus(LANGUAGES_ROW)),
    )
}

/** "NL, EN": the codes as the group names carry them, or how many there are when they do not fit. */
internal fun languagesValue(chosen: List<String>, locale: java.util.Locale): String? = when {
    chosen.isEmpty() -> null
    chosen.size > 3 -> java.text.NumberFormat.getIntegerInstance(locale).format(chosen.size)
    else -> chosen.joinToString(", ") { it.uppercase(java.util.Locale.ROOT) }
}

/** The rows of the group in the column, or what the search found. */
@Composable
private fun SettingsGroupPage(vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState, panel: SettingsPanelState) {
    val group = ui.group
    val pins by vm.quickPinnedKeys.collectAsStateWithLifecycle()
    val pinned = pins.orEmpty()
    // While the field is open the search gets ready for the first letter.
    val results = if (ui.searching || ui.typing) settingsSearchResults(vm, ui, look, app) else emptyList()
    val isQuick = !ui.searching && group == SettingsGroup.QUICK
    val rows = if (ui.searching || isQuick) emptyList() else settingsRows(group, vm, ui, look, app)
    val extras = if (ui.searching || isQuick) emptyMap() else rowExtras(vm, look, rows.mapTo(HashSet()) { it.key })
    var quickCount by remember(pins) { mutableIntStateOf(pinned.size) }
    var menuRow by remember { mutableStateOf<RootRow?>(null) }
    CompositionLocalProvider(
        // Subtitle appearance is a page of its own, opened from a row of Sound & subtitles.
        LocalOpenSubtitleStyle provides { ui.open(SettingsTab.SUBTITLE_STYLE) },
        LocalSubtitleStyleRowFocus provides ui.rowFocus(SettingsTab.SUBTITLE_STYLE.rowKey),
    ) {
        StageSettingsPage(
            title = stringResource(if (ui.searching) R.string.common_search else group.titleRes),
            count = when {
                ui.searching -> pluralStringResource(R.plurals.settings_match_count, results.size, results.size)
                group == SettingsGroup.QUICK && pins == null -> ""
                group == SettingsGroup.QUICK -> groupCount(group, quickCount, vm)
                else -> groupCount(group, rows.size, vm)
            },
            scroll = ui.scroll,
            rowsFocus = ui.rows,
            panel = panel,
            preview = if (ui.searching || isQuick || group == SettingsGroup.PROFILE || group == SettingsGroup.APPEARANCE) null
                else { key, space ->
                    val video = group.video
                    if (video != null) tv.own.owntv.features.settings.PlaybackPreview(video, vm, space)
                    else LibrarySettingsPreview(group, vm, key, space)
                },
        ) {
            if (ui.searching) SearchResults(ui, results)
            // Keyed, so the focus and scroll memory of one group's rows never ends up on another's.
            // The pins come a moment after the page: until then Quick is not empty, it is not known.
            else if (group == SettingsGroup.QUICK && pins == null) RowsAreComing()
            else if (group == SettingsGroup.QUICK) androidx.compose.runtime.key(group) {
                QuickGroupRows(pinned, vm, ui, look, app, onCount = { if (quickCount != it) quickCount = it }) { menuRow = it }
            }
            else androidx.compose.runtime.key(group) { GroupRows(group, rows, pinned, extras, ui) { menuRow = it } }
        }
    }
    menuRow?.let { row -> PinMenu(row, group, pinned, vm, ui) { menuRow = null } }
}

@Composable
private fun groupCount(group: SettingsGroup, rows: Int, vm: SettingsViewModel): String {
    if (group == SettingsGroup.PROFILE) return profileCount().let { pluralStringResource(R.plurals.settings_profile_count, it, it) }
    val all = when {
        group.video != null -> videoCardCount(group, vm)
        group == SettingsGroup.APP -> rows + videoGroupCount(VideoGroup.DIAGNOSTICS, vm)
        else -> rows
    }
    return pluralStringResource(R.plurals.settings_setting_count, all, all)
}

/**
 * One letter finds a hundred settings. What fits on the screen comes at once and the rest in the frames after it. Without
 * the keyboard all of them do, because the focus may have to go back to one of the last.
 */
@Composable
private fun SearchResults(ui: SettingsUi, results: List<SettingsSearchEntry>) {
    if (results.isEmpty()) StageSettingsNote(stringResource(R.string.settings_no_settings_match, ui.query.trim()), null)
    val shown = remember(ui.query) { mutableIntStateOf(if (ui.typing) FIRST_RESULTS else Int.MAX_VALUE) }
    val size by rememberUpdatedState(results.size)
    LaunchedEffect(shown) { while (shown.intValue < size) withFrameNanos { shown.intValue += RESULTS_PER_FRAME } }
    results.take(shown.intValue).forEachIndexed { i, result ->
        StageSearchResultRow(
            result.icon, result.group, result.title, result.chip,
            onClick = { ui.pressResult(i); result.onClick() },
            modifier = Modifier.focusRequester(ui.rowFocus(resultKey(i))),
        )
    }
}

/** As many as fit on the screen. */
private const val FIRST_RESULTS = 10
private const val RESULTS_PER_FRAME = 2

/** Quick's rows and extras are built inside their own turn so frame 0 does not walk every group's settings. */
@Composable
private fun QuickGroupRows(
    pinned: List<String>,
    vm: SettingsViewModel,
    ui: SettingsUi,
    look: SettingsLook,
    app: SettingsAppState,
    onCount: (Int) -> Unit,
    onMenu: (RootRow) -> Unit,
) {
    // Active on later visits too: building the column and all Quick rows in one frame pushes frame 0 past 12 ms.
    val inTurn = remember { ui.quickInTurns }
    InTurn(enabled = inTurn) {
        val rows = quickRows(pinned, vm, ui, look, app)
        val extras = rowExtras(vm, look, rows.mapTo(HashSet()) { it.key })
        androidx.compose.runtime.SideEffect { onCount(rows.size) }
        if (rows.isEmpty()) StageSettingsNote(stringResource(R.string.settings_quick_empty_title), stringResource(R.string.settings_quick_empty_hint))
        else QuickTiles(rows, extras, ui, onMenu)
    }
}

@Composable
private fun ColumnScope.GroupRows(
    group: SettingsGroup,
    rows: List<RootRow>,
    pinned: List<String>,
    extras: Map<String, RowExtra>,
    ui: SettingsUi,
    onMenu: (RootRow) -> Unit,
) {
    if (group.video != null) {
        if (group == SettingsGroup.LIVE) LanguagesRow(ui)
        VideoPlayerGroupRows(group.video, ui.scroll, focusRowKey = ui.videoRowKey, firstHeading = group != SettingsGroup.LIVE)
        if (group == SettingsGroup.WATCHING) {
            RecordingSettingsRows(ui.scroll)
            ProfileWatchingRows(ui.scroll)
        }
        return
    }
    if (group == SettingsGroup.PROFILE) return ProfileSettingsRows()
    val advancedAt = if (group == SettingsGroup.APP) rows.indexOfFirst { it.key == SettingsTab.NETWORK.rowKey } else -1
    val advanced = stringResource(R.string.settings_open_subtitles_advanced)
    val shown = if (advancedAt >= 0 && !ui.advancedApp) rows.take(advancedAt) else rows
    rows.forEachIndexed { i, row ->
        if (i == advancedAt) AdvancedRow(ui, advanced)
        if (i >= shown.size) return@forEachIndexed
        row.heading?.let { heading ->
            StageSettingsHeading(heading, 1 + shown.drop(i + 1).takeWhile { it.heading == null }.size, first = i == 0)
        }
        androidx.compose.runtime.key(row.key) {
            RootRowStage(
                row,
                pinned = row.key in pinned,
                inQuick = false,
                extra = extras[row.key],
                onLongClick = { onMenu(row) },
                focus = ui.rowFocus(row.key),
            )
        }
    }
    if (group == SettingsGroup.APP) {
        if (advancedAt < 0 || ui.advancedApp) VideoPlayerGroupRows(VideoGroup.DIAGNOSTICS, ui.scroll, focusRowKey = ui.videoRowKey, firstHeading = false)
    }
}

@Composable
private fun AdvancedRow(ui: SettingsUi, title: String) {
    val description = stringResource(R.string.settings_group_network) + " · " + stringResource(R.string.settings_diagnostics)
    val value = SettingValue.Action(stringResource(if (ui.advancedApp) R.string.content_close else R.string.settings_key_open))
    StageSettingRow(
        icon = if (ui.advancedApp) OwnTVIcon.CHEVRON_UP else OwnTVIcon.CHEVRON_DOWN,
        title = title, desc = description, value = value,
        help = settingHelp(null, title, description, value, pinnable = false),
        onClick = {
            ui.advancedApp = !ui.advancedApp
            if (ui.advancedApp) ui.focus = SettingsFocus.Row(SettingsTab.NETWORK.rowKey)
        },
    )
}

/** Hold OK on a row. The order belongs to Quick, so moving is only offered there. */
@Composable
private fun PinMenu(row: RootRow, group: SettingsGroup, pinned: List<String>, vm: SettingsViewModel, ui: SettingsUi, onClose: () -> Unit) {
    val at = pinned.indexOf(row.key)
    val inQuick = group == SettingsGroup.QUICK
    val scroll = remember { ui.scroll.value }
    // Unpinning on Quick takes the row away: focus goes to the one that takes its place.
    var focusKey by remember { mutableStateOf(row.key) }
    SettingsRowMenu(
        title = row.title,
        pinned = at >= 0,
        canMoveUp = inQuick && at > 0,
        canMoveDown = inQuick && at >= 0 && at < pinned.size - 1,
        onPinToggle = {
            if (at >= 0 && inQuick) focusKey = pinned.getOrNull(at + 1) ?: pinned.getOrNull(at - 1) ?: row.key
            vm.setQuickPinnedKeys(if (at >= 0) pinned - row.key else pinned + row.key)
        },
        onMoveUp = { vm.setQuickPinnedKeys(pinned.moved(at, at - 1)) },
        onMoveDown = { vm.setQuickPinnedKeys(pinned.moved(at, at + 1)) },
        onDismiss = {
            onClose()
            ui.focus = SettingsFocus.Row(focusKey, scroll)
        },
    )
}

private fun List<String>.moved(from: Int, to: Int): List<String> = toMutableList().apply { add(to, removeAt(from)) }

/** The page a row opened. It keeps the place of the rows beside the column. */
@Composable
private fun SettingsTabPage(ui: SettingsUi, look: SettingsLook, onOpenTeam: (FollowedTeam) -> Unit, addEpg: Boolean, addSource: Boolean, onBack: () -> Unit) {
    val modifier = Modifier.fillMaxSize()
    when (ui.tab) {
        SettingsTab.ROOT -> Unit
        SettingsTab.LANGUAGE -> LanguageSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.SOURCES -> ManageSourcesScreen(onBack = onBack, modifier = modifier, startOnAdd = addSource)
        SettingsTab.EPG -> EpgSourcesScreen(onBack = onBack, modifier = modifier, startOnAdd = addEpg)
        SettingsTab.CUSTOMIZE -> CustomizeScreen(onBack = onBack, modifier = modifier)
        SettingsTab.HOME -> HomeSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.NETWORK -> NetworkSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.DNS -> DnsSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.METADATA -> MetadataSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.THEINTRODB -> TheIntroDbSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.OPEN_SUBTITLES -> SubtitleSourceScreen(onBack = onBack, modifier = modifier)
        SettingsTab.WEATHER -> WeatherSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.CH_NAV -> ChNavSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.CONTENT_MENUS -> ContentMenuSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.FONTS -> FontSettingsScreen(
            current = look.font, onSet = look.onSetFont, familyLabel = { fontFamilyLabel(it) },
            onBack = onBack, modifier = modifier,
        )
        SettingsTab.BROWSING -> BrowsingListsSettingsScreen(onBack = onBack, modifier = modifier)
        SettingsTab.SUBTITLE_STYLE -> SubtitleStylePage(onBack = onBack, modifier = modifier)
        SettingsTab.SPORTS -> SportsSettingsScreen(onBack = onBack, onOpenTeam = onOpenTeam, modifier = modifier)
    }
}
