package tv.own.owntv.features.customize

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.customize.MoveKind
import tv.own.owntv.core.customize.SpanSelector
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.more.LibraryHeading
import tv.own.owntv.features.more.LibraryNote
import tv.own.owntv.features.more.LibraryPageFrame
import tv.own.owntv.features.more.LibraryRow
import tv.own.owntv.features.more.LibraryRowText
import tv.own.owntv.features.more.LibraryTab
import tv.own.owntv.features.more.LibraryTabs
import tv.own.owntv.features.more.neighbourOf
import tv.own.owntv.features.profiles.PinDialog
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.settings.PickerDialog
import tv.own.owntv.features.settings.SettingsBackHandler
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.TextInputDialog
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.jumpLazyListTo
import tv.own.owntv.ui.components.trapVerticalFocusExit
import tv.own.owntv.ui.stage.ArrivingPage
import tv.own.owntv.ui.stage.ChangingList
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * Customize: make a group a favourite, hide, rename or reorder it, per section, and bring hidden channels,
 * films and shows back. Everything is per profile and survives a new sync of the playlist. The panel beside
 * the list holds what can be done to the group in focus.
 *
 * It is a page of the Library and a page of Settings. The Library passes [setEntry]: there the page waits
 * until the user goes into it, while in Settings it takes the focus as it opens.
 */
