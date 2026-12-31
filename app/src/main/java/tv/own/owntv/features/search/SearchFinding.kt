@file:OptIn(ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.search

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.withIndex
import tv.own.owntv.core.content.SearchIntent
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchResults
import tv.own.owntv.core.content.SearchStep
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.repository.ActiveProfileSources

/** Whose search it is: the playlists of the profile in use, and what decides which of their rows it may see. */
internal data class SearchScope(
    val sources: ActiveProfileSources,
    val isKids: Boolean = false,
    val live: SectionCustomizations = SectionCustomizations(),
    val movies: SectionCustomizations = SectionCustomizations(),
    val series: SectionCustomizations = SectionCustomizations(),
) {
    /**
     * Whether rows found under [other] may be shown under this: the same profile and playlists, and no lock
     * that was open then. Anything else, such as an update, a new name or a folder hidden by hand, starts the
     * search again, and until that is done the rows on the page stay.
     */
    fun mayShowRowsOf(other: SearchScope): Boolean =
        sources.profileId == other.sources.profileId && isKids == other.isKids &&
            sources.liveSourceIds == other.sources.liveSourceIds &&
            sources.movieSourceIds == other.sources.movieSourceIds &&
            sources.seriesSourceIds == other.sources.seriesSourceIds &&
            live.sealsNoMoreThan(other.live) && movies.sealsNoMoreThan(other.movies) && series.sealsNoMoreThan(other.series)
}

private fun SectionCustomizations.sealsNoMoreThan(other: SectionCustomizations): Boolean =
    other.sealedCategories.containsAll(sealedCategories) && other.sealedCategoryIds.containsAll(sealedCategoryIds)

/** What the page asks for: a [text] of two letters or more, else one of the lists, else nothing. */
internal data class SearchRequest(val text: String, val intent: SearchIntent?) {
    val isTyped: Boolean get() = text.isNotEmpty()
    val isNothing: Boolean get() = !isTyped && intent == null

    companion object {
        fun of(query: String, intent: SearchIntent?): SearchRequest {
            val text = query.trim()
            return if (text.length >= 2) SearchRequest(text, null) else SearchRequest("", intent)
        }
    }
}

/** What was found for [request], and under which [scope]. While [isPending] the guide is still being searched. */
internal data class SearchFound(
    val scope: SearchScope,
    val request: SearchRequest,
    val results: SearchResults,
    val isPending: Boolean = false,
) {
    /**
     * Whether the page may show this under [now], which is null until it is known. While typing the rows of
     * the text before stay until the new ones are there.
     */
    fun isFor(asked: SearchRequest, now: SearchScope?): Boolean =
        now != null && now.mayShowRowsOf(scope) && if (asked.isTyped) request.isTyped else request == asked

    /** How many of [kind] there are, or null while they are still being searched. */
    fun count(kind: SearchKind): Int? = if (isPending && kind == SearchKind.TV_SHOWS) null else results.count(kind)
}

/**
 * The scope of the profile in use. Null from the moment another profile comes into use until its own
 * [scopeOf] is read, so nothing is searched with the playlists or the rules of the one before.
 */
internal fun searchScopes(activeProfileId: Flow<Long>, scopeOf: (Long) -> Flow<SearchScope>): Flow<SearchScope?> =
    activeProfileId.distinctUntilChanged().withIndex().flatMapLatest { (switches, id) ->
        val scopes: Flow<SearchScope?> = if (id < 0) flowOf(null) else scopeOf(id)
        if (switches == 0) scopes else scopes.onStart { emit(null) }
    }.distinctUntilChanged()

/**
 * Searches for what [requests] ask, and again each time [scopes] changes: another rule, another playlist,
 * or a playlist that finished an update. [last] is what the page has now. The same search again keeps the
 * programmes it had until the guide is read, so one in focus is not away meanwhile. The rest is new at once: a
 * title can have moved to a locked folder.
 */
internal fun searchFound(
    scopes: Flow<SearchScope?>,
    requests: Flow<SearchRequest>,
    last: () -> SearchFound?,
    steps: (ActiveProfileSources, String) -> Flow<SearchStep>,
    list: suspend (ActiveProfileSources, SearchIntent) -> SearchResults,
    typingMs: Long = 300,
): Flow<SearchFound?> = combine(scopes, requests.distinctUntilChanged(), ::Pair).transformLatest { (scope, request) ->
    if (scope == null || request.isNothing) {
        emit(null)
        return@transformLatest
    }
    val intent = request.intent
    if (intent != null) {
        emit(SearchFound(scope, request, list(scope.sources, intent)))
        return@transformLatest
    }
    val before = last()
    if (before?.request != request) delay(typingMs)
    val kept = before?.takeIf { it.request == request && !it.isPending && scope.mayShowRowsOf(it.scope) }?.results?.programmes
    steps(scope.sources, request.text).collect { step ->
        if (kept != null && step.programmesPending) emit(SearchFound(scope, request, step.results.copy(programmes = kept)))
        else emit(SearchFound(scope, request, step.results, step.programmesPending))
    }
}
