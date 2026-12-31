package tv.own.owntv.features.home

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.own.owntv.core.catalog.ProviderCatalogMetadataParser
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.FavoriteDao
import tv.own.owntv.core.database.dao.HistoryDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.ProgressDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.groups.GroupPreferencesStore
import tv.own.owntv.features.sources.VodVersions
import tv.own.owntv.features.sources.WatchedLanguages

/**
 * Keeps Home's own suggestions (trending, popular, new) to the languages the user watches. Core matches a title from
 * TMDB to any version in the playlists, also one that is only there in Arabic. Such a title is replaced by a version
 * in a language of the user, or left out. A title they kept or watched stays as it is.
 */
class HomeSuggestions(
    private val versions: VodVersions,
    private val categoryDao: CategoryDao,
    private val movieDao: MovieDao,
    private val seriesDao: SeriesDao,
    private val favoriteDao: FavoriteDao,
    private val historyDao: HistoryDao,
    private val progressDao: ProgressDao,
    private val groupPreferences: GroupPreferencesStore,
) {
    /** The rows of [rows] with only titles that fit, in the same order. */
    suspend fun <K> fitting(profileId: Long, rows: Map<K, List<TrendingHomeItem>>): Map<K, List<TrendingHomeItem>> {
        val items = rows.values.flatten().distinctBy { it.stableKey }
        if (items.isEmpty()) return rows
        return withContext(Dispatchers.IO) {
            val languages = WatchedLanguages(groupPreferences.current(profileId).languages, Locale.getDefault().language)
            // Most of the time everything fits, and then this is all there is to it.
            val groups = categoryDao.getByIds(items.mapNotNull { it.categoryId }.distinct()).associate { it.id to it.name }
            val wrong = items.filter { languages.rank(WatchedLanguages.of(it.name, it.categoryId?.let(groups::get))) == null }
                .filterNot { isTheirs(profileId, it) }
            if (wrong.isEmpty()) return@withContext rows
            val instead = replacements(wrong, languages)
            val drop = wrong.mapTo(HashSet()) { it.stableKey }
            rows.mapValues { (_, row) -> row.mapNotNull { if (it.stableKey in drop) instead[it.stableKey] else it } }
        }
    }

    private suspend fun replacements(wrong: List<TrendingHomeItem>, languages: WatchedLanguages): Map<String, TrendingHomeItem> {
        val chosen = ArrayList<Pair<TrendingHomeItem, VodVersions.Version>>()
        for ((type, items) in wrong.groupBy { it.snapshot.mediaType }) {
            val signatures = items.associate { it.stableKey to it.signature }
            val found = versions.of(type, signatures.values).groupBy { it.row.titleSignature }
            for (item in items) {
                bestVersion(found[signatures[item.stableKey]].orEmpty(), item.year, languages)?.let { chosen += item to it }
            }
        }
        return withVersions(chosen, movieDao::getByIds, seriesDao::getSeriesByIds)
    }

    private suspend fun isTheirs(profileId: Long, item: TrendingHomeItem): Boolean = when (item) {
        is TrendingHomeItem.Movie -> favoriteDao.exists(profileId, MediaType.MOVIE, item.movie.id) || historyDao.exists(profileId, MediaType.MOVIE, item.movie.id)
        is TrendingHomeItem.Series -> favoriteDao.exists(profileId, MediaType.SERIES, item.series.id) ||
            progressDao.lastWatchedEpisodeId(profileId, item.series.id) != null
    }

    private val TrendingHomeItem.name: String get() = when (this) {
        is TrendingHomeItem.Movie -> movie.name
        is TrendingHomeItem.Series -> series.name
    }
    private val TrendingHomeItem.categoryId: Long? get() = when (this) {
        is TrendingHomeItem.Movie -> movie.categoryId
        is TrendingHomeItem.Series -> series.categoryId
    }
    private val TrendingHomeItem.year: Int? get() = when (this) {
        is TrendingHomeItem.Movie -> movie.year ?: movie.parsedYear
        is TrendingHomeItem.Series -> series.year ?: series.parsedYear
    }
    private val TrendingHomeItem.signature: String get() = when (this) {
        is TrendingHomeItem.Movie -> movie.titleSignature
        is TrendingHomeItem.Series -> series.titleSignature
    }.ifBlank { ProviderCatalogMetadataParser.parse(name, year).titleSignature }
}

/** The version of a title to suggest: in the user's first language, then the best picture. Never one from another year. */
internal fun bestVersion(versions: List<VodVersions.Version>, year: Int?, languages: WatchedLanguages): VodVersions.Version? =
    versions.filter { year == null || it.year == null || it.year == year }
        .mapNotNull { version -> languages.rank(WatchedLanguages.of(version.row.name, version.group))?.let { it to version } }
        .minWithOrNull(compareBy<Pair<Int, VodVersions.Version>> { it.first }.thenByDescending { it.second.row.qualityRank })?.second

/**
 * The titles of [chosen] as the version beside each, by the key of the title. The films are read in one go, and so are
 * the shows. A version that is gone by now is left out.
 */
internal suspend fun withVersions(
    chosen: List<Pair<TrendingHomeItem, VodVersions.Version>>,
    films: suspend (List<Long>) -> List<MovieEntity>,
    shows: suspend (List<Long>) -> List<SeriesEntity>,
): Map<String, TrendingHomeItem> {
    val (ofFilms, ofShows) = chosen.partition { it.first is TrendingHomeItem.Movie }
    val filmIds = ofFilms.map { it.second.row.id }.distinct()
    val showIds = ofShows.map { it.second.row.id }.distinct()
    val film: Map<Long, MovieEntity> = if (filmIds.isEmpty()) emptyMap() else films(filmIds).associateBy { it.id }
    val show: Map<Long, SeriesEntity> = if (showIds.isEmpty()) emptyMap() else shows(showIds).associateBy { it.id }
    val out = HashMap<String, TrendingHomeItem>()
    for ((item, version) in chosen) {
        val row = version.row
        // The row on Home checks these against the title it opens.
        val now = item.snapshot.copy(
            sourceId = row.sourceId, providerItemId = row.id, providerRemoteId = row.remoteId,
            providerRawName = row.name, providerLanguage = row.providerLanguage, advertisedQuality = null,
            advertisedCapabilities = row.advertisedCapabilities,
        )
        val instead = when (item) {
            is TrendingHomeItem.Movie -> film[row.id]?.let { item.copy(snapshot = now, movie = it) }
            is TrendingHomeItem.Series -> show[row.id]?.let { item.copy(snapshot = now, series = it) }
        }
        if (instead != null) out[item.stableKey] = instead
    }
    return out
}