@Composable
fun CustomizeScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    contentStart: Dp = StageFrame.Start,
    setEntry: ((() -> Boolean) -> Unit)? = null,
) {
    val vm: CustomizeViewModel = koinViewModel()
    val section by vm.section.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val hiddenChannels by vm.hiddenChannels.collectAsStateWithLifecycle()
    val hideNewCategories by vm.hideNewCategories.collectAsStateWithLifecycle()
    val currentSort by vm.currentSort.collectAsStateWithLifecycle()
    val visibilityFilter by vm.visibilityFilter.collectAsStateWithLifecycle()
    val rangeAnchorKey by vm.rangeAnchorKey.collectAsStateWithLifecycle()
    val rangeMode by vm.rangeMode.collectAsStateWithLifecycle()
    val rangeEndKey by vm.rangeEndKey.collectAsStateWithLifecycle()
    val rangeSelectedKeys by vm.rangeSelectedKeys.collectAsStateWithLifecycle()
    val pinLock by vm.pinLock.collectAsStateWithLifecycle()
    val selectedCategory by vm.selectedCategory.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<CustomizeCatRow?>(null) }
    var showNewCatPicker by remember { mutableStateOf(false) }
    var showSortPicker by remember { mutableStateOf(false) }
    var showFilterPicker by remember { mutableStateOf(false) }
    // "…" in the tool row: New categories and the PIN lock.
    var showMoreMenu by remember { mutableStateOf(false) }
    var restoringDefaults by remember { mutableStateOf(false) }
    val restorePlaylist by vm.restorePlaylistName.collectAsStateWithLifecycle()
    val moreFocus = remember { FocusRequester() }
    val panel = remember { CustomizePanelState() }
    var pageFocused by remember { mutableStateOf(false) }
    // The category whose Hide button was clicked to close a range, opens the Show/Hide/Cancel prompt.
    var rangeEnd by remember { mutableStateOf<CustomizeCatRow?>(null) }
    // ＋ New category: name prompt, then the empty combined category appears in the list.
    var creatingCategory by remember { mutableStateOf(false) }
    // Custom category pending deletion, confirmed in a scrim before anything is removed.
    var deletingCategory by remember { mutableStateOf<CustomizeCatRow?>(null) }
    var linkingFolders by remember { mutableStateOf<CustomizeCatRow?>(null) }
    // Set/Change/Remove the category lock PIN. Change and Remove first ask for the current one
    // ([checkingPin]): the screen itself has no lock, and removing the PIN unlocks every category.
    var editingPin by remember { mutableStateOf<PinEdit?>(null) }
    var checkingPin by remember { mutableStateOf<PinEdit?>(null) }
    var firstPin by remember { mutableStateOf("") }
    var confirmPinStage by remember { mutableStateOf(false) }
    var pinMismatch by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val sortFocus = remember { FocusRequester() }
    val filterFocus = remember { FocusRequester() }
    val newCatPillFocus = remember { FocusRequester() } // "＋ New category" pill, restore target after its name prompt
    var itemsReturnKey by remember { mutableStateOf<String?>(null) }
    // Opener row for whichever dialog (new-category picker, rename) is open, restored on close so
    // focus doesn't always jump back to the Live TV section chip.
    var dialogReturn by tv.own.owntv.ui.components.rememberDialogFocusRestore(
        anyDialogOpen = showNewCatPicker || showSortPicker || showFilterPicker || showMoreMenu || restoringDefaults || renaming != null || creatingCategory ||
            deletingCategory != null || linkingFolders != null || rangeEnd != null || editingPin != null || checkingPin != null,
    )

    // CH+- key paging for the category list (same as Live/Movies/Series browse). The modifier consumes
    // the CH keys and moves focus itself, so it can never leak focus out of the list.
    val browseSettings: BrowseSettings = koinInject()
    val chNavEnabled by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var listPaneFocused by remember { mutableStateOf(false) }

    LaunchedEffect(section) {
        listState.scrollToItem(0)
    }
    // The category that had focus last, and where it was. Kept in a holder that this body does not read,
    // so Up/Down recomposes only the two rows whose current flag flips.
    val focusCursor = remember { CustomizeFocusCursor() }
    val heartFocusers = remember { mutableMapOf<String, FocusRequester>() }
    val rowFocusers = remember { mutableMapOf<String, FocusRequester>() }
    // LazyColumn items before the category rows (hidden-items header + hidden rows + "Categories"
    // header), the offset that maps a category index to its LazyColumn item index.
    val headerOffset = if (hiddenChannels.isNotEmpty()) hiddenChannels.size + 2 else 1
    val hiddenEntries = remember(hiddenChannels) { hiddenChannels.entries.sortedBy { it.value.lowercase() } }
    val hiddenKeys = remember(hiddenEntries) { hiddenEntries.map { it.key } }
    val hiddenFocusers = remember { mutableMapOf<String, FocusRequester>() }

    LaunchedEffect(Unit) {
        vm.setVisibilityFilter(CustomizeVisibilityFilter.ALL)
        if (setEntry != null) return@LaunchedEffect
        kotlinx.coroutines.delay(60)
        runCatching { firstFocus.requestFocus() }
    }
    // Leaving the page in the Library leaves nothing half done behind for the next visit.
    DisposableEffect(vm) {
        onDispose {
            if (setEntry != null) {
                vm.cancelRange()
                vm.closeItems()
            }
        }
    }
    LaunchedEffect(rows) {
        when (val outcome = reconcileCustomizeFocus(focusCursor, rows, pageFocused, selectedCategory != null) { it.key }) {
            CustomizeFocusOutcome.None, CustomizeFocusOutcome.Cleared -> Unit
            is CustomizeFocusOutcome.Kept -> {
                val key = focusCursor.key ?: return@LaunchedEffect
                // Moved out of view by an action in the panel: the list goes along.
                if (pageFocused && listState.layoutInfo.visibleItemsInfo.none { it.key == key }) {
                    listState.scrollToItem(headerOffset + outcome.index)
                }
            }
            is CustomizeFocusOutcome.Replaced -> {
                withFrameNanos { }
                val nextKey = outcome.nextKey
                if (nextKey == null || !runCatching { rowFocusers[nextKey]?.requestFocus() }.isSuccess) {
                    runCatching { firstFocus.requestFocus() }
                }
            }
        }
    }
    // Restore focus to the row that opened a dialog (new-category picker / rename / new-category
    // prompt / delete confirm) when it closes, previously closing either always landed on the Live
    // TV section chip (firstFocus).
    // The category list is disposed while its item screen is open. Back recreates the row, so
    // explicitly return to the same category name instead of letting focus escape to Settings.
    LaunchedEffect(selectedCategory, rows) {
        if (selectedCategory == null) {
            val key = itemsReturnKey ?: return@LaunchedEffect
            val index = rows.indexOfFirst { it.key == key }
            if (index >= 0) {
                listState.scrollToItem(headerOffset + index)
                kotlinx.coroutines.delay(80)
                runCatching { rowFocusers[key]?.requestFocus() }
            } else {
                runCatching { firstFocus.requestFocus() }
            }
            itemsReturnKey = null
        }
    }

    // While a span selection is in progress, Back cancels the selection instead of leaving the screen.
    // In the Library's column Back belongs to the Library.
    SettingsBackHandler(enabled = pageFocused || setEntry == null) { if (rangeAnchorKey != null) vm.cancelRange() else if (selectedCategory != null) vm.closeItems() else onBack() }

    // Items screen, shown when the user presses OK on a category name. The items screen covers the
    // full panel including the dialogs, so when it's up, render nothing else.
    ArrivingPage(page = selectedCategory?.key, place = if (selectedCategory == null) 0 else 1, modifier = modifier) {
    if (selectedCategory != null) {
        CustomizeItemsScreen(onBack = { vm.closeItems() }, modifier = Modifier.onFocusChanged { pageFocused = it.hasFocus }, contentStart = contentStart, setEntry = setEntry)
    } else {
    SideEffect {
        setEntry?.invoke {
            val focusedIndex = rows.indexOfFirst { it.key == focusCursor.key }.coerceAtLeast(0)
            val row = rows.getOrNull(focusedIndex)?.let { rowFocusers[it.key] }
            runCatching { row?.requestFocus() == true }.getOrDefault(false) ||
                rows.any { r -> runCatching { rowFocusers[r.key]?.requestFocus() == true }.getOrDefault(false) } ||
                runCatching { firstFocus.requestFocus() }.getOrDefault(false)
        }
    }
    val end = HorizontalDirection.END.arrow(LocalLayoutDirection.current)
    val sections = listOf(MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)
    LibraryPageFrame(
        title = stringResource(R.string.settings_customize_title),
        contentStart = contentStart,
        modifier = Modifier.onFocusChanged { pageFocused = it.hasFocus },
        hints = listOf(
            stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
            end to stringResource(R.string.library_key_heart),
            "$end $end" to stringResource(R.string.settings_key_actions),
            stringResource(R.string.common_back) to stringResource(if (setEntry != null) R.string.nav_library else R.string.common_nav_settings),
        ),
        panel = if (rows.isEmpty()) null else ({ panel.shown?.let { CustomizePanel(it, panel) } }),
        tools = {
            LibraryTabs(
                listOf(
                    LibraryTab(stringResource(R.string.settings_live_tv)), LibraryTab(stringResource(R.string.settings_movies)), LibraryTab(stringResource(R.string.settings_series)),
                ),
                selected = sections.indexOf(section),
                onSelect = { focusCursor.key = null; panel.shown = null; vm.selectSection(sections[it]) },
                focus = firstFocus,
            )
            Spacer(Modifier.weight(1f))
            tv.own.owntv.ui.stage.StageTool(
                stringResource(R.string.settings_customize_sort_button, stringResource(if (currentSort == SettingsRepository.SortMode.PLAYLIST) R.string.content_provider else R.string.settings_sort_alpha)),
                onClick = { dialogReturn = sortFocus; showSortPicker = true },
                icon = OwnTVIcon.SORT, boxed = true, modifier = Modifier.focusRequester(sortFocus),
            )
            tv.own.owntv.ui.stage.StageTool(
                filterLabel(visibilityFilter),
                onClick = { dialogReturn = filterFocus; showFilterPicker = true },
                icon = OwnTVIcon.EYE_OFF, boxed = true, modifier = Modifier.focusRequester(filterFocus),
            )
            // ＋ New category: an empty combined category; items are moved into it from the
            // browse context menus or a category's items.
            tv.own.owntv.ui.stage.StageTool(
                stringResource(R.string.settings_customize_new_category),
                onClick = { dialogReturn = newCatPillFocus; creatingCategory = true },
                boxed = true, modifier = Modifier.focusRequester(newCatPillFocus),
            )
            tv.own.owntv.ui.stage.StageTool(
                null, onClick = { dialogReturn = moreFocus; showMoreMenu = true },
                icon = OwnTVIcon.MORE, boxed = true, modifier = Modifier.focusRequester(moreFocus),
            )
        },
    ) {
        ChangingList(section, Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                if (rangeAnchorKey != null) {
                    SpanBanner(
                        when {
                            rangeMode == SpanSelector.Mode.HIDE -> stringResource(R.string.settings_customize_range_hide_start)
                            rangeMode == SpanSelector.Mode.RENAME -> stringResource(R.string.settings_customize_range_rename_start)
                            rangeEndKey == null -> stringResource(R.string.settings_customize_range_move_start)
                            else -> pluralStringResource(R.plurals.settings_customize_range_selected, rangeSelectedKeys.size, rangeSelectedKeys.size)
                        },
                        onCancel = { vm.cancelRange() },
                    )
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 24.mpx),
                    modifier = Modifier
                        .fillMaxSize()
                        // Pin vertical focus inside the category list: a held Up/Down that outruns the lazy
                        // composition would otherwise escape to the tool row / rail. Every browse list uses this trap.
                        .trapVerticalFocusExit()
                        .onFocusChanged { listPaneFocused = it.hasFocus }
                        .chNavPaging(
                            enabled = chNavEnabled,
                            upSkip = chNavUpSkip,
                            downSkip = chNavDownSkip,
                            isFocused = { listPaneFocused },
                            lastIndex = { rows.lastIndex },
                            currentTargetIndex = { rows.indexOfFirst { it.key == focusCursor.key }.coerceAtLeast(0) },
                            onJumpToIndex = { idx ->
                                scope.jumpLazyListTo(listState, headerOffset + idx) {
                                    rows.getOrNull(idx)?.let { rowFocusers[it.key] }?.let { runCatching { it.requestFocus() } }
                                }
                            },
                        ),
                ) {
                    // Hidden items of this section first (hidden via each section's long-press menu), kept on
                    // top so they're findable even when a provider has hundreds of categories below.
                    if (hiddenChannels.isNotEmpty()) {
                        item {
                            val heading = stringResource(
                                when (section) {
                                    MediaType.LIVE -> R.string.settings_customize_hidden_channels
                                    MediaType.MOVIE -> R.string.settings_customize_hidden_movies
                                    else -> R.string.settings_customize_hidden_series
                                },
                            )
                            LibraryHeading(heading + stringResource(R.string.content_epg_bits_separator) + hiddenChannels.size, first = true)
                        }
                        itemsIndexed(
                            hiddenEntries,
                            key = { _, entry -> "hid:${entry.key}" },
                        ) { hiddenIndex, (key, label) ->
                            LibraryRow(
                                onClick = {
                                    // The row goes with its press: the one beside it, or the first category, takes the focus.
                                    val next = hiddenKeys.getOrNull(hiddenIndex + 1) ?: hiddenKeys.getOrNull(hiddenIndex - 1)
                                    val target = next?.let { hiddenFocusers[it] } ?: rows.firstOrNull()?.let { rowFocusers[it.key] } ?: firstFocus
                                    if (runCatching { target.requestFocus() }.isFailure) runCatching { firstFocus.requestFocus() }
                                    vm.unhideChannel(key)
                                },
                                rowModifier = Modifier.focusRequester(remember(key) { hiddenFocusers.getOrPut(key) { FocusRequester() } })
                                    .then(if (hiddenIndex == 0) Modifier.upTo(firstFocus) else Modifier),
                            ) {
                                OwnTVIcon(OwnTVIcon.EYE_OFF, StageColors.Muted, Modifier.size(30.mpx))
                                LibraryRowText(label.ifBlank { key }, null)
                                Text(stringResource(R.string.settings_customize_unhide), style = stageText(24, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    item {
                        LibraryHeading(
                            stringResource(R.string.settings_customize_categories) + stringResource(R.string.content_epg_bits_separator) + rows.size,
                            first = hiddenChannels.isEmpty(),
                        )
                    }

                    if (rows.isEmpty()) {
                        item { LibraryNote(stringResource(R.string.settings_customize_empty)) }
                    }
                    itemsIndexed(rows, key = { _, r -> r.key }) { index, row ->
                        val inMoveRange = rangeAnchorKey != null && rangeMode == SpanSelector.Mode.MOVE
                        val inRenameRange = rangeAnchorKey != null && rangeMode == SpanSelector.Mode.RENAME
                        val isInSpan = row.key in rangeSelectedKeys || renaming?.key == row.key || deletingCategory?.key == row.key || linkingFolders?.key == row.key
                        val current by remember(row.key, index) {
                            derivedStateOf { isCustomizeRowCurrent(focusCursor.key, row.key, index) }
                        }
                        CategoryRow(
                            row = row,
                            inRangeMode = rangeAnchorKey != null && rangeMode == SpanSelector.Mode.HIDE,
                            inRenameRange = inRenameRange,
                            isInSpan = isInSpan,
                            focusRequester = remember(row.key) { rowFocusers.getOrPut(row.key) { FocusRequester() } },
                            upFocusRequester = firstFocus.takeIf { index == 0 && hiddenChannels.isEmpty() },
                            heartFocus = remember(row.key) { heartFocusers.getOrPut(row.key) { FocusRequester() } },
                            panel = panel,
                            current = current,
                            onRowFocused = { focusCursor.key = row.key; focusCursor.lastIndex = index },
                            // The group moves between the favourites and the rest, but the focus keeps its place.
                            onToggleFavourite = {
                                neighbourOf(rows, index)?.let { next -> runCatching { heartFocusers[next.key]?.requestFocus() } }
                                vm.toggleFavourite(row)
                            },
                            // While a move span is active every arrow acts on the whole block, not this row.
                            onMoveUp = { if (inMoveRange) vm.moveRange(row, MoveKind.UP) else vm.move(row, up = true) },
                            onMoveDown = { if (inMoveRange) vm.moveRange(row, MoveKind.DOWN) else vm.move(row, up = false) },
                            onMoveTop = { if (inMoveRange) vm.moveRange(row, MoveKind.TOP) else vm.moveToEdge(row, top = true) },
                            onMoveBottom = { if (inMoveRange) vm.moveRange(row, MoveKind.BOTTOM) else vm.moveToEdge(row, top = false) },
                            onMoveLongPress = { dialogReturn = rowFocusers[row.key]; vm.beginMoveRange(row) },
                            // Long-press Rename anchors a rename span; while one is active, pressing Rename on
                            // a second row opens the bulk rename flow over the whole span. On the anchor row
                            // itself it cancels, mirroring the Show/Hide span behavior.
                            onRename = { dialogReturn = rowFocusers[row.key]; renaming = row },
                            onRenameLongPress = { dialogReturn = rowFocusers[row.key]; vm.beginRenameRange(row) },
                            onPickRenameEnd = {
                                if (row.key == rangeAnchorKey) {
                                    vm.cancelRange()
                                } else {
                                    dialogReturn = rowFocusers[row.key]
                                    // No active span (anchor vanished?), fall back to the single rename.
                                    if (vm.finishRenameRange(row) == null) renaming = row
                                }
                            },
                            onToggleHidden = { vm.setCategoryHidden(row, !row.hidden) },
                            onHideLongPress = { dialogReturn = rowFocusers[row.key]; vm.beginRange(row) },
                            onPickRangeEnd = {
                                if (row.key == rangeAnchorKey) vm.cancelRange()
                                else {
                                    dialogReturn = rowFocusers[row.key]
                                    rangeEnd = row
                                }
                            },
                            onOpenItems = { itemsReturnKey = row.key; vm.openItems(row) },
                            onDelete = if (row.categoryId == null) {
                                { dialogReturn = rowFocusers[row.key]; deletingCategory = row }
                            } else null,
                            onLinkFolders = if (row.categoryId == null) {
                                { dialogReturn = rowFocusers[row.key]; linkingFolders = row }
                            } else null,
                        )
                    }
                }
            }
        }
    }

    if (showMoreMenu) {
        PickerDialog(
            title = stringResource(R.string.common_nav_more),
            options = customizeMoreOptions(hideNewCategories, hasPin = pinLock.pin != null),
            selected = "",
            onSelect = { value ->
                showMoreMenu = false
                when (value) {
                    "BULK" -> { dialogReturn = moreFocus; vm.bulkRenameAll(autocleanup = false) }
                    "BULK_CLEANUP" -> { dialogReturn = moreFocus; vm.bulkRenameAll(autocleanup = true) }
                    "NEW" -> showNewCatPicker = true
                    "PIN_SET" -> {
                        firstPin = ""; confirmPinStage = false; pinMismatch = false
                        editingPin = PinEdit.SET
                    }
                    "PIN_CHANGE" -> checkingPin = PinEdit.CHANGE
                    "PIN_REMOVE" -> checkingPin = PinEdit.REMOVE
                    CustomizeOption.RESTORE.name -> restoringDefaults = true
                }
            },
            onDismiss = { showMoreMenu = false },
        )
    }

    if (showNewCatPicker) {
        PickerDialog(
            title = stringResource(R.string.settings_customize_new_category_behavior),
            options = listOf(
                "SHOW" to stringResource(R.string.settings_customize_behavior_show),
                "HIDE" to stringResource(R.string.settings_customize_behavior_hide),
            ),
            selected = if (hideNewCategories) "HIDE" else "SHOW",
            onSelect = { value -> vm.setHideNewCategories(value == "HIDE"); showNewCatPicker = false },
            onDismiss = { showNewCatPicker = false },
        )
    }

    if (showSortPicker) {
        PickerDialog(
            title = stringResource(R.string.settings_customize_sort_categories),
            options = listOf(
                "PLAYLIST" to stringResource(R.string.content_provider),
                "ALPHA" to stringResource(R.string.settings_sort_alpha),
            ),
            selected = currentSort.name,
            onSelect = { value ->
                val mode = runCatching { SettingsRepository.SortMode.valueOf(value) }.getOrNull()
                if (mode != null) vm.setSort(mode)
                showSortPicker = false
            },
            onDismiss = { showSortPicker = false },
        )
    }

    if (showFilterPicker) {
        PickerDialog(
            title = stringResource(R.string.settings_customize_filter_title),
            options = listOf(
                CustomizeVisibilityFilter.ALL.name to stringResource(R.string.settings_customize_filter_all),
                CustomizeVisibilityFilter.VISIBLE.name to stringResource(R.string.settings_customize_filter_visible),
                CustomizeVisibilityFilter.HIDDEN.name to stringResource(R.string.settings_customize_filter_hidden),
            ),
            selected = visibilityFilter.name,
            onSelect = { value ->
                CustomizeVisibilityFilter.entries.firstOrNull { it.name == value }
                    ?.let(vm::setVisibilityFilter)
                scope.launch { listState.scrollToItem(0) }
                showFilterPicker = false
            },
            onDismiss = { showFilterPicker = false },
        )
    }

    // Custom category pending deletion (opened from the rename dialog's Delete), confirmed first.
    // It must never touch content.
    if (restoringDefaults) {
        PinConfirmDialog(
            title = stringResource(
                R.string.settings_customize_restore_defaults_title,
                stringResource(
                    when (section) {
                        MediaType.LIVE -> R.string.settings_live_tv
                        MediaType.MOVIE -> R.string.settings_movies
                        else -> R.string.settings_series
                    },
                ),
                restorePlaylist ?: stringResource(R.string.content_all_playlists),
            ),
            message = stringResource(R.string.settings_customize_restore_defaults_description),
            confirmLabel = stringResource(R.string.common_reset),
            onConfirm = { vm.restoreSectionDefaults(); restoringDefaults = false },
            onDismiss = { restoringDefaults = false },
        )
    }

    linkingFolders?.let { row ->
        val folders by remember(row.key) { vm.folderChoices(row) }.collectAsStateWithLifecycle(emptyList())
        val playlistNames by vm.playlistNames.collectAsStateWithLifecycle()
        LinkedFoldersDialog(
            row.displayName, folders, playlistNames,
            onToggle = { vm.setFolderLinked(row, it, !it.linked) },
            onDismiss = { linkingFolders = null },
        )
    }

    deletingCategory?.let { row ->
        PinConfirmDialog(
            title = stringResource(R.string.settings_customize_delete_category, row.displayName),
            message = stringResource(R.string.settings_customize_delete_category_description),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                vm.deleteCustomCategory(row)
                deletingCategory = null
                renaming = null
            },
            onDismiss = { deletingCategory = null },
        )
    }

    renaming?.let { row ->
        val isCustom = row.categoryId == null
        TextInputDialog(
            title = stringResource(if (isCustom) R.string.settings_customize_rename_or_delete_category else R.string.settings_customize_rename_category),
            initial = row.displayName,
            hint = stringResource(R.string.settings_customize_rename_hint, row.originalName),
            onConfirm = { vm.renameCategory(row, it.takeIf { t -> t.isNotBlank() }); renaming = null },
            onDismiss = { renaming = null },
            // Custom combined categories can be deleted from their own rename dialog;
            // the confirm scrim above runs before anything is removed.
            onDelete = if (isCustom) { { deletingCategory = row; renaming = null } } else null,
        )
    }

    // ＋ New category: name the empty combined category, then it appears in the list.
    if (creatingCategory) {
        TextInputDialog(
            title = stringResource(R.string.settings_customize_new_category_title),
            hint = stringResource(R.string.settings_customize_new_category_description),
            confirmLabel = stringResource(R.string.common_create),
            allowBlank = false,
            onConfirm = { vm.createCustomCategory(it); creatingCategory = false },
            onDismiss = { creatingCategory = false },
        )
    }

    rangeEnd?.let { row ->
        val count = vm.keysInRange(row)?.size ?: 0
        RangeHideDialog(
            count = count,
            onHide = { vm.applyRange(row, hidden = true); rangeEnd = null },
            onShow = { vm.applyRange(row, hidden = false); rangeEnd = null },
            onDismiss = { vm.cancelRange(); rangeEnd = null },
        )
    }

    // Bulk rename: choice popup, rule builder, review, restore-confirm, refusal.
    // Its popups restore D-pad focus to the row that opened the flow when the whole flow closes.
    BulkRenameFlow(vm.bulk, returnFocus = dialogReturn)

    checkingPin?.let { next ->
        val current = pinLock.pin
        if (current == null) {
            checkingPin = null
        } else {
            tv.own.owntv.features.profiles.PinPrompt(
                pin = current,
                door = tv.own.owntv.core.categorylock.PinDoor.CATEGORY,
                onUnlock = {
                    checkingPin = null
                    firstPin = ""; confirmPinStage = false; pinMismatch = false
                    editingPin = next
                },
                onDismiss = { checkingPin = null },
            )
        }
    }

    editingPin?.let { mode ->
        when (mode) {
            PinEdit.REMOVE -> PinConfirmDialog(
                title = stringResource(R.string.settings_customize_remove_pin_title),
                message = stringResource(R.string.settings_customize_remove_pin_locks),
                confirmLabel = stringResource(R.string.settings_customize_remove),
                onConfirm = { vm.setPin(null); editingPin = null },
                onDismiss = { editingPin = null },
            )
            // SET and CHANGE are the same flow (enter a new PIN, then confirm); CHANGE has already
            // checked the current PIN.
            PinEdit.SET, PinEdit.CHANGE -> {
                if (confirmPinStage) {
                    key("confirm", pinMismatch) {
                        PinDialog(
                            title = stringResource(if (pinMismatch) R.string.settings_customize_pin_mismatch else R.string.settings_customize_confirm_pin),
                            onSubmit = { entered ->
                                if (entered == firstPin) {
                                    vm.setPin(entered); editingPin = null
                                } else {
                                    pinMismatch = true
                                }
                            },
                            onDismiss = { editingPin = null },
                            compact = true,
                        )
                    }
                } else {
                    key("first") {
                        PinDialog(
                            title = stringResource(R.string.settings_customize_new_pin),
                            onSubmit = { entered ->
                                firstPin = entered
                                confirmPinStage = true
                                pinMismatch = false
                            },
                            onDismiss = { editingPin = null },
                            compact = true,
                        )
                    }
                }
            }
        }
    }
    } // else (selectedCategory == null)
    } // ArrivingPage
}

/**
 * Confirms a range select: hide or show every category in the chosen span (or cancel). [count] is
 * the number of categories the span covers, inclusive.
 */
@Composable
private fun RangeHideDialog(count: Int, onHide: () -> Unit, onShow: () -> Unit, onDismiss: () -> Unit) {
    val hideFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { hideFocus.requestFocus() } }
    BackHandler { onDismiss() }
    tv.own.owntv.ui.stage.StagePopup(
        onDismiss = onDismiss,
        title = stringResource(R.string.settings_customize_hide_show_title),
        body = pluralStringResource(R.plurals.settings_customize_selected_categories, count, count),
        width = 864.mpx,
        buttons = {
            tv.own.owntv.ui.stage.StagePopupButton(stringResource(R.string.common_cancel), onClick = onDismiss, primary = false)
            tv.own.owntv.ui.stage.StagePopupButton(stringResource(R.string.settings_customize_show), onClick = onShow, primary = false)
            tv.own.owntv.ui.stage.StagePopupButton(stringResource(R.string.settings_customize_hide), onClick = onHide, modifier = Modifier.focusRequester(hideFocus))
        },
    )
}

