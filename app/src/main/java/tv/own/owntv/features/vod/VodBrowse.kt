package tv.own.owntv.features.vod

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.live.hasFixedOrder
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.categorylock.CategoryEmptyState
import tv.own.owntv.features.categorylock.CategoryLockPrompts
import tv.own.owntv.features.categorylock.CategoryLockViewModel
import tv.own.owntv.features.categorylock.rememberListPinFocus
import tv.own.owntv.features.episodes.newEpisodesLabel
import tv.own.owntv.features.groups.GroupColumn
import tv.own.owntv.features.groups.GroupColumnRow
import tv.own.owntv.features.groups.GroupColumnState
import tv.own.owntv.features.groups.groupColumnHints
import tv.own.owntv.features.groups.groupColumnPaging
import tv.own.owntv.features.groups.rememberGroupColumnState
import tv.own.owntv.features.groups.rememberShownKey
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.displayLabel
import tv.own.owntv.features.live.rowOf
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.shell.components.RailCategoryMenu
import tv.own.owntv.features.shell.components.vodRating
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.components.InAppToast
import tv.own.owntv.ui.components.InAppToastState
import tv.own.owntv.ui.components.MoveOrderOverlay
import tv.own.owntv.ui.components.OwnScope
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.holdFocus
import tv.own.owntv.ui.components.onDpadLeft
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.ui.stage.listChange
import tv.own.owntv.ui.stage.ChangingList
import tv.own.owntv.ui.stage.FocusTrail
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.LocalPageTurns
import tv.own.owntv.ui.stage.POSTER_ROW_GLIDE_MS
import tv.own.owntv.ui.stage.PosterSpot
import tv.own.owntv.ui.stage.ROW_GLIDE_MS
import tv.own.owntv.ui.stage.RowsAreComing
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StagePoster
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.fetchAhead
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.stage.leaveRoom
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.posterCard
import tv.own.owntv.ui.stage.rememberFocusTrail
import tv.own.owntv.ui.stage.rememberKeptMeasurer
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText
import java.util.IdentityHashMap

/** How long a way in waits for its title: 50 times 100 ms. */
private const val LAND_TRIES = 50
private const val LAND_STEP_MS = 100L

