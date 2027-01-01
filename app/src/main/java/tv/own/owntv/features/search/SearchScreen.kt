package tv.own.owntv.features.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.content.SearchIntent
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchResults
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.edgeScrollSpec
import tv.own.owntv.features.live.minutesLeft
import tv.own.owntv.features.live.progressOf
import tv.own.owntv.features.live.rememberMinuteClock
import tv.own.owntv.features.movies.movieTitleInfo
import tv.own.owntv.features.series.seriesTitleInfo
import tv.own.owntv.features.settings.dotSeparator
import tv.own.owntv.player.LivePreviewEngine
import tv.own.owntv.player.shownChannelName
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.InAppToast
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.rememberFavouriteToast
import tv.own.owntv.ui.components.rememberInAppToast
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.listChange
import tv.own.owntv.ui.stage.ChangingList
import tv.own.owntv.ui.stage.InTurn
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageTab
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.headLineEnd
import tv.own.owntv.ui.stage.rememberIsFirstVisit
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchBody(typed: Boolean, intent: SearchIntent?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides edgeScrollSpec) {
        ChangingList(typed to intent, Modifier.fillMaxSize(), content)
    }
}

/**
 * Search over everything in the playlists: the field on the header line, a button per kind, and the results
 * under each other by kind. Channels and programmes are rows, films and series are posters side by side.
 * Beside them is more about the one in focus: the live preview for a channel, the story for a title. Search
 * only shows: OK goes to the item, where playing, downloading and every option already live. A channel can
 * be made a favourite from here. Back clears the search first, then leaves.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    /** OK on a result goes to it: the channel in Live TV, the movie in Movies, the series on its page. */
    onGoToChannel: (ChannelEntity) -> Unit,
    onGoToMovie: (MovieEntity) -> Unit,
    onOpenSeries: (SeriesEntity) -> Unit,
    onChildFocused: () -> Unit,
    /** The channel details are Live TV's own: its preview engine, guide data, favourites and Preview setting. */
    liveVm: LiveViewModel,
    /** False while the fullscreen or mini player owns the picture. */
    previewEnabled: Boolean,
    modifier: Modifier = Modifier,
    vm: SearchViewModel = koinViewModel(),
    returnToHomeOnBack: Boolean = false,
    onReturnToHome: () -> Unit = {},
    /**
     * Take focus on opening: the field, or the result a "Go to" left from. False when picked on the menu,
     * which keeps focus like every other section; Right then enters through [onEntryHook].
     */
    focusOnOpen: Boolean = true,
    /** Hands the shell Search's way in from the menu: the field. Null on leaving. */
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
) {
    val query by vm.query.collectAsStateWithLifecycle()
    val searchScope by vm.scope.collectAsStateWithLifecycle()
    val lastFound by vm.found.collectAsStateWithLifecycle()
    val intent by vm.intent.collectAsStateWithLifecycle()
    val recent by vm.recentSearches.collectAsStateWithLifecycle()
    val kinds by vm.kinds.collectAsStateWithLifecycle()
    val marks by vm.playlistMarks.collectAsStateWithLifecycle()
    val categoryNames by vm.categoryNames.collectAsStateWithLifecycle()
    val focusedMeta by vm.focusedMeta.collectAsStateWithLifecycle()
    val metadataMode by vm.metadataMode.collectAsStateWithLifecycle()
    val nowProgrammes by liveVm.nowProgrammes.collectAsStateWithLifecycle()
    val nowNext by liveVm.nowNext.collectAsStateWithLifecycle()
    val favorites by liveVm.favoriteIds.collectAsStateWithLifecycle()
    val livePreviewSetting by liveVm.livePreviewEnabled.collectAsStateWithLifecycle()
    val showChannelNumbers by liveVm.showChannelNumbers.collectAsStateWithLifecycle()
    val singleSessionBlocked by liveVm.previewBlockedSingleSession.collectAsStateWithLifecycle()
    val firstVisit = rememberIsFirstVisit(SearchTurnKey)

    val fieldFocus = remember { FocusRequester() }
    val filterFocus = remember { SearchKind.entries.associateWith { FocusRequester() } }
    val jumpFocus = remember { FocusRequester() }
    val itemFocus = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(key: String) = itemFocus.getOrPut(key) { FocusRequester() }
    // Where each line of posters is scrolled to, kept while that line itself is scrolled off the page. Only of the
    // search on the page: the films of another one start at the first.
    val posterStates = remember(lastFound?.request) { HashMap<String, LazyListState>() }
    val toast = rememberInAppToast()
    val sayFavorite = rememberFavouriteToast(toast)
    val nowMs = rememberMinuteClock()

    val request = SearchRequest.of(query, intent)
    val searching = request.isTyped
    val showingResults = !request.isNothing
    // While typing the rows of the text before stay; a page that opens has only those of its own search.
    var typedHere by remember { mutableStateOf(false) }
    val found = remember(lastFound, searchScope, request, typedHere) {
        lastFound?.takeIf { it.isFor(request, searchScope) && (typedHere || it.request == request) }
    }
    val results = found?.results ?: SearchResults()
    val shown = if (searching) results.only(kinds) else results
    // Before the first rows are complete, nothing found says nothing yet. While typing, what is said about the
    // text before stays, like its rows.
    val foundAll = found?.isPending == false
    // One kind on: all of it. Otherwise the kinds stand under each other, each with its heading.
    val singleKind = searching && kinds.size == 1
    // Down from the field and Up out of the results land on the first button that is on, else the first.
    val filterEntry = filterFocus.getValue(SearchKindOrder.firstOrNull { it in kinds } ?: SearchKindOrder.first())
    var filterFocused by remember { mutableStateOf<SearchKind?>(null) }
    var onHeart by remember { mutableStateOf(false) }

    // In the menu Back is the menu's own.
    var pageFocused by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier.fillMaxSize().onFocusChanged { pageFocused = it.hasFocus; if (it.hasFocus) onChildFocused() }) {
        val fit = SearchFit.of(maxWidth / 1.mpx)
        val entries = remember(shown, singleKind, searching, fit.columns) {
            searchEntries(shown, grouped = !singleKind, capChannels = searching && !singleKind, columns = fit.columns)
        }

        // The item in focus is the one shown in the details; nothing focused yet = the first result.
        var focusedKey by remember { mutableStateOf<String?>(null) }
        // Read only by what follows the focus, so a step does not draw the whole page again.
        val active = { focusedKey?.let { key -> entries.placeOf(key)?.let { (line, at) -> entries[line].items[at] } } ?: entries.firstNotNullOfOrNull { it.items.firstOrNull() } }
        // The preview plays only while the user is on a channel, never just because a channel is the first
        // result under the field.
        var listHasFocus by remember { mutableStateOf(false) }
        val activeChannel = { active()?.channel()?.takeIf { showingResults && listHasFocus } }
        val previewOn = previewEnabled && livePreviewSetting && fit.showsDetails

        SearchFollowsFocus(vm, liveVm, showingResults, previewOn, active, activeChannel)
        val channelRows = remember(shown) { shown.channels.map { it.channel } }
        LaunchedEffect(channelRows) { liveVm.keepNowPlaying(channelRows) }

        // A list picked on the first page takes that page's place: land on its first result once it is there.
        var landOnFirst by remember { mutableStateOf(false) }

        // Back clears an active search or list (returning to the first page) before leaving the screen.
        BackHandler(enabled = pageFocused && (returnToHomeOnBack || query.isNotBlank() || intent != null)) {
            if (!returnToHomeOnBack) runCatching { fieldFocus.requestFocus() }
            landOnFirst = false
            vm.setQuery("")
            vm.setIntent(null)
            vm.clearKinds()
            if (returnToHomeOnBack) onReturnToHome()
        }

        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        DisposableEffect(onEntryHook) {
            onEntryHook?.invoke { runCatching { fieldFocus.requestFocus() }.getOrDefault(false) }
            onDispose { onEntryHook?.invoke(null) }
        }
        // Back from a "Go to" lands on the result it left from; otherwise the field.
        val latest = rememberUpdatedState(entries)
        val latestPosters = rememberUpdatedState(posterStates)
        LaunchedEffect(Unit) {
            if (!focusOnOpen) return@LaunchedEffect
            val back = vm.lastFocusKey
            if (back != null && showingResults) {
                repeat(30) {
                    latest.value.placeOf(back)?.let { (line, at) ->
                        runCatching { listState.scrollToItem(line) }
                        withFrameNanos { }
                        latest.value.getOrNull(line)?.let { latestPosters.value[it.key] }?.let { state -> runCatching { state.scrollToItem(at) }; withFrameNanos { } }
                        if (runCatching { requesterFor(back).requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                    }
                    delay(100)
                }
            }
            runCatching { fieldFocus.requestFocus() }
        }
        LaunchedEffect(landOnFirst, entries.isNotEmpty()) {
            if (landOnFirst) entries.firstNotNullOfOrNull { it.items.firstOrNull() }?.let { first ->
                landOnFirst = false
                withFrameNanos { }
                runCatching { requesterFor(first.key).requestFocus() }
            }
        }
        // Rows that change while one of them has the focus can take it away: an update puts a film on another
        // line, or removes it. The focus goes back to the same item, or to the field when that is gone. Not when the
        // user pressed a key in the list meanwhile: then it is where they went. [putBack] is the item until that is
        // done, also when the rows change once more before it is. Not drawn, so no state.
        val putBack = remember { arrayOfNulls<String>(1) }
        val focusedBefore = remember(entries) {
            Snapshot.withoutReadObservation { putBack[0] ?: focusedKey.takeIf { listHasFocus } }.also { putBack[0] = it }
        }
        LaunchedEffect(entries) {
            run<Unit> {
                if (focusedBefore == null || !showingResults) return@run
                withFrameNanos { }
                if (putBack[0] == null) return@run
                val place = entries.placeOf(focusedBefore)
                if (entries.isNotEmpty() && listHasFocus && (place == null || focusedKey == focusedBefore)) return@run
                place?.let { (line, _) ->
                    if (runCatching { requesterFor(focusedBefore).requestFocus() }.getOrDefault(false)) return@run
                    runCatching { listState.scrollToItem(line) }
                    withFrameNanos { }
                    if (putBack[0] == null) return@run
                    if (runCatching { requesterFor(focusedBefore).requestFocus() }.getOrDefault(false)) return@run
                }
                runCatching { fieldFocus.requestFocus() }
            }
            putBack[0] = null
        }
        // Other results start at the top, not where the last ones were scrolled to.
        var opened by remember { mutableStateOf(false) }
        LaunchedEffect(query.trim(), kinds, intent) {
            if (opened) runCatching { listState.scrollToItem(0) }
            opened = true
        }

        val goTo: (SearchItem) -> Unit = { item ->
            vm.lastFocusKey = item.key
            vm.rememberCurrentQuery()
            when (item) {
                is SearchItem.Channel -> onGoToChannel(item.row.channel)
                is SearchItem.Programme -> onGoToChannel(item.found.channel)
                is SearchItem.Movie -> onGoToMovie(item.movie)
                is SearchItem.Series -> onOpenSeries(item.series)
            }
        }

        // The header line: the field, then what is shown and how much of it.
        Row(
            Modifier.padding(start = StageFrame.Start, top = StageFrame.HeadTop, end = headLineEnd()).fillMaxWidth().height(StageFrame.HeadHeight),
            horizontalArrangement = Arrangement.spacedBy(24.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchFieldRow(
                query = query,
                onQueryChange = { landOnFirst = false; typedHere = true; vm.setQuery(it) },
                fieldFocus = fieldFocus,
                focusDown = if (searching) filterEntry else if (!showingResults) jumpFocus else FocusRequester.Default,
                modifier = Modifier.weight(1f, fill = false).widthIn(max = 812.mpx).fillMaxWidth(),
            )
            val total = shown.channels.size + shown.movies.size + shown.series.size + shown.programmes.size
            if (showingResults && (total > 0 || foundAll)) {
                val count = pluralStringResource(R.plurals.search_result_count, total, total)
                Text(
                    if (searching) count else intent?.displayLabel().orEmpty() + dotSeparator() + count,
                    style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // The rows' fill starts a little outside the text and the field they line up with.
        val listStart = StageFrame.Start - StageFrame.RowInset
        if (searching) {
            // OK switches a kind on or off; several can be on, none on shows everything.
            Row(Modifier.padding(start = listStart, top = 122.mpx), horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
                SearchKindOrder.forEach { k ->
                    StageTab(
                        label = k.label(),
                        count = found?.count(k)?.let(::formatCount).orEmpty(),
                        selected = k in kinds,
                        onClick = { vm.toggleKind(k) },
                        modifier = Modifier
                            .focusRequester(filterFocus.getValue(k))
                            .onFocusChanged { if (it.isFocused) filterFocused = k else if (filterFocused == k) filterFocused = null },
                    )
                }
            }
        }

        val listTop = if (searching) 194.mpx else StageFrame.BodyTop
        SearchBody(searching, request.intent) {
            // The first rows can arrive after the launcher has gone. Later keystrokes keep the same list.
            val ready = !shown.isEmpty || foundAll
            var arrived by remember { mutableStateOf(ready) }
            if (!arrived && ready) LaunchedEffect(Unit) { arrived = true }
            val rows = Modifier.listChange((arrived || ready) to kinds)
            if (!showingResults) {
                SearchLauncher(
                    firstFocus = jumpFocus,
                    recent = recent,
                    // What was pressed disappears with this page, so the focus moves to the field first.
                    onIntent = { runCatching { fieldFocus.requestFocus() }; landOnFirst = true; vm.setIntent(it) },
                    onRecent = { runCatching { fieldFocus.requestFocus() }; vm.setQuery(it) },
                    onClearRecent = { runCatching { jumpFocus.requestFocus() }; vm.clearRecentSearches() },
                    modifier = Modifier.padding(start = listStart, top = listTop, bottom = StageFrame.BodyBottom).width(fit.listWidth.mpx),
                    // Only on the first open: after a search is cleared or on a warm revisit all of it is there at once.
                    inTurns = remember { firstVisit && Snapshot.withoutReadObservation { !opened } },
                )
            } else if (shown.isEmpty) {
                if (foundAll) NothingFound(
                    title = if (searching) stringResource(R.string.search_nothing_found, query.trim())
                    else stringResource(R.string.search_nothing_in_list, intent?.displayLabel().orEmpty()),
                    modifier = rows.padding(start = StageFrame.Start, top = listTop + 40.mpx).width((fit.listWidth - 60f).mpx),
                )
            } else {
                val formatTime = rememberSystemTimeFormatter()
                val sep = dotSeparator()
                LazyColumn(
                    state = listState,
                    modifier = rows
                        .padding(start = listStart, top = listTop, bottom = StageFrame.BodyBottom)
                        .width(fit.listWidth.mpx)
                        .fillMaxHeight()
                        .onFocusChanged { listHasFocus = it.hasFocus }
                        .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) putBack[0] = null; false }
                        // Up out of the results lands on the first button that is on, not the one nearest the row.
                        .focusProperties {
                            onExit = {
                                if (searching && requestedFocusDirection == FocusDirection.Up) {
                                    cancelFocusChange()
                                    runCatching { filterEntry.requestFocus() }
                                }
                            }
                        }
                        .focusGroup(),
                    contentPadding = PaddingValues(bottom = 12.mpx),
                    verticalArrangement = Arrangement.spacedBy(6.mpx),
                ) {
                    itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                        when (e) {
                            is SearchEntry.Heading -> SearchHeading(e.kind.label(), e.count, Modifier.padding(top = if (i == 0) 0.mpx else 22.mpx, bottom = 4.mpx))
                            is SearchEntry.AllChannels -> StageTool(
                                text = pluralStringResource(R.plurals.search_all_channels, e.count, e.count),
                                icon = OwnTVIcon.LIST,
                                // The first channel keeps its row when only the channels are left, so the focus
                                // goes there first rather than up onto the buttons.
                                onClick = {
                                    scope.launch {
                                        shown.channels.firstOrNull()?.let { first ->
                                            val key = SearchItem.Channel(first).key
                                            runCatching { listState.scrollToItem(entries.placeOf(key)?.first ?: 0) }
                                            withFrameNanos { }
                                            runCatching { requesterFor(key).requestFocus() }
                                        }
                                        vm.showOnly(SearchKind.LIVE)
                                    }
                                },
                            )
                            is SearchEntry.Posters -> {
                                val state = posterStates.getOrPut(e.key) { LazyListState() }
                                key(state) {
                                    SearchPosters(
                                        entry = e,
                                        state = state,
                                        requesterFor = ::requesterFor,
                                        onFocus = { focusedKey = it.key; onHeart = false },
                                        onClick = goTo,
                                    )
                                }
                            }
                            is SearchEntry.Line -> when (val item = e.item) {
                                is SearchItem.Channel -> {
                                    val ch = item.row.channel
                                    val now = nowProgrammes[ch.id]
                                    val favorite = ch.id in favorites
                                    SearchChannelRow(
                                        channel = ch,
                                        line = now?.title ?: item.row.categoryName?.takeIf { it.isNotBlank() }?.let { ProviderTags.parse(it).name },
                                        now = now?.let { OnNow(minutesLeft(it, nowMs), progressOf(it, nowMs)) },
                                        showNumber = showChannelNumbers,
                                        mark = marks[ch.sourceId],
                                        favorite = favorite,
                                        onClick = { goTo(item) },
                                        onToggleFavorite = { liveVm.toggleFavorite(ch); sayFavorite(shownChannelName(ch.name), !favorite) },
                                        row = requesterFor(item.key),
                                        onFocus = { heart -> focusedKey = item.key; onHeart = heart },
                                    )
                                }
                                is SearchItem.Programme -> {
                                    val ch = item.found.channel
                                    val p = item.found.programme
                                    SearchLine(
                                        title = p.title,
                                        line = ProviderTags.parse(ch.name).name + sep +
                                            stringResource(R.string.content_live_time_range_plain, formatTime(p.startMs), formatTime(p.stopMs)),
                                        now = programmeOnNow(p.startMs, p.stopMs, nowMs),
                                        logoUrl = ch.displayLogoUrl,
                                        channelName = ch.name,
                                        mark = marks[ch.sourceId],
                                        onClick = { goTo(item) },
                                        modifier = Modifier
                                            .focusRequester(requesterFor(item.key))
                                            .onFocusChanged { if (it.isFocused) { focusedKey = item.key; onHeart = false } },
                                    )
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }

        if (fit.showsDetails) {
            // Not in turns when the page opens on results or on a warm revisit.
            InTurn(
                Modifier.align(Alignment.TopEnd).padding(top = listTop, end = StageFrame.End, bottom = StageFrame.BodyBottom).width(SearchFit.DETAILS_WIDTH.mpx),
                enabled = firstVisit && !showingResults,
            ) {
                Box {
                    SearchFocusDetails(
                        active = active,
                        activeChannel = activeChannel,
                        showingResults = showingResults,
                        nowNext = { nowNext },
                        nowProgrammes = { nowProgrammes },
                        focusedMeta = { focusedMeta },
                        tmdbWins = metadataMode.tmdbWins,
                        categoryNames = categoryNames,
                        marks = marks,
                        engine = liveVm.previewEngine,
                        previewOn = previewOn,
                        singleSessionBlocked = singleSessionBlocked,
                        nowMs = nowMs,
                    )
                }
            }
        }

        SearchHints(
            active = active, favorites = favorites, kinds = kinds, showingResults = showingResults,
            filterFocused = { filterFocused }, listHasFocus = { listHasFocus }, onHeart = { onHeart },
            modifier = Modifier.padding(start = StageFrame.Start),
        )
        InAppToast(toast)
    }
}

private data object SearchTurnKey

/** The preview and the details of TMDB for the item in focus. Apart from the page, because it changes with every step. */
@Composable
private fun SearchFollowsFocus(
    vm: SearchViewModel,
    liveVm: LiveViewModel,
    showingResults: Boolean,
    previewOn: Boolean,
    active: () -> SearchItem?,
    activeChannel: () -> ChannelEntity?,
) {
    val channel = activeChannel()
    // The same guide lookup as Live TV, and the same 700 ms before playing.
    LaunchedEffect(channel?.id, previewOn) {
        if (channel == null) { liveVm.stopPreview(); return@LaunchedEffect }
        liveVm.onChannelFocused(channel)
        if (!previewOn) return@LaunchedEffect
        delay(700)
        liveVm.playPreview(channel)
    }
    // An update can give the channel in focus another guide. Apart, so the preview does not start again.
    LaunchedEffect(channel?.epgChannelId) { channel?.let(liveVm::onChannelFocused) }
    val item = active()
    LaunchedEffect(item?.key, showingResults) {
        vm.focusVod(
            when {
                !showingResults -> null
                item is SearchItem.Movie -> item.movie
                item is SearchItem.Series -> item.series
                else -> null
            },
        )
    }
}

/** More about the item in focus. Reads that item itself, like [SearchHints]. */
@Composable
private fun SearchFocusDetails(
    active: () -> SearchItem?,
    activeChannel: () -> ChannelEntity?,
    showingResults: Boolean,
    nowNext: () -> EpgNowNext?,
    nowProgrammes: () -> Map<Long, XtEpgEntry>,
    focusedMeta: () -> Pair<String, MetadataCacheEntity?>?,
    tmdbWins: Boolean,
    categoryNames: Map<Long, String>,
    marks: Map<Long, PlaylistMark>,
    engine: LivePreviewEngine,
    previewOn: Boolean,
    singleSessionBlocked: Boolean,
    nowMs: Long,
) {
    val item = active()
    val focused = activeChannel()
    val known = focusedMeta()?.takeIf { it.first == item?.key }?.second
    when {
        !showingResults -> SearchAbout()
        item is SearchItem.Channel || item is SearchItem.Programme -> item.channel()?.let { ch ->
            SearchChannelDetails(
                channel = ch,
                category = (item as? SearchItem.Channel)?.row?.categoryName,
                // The guide of the channel in focus; the first result, before that, has only what is on now.
                nowNext = if (focused?.id == ch.id) nowNext() else nowProgrammes()[ch.id]?.let { EpgNowNext(it, null) },
                engine = engine,
                showVideo = previewOn && focused != null,
                singleSessionBlocked = singleSessionBlocked && focused != null,
                nowMs = nowMs,
            )
        }
        item is SearchItem.Movie -> SearchTitleDetails(
            remember(item.movie, known, tmdbWins) { movieTitleInfo(item.movie, known, tmdbWins) },
            PosterTitle.movie(item.movie),
            category = item.movie.categoryId?.let { categoryNames[it] }, mark = marks[item.movie.sourceId], series = false,
        )
        item is SearchItem.Series -> SearchTitleDetails(
            remember(item.series, known, tmdbWins) { seriesTitleInfo(item.series, known, tmdbWins) },
            PosterTitle.series(item.series),
            category = item.series.categoryId?.let { categoryNames[it] }, mark = marks[item.series.sourceId], series = true,
        )
    }
}

/** The keys that do something now. */
@Composable
private fun BoxScope.SearchHints(
    active: () -> SearchItem?,
    favorites: Set<Long>,
    kinds: Set<SearchKind>,
    showingResults: Boolean,
    filterFocused: () -> SearchKind?,
    listHasFocus: () -> Boolean,
    onHeart: () -> Boolean,
    modifier: Modifier,
) {
    val item = active()
    val ok = stringResource(R.string.common_ok)
    val favoriteAction = (item as? SearchItem.Channel)?.let {
        stringResource(if (it.row.channel.id in favorites) R.string.content_remove_favourite else R.string.content_add_favourite)
    }
    val filter = filterFocused()
    val hints = buildList {
        when {
            filter != null -> add(ok to stringResource(if (filter in kinds) R.string.content_key_unselect else R.string.content_key_select))
            listHasFocus() && onHeart() && favoriteAction != null -> add(ok to favoriteAction)
            listHasFocus() -> {
                add(
                    ok to stringResource(
                        when (item) {
                            is SearchItem.Movie -> R.string.search_go_to_movie
                            is SearchItem.Series -> R.string.search_open_series
                            else -> R.string.search_go_to_channel
                        },
                    ),
                )
                if (favoriteAction != null) add(HorizontalDirection.END.arrow(LocalLayoutDirection.current) to favoriteAction)
            }
            else -> add(ok to stringResource(R.string.content_key_select))
        }
        add(stringResource(R.string.common_back) to stringResource(if (showingResults) R.string.common_clear else R.string.content_key_menu))
    }
    StageHintLine(hints, modifier)
}
