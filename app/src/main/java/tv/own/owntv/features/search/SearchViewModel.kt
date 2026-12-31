@file:OptIn(ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import tv.own.owntv.core.content.SearchIntent
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.content.SearchReader
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.metadata.MetadataRepository
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.profiles.onProfileSwitch
import tv.own.owntv.features.vod.lookUp
import tv.own.owntv.ui.stage.PlaylistMark

/**
 * Cross-section search over a profile's channels, movies and series.
 *
 * The searching itself is core's [SearchReader]: the FTS expression, the hidden items and
 * categories, the kids filter and the Customize renames are the same rules on a phone as on a
 * television, so they are not written twice. What stays here is the screen's own behaviour —
 * debouncing and the recents list. A result is never played here: OK goes to it.
 *
 * It lives as long as the shell, so nothing is read before the page is opened for the first time or is about to be
 * ([readAhead]), and only [scope] is still followed after it closes. [recentSearches] is one small setting.
 */
class SearchViewModel(
    private val profileDao: ProfileDao,
    private val sourceDao: SourceDao,
    private val categoryDao: CategoryDao,
    private val settings: SettingsRepository,
    private val searchReader: SearchReader,
    private val metadata: MetadataRepository,
    private val customize: CustomizationStore,
) : ViewModel() {

    private val work = viewModelScope + Dispatchers.Default

    /**
     * Whose search it is; null until that is known. Followed from the first time the page opens or is about to: a
     * page that opens again has its rows in its first frame, and a lock that closed in the meantime is already known.
     */
    internal val scope: StateFlow<SearchScope?> = searchScopes(settings.activeProfileId, ::scopeOf)
        .stateIn(work, SharingStarted.Lazily, null)

    /** The focus rests on Search in the menu: the page then knows whose search it is in its first frame. */
    suspend fun readAhead() { scope.first { it != null } }

    private fun scopeOf(profileId: Long): Flow<SearchScope> = combine(
        activeProfileSources(settings, sourceDao).filter { it.profileId == profileId },
        profileDao.observeById(profileId).map { it?.isKids == true }.distinctUntilChanged(),
        customize.observeVisible(profileId, MediaType.LIVE),
        customize.observeVisible(profileId, MediaType.MOVIE),
        customize.observeVisible(profileId, MediaType.SERIES),
        ::SearchScope,
    )

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    fun setQuery(q: String) {
        if (q.trim() != _query.value.trim()) lastFocusKey = null
        _query.value = q
        if (q.isNotBlank()) _intent.value = null // typing overrides an active launcher intent
    }

    // --- Empty-state launcher (recent search terms + Continue / Unwatched / Channels) ---

    /** Persisted recent search terms (most-recent first). Always followed: the page has them in its first frame. */
    val recentSearches: StateFlow<List<String>> = settings.recentSearches
        .stateIn(work, SharingStarted.Eagerly, emptyList())

    fun clearRecentSearches() { viewModelScope.launch { settings.clearRecentSearches() } }

    /** Save the current query into recents — called when the user actually opens a result. */
    fun rememberCurrentQuery() { viewModelScope.launch { settings.addRecentSearch(_query.value) } }

    private val _intent = MutableStateFlow<SearchIntent?>(null)
    val intent: StateFlow<SearchIntent?> = _intent.asStateFlow()

    /** Selecting an intent clears any typed query so the curated list shows; null returns to the launcher. */
    fun setIntent(i: SearchIntent?) {
        if (i != _intent.value) lastFocusKey = null
        _intent.value = i
        if (i != null) _query.value = ""
    }

    /** What was found last. The page shows it only when [SearchFound.isFor] says so. */
    internal val found: StateFlow<SearchFound?> = searchFound(
        scopes = scope,
        requests = combine(_query, _intent) { query, intent -> SearchRequest.of(query, intent) },
        last = ::lastFound,
        steps = { sources, text -> searchReader.searchSteps(sources.profileId, sources, text) },
        list = { sources, intent -> searchReader.curated(sources.profileId, sources, intent) },
    ).stateIn(work, SharingStarted.WhileSubscribed(5_000), null)

    private fun lastFound(): SearchFound? = found.value

    // --- Stage page ---

    /** The filter buttons switched on; none = everything. Kept across new search text; Back clears it. */
    private val _kinds = MutableStateFlow<Set<SearchKind>>(emptySet())
    val kinds: StateFlow<Set<SearchKind>> = _kinds.asStateFlow()
    fun toggleKind(k: SearchKind) { _kinds.value = if (k in _kinds.value) _kinds.value - k else _kinds.value + k }
    fun showOnly(k: SearchKind) { _kinds.value = setOf(k) }
    fun clearKinds() { _kinds.value = emptySet() }

    /** The row a "Go to" left from ("c12", "m34", "s56"), so Back to Search lands on it again. */
    var lastFocusKey: String? = null

    /** Which playlist a row comes from, as on the browse screens; empty with one playlist. */
    val playlistMarks: StateFlow<Map<Long, PlaylistMark>> = scope.filterNotNull()
        .map { it.sources.sources }
        .distinctUntilChanged()
        .map { if (it.size < 2) emptyMap() else PlaylistMark.forSources(it) }
        .stateIn(work, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Category names for the movie and series rows ("2005 · ★ 6.2 · Disney+ Movies"). */
    val categoryNames: StateFlow<Map<Long, String>> = found
        // With the playlists: after an update the same category can have another name.
        .map { f -> f?.scope?.sources to f?.results?.let { r -> (r.movies.mapNotNull { it.categoryId } + r.series.mapNotNull { it.categoryId }).toSet() }.orEmpty() }
        .distinctUntilChanged()
        .mapLatest { (_, ids) -> ids.mapNotNull { id -> categoryDao.getById(id)?.let { id to it.name } }.toMap() }
        .stateIn(work, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val metadataMode: StateFlow<tv.own.owntv.core.metadata.MetadataMode> = settings.metadataMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), tv.own.owntv.core.metadata.MetadataMode.PROVIDER_PLUS_TMDB)

    /** The focused movie or series, for the TMDB details beside the results (backdrop, genres, cast). */
    private val _focusedVod = MutableStateFlow<Any?>(null)
    fun focusVod(item: Any?) { _focusedVod.value = item }

    /** The focused title's key ("m34" / "s56") and its TMDB details, after the same focus debounce the
     *  browse screens use, so passing over rows looks nothing up. */
    val focusedMeta: StateFlow<Pair<String, MetadataCacheEntity?>?> = _focusedVod
        .transformLatest { item ->
            val key = when (item) { is MovieEntity -> "m${item.id}"; is SeriesEntity -> "s${item.id}"; else -> null }
            if (key == null) { emit(null); return@transformLatest }
            delay(MetadataRepository.FOCUS_DEBOUNCE_MS)
            val cache = runCatching {
                when (item) { is MovieEntity -> metadata.lookUp(item); is SeriesEntity -> metadata.lookUp(item); else -> null }
            }.getOrNull()
            emit(key to cache)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.onProfileSwitch(settings.activeProfileId) {
            _query.value = ""
            _intent.value = null
            _kinds.value = emptySet()
            _focusedVod.value = null
            lastFocusKey = null
        }
    }
}
