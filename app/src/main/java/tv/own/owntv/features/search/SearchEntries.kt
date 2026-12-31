package tv.own.owntv.features.search

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingCommand
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tv.own.owntv.core.content.ProgrammeSearchResult
import tv.own.owntv.core.content.SearchIntent
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchResults
import tv.own.owntv.core.content.SearchStep
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.dao.ChannelSearchResult
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity

/** One thing found. [key] is unique over all kinds, so the focus can be put back on it. */
internal sealed interface SearchItem {
    val key: String

    data class Channel(val row: ChannelSearchResult) : SearchItem { override val key = "c${row.channel.id}" }
    data class Programme(val found: ProgrammeSearchResult) : SearchItem { override val key = "p${found.programme.id}-${found.channel.id}" }
    data class Movie(val movie: MovieEntity) : SearchItem { override val key = "m${movie.id}" }
    data class Series(val series: SeriesEntity) : SearchItem { override val key = "s${series.id}" }
}

/** The channel an item is about: its own, or the one showing the programme. */
internal fun SearchItem.channel(): ChannelEntity? = when (this) {
    is SearchItem.Channel -> row.channel
    is SearchItem.Programme -> found.channel
    else -> null
}

/** One line of the results, from top to bottom. */
internal sealed interface SearchEntry {
    val key: String
    val items: List<SearchItem> get() = emptyList()

    data class Heading(val kind: SearchKind, val count: Int) : SearchEntry { override val key = "h-${kind.name}" }

    /** A channel or a programme, on a line of its own. */
    data class Line(val item: SearchItem) : SearchEntry {
        override val key = item.key
        override val items = listOf(item)
    }

    /** Films or series side by side: all of a kind on one line that scrolls, or one line of a [grid]. */
    data class Posters(override val items: List<SearchItem>, val grid: Boolean) : SearchEntry { override val key = "row-${items.first().key}" }

    data class AllChannels(val count: Int) : SearchEntry { override val key = "all-channels" }
}

/** The kinds in the order they are shown, in the buttons and in the results. */
internal val SearchKindOrder = listOf(SearchKind.LIVE, SearchKind.MOVIES, SearchKind.SERIES, SearchKind.TV_SHOWS)

/** With several kinds shown: the first four channels, then "All n channels", so the other kinds stay near. */
private const val CHANNELS_AMONG_OTHERS = 4

/**
 * [results] as lines. [grouped] puts each kind under its heading, films and series each on one line that
 * scrolls sideways, and with [capChannels] only the first channels. Not grouped is one kind on its own:
 * everything there is, films and series [columns] to a line.
 */
internal fun searchEntries(results: SearchResults, grouped: Boolean, capChannels: Boolean, columns: Int): List<SearchEntry> = buildList {
    SearchKindOrder.forEach { kind ->
        val items: List<SearchItem> = when (kind) {
            SearchKind.LIVE -> results.channels.map(SearchItem::Channel)
            SearchKind.TV_SHOWS -> results.programmes.map(SearchItem::Programme)
            SearchKind.MOVIES -> results.movies.map(SearchItem::Movie)
            SearchKind.SERIES -> results.series.map(SearchItem::Series)
        }
        if (items.isEmpty()) return@forEach
        if (grouped) add(SearchEntry.Heading(kind, items.size))
        when {
            kind == SearchKind.MOVIES || kind == SearchKind.SERIES ->
                if (grouped) add(SearchEntry.Posters(items, grid = false))
                else items.chunked(columns.coerceAtLeast(1)).forEach { add(SearchEntry.Posters(it, grid = true)) }
            kind == SearchKind.LIVE && capChannels && items.size > CHANNELS_AMONG_OTHERS -> {
                items.take(CHANNELS_AMONG_OTHERS).forEach { add(SearchEntry.Line(it)) }
                add(SearchEntry.AllChannels(items.size))
            }
            else -> items.forEach { add(SearchEntry.Line(it)) }
        }
    }
}

/**
 * Everything that decides which rows a search is allowed to show: the validated profile, its kids
 * flag, the ordered section playlists, and the active visibility customizations (including locks).
 */