/** Movies and Series: the groups in the column, and the posters of the open one beside them. */
@Composable
internal fun <T : Any> VodBrowse(
    vm: VodBrowseModel<T>,
    kind: VodKind<T>,
    toast: InAppToastState,
    /** Every group keeps the title it was left on. Off: a group always opens at the top. */
    rememberPlaces: Boolean,
    /** OK on a title, with the poster that was pressed. Null opens its details page. */
    onOpen: ((T, PosterSpot?) -> Unit)?,
    /** The screen has a window of its own up. The focus returns to the title when it closes. */
    screenWindow: Boolean,
    onChildFocused: () -> Unit,
    restoreFocus: Boolean,
    onRestored: () -> Unit,
    onEntryHook: (((() -> Boolean)?) -> Unit)?,
    modifier: Modifier = Modifier,
    /** Back goes to the groups. False when it has to go straight back to where this was opened from. */
    backToGroups: Boolean = true,
) {
    val lockVm: CategoryLockViewModel = koinViewModel()
    val browseSettings: BrowseSettings = koinInject()
    val chNavEnabled by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()
    val rail = vm.rail.collectAsStateWithLifecycle()
    // Apart from their numbers, which are read where they are shown: new ones do not draw the page again.
    val groups by remember { derivedStateOf { rail.value.items } }
    val selectedKey by vm.selectedKey.collectAsStateWithLifecycle()
    val count = vm.count.collectAsStateWithLifecycle()
    val query by vm.searchQuery.collectAsStateWithLifecycle()
    val sort by vm.sortMode.collectAsStateWithLifecycle()
    val view by vm.viewMode.collectAsStateWithLifecycle()
    val marks = vm.playlistMarks.collectAsStateWithLifecycle()
    val groupQuery = vm.categoryQuery.collectAsStateWithLifecycle()
    val moveState by vm.moveState.collectAsStateWithLifecycle()
    val groupMove by vm.categoryMoveState.collectAsStateWithLifecycle()
    val titles = vm.titles.collectAsLazyPagingItems()
    val scope = rememberCoroutineScope()

    var window by remember { mutableStateOf<VodWindow<T>?>(null) }
    var groupMenu by remember { mutableStateOf<LiveRailItem?>(null) }
    val column = rememberGroupColumnState(kind.type)

    // The group whose titles are on screen. It follows the open one as soon as its titles are in.
    val shownKey = rememberShownKey(selectedKey, titles.itemSnapshotList, loading = titles.loadState.refresh is LoadState.Loading)
    val shownSort = rememberShownKey(sort, titles.itemSnapshotList, loading = titles.loadState.refresh is LoadState.Loading)
    val latestShownKey by rememberUpdatedState(shownKey)
    val asList = view == SettingsRepository.VodViewMode.LIST
    val grids = remember { HashMap<LiveKey, LazyGridState>() }
    val grid = remember(shownKey) { if (rememberPlaces) grids.getOrPut(shownKey) { LazyGridState() } else LazyGridState() }
    LaunchedEffect(shownKey, rememberPlaces) { if (!rememberPlaces) vm.places.keys.retainAll(setOf(shownKey)) }

    val focus = remember(titles) { VodListFocus(scope, { titles.itemCount }, { it < titles.itemCount && titles.peek(it) != null }) }
    focus.grid = grid
    focus.room = with(LocalDensity.current) { StageFrame.PosterInset.roundToPx() }
    focus.glideMs = pageMotionMs(if (asList) ROW_GLIDE_MS else POSTER_ROW_GLIDE_MS)

    val pinFocus = remember { FocusRequester() }
    val listTool = remember { FocusRequester() }
    val searchTool = remember { FocusRequester() }
    val searchField = remember { FocusRequester() }
    var searchOpen by remember { mutableStateOf(false) }
    var searchTyping by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var toolsFocused by remember { mutableStateOf(false) }
    // "Enter PIN", which stands where the titles would be.
    var pinFocused by remember { mutableStateOf(false) }
    val searching = searchOpen || query.isNotBlank()

    val openItem = groups.firstOrNull { it.key == selectedKey }
    val sealed = openItem?.sealed == true
    val latestSealed by rememberUpdatedState(sealed)
    // Leaving the app closes the group again, and with it the menu and the details of a title in it.
    LaunchedEffect(sealed) { if (sealed) window = null }

    // The user pressed something since the focus was put back after the player. Not drawn, so no state.
    val walkedOn = remember { booleanArrayOf(false) }

    // Every way to the titles goes through here, and the newest one wins.
    var landing by remember { mutableStateOf<Job?>(null) }

    /** Gives the focus to the title of [place], or to the one that took its place. False when there are none. */
    suspend fun land(place: VodPlace?): Boolean {
        repeat(LAND_TRIES) {
            // The titles still loaded are those of the group before, and are not on screen any more.
            if (latestSealed) return runCatching { pinFocus.requestFocus() }.getOrDefault(false)
            val size = titles.itemCount
            if (size > 0) {
                if (place == null) { focus.moveTo(0); return true }
                val at = titles.itemSnapshotList.rowOf { vm.idOf(it) == place.id }
                if (at >= 0) { focus.moveTo(at); return true }
                // The part of the list around it is loaded by scrolling there.
                val near = place.index.coerceIn(0, size - 1)
                if (titles.peek(near) != null) { focus.moveTo(near); return true }
                focus.show(near)
            }
            delay(LAND_STEP_MS)
        }
        if (titles.itemCount > 0) focus.moveTo(0)
        return titles.itemCount > 0
    }

    fun toTitles() {
        landing?.cancel()
        when {
            latestSealed -> runCatching { pinFocus.requestFocus() }
            titles.itemCount > 0 -> landing = scope.launch { land(vm.places[latestShownKey]) }
            searching -> runCatching { searchField.requestFocus() }
            else -> column.focus()
        }
    }

    val listPin = rememberListPinFocus(if (sealed) 0 else titles.itemCount, pinFocus, { grid.scrollToItem(0) }, firstItem = focus.requester(0)) { toTitles() }

    // OK and Right on a group. The focus waits in the column until its titles are on screen, and stays there when
    // it has none. With a search it goes on, so that the search can be cleared.
    var entering by remember { mutableStateOf<Job?>(null) }
    var enterAfterPin by remember { mutableStateOf<LiveKey?>(null) }
    val latestToTitles by rememberUpdatedState(::toTitles)
    fun enterGroup(item: LiveRailItem) {
        entering?.cancel()
        if (item.key != selectedKey) vm.select(item.key)
        if (item.sealed) {
            enterAfterPin = item.key
            lockVm.open(kind.type, item.key)
            return
        }
        entering = scope.launch {
            snapshotFlow { latestShownKey }.first { it == item.key }
            withFrameNanos { }
            val stayed = column.awaitList { titles.itemCount > 0 || titles.loadState.refresh !is LoadState.Loading }
            if (stayed && (titles.itemCount > 0 || vm.searchQuery.value.isNotBlank())) latestToTitles()
        }
    }

    fun closeSearch() {
        vm.setSearchQuery("")
        searchOpen = false
        // The field is gone before it can say so.
        searchFocused = false
        scope.launch { holdFocus({ toolsFocused }) { searchTool.requestFocus() } }
    }
    val besideGroups = focus.hasFocus || toolsFocused || pinFocused
    BackHandler(enabled = besideGroups && (backToGroups || searchFocused)) {
        // Back does not come past the list as a key on every version of Android.
        walkedOn[0] = true
        if (searchFocused) closeSearch() else column.focus()
    }

    DisposableEffect(onEntryHook) {
        onEntryHook?.invoke { column.focus() }
        onDispose { onEntryHook?.invoke(null) }
    }

    // Back from the player or from a show: to the title it was started from. The shell can still be putting the
    // screen together, so for a moment a focus that got lost is asked for again. Not once the user pressed a key
    // here: the focus can be in the menu then because they went there.
    suspend fun landAndStay(place: VodPlace?) {
        if (!land(place)) { column.focus(); return }
        walkedOn[0] = false
        for (check in 1..8) {
            delay(LAND_STEP_MS)
            if (walkedOn[0]) break
            if (!focus.hasFocus && focus.target == null && !column.hasFocus && !toolsFocused) land(place)
        }
    }
    LaunchedEffect(restoreFocus) {
        if (!restoreFocus) return@LaunchedEffect
        val kept = vm.places[shownKey]
        val place = vm.selectedTitle.value?.let(vm::idOf)?.let { id -> kept?.takeIf { it.id == id } ?: VodPlace(id, 0) } ?: kept
        landAndStay(place)
        onRestored()
    }
    val reveal by vm.reveal.collectAsStateWithLifecycle()
    LaunchedEffect(reveal, shownKey) {
        val wanted = reveal?.takeIf { it.key == shownKey } ?: return@LaunchedEffect
        landAndStay(VodPlace(wanted.id, wanted.position))
        vm.revealDone()
    }

    // The order or the search changed: the new list starts at the top.
    var orderShown by remember { mutableStateOf(sort to query) }
    LaunchedEffect(sort, query) {
        if (orderShown == sort to query) return@LaunchedEffect
        orderShown = sort to query
        vm.places.remove(shownKey)
        withTimeoutOrNull(2_000) { snapshotFlow { System.identityHashCode(titles.itemSnapshotList) }.drop(1).first() }
        grid.scrollToItem(0)
    }

    // A window took the focus. It returns to where the window was opened from, once the last one is gone.
    val covered = window != null || moveState != null || screenWindow
    var coveredFrom by remember { mutableStateOf<VodWindow<T>?>(null) }
    var wasCovered by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (covered) { wasCovered = true; coveredFrom = window; return@LaunchedEffect }
        if (!wasCovered) return@LaunchedEffect
        wasCovered = false
        withFrameNanos { }
        if (coveredFrom == VodWindow.ListMenu) runCatching { listTool.requestFocus() } else latestToTitles()
    }

    focus.KeepInList(
        content = { titles.itemSnapshotList },
        empty = titles.itemCount == 0 || sealed,
        covered = covered,
        elsewhere = { column.hasFocus || toolsFocused || pinFocused },
        onLost = { toTitles() },
    )

    val groupWindow = groupMenu != null || groupMove != null
    var groupWindowWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(groupWindow) {
        if (groupWindow) groupWindowWasOpen = true
        else if (groupWindowWasOpen) {
            groupWindowWasOpen = false
            withFrameNanos { }
            // A PIN prompt that follows the menu gives the focus back itself.
            if (!lockVm.prompting) column.release()
        }
    }

    LaunchedEffect(titles, grid) {
        snapshotFlow {
            val visible = grid.layoutInfo.visibleItemsInfo
            val snapshot = titles.itemSnapshotList
            val first = visible.firstOrNull()?.index ?: -1
            val last = visible.lastOrNull()?.index ?: -1
            VisibleWindow(first, last, snapshot)
        }
            .map { window ->
                val first = window.first
                val last = window.last
                val snapshot = window.snapshot
                if (first < 0 || last < first) emptyList()
                else {
                    var missing: ArrayList<T>? = null
                    val end = minOf(last, snapshot.lastIndex)
                    for (i in first..end) {
                        val item = snapshot[i] ?: continue
                        if (!vm.hasPoster(item)) {
                            if (missing == null) missing = ArrayList(8)
                            missing.add(item)
                        }
                    }
                    missing ?: emptyList()
                }
            }
            .distinctUntilChanged()
            .collect(vm::onPosterlessVisible)
    }

    val allLabel = if (kind.series) R.string.content_category_all_series else R.string.content_category_all_movies
    val label = when {
        openItem == null -> stringResource(allLabel)
        else -> openItem.displayLabel(allLabel)
    }
    val named = openItem?.key is LiveKey.Folder || openItem?.key is LiveKey.Custom
    val header = remember(label, named) { if (named) ProviderTags.parse(label).name else label }
    val direction = LocalLayoutDirection.current
    val shownTitles = rememberShownTitles()

    BoxWithConstraints(
        modifier.fillMaxSize()
            .onFocusChanged { if (it.hasFocus) onChildFocused() }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) walkedOn[0] = true
                false
            },
    ) {
        // The numbers and marks come after the groups. Then only the column and the header are drawn again, not the page.
        OwnScope {
            GroupColumn(
                title = stringResource(if (kind.series) R.string.common_nav_series else R.string.common_nav_movies),
                groups = groups,
                openKey = selectedKey,
                counts = rail.value.counts,
                state = column,
                onOpen = { entering?.cancel(); vm.select(it.key) },
                onEnter = ::enterGroup,
                onMenu = { groupMenu = it },
                marks = marks.value,
                query = groupQuery.value,
                onQueryChange = vm::setCategoryQuery,
                modifier = Modifier.groupColumnPaging(column, chNavEnabled, chNavUpSkip, chNavDownSkip),
            )
        }

        OwnScope {
            StageHeader(
                title = header,
                count = if (searching || sealed) null else vodCount(kind.series, count.value),
                modifier = Modifier.padding(start = StageFrame.Main),
            ) {
                VodTools(
                    searching = searching,
                    query = query,
                    onQueryChange = vm::setSearchQuery,
                    placeholder = stringResource(R.string.content_search_in, header),
                    searchOpen = searchOpen,
                    onSearch = {
                        searchOpen = true
                        scope.launch { holdFocus({ searchFocused }) { searchField.requestFocus() } }
                    },
                    searchTool = searchTool,
                    searchField = searchField,
                    listTool = listTool,
                    onTyping = { searchTyping = it },
                    typing = { searchTyping },
                    onSearchFocus = { searchFocused = it },
                    onLeft = { column.focus() },
                    modifier = Modifier
                        .onFocusChanged { toolsFocused = it.hasFocus }
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionDown -> { if (titles.itemCount > 0 || sealed) toTitles(); true }
                                Key.DirectionUp -> true
                                else -> false
                            }
                        },
                ) { itemModifier -> VodListTool(sort, view, selectedKey.hasFixedOrder, { window = VodWindow.ListMenu }, itemModifier) }
            }
        }

        if (focus.hasFocus || covered) {
            VodSelectedLine(vm, kind, Modifier.padding(start = StageFrame.Main, end = StageFrame.End, top = 106.mpx))
        }

        val body = Modifier.padding(start = StageFrame.Main - StageFrame.RowInset, end = StageFrame.End - StageFrame.RowInset, top = 150.mpx, bottom = StageFrame.BodyBottom).fillMaxSize()
        // The titles of the group before go softly, and those of the open one come, also when they come later than the page.
        ChangingList(shownKey to (titles.itemCount == 0 || sealed), Modifier.fillMaxSize()) {
        // A locked group shows its button at once, also while the titles of the group before are still loaded.
        if (titles.itemCount == 0 || sealed) {
            DisposableEffect(Unit) { onDispose { pinFocused = false } }
            VodEmpty(kind, titles, selectedKey, query, sealed, pinFocus, { column.focus() }, body.padding(start = StageFrame.RowInset, top = 40.mpx).onFocusChanged { pinFocused = it.hasFocus }) {
                openItem?.let { listPin.askedFromList(); lockVm.open(kind.type, it.key) }
            }
        } else {
            val posters = posterGrid((maxWidth - StageFrame.Main - StageFrame.End) / 1.mpx)
            val columns = if (asList) 1 else posters.columns
            focus.columns = columns
            // A title further down is scrolled to, and that takes the whole height.
            val inTurns = remember(grid) { !restoreFocus && reveal == null && (vm.places[shownKey]?.index ?: 0) < columns }
            // The title can have moved down since. A grid that is whole leaves the groups their own turns.
            val turns = LocalPageTurns.current
            focus.complete = { if (inTurns) turns?.finish() }
            // Another view puts the same title somewhere else.
            LaunchedEffect(asList) { withFrameNanos { }; vm.places[shownKey]?.let { focus.show(it.index.coerceIn(0, titles.itemCount - 1)) } }
            VodTitles(
                vm = vm,
                kind = kind,
                titles = titles,
                focus = focus,
                grid = grid,
                posters = posters,
                columns = columns,
                asList = asList,
                inFavourites = shownKey == LiveKey.Favorites,
                inTurns = inTurns,
                onFocused = { title, index -> vm.onTitleFocused(title); vm.places[shownKey] = VodPlace(vm.idOf(title), index) },
                onLeave = { if (it == GridMove.Up) runCatching { listTool.requestFocus() } else column.focus(); true },
                onOpen = { title, poster -> onOpen?.invoke(title, poster) ?: run { window = VodWindow.Details(title, poster) } },
                onMenu = { window = VodWindow.Menu(it) },
                onDetails = { title, poster -> window = VodWindow.Details(title, poster) },
                // The room for the poster in focus comes out of that around the grid, so everything stays where it was.
                modifier = Modifier
                    .padding(start = StageFrame.Main - StageFrame.RowInset, end = StageFrame.End - StageFrame.RowInset, top = 150.mpx + StageFrame.RowInset - StageFrame.PosterInset, bottom = StageFrame.BodyBottom + StageFrame.RowInset - StageFrame.PosterInset)
                    .fillMaxSize()
                    .listChange(asList to shownSort)
                    .onFocusChanged { focus.hasFocus = it.hasFocus }
                    .chNavPaging(
                        enabled = chNavEnabled,
                        upSkip = chNavUpSkip,
                        downSkip = chNavDownSkip,
                        isFocused = { focus.hasFocus },
                        // The end of a list of everything is no place to go to, and it is far away.
                        longPressEnabled = { selectedKey != LiveKey.All },
                        lastIndex = { titles.itemCount - 1 },
                        currentTargetIndex = { focus.target ?: focus.index },
                        onJumpToIndex = focus::moveTo,
                    ),
            )
        }
        }

        VodHintLine(
            column,
            // Nothing beside the open group to go to: enterGroup leaves the focus in the column then.
            nothingIn = selectedKey.takeIf {
                it == shownKey && !sealed && query.isBlank() && titles.itemCount == 0 && titles.loadState.refresh !is LoadState.Loading
            },
            listOf(
                stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
                stringResource(R.string.content_key_hold_ok) to stringResource(R.string.content_key_options),
                HorizontalDirection.START.arrow(direction) to stringResource(R.string.content_live_groups),
            ),
            Modifier.padding(start = StageFrame.Main),
        )
    }

    if (window == VodWindow.ListMenu) {
        VodListMenu(
            title = stringResource(if (kind.series) R.string.content_sort_series_title else R.string.content_sort_movies_title),
            sort = sort, view = view, fixedOrder = selectedKey.hasFixedOrder,
            x = (StageFrame.Nav + StageFrame.Main) / 1.mpx,
            onSort = vm::setSort,
            onView = { if (it != view) vm.toggleViewMode() },
            onDismiss = { window = null },
        )
    }
    window?.let { open ->
        VodTitleWindows(
            vm, kind, open,
            openGroup = selectedKey,
            openGroupName = openItem?.title,
            categoryName = { id -> groups.firstOrNull { it.key == LiveKey.Folder(id) }?.title?.let { ProviderTags.parse(it).name } },
            toast = toast,
            onWindow = { window = it },
        )
    }

    moveState?.let { move ->
        // A step changes only the order, so the names are worked out once and not for the whole list each time.
        val names = remember(shownTitles) { IdentityHashMap<T, String>() }
        MoveOrderOverlay(
            title = stringResource(if (kind.series) R.string.content_reorder_series else R.string.content_reorder_movie),
            itemNames = remember(move.items, shownTitles) { move.items.map { names.getOrPut(it) { shownTitles.of(vm.card(it).name) } } },
            activeIndex = move.activeIndex,
            onMove = vm::move,
            onCommit = vm::commitMove,
            onCancel = vm::cancelMove,
        )
    }
    groupMove?.let { move ->
        MoveOrderOverlay(
            title = stringResource(R.string.content_move),
            itemNames = move.items,
            activeIndex = move.activeIndex,
            onMove = vm::moveCategory,
            onCommit = vm::commitCategoryMove,
            onCancel = vm::cancelCategoryMove,
        )
    }

    val targets by vm.moveTargets.collectAsStateWithLifecycle()
    // Gone in the same frame the move list opens, so two windows never hold the focus at once.
    LaunchedEffect(groupMove != null) { if (groupMove != null) groupMenu = null }
    groupMenu?.takeIf { groupMove == null }?.let { item ->
        RailCategoryMenu(
            item, item.displayLabel(allLabel), vm::categoryRestorePlan,
            onHide = vm::hideCategory, onMove = vm::enterCategoryMoveMode, onRestore = vm::restoreCategory,
            onToggleLock = { lockVm.toggleLock(kind.type, it) },
            onSealedAction = { key, action -> lockVm.open(kind.type, key, action) },
            linkTargets = targets, onNewCategory = vm::createCustomCategory, onLinkFolder = vm::linkFolder,
            onToggleFavourite = vm::toggleFavouriteGroup, toast = toast,
            onClose = { groupMenu = null },
        )
    }
    CategoryLockPrompts(
        kind.type,
        onAction = { key, action -> action.run(key, vm::hideCategory, vm::enterCategoryMoveMode, vm::restoreCategory) },
    ) { key, opened ->
        val wasEntering = enterAfterPin == key
        enterAfterPin = null
        if (listPin.takeClose(opened)) return@CategoryLockPrompts
        column.release()
        // The PIN was asked for on the way in: on to the titles once they are loaded.
        if (opened && wasEntering) listPin.openedFromCategories()
    }

    InAppToast(toast)
}

