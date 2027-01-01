package tv.own.owntv.posters

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONException
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.metadata.MetadataRepository
import tv.own.owntv.core.metadata.TmdbProvider
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.network.ConnectivityObserver
import tv.own.owntv.core.settings.SettingsRepository

/** Device setting, independent of the selected TMDB source. A saved choice wins on upgrades. */
class PosterPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("owntv_posters", Context.MODE_PRIVATE)
    private val held = MutableStateFlow(prefs.getBoolean("enabled", true))
    val enabled: StateFlow<Boolean> = held.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        held.value = enabled
        prefs.edit { putBoolean("enabled", enabled) }
    }
}

/** Don't show external art or send names until we know the active profile is allowed to see it. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun posterProfiles(
    enabled: Flow<Boolean>,
    active: Flow<Long>,
    isKids: (Long) -> Flow<Boolean?>,
): Flow<Long?> = combine(enabled, active) { on, id -> id.takeIf { on && it >= 0 } }
    .distinctUntilChanged()
    .flatMapLatest { id ->
        if (id == null) flowOf(null)
        else isKids(id).map { kids -> id.takeIf { kids == false } }.onStart { emit(null) }
    }

class PosterResolver(
    context: Context,
    preferences: PosterPreferences,
    settings: SettingsRepository,
    profiles: ProfileDao,
    sources: SourceDao,
    movies: MovieDao,
    series: SeriesDao,
    metadata: MetadataRepository,
    connectivity: ConnectivityObserver,
    shared: OkHttpClient,
    scope: CoroutineScope,
) {
    val allowedProfile: StateFlow<Long?> = posterProfiles(preferences.enabled, settings.activeProfileId) { id ->
        profiles.observeById(id).map { it?.isKids }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val lookup = PosterLookup(
        cache = PosterCache(context.cacheDir.resolve("poster_matches")),
        search = PosterClient(shared)::search,
        // All visible titles share one network observer. Drop its last value when idle, so an
        // old "online" answer can't start a request just after the TV lost its connection.
        online = connectivity.isOnline.stateIn(scope, SharingStarted.WhileSubscribed(5_000, 0), false),
        // Favourites may display a private nickname. Search only with the original playlist row,
        // and only if its source is still linked to this profile. These TMDB probes are cache-only.
        catalogue = { type, id, profileId, useMetadata ->
            when (type) {
                MediaType.MOVIE -> movies.getById(id)?.takeIf { profileId in sources.profileIdsForSource(it.sourceId) }?.let {
                    val url = if (useMetadata) metadata.cachedMoviePosters(listOf(it))[id] else null
                    CataloguePoster(PosterTitle.movie(it), url)
                }
                MediaType.SERIES -> series.getSeriesById(id)?.takeIf { profileId in sources.profileIdsForSource(it.sourceId) }?.let {
                    val url = if (useMetadata) metadata.cachedSeriesPosters(listOf(it))[id] else null
                    CataloguePoster(PosterTitle.series(it), url)
                }
                else -> null
            }
        },
    )

    suspend fun find(title: PosterTitle, profileId: Long, failedUrl: String? = null): String? =
        lookup.find(title, profileId, allowedProfile, failedUrl)

    /** A cached TMDB image was missing on its CDN. Give the keyless service one chance. */
    suspend fun findOnline(title: PosterTitle, profileId: Long, failedUrl: String): String? =
        lookup.find(title, profileId, allowedProfile, failedUrl, useMetadata = false)

    companion object {
        fun isCachedMetadata(url: String): Boolean = url.startsWith(TmdbProvider.IMAGE_BASE + '/')
    }
}

internal data class CataloguePoster(val title: PosterTitle, val cachedUrl: String?)

/** One cancellable queue per service. Never start a job that outlives the tile that requested it. */
internal class PosterLookup(
    private val cache: PosterCache,
    private val search: suspend (PosterQuery) -> String?,
    private val online: Flow<Boolean>,
    private val catalogue: suspend (MediaType, Long, Long, Boolean) -> CataloguePoster?,
    private val settleMs: Long = 450,
    // TVmaze allows 20 requests per 10 seconds per IP. A separate queue keeps movies independent.
    private val intervalMs: Long = 550,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    private class Queue {
        val lock = Mutex()
        var next = 0L
        var backedOffUntil = 0L
    }

    private val movies = Queue()
    private val series = Queue()

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun find(
        title: PosterTitle,
        profileId: Long,
        allowed: StateFlow<Long?>,
        failedUrl: String? = null,
        useMetadata: Boolean = true,
    ): String? = withContext(Dispatchers.IO) {
        val id = title.id ?: return@withContext null
        // Turning the switch off or moving into a kids profile cancels even a call already reading JSON.
        allowed.mapLatest { active ->
            if (active != profileId) return@mapLatest null
            try {
                if (useMetadata) delay(settleMs)
                val row = catalogue(title.type, id, profileId, useMetadata) ?: return@mapLatest null
                val local = row.cachedUrl?.takeIf { useMetadata && it.isNotBlank() && it != failedUrl }
                if (local != null) return@mapLatest local
                val query = row.title.query() ?: return@mapLatest null
                lookup(query).takeUnless { it == failedUrl }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failed cache read or an unexpected provider response must leave browsing usable.
                null
            }
        }.first().takeIf { allowed.value == profileId }
    }

    private suspend fun lookup(query: PosterQuery): String? {
        cache[query]?.let { return it.url }
        val queue = if (query.type == MediaType.SERIES) series else movies
        return queue.lock.withLock {
            // Several qualities of the same film can reach this point before the first answer.
            cache[query]?.let { return it.url }
            if (elapsed() < queue.backedOffUntil) return null
            delay(queue.next - elapsed())
            // A visible blank tile can recover on reconnect. Leaving the screen cancels the wait.
            online.first { it }
            currentCoroutineContext().ensureActive()
            queue.next = elapsed() + intervalMs
            try {
                val url = search(query)
                currentCoroutineContext().ensureActive()
                cache[query] = url
                url
            } catch (e: PosterServiceBusy) {
                queue.backedOffUntil = elapsed() + (e.retryAfterSeconds ?: 10L).coerceIn(1, 3600) * 1000
                null
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
        }
    }
}