internal data class SearchContext(
    val profileId: Long = -1L,
    val isKids: Boolean = false,
    val liveSourceIds: List<Long> = emptyList(),
    val movieSourceIds: List<Long> = emptyList(),
    val seriesSourceIds: List<Long> = emptyList(),
    val liveCust: SectionCustomizations = SectionCustomizations(),
    val movieCust: SectionCustomizations = SectionCustomizations(),
    val seriesCust: SectionCustomizations = SectionCustomizations(),
) {
    val isValid: Boolean get() = profileId >= 0L

    companion object {
        val Invalid = SearchContext()
    }
}

/** Current search visibility context and monotonic generation so stale results are rejected at once. */
internal data class SearchEnvStamp(
    val context: SearchContext = SearchContext.Invalid,
    val generation: Long = 0L,
)

/** A typed search step bound to the context and generation that produced it. */
internal data class ScopedSearchStep(
    val context: SearchContext,
    val generation: Long,
    val step: SearchStep,
) {
    companion object {
        val Empty = ScopedSearchStep(SearchContext.Invalid, 0L, SearchStep("", SearchResults(), programmesPending = false))
    }
}

/** Curated results bound to the context, generation, and intent that produced them. */
internal data class ScopedCurated(
    val context: SearchContext,
    val generation: Long,
    val intent: SearchIntent?,
    val results: SearchResults,
) {
    companion object {
        val Empty = ScopedCurated(SearchContext.Invalid, 0L, null, SearchResults())
    }
}

/**
 * Keeps previously completed programmes visible during a pending refresh of the exact same query,
 * profile, playlists, and visibility generation so returning to a focused programme never drops it.
 */
internal fun mergeRefreshStep(
    previous: ScopedSearchStep,
    incoming: ScopedSearchStep,
): ScopedSearchStep {
    if (!incoming.step.programmesPending || incoming.step.results.programmes.isNotEmpty()) return incoming
    val sameSearch = previous.context.isValid &&
        previous.step.results.programmes.isNotEmpty() &&
        previous.context == incoming.context &&
        previous.generation == incoming.generation &&
        previous.step.query == incoming.step.query
    if (!sameSearch) return incoming
    return incoming.copy(
        step = incoming.step.copy(
            results = incoming.step.results.copy(programmes = previous.step.results.programmes),
        ),
    )
}

/**
 * What the search page shows for [typedQuery] given [scopedStep] and active [kinds].
 * "Nothing found" and any count of 0 only appear once [scopedStep] answers [typedQuery] for the
 * active [currentContext]/[currentGeneration] and nothing is pending.
 */
internal data class SearchDisplay(
    val results: SearchResults,
    val shown: SearchResults,
    val showNothingFound: Boolean,
    val showTotalCount: Boolean,
    val matchesQuery: Boolean,
    val programmesPending: Boolean,
) {
    /** Whether the filter tab for [kind] may show its count right now. */
    fun showTabCount(kind: SearchKind): Boolean {
        if (!matchesQuery) return false
        return results.count(kind) > 0 || !programmesPending
    }
}

internal fun searchDisplay(
    typedQuery: String,
    currentContext: SearchContext,
    currentGeneration: Long,
    scopedStep: ScopedSearchStep,
    kinds: Set<SearchKind>,
): SearchDisplay {
    val trimmed = typedQuery.trim()
    val matchesContext = currentContext.isValid &&
        scopedStep.context == currentContext &&
        scopedStep.generation == currentGeneration
    val matchesQuery = matchesContext && scopedStep.step.query == trimmed
    val results = if (matchesQuery) scopedStep.step.results else SearchResults()
    val shown = results.only(kinds)
    val total = shown.channels.size + shown.movies.size + shown.series.size + shown.programmes.size
    return SearchDisplay(
        results = results,
        shown = shown,
        showNothingFound = matchesQuery && !scopedStep.step.programmesPending && shown.isEmpty,
        showTotalCount = matchesQuery && (total > 0 || !scopedStep.step.programmesPending),
        matchesQuery = matchesQuery,
        programmesPending = !matchesQuery || scopedStep.step.programmesPending,
    )
}

