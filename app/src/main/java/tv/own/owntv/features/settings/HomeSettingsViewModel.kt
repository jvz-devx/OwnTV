@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tv.own.owntv.core.model.HeroKind
import tv.own.owntv.core.model.HomeConfig
import tv.own.owntv.core.model.HomeLiveRowMode
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.dao.TrendingDao
import tv.own.owntv.core.database.entity.TrendingSnapshotEntity
import tv.own.owntv.core.sync.TrendingActivityTracker
import tv.own.owntv.core.trending.TrendingAvailability
import tv.own.owntv.core.trending.trendingAvailability
import tv.own.owntv.core.sync.work.CatalogSyncScheduler
import tv.own.owntv.features.episodes.NewEpisodesStore
import tv.own.owntv.features.home.homeRowOrder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Every row of Home from top to bottom, the ones that are switched off at the place they would have. */
internal fun homeSettingsRows(config: HomeConfig): List<HomeRow> = homeRowOrder(config.copy(hidden = emptySet()))

/**
 * [config] with [row] one place up or down. It starts from the rows as they stand on the screen: for a user
 * who never moved one that is not the stored order. Trending is stored last. Its place in the stored order
 * means nothing, and leaving it out would let the core library put it first again.
 */
internal fun moveHomeRow(config: HomeConfig, row: HomeRow, up: Boolean): HomeConfig {
    val rows = homeSettingsRows(config).filter { it != HomeRow.TRENDING }.toMutableList()
    val from = rows.indexOf(row)
    val to = if (up) from - 1 else from + 1
    if (from < 0 || to !in rows.indices) return config
    rows.add(to, rows.removeAt(from))
    return config.copy(order = rows + HomeRow.TRENDING)
}

class HomeSettingsViewModel(
    private val settings: SettingsRepository,
    private val sourceDao: SourceDao,
    private val trendingDao: TrendingDao,
    private val trendingActivity: TrendingActivityTracker,
    private val syncScheduler: CatalogSyncScheduler,
    private val newEpisodes: NewEpisodesStore,
) : ViewModel() {
    /** Whether Home has its row of new episodes. The app keeps this itself: core's settings know only core's rows. */
    val newEpisodesRow: StateFlow<Boolean> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(true) else newEpisodes.observe(pid).map { it.rowOn } }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setNewEpisodesRow(on: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            settings.activeProfileId.first().takeIf { it >= 0 }?.let { newEpisodes.setRowOn(it, on) }
        }
    }

    val config: StateFlow<HomeConfig> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(HomeConfig()) else settings.homeConfig(pid) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeConfig())

    /** Whether the expanded Home hero plays its video. Defaults off on low-RAM devices. */
    val heroPreviewEnabled: StateFlow<Boolean> = settings.heroPreviewEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), settings.heroPreviewDefault)

    fun setHeroPreviewEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setHeroPreviewEnabled(enabled) }
    }

    private data class TrendingSettingsData(
        val sourceIds: Set<Long> = emptySet(),
        val states: List<TrendingSnapshotEntity> = emptyList(),
        val metadataEnabled: Boolean = true,
    )

    private val trendingData = combine(settings.activeProfileId, settings.metadataConfigFlow) { profileId, metadata ->
        profileId to metadata.enabled
    }.flatMapLatest { (profileId, metadataEnabled) ->
        if (profileId < 0) {
            flowOf(TrendingSettingsData(metadataEnabled = metadataEnabled))
        } else {
            flow {
                val sourceIds = sourceDao.sourceIdsForProfile(profileId).toSet()
                if (sourceIds.isEmpty()) {
                    emit(TrendingSettingsData(metadataEnabled = metadataEnabled))
                } else {
                    emitAll(
                        trendingDao.observeStatesForSources(sourceIds.toList()).map { states ->
                            TrendingSettingsData(sourceIds, states, metadataEnabled)
                        },
                    )
                }
            }
        }
    }

    val trendingAvailability: StateFlow<TrendingAvailability> = combine(trendingData, trendingActivity.active) { data, active ->
        trendingAvailability(
            states = data.states,
            metadataEnabled = data.metadataEnabled,
            building = active.keys.any { it in data.sourceIds },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrendingAvailability.WaitingForSync)

    private val _devRebuild = MutableStateFlow(DevRebuildState.IDLE)

    /**
     * Maintainer-only ("Rebuild Now Trending" in Home settings, compiled out unless
     * `BuildConfig.DEV_TOOLS` is set). Normal rebuilds only re-download the trending list every few
     * days; this forces one so a reported problem can be reproduced immediately. Deliberately
     * unthrottled — it never reaches a normal build, and a maintainer chasing a bug needs to be able
     * to press it as often as the bug requires.
     */
    fun rebuildTrendingNow() {
        if (_devRebuild.value != DevRebuildState.IDLE) return
        viewModelScope.launch {
            val profileId = settings.activeProfileId.first()
            val sourceIds = if (profileId < 0) emptyList() else sourceDao.sourceIdsForProfile(profileId)
            if (sourceIds.isEmpty()) return@launch
            sourceIds.forEach { syncScheduler.enqueueTrendingRefresh(it, force = true) }
            _devRebuild.value = DevRebuildState.STARTED
            delay(2_500)
            _devRebuild.value = DevRebuildState.IDLE
        }
    }

    val devRebuild: StateFlow<DevRebuildState> = _devRebuild.asStateFlow()

    enum class DevRebuildState { IDLE, STARTED }

    fun setRowHidden(row: HomeRow, hidden: Boolean) {
        viewModelScope.launch {
            val profileId = settings.activeProfileId.first()
            if (profileId < 0) return@launch
            settings.updateHomeConfig(profileId) { config ->
                config.copy(hidden = if (hidden) config.hidden + row else config.hidden - row)
            }
            // A TMDB row has nothing to show until its list was matched with the playlists once.
            if (!hidden && row in HomeRow.tmdbLists) {
                sourceDao.sourceIdsForProfile(profileId).forEach { syncScheduler.enqueueTmdbLists(it) }
            }
        }
    }

    fun move(row: HomeRow, up: Boolean) = updateConfig { moveHomeRow(it, row, up) }

    fun setHeroInclude(kind: HeroKind, included: Boolean) {
        updateConfig { config ->
            when (kind) {
                HeroKind.LIVE -> config.copy(heroIncludeLive = included)
                HeroKind.MOVIES -> config.copy(heroIncludeMovies = included)
                HeroKind.SERIES -> config.copy(heroIncludeSeries = included)
            }
        }
    }

    fun setLiveRowMode(row: HomeRow, mode: HomeLiveRowMode) {
        updateConfig { config ->
            when (row) {
                HomeRow.RECENT_CHANNELS -> config.copy(recentLiveMode = mode)
                HomeRow.FAVORITE_CHANNELS -> config.copy(favoriteLiveMode = mode)
                else -> config
            }
        }
    }

    private fun updateConfig(transform: (HomeConfig) -> HomeConfig) {
        viewModelScope.launch {
            val pid = settings.activeProfileId.first()
            if (pid < 0) return@launch
            settings.updateHomeConfig(pid) { current -> transform(current) }
        }
    }
}
