package tv.own.owntv.features.vod

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.metadata.MetadataRepository
import tv.own.owntv.ui.components.OwnTVIcon

/**
 * The posters the film database has for titles without one of their own on Home, in Search and in the Library. Movies
 * and Series have their own, beside their lists. For the main thread.
 */
internal class FoundPosters(metadata: MetadataRepository, movieDao: MovieDao, seriesDao: SeriesDao) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val movies = mutableStateMapOf<Long, String>()
    private val series = mutableStateMapOf<Long, String>()

    private val movieSearch = StandInPosters<Long>(
        scope = scope,
        id = { it },
        stored = { ids -> runCatching { metadata.cachedMoviePosters(movieDao.getByIds(ids)) }.getOrDefault(emptyMap()) },
        lookUp = { id -> runCatching { movieDao.getById(id)?.let { metadata.lookUp(it) } }.getOrNull()?.let { MetadataImages.poster(it.posterPath) } },
        onFound = { movies.putAll(it) },
    )
    private val seriesSearch = StandInPosters<Long>(
        scope = scope,
        id = { it },
        stored = { ids -> runCatching { metadata.cachedSeriesPosters(seriesDao.getSeriesByIds(ids)) }.getOrDefault(emptyMap()) },
        lookUp = { id -> runCatching { seriesDao.getSeriesById(id)?.let { metadata.lookUp(it) } }.getOrNull()?.let { MetadataImages.poster(it.posterPath) } },
        onFound = { series.putAll(it) },
    )

    fun of(id: Long, isSeries: Boolean): String? = (if (isSeries) series else movies)[id]

    fun lookFor(id: Long, isSeries: Boolean) = (if (isSeries) seriesSearch else movieSearch).failed(id)
}

/** [VodPosterArt] for a title by its [id], which looks for another poster when the playlist gives none or a dead one. */
@Composable
internal fun FoundPosterArt(id: Long, isSeries: Boolean, url: String?, title: String) {
    val posters = koinInject<FoundPosters>()
    val found by remember(posters, id, isSeries) { derivedStateOf { posters.of(id, isSeries) } }
    val own = url?.takeIf { it.isNotBlank() }
    if (own == null && found == null) {
        LaunchedEffect(id, isSeries) {
            // A row that only passes by asks nothing.
            delay(SEEN_MS)
            posters.lookFor(id, isSeries)
        }
    }
    VodPosterArt(found ?: own, if (isSeries) OwnTVIcon.SERIES else OwnTVIcon.MOVIES, title = title) { posters.lookFor(id, isSeries) }
}

private const val SEEN_MS = 400L
