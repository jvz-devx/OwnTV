@file:OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)

package tv.own.owntv.features.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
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
import tv.own.owntv.core.repository.ActiveProfileSources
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
 * debouncing, off-main row building, visibility-scoped invalidation and the recents list. A result
 * is never played here: OK goes to it.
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

    private data class SourceSelection(
        val profileId: Long,
        val liveSourceIds: List<Long>,
        val movieSourceIds: List<Long>,
        val seriesSourceIds: List<Long>,
    )

    private val envGeneration = AtomicLong(0L)

    // Deduplicate on profile and ordered per-section source ids so background sync timestamps
    // (markSynced) do not restart an active search.
    private val scopedSources: StateFlow<Pair<SourceSelection, ActiveProfileSources>> =
        activeProfileSources(settings, sourceDao)
            .map { aps ->
                SourceSelection(aps.profileId, aps.liveSourceIds, aps.movieSourceIds, aps.seriesSourceIds) to aps
            }
            .distinctUntilChanged { a, b -> a.first == b.first }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                SourceSelection(-1L, emptyList(), emptyList(), emptyList()) to ActiveProfileSources(-1L, emptyList()),
            )

    // Eagerly tracks the validated profile, kids mode, ordered playlists and active visibility rules
    // (including category locks) so context changes invalidate retained results even with 0 subscribers.
    private val env: StateFlow<SearchSessionEnv<ActiveProfileSources>> = scopedSources
        .flatMapLatest { (sel, aps) ->
            if (sel.profileId < 0L) {
                flowOf(SearchSessionEnv(SearchContext.Invalid, envGeneration.incrementAndGet(), aps))
            } else {
                flow {
                    emit(SearchSessionEnv(SearchContext.Invalid, envGeneration.incrementAndGet(), aps))
                    val validated = combine(
                        profileDao.observeById(sel.profileId).map { it?.isKids }.distinctUntilChanged(),
                        customize.observeVisible(sel.profileId, MediaType.LIVE),
                        customize.observeVisible(sel.profileId, MediaType.MOVIE),
                        customize.observeVisible(sel.profileId, MediaType.SERIES),
                    ) { isKids, liveCust, movieCust, seriesCust ->
                        if (isKids == null) SearchContext.Invalid
                        else SearchContext(
                            profileId = sel.profileId,
                            isKids = isKids,
                            liveSourceIds = sel.liveSourceIds,
                            movieSourceIds = sel.movieSourceIds,
                            seriesSourceIds = sel.seriesSourceIds,
                            liveCust = liveCust,
                            movieCust = movieCust,
                            seriesCust = seriesCust,
                        )
                    }.distinctUntilChanged()
                    emitAll(validated.map { ctx -> SearchSessionEnv(ctx, envGeneration.incrementAndGet(), aps) })
                }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            SearchSessionEnv(SearchContext.Invalid, 0L, ActiveProfileSources(-1L, emptyList())),
        )

    /** The focused movie or series, for the TMDB details beside the results (backdrop, genres, cast). */
    private val _focusedVod = MutableStateFlow<Any?>(null)
    fun focusVod(item: Any?) { _focusedVod.value = item }

    private val session = SearchSession(
        scope = viewModelScope,
        env = env,
        runSteps = { pid, sources, q -> searchReader.searchSteps(pid, sources, q) },
        runCurated = { pid, sources, i -> searchReader.curated(pid, sources, i) },
        onContextChanged = { _focusedVod.value = null },
    )

    /** Active profile, playlists, visibility context and generation for synchronous UI and click checks. */
    internal val activeEnv: StateFlow<SearchEnvStamp> = env
        .map { SearchEnvStamp(it.context, it.generation) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchEnvStamp())

    internal fun isCurrentContext(context: SearchContext, generation: Long): Boolean =
        session.isCurrentContext(context, generation)

    val query: StateFlow<String> get() = session.query
    val intent: StateFlow<SearchIntent?> get() = session.intent
    val kinds: StateFlow<Set<SearchKind>> get() = session.kinds
    internal val layout: StateFlow<SearchLayout> get() = session.layout

    var lastFocusKey: String?
        get() = session.lastFocusKey
        set(value) { session.lastFocusKey = value }

    fun setQuery(q: String) = session.setQuery(q)
    fun setIntent(i: SearchIntent?) = session.setIntent(i)
    fun toggleKind(k: SearchKind) = session.toggleKind(k)
    fun showOnly(k: SearchKind) = session.showOnly(k)
    fun clearKinds() = session.clearKinds()
    internal fun setColumns(columns: Int) = session.setColumns(columns)

    // --- Empty-state launcher (recent search terms + Continue / Unwatched / Channels) ---

    /** Persisted recent search terms (most-recent first). */
    val recentSearches: StateFlow<List<String>> = settings.recentSearches
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun clearRecentSearches() { viewModelScope.launch { settings.clearRecentSearches() } }

    /** Save the current query into recents — called when the user actually opens a result. */
    fun rememberCurrentQuery() { viewModelScope.launch { settings.addRecentSearch(query.value) } }

    // --- Stage page ---

    /** Which playlist a row comes from, as on the browse screens; empty with one playlist. */
    val playlistMarks: StateFlow<Map<Long, PlaylistMark>> = activeProfileSources(settings, sourceDao)
        .map { aps -> if (aps.sources.size < 2) emptyMap() else PlaylistMark.forSources(aps.sources) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val categoryCacheLock = Any()
    private var cachedCategorySources: Pair<List<Long>, List<Long>> = emptyList<Long>() to emptyList()
    private val categoryNameCache = HashMap<Long, String>()

    /** Category names for the movie and series rows ("2005 · ★ 6.2 · Disney+ Movies"). */
    val categoryNames: StateFlow<Map<Long, String>> = layout
        .map { current ->
            val s = current.shown
            val movieCatIds = buildSet { s.movies.forEach { it.categoryId?.let(::add) } }
            val seriesCatIds = buildSet { s.series.forEach { it.categoryId?.let(::add) } }
            Triple(current.context.movieSourceIds to current.context.seriesSourceIds, movieCatIds, seriesCatIds)
        }
        .distinctUntilChanged()
        .mapLatest { (sources, movieCatIds, seriesCatIds) ->
            if (movieCatIds.isEmpty() && seriesCatIds.isEmpty()) emptyMap()
            else loadCategoryNames(sources.first, sources.second, movieCatIds, seriesCatIds)
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val metadataMode: StateFlow<tv.own.owntv.core.metadata.MetadataMode> = settings.metadataMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), tv.own.owntv.core.metadata.MetadataMode.PROVIDER_PLUS_TMDB)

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
            session.onProfileSwitched()
            _focusedVod.value = null
            clearCategoryCache()
        }
        viewModelScope.launch {
            activeProfileSources(settings, sourceDao).drop(1).collect { clearCategoryCache() }
        }
    }

    private fun clearCategoryCache() {
        synchronized(categoryCacheLock) {
            categoryNameCache.clear()
            cachedCategorySources = emptyList<Long>() to emptyList()
        }
    }

    private suspend fun loadCategoryNames(
        movieSourceIds: List<Long>,
        seriesSourceIds: List<Long>,
        movieCatIds: Set<Long>,
        seriesCatIds: Set<Long>,
    ): Map<Long, String> {
        val sourcesKey = movieSourceIds to seriesSourceIds
        val missingMovie = ArrayList<Long>()
        val missingSeries = ArrayList<Long>()
        synchronized(categoryCacheLock) {
            if (cachedCategorySources != sourcesKey) {
                categoryNameCache.clear()
                cachedCategorySources = sourcesKey
            }
            for (id in movieCatIds) if (id !in categoryNameCache) missingMovie += id
            for (id in seriesCatIds) if (id !in categoryNameCache) missingSeries += id
        }
        val fetched = HashMap<Long, String>()
        if (missingMovie.size > CATEGORY_BATCH_THRESHOLD && movieSourceIds.isNotEmpty()) {
            categoryDao.observe(movieSourceIds, MediaType.MOVIE).first().forEach { fetched[it.id] = it.name }
        } else {
            for (id in missingMovie) categoryDao.getById(id)?.let { fetched[it.id] = it.name }
        }
        if (missingSeries.size > CATEGORY_BATCH_THRESHOLD && seriesSourceIds.isNotEmpty()) {
            categoryDao.observe(seriesSourceIds, MediaType.SERIES).first().forEach { fetched[it.id] = it.name }
        } else {
            for (id in missingSeries) categoryDao.getById(id)?.let { fetched[it.id] = it.name }
        }
        return synchronized(categoryCacheLock) {
            if (cachedCategorySources == sourcesKey) categoryNameCache.putAll(fetched)
            val out = HashMap<Long, String>(movieCatIds.size + seriesCatIds.size)
            for (id in movieCatIds) (categoryNameCache[id] ?: fetched[id])?.let { out[id] = it }
            for (id in seriesCatIds) (categoryNameCache[id] ?: fetched[id])?.let { out[id] = it }
            out
        }
    }

    private companion object {
        /** Above this many uncached category ids in one search, read the source's categories in one query. */
        const val CATEGORY_BATCH_THRESHOLD = 8
    }
}