@Composable
private fun CategoryRow(
    row: CustomizeCatRow,
    inRangeMode: Boolean,
    inRenameRange: Boolean,
    isInSpan: Boolean,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    heartFocus: FocusRequester,
    panel: CustomizePanelState,
    current: Boolean,
    onRowFocused: () -> Unit,
    onToggleFavourite: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveTop: () -> Unit,
    onMoveBottom: () -> Unit,
    onMoveLongPress: () -> Unit,
    onRename: () -> Unit,
    onRenameLongPress: () -> Unit,
    onPickRenameEnd: () -> Unit,
    onToggleHidden: () -> Unit,
    onHideLongPress: () -> Unit,
    onPickRangeEnd: () -> Unit,
    onOpenItems: () -> Unit,
    /** Set only for a custom category: a provider's own category cannot be deleted. */
    onDelete: (() -> Unit)?,
    /** Set only for a custom category: the provider folders it follows. */
    onLinkFolders: (() -> Unit)?,
) {
    val hiddenText = if (row.hidden) stringResource(R.string.settings_customize_hidden) else null
    val wasText = if (row.renamed) stringResource(R.string.settings_customize_was, row.originalName) else null
    val metaSep = stringResource(R.string.settings_customize_metadata_separator)
    val meta = remember(hiddenText, wasText, row.providerName, metaSep) {
        listOfNotNull(hiddenText, wasText, row.providerName).joinToString(metaSep)
    }
    val moveTopLabel = stringResource(R.string.settings_customize_move_top)
    val moveUpLabel = stringResource(R.string.settings_row_menu_move_up)
    val moveDownLabel = stringResource(R.string.settings_row_menu_move_down)
    val moveBottomLabel = stringResource(R.string.settings_customize_move_bottom)
    val renameLabel = stringResource(R.string.settings_customize_rename)
    val hideLabel = stringResource(if (row.hidden) R.string.settings_customize_show else R.string.settings_customize_hide)
    val linkedLabel = if (onLinkFolders != null) stringResource(R.string.settings_linked_folders) else null
    val deleteLabel = if (onDelete != null) stringResource(R.string.common_delete) else null
    // A held OK on a Move, Rename or Hide action anchors a span; a normal press on a second row picks its end.
    val actions = remember(
        row, inRangeMode, inRenameRange,
        moveTopLabel, moveUpLabel, moveDownLabel, moveBottomLabel, renameLabel, hideLabel, linkedLabel, deleteLabel,
        onMoveTop, onMoveUp, onMoveDown, onMoveBottom, onMoveLongPress,
        onRename, onRenameLongPress, onPickRenameEnd,
        onToggleHidden, onHideLongPress, onPickRangeEnd,
        onLinkFolders, onDelete,
    ) {
        buildList(8) {
            add(CustomizeAction(OwnTVIcon.PAGE_TOWARD_FIRST, moveTopLabel, onMoveTop, onMoveLongPress))
            add(CustomizeAction(OwnTVIcon.CHEVRON_UP, moveUpLabel, onMoveUp, onMoveLongPress))
            add(CustomizeAction(OwnTVIcon.CHEVRON_DOWN, moveDownLabel, onMoveDown, onMoveLongPress))
            add(CustomizeAction(OwnTVIcon.PAGE_TOWARD_LAST, moveBottomLabel, onMoveBottom, onMoveLongPress))
            add(CustomizeAction(OwnTVIcon.PENCIL, renameLabel, { if (inRenameRange) onPickRenameEnd() else onRename() }, onRenameLongPress))
            add(CustomizeAction(OwnTVIcon.EYE_OFF, hideLabel, { if (inRangeMode) onPickRangeEnd() else onToggleHidden() }, onHideLongPress))
            if (onLinkFolders != null && linkedLabel != null) add(CustomizeAction(OwnTVIcon.LAYERS, linkedLabel, onLinkFolders))
            if (onDelete != null && deleteLabel != null) add(CustomizeAction(OwnTVIcon.TRASH, deleteLabel, onDelete, danger = true))
        }
    }
    val up = remember(upFocusRequester) { if (upFocusRequester != null) Modifier.upTo(upFocusRequester) else Modifier }
    val heartModifier = remember(heartFocus, panel, up) {
        Modifier.focusRequester(heartFocus).focusProperties { end = panel.firstAction }.then(up)
    }
    CustomizeRow(
        icon = OwnTVIcon.FOLDER,
        title = row.displayName,
        line = meta.ifBlank { null },
        hidden = row.hidden,
        marked = isInSpan,
        current = current,
        panel = panel,
        actions = actions,
        focus = focusRequester,
        onFocused = onRowFocused,
        onClick = onOpenItems,
        rowModifier = up,
    ) { rowFocused ->
        StageHeartCell(
            row.favourite, stringResource(if (row.favourite) R.string.content_remove_favourite else R.string.content_add_favourite),
            onToggle = onToggleFavourite,
            modifier = heartModifier,
            visible = row.favourite || rowFocused,
        )
    }
}