/** The tools of the header: the order and view of the list, and the search in it. */
@Composable
private fun RowScope.VodTools(
    searching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    searchOpen: Boolean,
    onSearch: () -> Unit,
    searchTool: FocusRequester,
    searchField: FocusRequester,
    listTool: FocusRequester,
    onTyping: (Boolean) -> Unit,
    typing: () -> Boolean,
    onSearchFocus: (Boolean) -> Unit,
    onLeft: () -> Unit,
    modifier: Modifier,
    list: @Composable (Modifier) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    // The field needs more room than its button did, so the name of the group gives way then.
    Row(modifier.weight(if (searching) 3f else 1f, fill = false).listChange(searching), horizontalArrangement = Arrangement.spacedBy(8.mpx), verticalAlignment = Alignment.CenterVertically) {
        list(Modifier.leaveRoom((SEARCH_ICON_WIDTH + 8).mpx).focusRequester(listTool).onDpadLeft({ true }, onLeft))
        if (searching) {
            StageSearchField(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = placeholder,
                // Typing starts at once when the user opened it, not when a search was still there.
                autoEdit = searchOpen && query.isEmpty(),
                onEditingChange = onTyping,
                modifier = Modifier.weight(1f, fill = false).widthIn(max = 456.mpx).onFocusChanged { onSearchFocus(it.hasFocus) },
                fieldModifier = Modifier.focusRequester(searchField).onDpadLeft({ !typing() }) { runCatching { listTool.requestFocus() } },
                // Nothing lies past it but the clock.
                onEnd = {},
            )
        } else {
            VodSearchTool(
                onClick = onSearch,
                modifier = Modifier.focusRequester(searchTool).onPreviewKeyEvent {
                    it.type == KeyEventType.KeyDown && it.key.horizontalDirection(direction) == HorizontalDirection.END
                },
            )
        }
    }
}

