package tv.own.owntv.features.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.own.owntv.core.catalog.ProviderCatalogMetadataParser
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.model.MediaType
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
        // The film may carry the name the user gave it. The provider's own name says what it is.
        val movie = movieDao.getById(chosen.id) ?: return@withContext null
        val parsed = ProviderCatalogMetadataParser.parse(movie.name, movie.year)
        val signature = movie.titleSignature.ifBlank { parsed.titleSignature }
        val mine = FilmLabel(
            name = movie.name,
            group = movie.categoryId?.let { categoryDao.getById(it)?.name },
            signature = signature,
            year = movie.year ?: movie.parsedYear ?: parsed.parsedYear,
            sourceId = movie.sourceId,
            categoryId = movie.categoryId,
        )
        val certain = versions.of(MediaType.MOVIE, listOf(signature)).filter { other ->
            val row = other.row
            row.id !in tried && (reach == SourceReach.ANYWHERE || row.sourceId != failedSourceId) &&
                SameFilm.certain(mine, FilmLabel(row.name, other.group, row.titleSignature, other.year, row.sourceId, row.categoryId))
        }
        SourceChoice.ordered(certain, parsed.qualityRank, SwitchReason.DID_NOT_OPEN) { it.row.qualityRank }.firstNotNullOfOrNull { other ->
            val source = sourceDao.getById(other.row.sourceId)
            if (!gate.mayOpen(source, failedSourceId)) return@firstNotNullOfOrNull null
            val from = if (other.row.sourceId != movie.sourceId) other.playlist else other.group?.takeIf { other.row.categoryId != movie.categoryId }?.let { providerName(it).name }
            movieDao.getById(other.row.id)?.takeIf { gate.reaches(it.streamUrl, source) }?.let { Next(it, SourceMessage.quality(other.row.qualityRank, parsed.qualityRank), from) }
        }
    }
}
