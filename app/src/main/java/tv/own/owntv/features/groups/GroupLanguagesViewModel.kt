@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)

package tv.own.owntv.features.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.SyncActivityTracker

/** The languages in the profile's playlists, how much each has, and the ones the user watches. */
data class GroupLanguagesState(
    val profileId: Long = -1L,
    val found: List<LanguageFound> = emptyList(),
    val chosen: List<String> = emptyList(),
    val answered: Boolean = true,
)

/** The question "Which languages do you watch?", asked once per profile and changed from the group list. */
class GroupLanguagesViewModel(
    settings: SettingsRepository,
    sourceDao: SourceDao,
    categoryDao: CategoryDao,
    channelDao: ChannelDao,
    private val preferences: GroupPreferencesStore,
    syncs: SyncActivityTracker,
) : ViewModel() {

    /** A playlist is coming in now: the lists are not complete, and the app has little time left for the screen. */
    val loading: StateFlow<Boolean> = syncs.active.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, syncs.active.value.isNotEmpty())

    /** The language codes the profile chose, without scanning every category and channel count of its playlists. */
    val chosen: StateFlow<List<String>> = settings.activeProfileId
        .distinctUntilChanged()
        .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else preferences.observe(pid).map { it.languages } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<GroupLanguagesState> = activeProfileSources(settings, sourceDao)
        .flatMapLatest { active ->
            if (active.profileId < 0) return@flatMapLatest flowOf(GroupLanguagesState())
            val channels = channelDao.observeCountsByCategory(active.sourceIdsFor(MediaType.LIVE))
                .map { counts -> counts.associate { it.categoryId to it.itemCount } }
            val live = combine(categoryDao.observe(active.sourceIdsFor(MediaType.LIVE), MediaType.LIVE), channels) { groups, counts ->
                groups.map { NamedGroup(it.name, counts[it.id] ?: 0) }
            }
            val vod = listOf(MediaType.MOVIE, MediaType.SERIES).map { type ->
                categoryDao.observe(active.sourceIdsFor(type), type).map { groups -> groups.map { NamedGroup(it.name) } }
            }
            // The channel groups first: they are the ones the page shows as an example.
            val all: Flow<List<NamedGroup>> = combine(listOf(live) + vod) { it.toList().flatten() }
            // An import writes in many small steps. Counting everything again after each one took the time the
            // remote needed, so until it is done this only looks now and then.
            val groups = loading.flatMapLatest { busy ->
                if (busy) flow { while (true) { emit(all.first()); delay(LOADING_LOOK_MS) } } else all
            }
            combine(groups.map(::languagesFound), preferences.observe(active.profileId)) { found, prefs ->
                // A chosen language the playlists no longer have stays listed, so it can be taken out.
                val gone = prefs.languages.filter { code -> found.none { it.code == code } }.map { LanguageFound(it, groups = 0) }
                GroupLanguagesState(active.profileId, found + gone, prefs.languages, prefs.answered)
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GroupLanguagesState())

    /**
     * True when the profile has not been asked yet and there is something to choose between. It waits until
     * the channels are in: before that it would offer half of the languages. Films and series that still
     * follow do not hold it up, because at a large provider they can take many minutes.
     */
    val ask: StateFlow<Boolean> = syncs.active.map { active -> active.values.any { it.channelsComing } }
        .distinctUntilChanged()
        .flatMapLatest { coming ->
            if (coming) flowOf(false) else state.debounce(SETTLE_MS).map { !it.answered && it.found.size > 1 }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun save(profileId: Long, languages: List<String>) {
        if (profileId >= 0) preferences.setLanguages(profileId, languages)
    }

    private companion object {
        const val SETTLE_MS = 2_500L
        const val LOADING_LOOK_MS = 5_000L
    }
}

/** The channels of this playlist are not all in yet. A sync that has not said what it is doing may still bring them. */
internal val SyncActivityTracker.ActiveSync.channelsComing: Boolean
    get() = stage?.let { it.liveActive || it.moviesProcessed + it.seriesProcessed == 0 && !it.moviesActive && !it.seriesActive } ?: true