/** What [StageTool] is wide with an icon alone, and what a label adds next to its own width, in design pixels. */
private const val SEARCH_ICON_WIDTH = 56
private const val SEARCH_LABEL_GAP = 9

/** The search, with its word where that fits whole, else the icon alone. Half a word says less than the icon. */
@Composable
private fun VodSearchTool(onClick: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.common_search)
    val style = stageText(24, 500)
    val measurer = rememberKeptMeasurer()
    val density = LocalDensity.current
    val needed = remember(label, style, density, measurer) {
        // One pixel more for the rounding of the parts.
        measurer.measure(label, style, softWrap = false, maxLines = 1).size.width + with(density) { (SEARCH_ICON_WIDTH + SEARCH_LABEL_GAP).mpx.roundToPx() } + 1
    }
    // Kept from the layout and not asked with BoxWithConstraints: that draws its content a moment later, and closing
    // the search gives the focus to this tool in the very frame it comes back.
    var room by remember { mutableIntStateOf(0) }
    StageTool(
        text = label.takeIf { room >= needed },
        icon = OwnTVIcon.SEARCH,
        onClick = onClick,
        modifier = Modifier
            .layout { measurable, constraints ->
                room = constraints.maxWidth
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
            }
            .then(modifier)
            .semantics { contentDescription = label },
    )
}