private val EmptySearchDisplay = SearchDisplay(
    results = SearchResults(),
    shown = SearchResults(),
    showNothingFound = false,
    showTotalCount = false,
    matchesQuery = false,
    programmesPending = true,
)

/** Prebuilt search screen model computed off Main so composition never builds entries or index maps. */
internal data class SearchLayout(
    val context: SearchContext = SearchContext.Invalid,
    val generation: Long = 0L,
    val query: String = "",
    val intent: SearchIntent? = null,
    val kinds: Set<SearchKind> = emptySet(),
    val columns: Int = 1,
    val display: SearchDisplay = EmptySearchDisplay,
    val shown: SearchResults = SearchResults(),
    val showTotalCount: Boolean = false,
    val showNothingFound: Boolean = false,
    val entries: List<SearchEntry> = emptyList(),
    val places: Map<String, Pair<Int, Int>> = emptyMap(),
) {
    /** True when this layout answers the active profile/playlist/visibility context, query, and intent. */
    fun matches(
        currentContext: SearchContext,
        currentGeneration: Long,
        trimmedQuery: String,
        currentIntent: SearchIntent?,
    ): Boolean =
        currentContext.isValid &&
            context == currentContext &&
            generation == currentGeneration &&
            query == trimmedQuery &&
            intent == currentIntent

    companion object {
        val Empty = SearchLayout()
    }
}

internal fun buildSearchLayout(
    typedQuery: String,
    intent: SearchIntent?,
    kinds: Set<SearchKind>,
    columns: Int,
    currentContext: SearchContext,
    currentGeneration: Long,
    scopedStep: ScopedSearchStep,
    scopedCurated: ScopedCurated,
): SearchLayout {
    val trimmed = typedQuery.trim()
    val searching = trimmed.length >= 2
    val display = searchDisplay(trimmed, currentContext, currentGeneration, scopedStep, kinds)
    val curatedReady = !searching &&
        intent != null &&
        currentContext.isValid &&
        scopedCurated.context == currentContext &&
        scopedCurated.generation == currentGeneration &&
        scopedCurated.intent == intent
    val shown = when {
        searching -> display.shown
        curatedReady -> scopedCurated.results
        else -> SearchResults()
    }
    val showTotalCount = if (searching) display.showTotalCount else curatedReady
    val showNothingFound = if (searching) display.showNothingFound else curatedReady && shown.isEmpty
    val singleKind = searching && kinds.size == 1
    val safeColumns = columns.coerceAtLeast(1)
    val entries = if (shown.isEmpty) emptyList() else {
        searchEntries(
            results = shown,
            grouped = !singleKind,
            capChannels = searching && !singleKind,
            columns = safeColumns,
        )
    }
    val places = if (entries.isEmpty()) emptyMap() else entries.placeMap()
    return SearchLayout(
        context = currentContext,
        generation = currentGeneration,
        query = trimmed,
        intent = intent,
        kinds = kinds,
        columns = safeColumns,
        display = display,
        shown = shown,
        showTotalCount = showTotalCount,
        showNothingFound = showNothingFound,
        entries = entries,
        places = places,
    )
}

/** Retains focus and poster scroll state for the current result generation (including off-screen rows) and [pendingKey]. */
internal fun <F, S> pruneSearchState(
    entries: List<SearchEntry>,
    places: Map<String, Pair<Int, Int>>,
    pendingKey: String?,
    itemFocus: MutableMap<String, F>,
    posterStates: MutableMap<String, S>,
) {
    itemFocus.keys.retainAll { it in places || it == pendingKey }
    val activeRows = HashSet<String>(entries.size)
    for (entry in entries) {
        if (entry is SearchEntry.Posters) activeRows += entry.key
    }
    posterStates.keys.retainAll { it in activeRows }
}

/** Snapshot of the validated search environment paired with the opaque source payload passed to core. */
internal data class SearchSessionEnv<S>(
    val context: SearchContext = SearchContext.Invalid,
    val generation: Long = 0L,
    val sources: S,
)