/** Held outside composition reads of [CustomizeScreen] so Up/Down only invalidates the two rows whose current flag changes. */
internal class CustomizeFocusCursor {
    var key by mutableStateOf<String?>(null)
    var lastIndex = 0
}

internal sealed interface CustomizeFocusOutcome {
    data object None : CustomizeFocusOutcome
    data class Kept(val index: Int) : CustomizeFocusOutcome
    data class Replaced(val nextKey: String?) : CustomizeFocusOutcome
    data object Cleared : CustomizeFocusOutcome
}

internal fun isCustomizeRowCurrent(focusedKey: String?, rowKey: String, index: Int): Boolean =
    if (focusedKey == null) index == 0 else rowKey == focusedKey

/**
 * Reconciles [cursor] after [rowKeys] changes (e.g. a visibility filter switch, hide, or delete).
 * A surviving key stays selected at its new index; a replacement is chosen only once [rowKeys] shows
 * the previous key disappeared.
 */
internal inline fun <T> reconcileCustomizeFocus(
    cursor: CustomizeFocusCursor,
    rows: List<T>,
    pageFocused: Boolean,
    selectedCategoryOpen: Boolean,
    keyOf: (T) -> String,
): CustomizeFocusOutcome {
    val key = cursor.key ?: return CustomizeFocusOutcome.None
    val index = rows.indexOfFirst { keyOf(it) == key }
    if (index >= 0) {
        cursor.lastIndex = index
        return CustomizeFocusOutcome.Kept(index)
    }
    if (selectedCategoryOpen) return CustomizeFocusOutcome.None
    if (pageFocused) {
        val nextKey = rows.getOrNull(cursor.lastIndex.coerceAtMost(rows.lastIndex))?.let(keyOf)
        cursor.key = nextKey
        return CustomizeFocusOutcome.Replaced(nextKey)
    }
    cursor.key = null
    return CustomizeFocusOutcome.Cleared
}

