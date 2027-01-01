package tv.own.owntv.features.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.core.database.dao.EpgDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.epg.EpgSourceStore
import tv.own.owntv.core.repository.EpgRepository
import tv.own.owntv.core.sync.work.CatalogSyncScheduler
import tv.own.owntv.core.sync.work.EpgSyncScheduler

/**
 * The TV guide of a playlist that was just added: every feed the playlist names becomes an EPG source
 * and is downloaded in the background, without asking. Used by setup and by Settings → Playlists.
 *
 * The download is a WorkManager job, so leaving the screen does not stop it. The status pill shows its
 * progress, and a failure stays on the feed's row in Settings → EPG Sources.
 */
class PlaylistGuides(
    private val epgRepository: EpgRepository,
    private val store: EpgSourceStore,
    private val epgDao: EpgDao,
    private val sourceDao: SourceDao,
    private val epgSync: EpgSyncScheduler,
    private val catalogSync: CatalogSyncScheduler,
    private val appScope: CoroutineScope,
) {
    private val registering = Mutex()

    /** The feeds [source] names; none when its live channels are switched off. */
    fun feedsOf(source: SourceEntity): List<String> = if (source.syncLive) epgRepository.fullGuideUrls(source) else emptyList()

    /** [liveComesLater]: the playlist's channels are still to be fetched by its background sync. */
    fun add(source: SourceEntity, liveComesLater: Boolean) {
        appScope.launch {
            addPlaylistGuides(
                urls = feedsOf(source),
                // One at a time: two playlists linked together can name the same feed.
                register = { url -> registering.withLock { store.ensure(source.name, url, source.userAgent).id } },
                awaitChannels = { if (liveComesLater) awaitCatalogue(source.id) },
                download = { id -> epgSync.enqueueAfterRunning(id, "playlist_added", epgDao.countForSources(listOf(id))) },
            )
        }
    }

    /** The same for playlists of another profile that were linked to this one. */
    fun addLinked(sourceIds: Set<Long>) {
        appScope.launch { sourceIds.forEach { id -> sourceDao.getById(id)?.let { add(it, liveComesLater = false) } } }
    }

    /** WorkManager queues a job asynchronously, so "no job" only counts once it had time to appear. */
    private suspend fun awaitCatalogue(sourceId: Long) {
        withTimeoutOrNull(JOB_APPEARS_MS) { catalogSync.observeSync(sourceId).first { it.isActive } }
        catalogSync.observeSync(sourceId).first { !it.isActive }
    }

    private companion object {
        const val JOB_APPEARS_MS = 10_000L
    }
}

/**
 * Registers every feed first, so all of them are on the EPG Sources list at once. A download stores only
 * programmes of channels the app knows, so none starts before [awaitChannels] returns.
 */
internal suspend fun addPlaylistGuides(
    urls: List<String>,
    register: suspend (url: String) -> Long,
    awaitChannels: suspend () -> Unit,
    download: suspend (feedId: Long) -> Unit,
) {
    val ids = urls.map { register(it) }.distinct()
    if (ids.isEmpty()) return
    awaitChannels()
    ids.forEach { download(it) }
}