/** How long a title has the focus before the pictures of its page are fetched. */
private const val REST_MS = 700L

/** How long the line waits for the plot of a title that comes without one: it is looked up once the focus rests. */
private const val LINE_WAIT_MS = 1_400L
private const val LINE_IN_MS = 220
private const val LINE_OUT_MS = 90

/**
 * The one line about the title in focus. Apart from the screen, because it changes with every step. It comes up once,
 * when it is complete: what is looked up later does not change it under the eyes of the user, unless it had no plot.
 */
@Composable
private fun <T : Any> VodSelectedLine(vm: VodBrowseModel<T>, kind: VodKind<T>, modifier: Modifier) {
    val selected by vm.selectedTitle.collectAsStateWithLifecycle()
    val meta = vm.selectedMeta.collectAsStateWithLifecycle()
    val mode by vm.metadataMode.collectAsStateWithLifecycle()
    val title = selected ?: return
    val latest by rememberUpdatedState(title)
    var shown by remember { mutableStateOf<VodTitleInfo?>(null) }
    val visible = remember { mutableFloatStateOf(0f) }
    val inMs = pageMotionMs(LINE_IN_MS)
    val outMs = pageMotionMs(LINE_OUT_MS)
    val id = vm.idOf(title)
    LaunchedEffect(vm, id, mode.tmdbWins) {
        // Reads the stored genres and cast of TMDB, so only when the line is about to change.
        fun known() = meta.value?.takeIf { it.titleId == id }
        fun info() = kind.info(latest, known()?.cache, mode.tmdbWins)
        suspend fun fade(to: Float, ms: Int) {
            val from = visible.floatValue
            if (from != to) glide(ms) { visible.floatValue = lerp(from, to, it) }
        }
        suspend fun change() {
            fade(0f, if (HeldKeys.isHeld) 0 else outMs)
            shown = info()
            fade(1f, if (HeldKeys.isHeld) 0 else inMs)
        }
        if (known() == null && info().plot.isNullOrBlank()) {
            fade(0f, if (HeldKeys.isHeld) 0 else outMs)
            withTimeoutOrNull(LINE_WAIT_MS) { snapshotFlow { known() }.first { it != null } }
        }
        change()
        if (!shown?.plot.isNullOrBlank()) return@LaunchedEffect
        snapshotFlow { known() }.first { it != null && !info().plot.isNullOrBlank() }
        change()
    }
    val context = LocalContext.current
    // Who looks at a title for a moment may open its page: what is large there is then no longer far away.
    LaunchedEffect(shown?.logoUrl, shown?.backdropUrl) {
        delay(REST_MS)
        fetchAhead(context, shown?.logoUrl)
        fetchAhead(context, shown?.backdropUrl)
    }
    shown?.let { VodTitleLine(it, modifier.graphicsLayer { alpha = visible.floatValue; compositingStrategy = CompositingStrategy.ModulateAlpha }) }
}

