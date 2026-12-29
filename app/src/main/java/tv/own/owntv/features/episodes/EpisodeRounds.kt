package tv.own.owntv.features.episodes

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.dao.FavoriteDao
import tv.own.owntv.core.database.dao.HistoryDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.ProgressDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.repository.SeriesRepository
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.SyncActivityTracker

/**
 * Looks for new episodes of the series the active profile follows. A round runs a few minutes after the start, after
 * a playlist was read, after a change of favourites or profile, and else every few hours. It asks the provider for a
 * few series, one at a time with a pause, and only while nothing else needs the television ([QuietMoments]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EpisodeRounds(
    private val settings: SettingsRepository,
    private val sourceDao: SourceDao,
    private val seriesDao: SeriesDao,
    private val profileDao: ProfileDao,
    private val favoriteDao: FavoriteDao,
    private val historyDao: HistoryDao,
    private val progressDao: ProgressDao,
    private val repository: SeriesRepository,
    private val syncActivity: SyncActivityTracker,
    private val rules: SeriesRules,
    private val store: NewEpisodesStore,
    private val keeper: EpisodeNewsKeeper,
    private val quiet: QuietMoments,
) {
    /** When the provider last sent nothing for a series, so one that is broken is not asked in every round. */
    private val refusedAt = HashMap<Long, Long>()

    /** Call this once, some time after the app has started. */
    fun start(scope: CoroutineScope) {
        scope.launch { quietly { followWatching() } }
        scope.launch {
            val reasons = Channel<Unit>(Channel.CONFLATED)
            launch { quietly { changes().collect { reasons.send(Unit) } } }
            delay(FIRST_ROUND_MS)
            while (true) {
                reasons.tryReceive()
                val left = quietly { round() } == true
                // After a sync the app has other things to do first, such as its lists and the guide.
                if (withTimeoutOrNull(if (left) NEXT_ROUND_MS else LATER_MS) { reasons.receive() } != null) delay(SETTLE_MS)
            }
        }
    }

    /** A failure here costs a label and nothing more, so it must not reach the app. */
    private suspend fun <T> quietly(work: suspend () -> T): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "stopped: ${e.javaClass.simpleName}")
        null
    }

    /** What makes it worth looking again soon. */
    private fun changes() = merge(
        syncActivity.active.map { it.isEmpty() }.distinctUntilChanged().drop(1).filter { it }.map { },
        settings.activeProfileId.distinctUntilChanged()
            .flatMapLatest { id -> if (id < 0) emptyFlow() else favoriteDao.observeFavoriteIds(id, MediaType.SERIES).map { id to it.toSet() } }
            .distinctUntilChanged().drop(1).map { },
    )

    /** One round. True when there are series left for the next. */
    private suspend fun round(): Boolean {
        quiet.await()
        val profileId = settings.activeProfileId.first()
        if (profileId < 0) return false
        val active = activeProfileSources(settings, sourceDao).first { it.profileId == profileId }
        val types = active.sources.filter { it.id in active.seriesSourceIds }.associate { it.id to it.type }
        if (types.isEmpty()) return false

        val followed = followed(profileId)
        store.keepOnly(profileId, followed.mapTo(HashSet()) { CustomizeKeys.series(it) }, profileDao.getAllOnce().mapTo(HashSet()) { it.id })
        val allowed = rules.observe(profileId, types.keys.toList()).filterNotNull().first()
        val failed = HashMap<Long, Int>()
        var asked = 0
        var left = false
        for (series in followed) {
            val type = types[series.sourceId] ?: continue
            if (!allowed.shows(series)) continue
            val due = isDue(profileId, series, type)
            if (!due) {
                val content = contentOf(series, seriesDao.episodeCount(series.id))
                if (store.record(profileId, CustomizeKeys.series(series))?.content != content && !isRefused(series)) {
                    keeper.update(profileId, series, loaded = false, now = System.currentTimeMillis())
                }
                continue
            }
            // A playlist that keeps failing is down, and asking for the rest of its series does not help it.
            if (isRefused(series) || (failed[series.sourceId] ?: 0) >= FAILURES_MAX) continue
            if (asked == PER_ROUND) {
                left = true
                break
            }
            if (asked++ > 0) delay(PAUSE_MS)
            quiet.await()
            if (settings.activeProfileId.first() != profileId) return false
            if (!load(profileId, series.id, type)) failed.merge(series.sourceId, 1, Int::plus)
        }
        return left
    }

    /** The series [profileId] follows that are still in a playlist, the ones watched last first. */
    private suspend fun followed(profileId: Long): List<SeriesEntity> {
        val watchedAt = HashMap<Long, Long>()
        historyDao.watchedTimes(profileId, MediaType.SERIES).forEach { watchedAt.merge(it.itemId, it.at, ::maxOf) }
        progressDao.observeLatestEpisodeProgressPerSeries(profileId).first().forEach { watchedAt.merge(it.seriesId, it.updatedAt, ::maxOf) }
        val ids = followedSeries(favoriteDao.observeFavoriteIds(profileId, MediaType.SERIES).first(), watchedAt, System.currentTimeMillis())
        val rows = seriesDao.getSeriesByIds(ids).associateBy { it.id }
        return ids.mapNotNull(rows::get)
    }

    private suspend fun isDue(profileId: Long, series: SeriesEntity, type: SourceType): Boolean = episodesDue(
        type, seriesDao.episodeCount(series.id), series.episodesSyncedAt, series.addedAt,
        store.record(profileId, CustomizeKeys.series(series))?.check, System.currentTimeMillis(),
    )

    private fun isRefused(series: SeriesEntity) = System.currentTimeMillis() - (refusedAt[series.id] ?: 0L) in 0 until REFUSED_MS

    /** Brings the episodes of one series up to date. False when the provider did not send any. */
    private suspend fun load(profileId: Long, seriesId: Long, type: SourceType): Boolean {
        // Read again: the user can have opened its page since the round began.
        val series = seriesDao.getSeriesById(seriesId) ?: return true
        if (!isDue(profileId, series, type)) return true
        repository.loadEpisodes(series)
        // A stamp that did not move means the request failed, even when older episodes are there to show.
        val fresh = seriesDao.getSeriesById(seriesId) ?: return true
        val loaded = fresh.episodesSyncedAt > series.episodesSyncedAt && seriesDao.episodeCount(seriesId) > 0
        if (loaded) keeper.update(profileId, fresh, loaded = true, now = System.currentTimeMillis())
        else refusedAt[seriesId] = System.currentTimeMillis()
        return loaded
    }

    /**
     * An episode that is watched is not new any more. Listens only while there is news. To the history too: another
     * app that plays an episode does not say how far it got.
     */
    private suspend fun followWatching() {
        settings.activeProfileId.distinctUntilChanged()
            .flatMapLatest { id -> if (id < 0) emptyFlow() else store.observe(id).map { it.news.isNotEmpty() }.distinctUntilChanged().map { id to it } }
            .flatMapLatest { (id, any) -> if (!any) emptyFlow() else watchedTimes(id).map { id to it } }
            .conflate()
            .collect { (id, times) ->
                val before = seenTimes?.takeIf { it.first == id }?.second.orEmpty()
                seenTimes = id to times
                val keys = store.current(id).news.mapTo(HashSet()) { it.key }
                for ((seriesId, at) in times) {
                    if (before[seriesId] == at) continue
                    val series = seriesDao.getSeriesById(seriesId)?.takeIf { CustomizeKeys.series(it) in keys } ?: continue
                    keeper.update(id, series, loaded = false, now = System.currentTimeMillis())
                }
                // The position is saved every few seconds while something plays.
                delay(WATCHING_MS)
            }
    }

    /** When something of each series was watched last. */
    private fun watchedTimes(profileId: Long): Flow<Map<Long, Long>> = combine(
        progressDao.observeLatestEpisodeProgressPerSeries(profileId),
        historyDao.observeMostRecentOfType(profileId, MediaType.EPISODE).distinctUntilChanged()
            .map { last -> last?.let { seriesDao.getEpisodeById(it.itemId)?.seriesId to it.watchedAt } },
    ) { rows, last ->
        val times = rows.associateTo(HashMap()) { it.seriesId to it.updatedAt }
        last?.first?.let { times.merge(it, last.second, ::maxOf) }
        times
    }

    private var seenTimes: Pair<Long, Map<Long, Long>>? = null

    private companion object {
        const val TAG = "OwnTV/Episodes"
        const val FIRST_ROUND_MS = 2 * 60_000L
        const val SETTLE_MS = 45_000L
        const val NEXT_ROUND_MS = 20 * 60_000L
        const val LATER_MS = 3 * 60 * 60_000L
        const val PER_ROUND = 20
        const val PAUSE_MS = 5_000L
        const val FAILURES_MAX = 3
        const val REFUSED_MS = 6 * 60 * 60_000L
        const val WATCHING_MS = 15_000L
    }
}
