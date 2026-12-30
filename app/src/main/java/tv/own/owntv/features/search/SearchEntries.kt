package tv.own.owntv.features.search

import tv.own.owntv.core.content.ProgrammeSearchResult
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchResults
import tv.own.owntv.core.content.SearchStep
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
 * What the search page shows for [typedQuery] given [step] and active [kinds].
 * "Nothing found" and a count of 0 only appear once [step] answers [typedQuery] and nothing is pending.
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
        if (results.count(kind) > 0) return true
        return kind != SearchKind.TV_SHOWS || !programmesPending
    }
}

internal fun searchDisplay(typedQuery: String, step: SearchStep, kinds: Set<SearchKind>): SearchDisplay {
    val trimmed = typedQuery.trim()
    val matchesQuery = step.query == trimmed
    val results = if (matchesQuery) step.results else SearchResults()
    val shown = results.only(kinds)
    val total = shown.channels.size + shown.movies.size + shown.series.size + shown.programmes.size
    return SearchDisplay(
        results = results,
        shown = shown,
        showNothingFound = matchesQuery && !step.programmesPending && shown.isEmpty,
        showTotalCount = matchesQuery && (total > 0 || !step.programmesPending),
        matchesQuery = matchesQuery,
        programmesPending = !matchesQuery || step.programmesPending,
    )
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