/** The keys of whatever has the focus. Apart from the screen, because those of the column change with every row. */
@Composable
private fun BoxScope.VodHintLine(column: GroupColumnState, nothingIn: LiveKey?, titleHints: List<Pair<String, String>>, modifier: Modifier) {
    if (!column.hasFocus) return StageHintLine(titleHints, modifier)
    val hints = groupColumnHints(column)
    val onEmpty = nothingIn != null && (column.row as? GroupColumnRow.Group)?.group?.item?.key == nothingIn
    val ok = stringResource(R.string.common_ok)
    StageHintLine(if (onEmpty) hints.filterNot { it.first == ok } else hints, modifier)
}

/** What stands where the titles would be. Nothing while they are loading. */
@Composable
private fun <T : Any> VodEmpty(
    kind: VodKind<T>,
    titles: LazyPagingItems<T>,
    key: LiveKey,
    query: String,
    sealed: Boolean,
    pinFocus: FocusRequester,
    onLeft: () -> Unit,
    modifier: Modifier,
    onEnterPin: () -> Unit,
) {
    Box(modifier) {
        if (sealed) {
            CategoryEmptyState(stringResource(R.string.content_category_locked_placeholder), true, onEnterPin, pinFocus, onNavigateLeft = onLeft)
            return@Box
        }
        if (titles.loadState.refresh is LoadState.Loading) {
            RowsAreComing()
            return@Box
        }
        val text = when {
            query.isNotBlank() -> stringResource(if (kind.series) R.string.content_no_series_found else R.string.content_no_movies_found, query.trim())
            key == LiveKey.Favorites -> stringResource(if (kind.series) R.string.vod_no_favourite_series else R.string.vod_no_favourite_movies)
            else -> stringResource(if (kind.series) R.string.content_no_series_here else R.string.content_no_movies_here)
        }
        Column {
            Text(text, style = stageText(30, 600), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (key == LiveKey.Favorites && query.isBlank()) {
                Text(
                    stringResource(if (kind.series) R.string.vod_add_favourite_series else R.string.vod_add_favourite_movie),
                    style = stageText(26, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx),
                )
            }
        }
    }
}

/** The titles, as posters or as rows. */
@Composable
private fun <T : Any> VodTitles(
    vm: VodBrowseModel<T>,
    kind: VodKind<T>,
    titles: LazyPagingItems<T>,
    focus: VodListFocus,
    grid: LazyGridState,
    posters: PosterGrid,
    columns: Int,
    asList: Boolean,
    inFavourites: Boolean,
    /** The rows after the first one may come a few frames later. */
    inTurns: Boolean,
    onFocused: (T, Int) -> Unit,
    onLeave: (GridMove) -> Boolean,
    /** With the poster that was pressed. Null in the list view, where it is too small to fly. */
    onOpen: (T, PosterSpot?) -> Unit,
    onMenu: (T) -> Unit,
    onDetails: (T, PosterSpot?) -> Unit,
    modifier: Modifier,
) {
    val favourites = vm.favoriteIds.collectAsStateWithLifecycle()
    val progress = vm.titleProgress.collectAsStateWithLifecycle()
    val cachedPosters = vm.cachedPosters.collectAsStateWithLifecycle()
    val marks = vm.playlistMarks.collectAsStateWithLifecycle()
    val newEpisodes = vm.newEpisodes.collectAsStateWithLifecycle()
    val shownTitles = rememberShownTitles()
    val trail = if (asList) rememberFocusTrail(FocusTrail.SHORT) { grid.isScrollInProgress } else null
    val gap = if (asList) 6.mpx else POSTER_GAP.mpx
    // A poster has two lines of text under it.
    val row = if (asList) VodRowHeight else (posters.height + 10f).mpx + with(LocalDensity.current) { 62.mpxSp.toDp() }
    ScrolledByFocus {
        CompositionLocalProvider(LocalFocusTrail provides trail) {
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(columns),
            horizontalArrangement = Arrangement.spacedBy(POSTER_GAP.mpx),
            verticalArrangement = Arrangement.spacedBy(gap),
            // The focus fill of the outer posters is drawn in it. A row brings its own.
            contentPadding = PaddingValues(horizontal = if (asList) 0.mpx else StageFrame.RowInset, vertical = StageFrame.PosterInset),
            modifier = (if (trail != null) modifier.focusTrail(trail) else modifier)
                .inTurns(grid, first = row + StageFrame.PosterInset * 2, step = row + gap, enabled = inTurns),
        ) {
            items(titles.itemCount, key = titles.itemKey { vm.idOf(it) }, contentType = titles.itemContentType { "title" }) { index ->
                val title = titles[index]
                if (title == null) {
                    // It keeps its room, so the list does not jump when it comes in.
                    Box(Modifier.height(if (asList) VodRowHeight else (posters.height + 72f).mpx))
                    return@items
                }
                val card = vm.card(title)
                val id = card.id
                val name = remember(card.name, shownTitles) { shownTitles.of(card.name) }
                val poster by remember(id, card.posterUrl) {
                    derivedStateOf { cachedPosters.value[id] ?: card.posterUrl?.takeIf { it.isNotBlank() } }
                }
                val favourite by remember(id) { derivedStateOf { id in favourites.value } }
                val seen by remember(id) { derivedStateOf { progress.value[id] } }
                val newCount by remember(id) { derivedStateOf { newEpisodes.value[id] } }
                val label = newEpisodesLabel(newCount)
                val mark by remember(card.sourceId) { derivedStateOf { marks.value[card.sourceId] } }
                val spot = if (asList) null else remember(id) { PosterSpot() }
                val cardModifier = if (spot != null) Modifier.posterCard(spot) else Modifier
                val posterTitle = remember(title) { kind.poster(title) }
                val item = Modifier
                    .gridItem(
                        focus, index, titles.itemCount,
                        onFocused = { onFocused(title, index) },
                        onLeave = onLeave,
                        onMenu = { onMenu(title) },
                        onInfo = { onDetails(title, spot) },
                    )
                if (asList) {
                    VodListRow(
                        card = card, name = name, posterUrl = poster, posterTitle = posterTitle, onPosterFailed = { vm.onPosterFailed(title) }, placeholder = kind.icon, progress = seen, mark = mark,
                        heart = favourite.takeIf { favourite || inFavourites },
                        onClick = { onOpen(title, null) }, onLongClick = { onMenu(title) }, modifier = item, label = label,
                    )
                } else {
                    StagePoster(
                        title = name,
                        rating = card.rating?.takeIf { it > 0 }?.let(::vodRating),
                        width = posters.width.mpx, height = posters.height.mpx,
                        progress = seen?.fraction, watched = seen?.finished == true, favorite = favourite, label = label,
                        artworkUsesFocusPalette = false,
                        onClick = { onOpen(title, spot) }, onLongClick = { onMenu(title) }, modifier = item.then(cardModifier),
                    ) {
                        VodPosterArt(poster, kind.icon, title = name, spot = spot, lookup = posterTitle) { vm.onPosterFailed(title) }
                        if (inFavourites && !favourite) RemovedHeart()
                    }
                }
            }
        }
        }
    }
}