/** PIN lock editing flow opened from the Customize header. */
private enum class PinEdit { SET, CHANGE, REMOVE }

/**
 * Generic Yes/No confirmation scrim used to remove the category lock PIN. Mirrors [RangeHideDialog]'s
 * structure so D-pad focus and the back button behave the same way as the other scrim dialogs here.
 */
@Composable
private fun PinConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { confirmFocus.requestFocus() } }
    BackHandler { onDismiss() }
    tv.own.owntv.ui.stage.StagePopup(
        onDismiss = onDismiss,
        title = title,
        body = message,
        width = 522.mpx,
        buttons = {
            tv.own.owntv.ui.stage.StagePopupButton(stringResource(R.string.common_cancel), onClick = onDismiss, primary = false)
            tv.own.owntv.ui.stage.StagePopupButton(confirmLabel, onClick = onConfirm, modifier = Modifier.focusRequester(confirmFocus))
        },
    )
}

/**
 * ▲ from the list's first row goes to the tool row above. A plain `focusProperties { up = … }` is not
 * enough: the list's [trapVerticalFocusExit] cancels every move that leaves it, that one included.
 */
internal fun Modifier.upTo(target: FocusRequester): Modifier = onPreviewKeyEvent { e ->
    if (e.key != androidx.compose.ui.input.key.Key.DirectionUp) return@onPreviewKeyEvent false
    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) runCatching { target.requestFocus() }
    true
}
