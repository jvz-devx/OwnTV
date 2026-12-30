package tv.own.owntv.features.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.own.owntv.core.catalog.ProviderCatalogMetadataParser
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.player.HudSource
import tv.own.owntv.ui.format.providerName

/** The other versions of a film that does not open. [SameFilm] keeps the ones that are certain. */
class FilmSources(
    private val versions: VodVersions,
    private val movieDao: MovieDao,
    private val categoryDao: CategoryDao,
    private val sourceDao: SourceDao,
    val gate: SourceGate,
) {
    /** A version of a film, and what to say about it. */
    class Next(val movie: MovieEntity, val quality: String?, val from: String?)

    /** The next version of [chosen] to try after the one from [failedSourceId]; those in [tried] had their turn. */
    internal suspend fun next(chosen: MovieEntity, failedSourceId: Long, tried: Set<Long>, reach: SourceReach): Next? = withContext(Dispatchers.IO) {
        val film = wanted(chosen) ?: return@withContext null
        val movie = film.movie
        val certain = versions.of(MediaType.MOVIE, listOf(film.label.signature)).filter { other ->
            other.row.id !in tried && (reach == SourceReach.ANYWHERE || other.row.sourceId != failedSourceId) && SameFilm.certain(film.label, labelOf(other))
        }
        SourceChoice.ordered(certain, film.qualityRank, SwitchReason.DID_NOT_OPEN) { it.row.qualityRank }.firstNotNullOfOrNull { other ->
            val source = sourceDao.getById(other.row.sourceId)
            if (!gate.mayOpen(source, failedSourceId)) return@firstNotNullOfOrNull null
            val from = if (other.row.sourceId != movie.sourceId) other.playlist else other.group?.takeIf { other.row.categoryId != movie.categoryId }?.let { providerName(it).name }
            movieDao.getById(other.row.id)?.takeIf { gate.reaches(it.streamUrl, source) }?.let { Next(it, SourceMessage.quality(other.row.qualityRank, film.qualityRank), from) }
        }
    }

    /**
     * Every version of [chosen] for the user to pick from, [chosen] itself included, also those in another language.
     * The certain ones first, then the best picture. Empty when there is only one.
     */
    suspend fun choices(chosen: MovieEntity): List<HudSource> = withContext(Dispatchers.IO) {
        val film = wanted(chosen) ?: return@withContext emptyList()
        versions.of(MediaType.MOVIE, listOf(film.label.signature))
            .filter { it.row.id == chosen.id || SameFilm.possible(film.label, labelOf(it)) }
            .sortedWith(
                compareByDescending<VodVersions.Version> { it.row.id == chosen.id || SameFilm.certain(film.label, labelOf(it)) }
                    .thenByDescending { it.row.qualityRank },
            )
            .takeIf { all -> all.any { it.row.id != chosen.id } }.orEmpty()
            .map { version ->
                val name = providerName(version.row.name)
                // The country stays in front: it often is all that tells the languages apart.
                HudSource(version.row.id, ProviderTags.groupLabel(name, null), version.group, version.playlist, name.tags)
            }
    }

    suspend fun byId(id: Long): MovieEntity? = withContext(Dispatchers.IO) { movieDao.getById(id) }

    private class Wanted(val movie: MovieEntity, val label: FilmLabel, val qualityRank: Int)

    private suspend fun wanted(chosen: MovieEntity): Wanted? {
        // The film may carry the name the user gave it. The provider's own name says what it is.
        val movie = movieDao.getById(chosen.id) ?: return null
        val parsed = ProviderCatalogMetadataParser.parse(movie.name, movie.year)
        val label = FilmLabel(
            name = movie.name,
            group = movie.categoryId?.let { categoryDao.getById(it)?.name },
            signature = movie.titleSignature.ifBlank { parsed.titleSignature },
            year = movie.year ?: movie.parsedYear ?: parsed.parsedYear,
            sourceId = movie.sourceId,
            categoryId = movie.categoryId,
        )
        return Wanted(movie, label, parsed.qualityRank)
    }

    private fun labelOf(version: VodVersions.Version) =
        FilmLabel(version.row.name, version.group, version.row.titleSignature, version.year, version.row.sourceId, version.row.categoryId)
}
