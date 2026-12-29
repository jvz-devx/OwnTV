package tv.own.owntv.features.episodes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.dao.HistoryDao
import tv.own.owntv.core.database.dao.ProgressDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.entity.SeriesEntity

/** Compares the stored episodes of a series with what a profile knows, and writes down what is new. */
class EpisodeNewsKeeper(
    private val store: NewEpisodesStore,
    private val seriesDao: SeriesDao,
    private val historyDao: HistoryDao,
    private val progressDao: ProgressDao,
) {
    /** One at a time, or a page that opens and a check that ends could each undo what the other wrote. */
    private val turn = Mutex()

    /** [loaded]: the provider was asked for these episodes just now. The first time is the start: nothing is new then. */
    internal suspend fun update(profileId: Long, series: SeriesEntity, loaded: Boolean, now: Long) = locked {
        val key = CustomizeKeys.series(series)
        val episodes = episodesOf(profileId, series)
        // A provider that sends nothing for once has not taken the whole show away.
        if (episodes.isEmpty()) return@locked
        val before = store.record(profileId, key)
        val reading = readEpisodes(before?.known, episodes)
        val check = before?.check?.takeUnless { loaded } ?: EpisodeCheck(now, series.addedAt)
        store.saveRecord(profileId, key, EpisodeRecord(reading.known, check, contentOf(series, episodes.size)))
        val had = store.current(profileId).news.firstOrNull { it.key == key }
        store.setNews(profileId, key, reading.news?.let { news ->
            // With an episode more it moves up in the row. With one less it stays where it was.
            StoredNews(key, news, had?.takeIf { it.news.count >= news.count }?.at ?: newsTime(series.addedAt, before?.check, now))
        })
    }

    /** The user opened the page of [series], so from here on every episode in it is known. */
    suspend fun looked(profileId: Long, series: SeriesEntity) = locked {
        val key = CustomizeKeys.series(series)
        val before = store.record(profileId, key)
        if (before != null) {
            val fresh = seriesDao.getSeriesById(series.id) ?: return@locked
            val episodes = episodesOf(profileId, fresh)
            if (episodes.isEmpty()) return@locked
            // Opening the page asks the provider too, so there is no need to do that again soon.
            val check = if (fresh.episodesSyncedAt > before.check.at) EpisodeCheck(fresh.episodesSyncedAt, fresh.addedAt) else before.check
            store.saveRecord(profileId, key, EpisodeRecord(lookedAt(before.known, episodes), check, contentOf(fresh, episodes.size)))
        }
        store.setNews(profileId, key, null)
    }

    /** The first new episode of [series], for the page to open on. */
    internal suspend fun firstNew(profileId: Long, series: SeriesEntity): EpisodeNews? = withContext(Dispatchers.IO) {
        val key = CustomizeKeys.series(series)
        store.current(profileId).news.firstOrNull { it.key == key }?.news
    }

    private suspend fun locked(block: suspend () -> Unit) = withContext(Dispatchers.IO) { turn.withLock { block() } }

    private suspend fun episodesOf(profileId: Long, series: SeriesEntity): List<ListedEpisode> {
        val stored = seriesDao.episodesBySeriesOnce(series.id)
        if (stored.isEmpty()) return emptyList()
        val touched = (historyDao.episodeIdsInHistory(profileId, series.id) + progressDao.episodeIdsWithProgress(profileId, series.id)).toSet()
        return stored.map { ListedEpisode(it.id, episodeMark(series.name, it.seasonNumber, it.episodeNumber, it.remoteId, it.name), it.id in touched) }
    }
}

/** Changes with the series as the provider sends it and with the number of its episodes. */
internal fun contentOf(series: SeriesEntity, episodes: Int): Int = 31 * series.contentHash + episodes
