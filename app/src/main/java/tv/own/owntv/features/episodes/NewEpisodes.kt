package tv.own.owntv.features.episodes

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.SyncActivityTracker
import tv.own.owntv.features.live.ListRules

/** A series with [count] new episodes, the first of which is [season] and [number]. */
@Immutable
data class SeriesNews(val series: SeriesEntity, val count: Int, val season: Int, val number: Int, val episodeId: Long)

/** What [profileId] gets to see, the newest first. [rowOn]: Home has a row for it. The labels are there without it too. */
@Immutable
data class ShownNews(val profileId: Long, val items: List<SeriesNews> = emptyList(), val rowOn: Boolean = true) {
    /** How many episodes are new, by series. */
    val counts: Map<Long, Int> = items.associate { it.series.id to it.count }
}

/**
 * The new episodes for the screens. Only from the playlists that are switched on, and never of a series that is
 * hidden, locked or not for a Kids profile. Without news it asks the database nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NewEpisodes(
    scope: CoroutineScope,
    settings: SettingsRepository,
    sourceDao: SourceDao,
    syncActivity: SyncActivityTracker,
    private val store: NewEpisodesStore,
    private val rules: SeriesRules,
    private val seriesDao: SeriesDao,
) {
    /** A resync can give a series another id, so the ids are looked up again when one starts and ends. */
    private val syncing = syncActivity.active.map { it.isNotEmpty() }.distinctUntilChanged()

    /** Null right after the start and after a switch of profile, until it is read. */
    val shown: StateFlow<ShownNews?> = activeProfileSources(settings, sourceDao)
        .map { it.profileId to it.seriesSourceIds }
        .distinctUntilChanged()
        .flatMapLatest { (profileId, sourceIds) ->
            flow {
                emit(null)
                emitAll(if (profileId < 0 || sourceIds.isEmpty()) flowOf(ShownNews(profileId)) else newsOf(profileId, sourceIds))
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    /** The number of new episodes by series, for the labels on the posters. */
    val counts: Flow<Map<Long, Int>> = shown.map { it?.counts.orEmpty() }.distinctUntilChanged()

    private fun newsOf(profileId: Long, sourceIds: List<Long>): Flow<ShownNews> = store.observe(profileId).flatMapLatest { stored ->
        if (stored.news.isEmpty()) flowOf(ShownNews(profileId, rowOn = stored.rowOn))
        else combine(rules.observe(profileId, sourceIds).filterNotNull(), syncing) { allowed, _ ->
            val items = stored.news.sortedByDescending { it.at }.mapNotNull { resolve(it, sourceIds, allowed) }.distinctBy { it.series.id }
            ShownNews(profileId, items, stored.rowOn)
        }
    }

    private suspend fun resolve(stored: StoredNews, sourceIds: List<Long>, allowed: ListRules): SeriesNews? {
        val sourceId = stored.key.substringBefore(':').toLongOrNull()?.takeIf { it in sourceIds } ?: return null
        val name = stored.key.substringAfter(':')
        val series = (seriesDao.findSeriesByRemote(sourceId, name) ?: seriesDao.findSeriesByName(sourceId, name))
            ?.takeIf(allowed::shows) ?: return null
        val news = stored.news
        val episode = seriesDao.findEpisodeByNumber(series.id, news.season, news.number) ?: return null
        return SeriesNews(series.copy(name = allowed.cust.displayName(series)), news.count, news.season, news.number, episode.id)
    }
}