/**
 * Owns typed/curated search execution, off-main [SearchLayout] building, context-scoped invalidation
 * even when no screen is subscribed, and programme preservation across subscriber restarts.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class SearchSession<S>(
    scope: CoroutineScope,
    private val env: StateFlow<SearchSessionEnv<S>>,
    private val runSteps: (Long, S, String) -> Flow<SearchStep>,
    private val runCurated: suspend (Long, S, SearchIntent) -> SearchResults,
    private val onContextChanged: () -> Unit = {},
    private val debounceMs: Long = 300L,
    private val stopTimeoutMs: Long = 5_000L,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private data class Inputs(
        val query: String,
        val intent: SearchIntent?,
        val kinds: Set<SearchKind>,
        val columns: Int,
    )

    private val resultLock = Any()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _intent = MutableStateFlow<SearchIntent?>(null)
    val intent: StateFlow<SearchIntent?> = _intent.asStateFlow()

    private val _kinds = MutableStateFlow<Set<SearchKind>>(emptySet())
    val kinds: StateFlow<Set<SearchKind>> = _kinds.asStateFlow()

    private val _columns = MutableStateFlow(5)

    private val _retainedStep = MutableStateFlow(ScopedSearchStep.Empty)
    private val _retainedCurated = MutableStateFlow(ScopedCurated.Empty)
    private val _layout = MutableStateFlow(SearchLayout.Empty)
    val layout: StateFlow<SearchLayout> = _layout.asStateFlow()

    /** The row a "Go to" left from ("c12", "m34", "s56"), so Back to Search lands on it again. */
    var lastFocusKey: String? = null

    init {
        scope.launch {
            env.collect { e ->
                if (e.generation > 0L) {
                    clearRetainedResults()
                    lastFocusKey = null
                    onContextChanged()
                }
            }
        }
        scope.launch {
            SharingStarted.WhileSubscribed(stopTimeoutMs)
                .command(_layout.subscriptionCount)
                .distinctUntilChanged()
                .collectLatest { command ->
                    if (command != SharingCommand.START) return@collectLatest
                    coroutineScope {
                        launch(workDispatcher) { collectTypedSteps() }
                        launch(workDispatcher) { collectCuratedResults() }
                        launch(workDispatcher) { collectLayout() }
                    }
                }
        }
    }

    fun isCurrentContext(context: SearchContext, generation: Long): Boolean {
        val current = env.value
        return current.context.isValid && current.context == context && current.generation == generation
    }

    fun setQuery(q: String) {
        if (q.trim() != _query.value.trim()) lastFocusKey = null
        _query.value = q
        if (q.isNotBlank()) _intent.value = null
    }

    fun setIntent(i: SearchIntent?) {
        _intent.value = i
        if (i != null) _query.value = ""
    }

    fun toggleKind(k: SearchKind) { _kinds.value = if (k in _kinds.value) _kinds.value - k else _kinds.value + k }
    fun showOnly(k: SearchKind) { _kinds.value = setOf(k) }
    fun clearKinds() { _kinds.value = emptySet() }

    fun setColumns(columns: Int) {
        val safe = columns.coerceAtLeast(1)
        if (_columns.value != safe) _columns.value = safe
    }

    fun onProfileSwitched() {
        _query.value = ""
        _intent.value = null
        _kinds.value = emptySet()
        lastFocusKey = null
        clearRetainedResults()
    }

    fun clearRetainedResults() {
        synchronized(resultLock) {
            _retainedStep.value = ScopedSearchStep.Empty
            _retainedCurated.value = ScopedCurated.Empty
            _layout.value = SearchLayout.Empty
        }
    }

    private fun publishStep(incoming: ScopedSearchStep) {
        synchronized(resultLock) {
            val current = env.value
            if (!current.context.isValid || incoming.context != current.context || incoming.generation != current.generation) return
            _retainedStep.value = mergeRefreshStep(_retainedStep.value, incoming)
        }
    }

    private fun publishCurated(incoming: ScopedCurated) {
        synchronized(resultLock) {
            val current = env.value
            if (!current.context.isValid || incoming.context != current.context || incoming.generation != current.generation) return
            _retainedCurated.value = incoming
        }
    }

    private fun publishLayout(built: SearchLayout) {
        synchronized(resultLock) {
            val current = env.value
            if (!current.context.isValid || built.context != current.context || built.generation != current.generation) {
                _layout.value = SearchLayout.Empty
                return
            }
            _layout.value = built
        }
    }

    private suspend fun collectTypedSteps() {
        combine(
            _query.map { it.trim() }.debounce { if (it.length < 2) 0L else debounceMs }.distinctUntilChanged(),
            env,
        ) { q, e -> q to e }
            .collectLatest { (q, e) ->
                if (!e.context.isValid) return@collectLatest
                if (q.length < 2) {
                    publishStep(ScopedSearchStep(e.context, e.generation, SearchStep(q, SearchResults(), programmesPending = false)))
                } else {
                    runSteps(e.context.profileId, e.sources, q).collect { step ->
                        publishStep(ScopedSearchStep(e.context, e.generation, step))
                    }
                }
            }
    }

    private suspend fun collectCuratedResults() {
        combine(_intent, env) { i, e -> i to e }
            .collectLatest { (i, e) ->
                if (!e.context.isValid) return@collectLatest
                if (i == null) {
                    publishCurated(ScopedCurated(e.context, e.generation, null, SearchResults()))
                } else {
                    val found = runCurated(e.context.profileId, e.sources, i)
                    publishCurated(ScopedCurated(e.context, e.generation, i, found))
                }
            }
    }

    private suspend fun collectLayout() {
        val inputs = combine(_query, _intent, _kinds, _columns, ::Inputs)
        combine(inputs, env, _retainedStep, _retainedCurated) { input, e, step, curated ->
            if (!e.context.isValid) SearchLayout.Empty
            else buildSearchLayout(
                typedQuery = input.query,
                intent = input.intent,
                kinds = input.kinds,
                columns = input.columns,
                currentContext = e.context,
                currentGeneration = e.generation,
                scopedStep = step,
                scopedCurated = curated,
            )
        }.collect(::publishLayout)
    }
}

/** Where the item [key] is: the line, and its place on that line. Null when it is not shown. */
internal fun List<SearchEntry>.placeOf(key: String): Pair<Int, Int>? {
    forEachIndexed { line, entry ->
        val at = entry.items.indexOfFirst { it.key == key }
        if (at >= 0) return line to at
    }
    return null
}

/** Precomputed key to (line, index) lookup so focus moves do not scan all entries. */
internal fun List<SearchEntry>.placeMap(): Map<String, Pair<Int, Int>> = HashMap<String, Pair<Int, Int>>(size).apply {
    forEachIndexed { line, entry ->
        entry.items.forEachIndexed { at, item -> put(item.key, line to at) }
    }
}

/** How the page divides its width, in design pixels: what the results get, and whether the details fit beside them. */
internal data class SearchFit(val listWidth: Float, val showsDetails: Boolean, val columns: Int) {
    companion object {
        const val DETAILS_WIDTH = 480f
        const val POSTER_WIDTH = 180f
        const val POSTER_GAP = 28f

        /** A channel with its heart: the least the results need. */
        const val ROW_WIDTH = 736f
        const val HEART_ROOM = 88f
        private const val START = 28f
        private const val END = 64f
        private const val GAP = 48f

        /** [width] is what is right of the menu. With a large zoom the details give way to the results. */
        fun of(width: Float): SearchFit {
            val beside = width - START - GAP - DETAILS_WIDTH - END
            val details = beside >= ROW_WIDTH + HEART_ROOM
            val list = if (details) beside else width - START - END
            return SearchFit(list, details, ((list - 12f + POSTER_GAP) / (POSTER_WIDTH + POSTER_GAP)).toInt().coerceAtLeast(1))
        }
    }
}

/** How far a programme found by its title is, or null when it is not on now. */
internal fun programmeOnNow(startMs: Long, stopMs: Long, nowMs: Long): OnNow? {
    if (nowMs !in startMs until stopMs) return null
    return OnNow((stopMs - nowMs + 59_999) / 60_000, (nowMs - startMs).toFloat() / (stopMs - startMs))
}
