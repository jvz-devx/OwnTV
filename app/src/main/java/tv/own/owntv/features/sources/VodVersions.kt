package tv.own.owntv.features.sources

import kotlinx.coroutines.flow.first
import tv.own.owntv.core.content.AdultCategoryClassifier
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.MovieDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SeriesDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.dao.TrendingCatalogRow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.settings.SettingsRepository

/**
 * Films and series with the same title in the playlists of the active profile. With the reach of the lists: what is
 * hidden, locked or not for a Kids profile is left out. Call it off the main thread.
 */
class VodVersions(
    private val movieDao: MovieDao,
    private val seriesDao: SeriesDao,
    private val categoryDao: CategoryDao,
    private val sourceDao: SourceDao,
    private val profileDao: ProfileDao,
    private val customize: CustomizationStore,
    private val settings: SettingsRepository,
) {
    /** A title in a playlist, with the name of its group. */
    data class Version(val row: TrendingCatalogRow, val group: String?, val playlist: String?) {
        val year: Int? get() = row.year ?: row.parsedYear
    }

    /** Every visible version of the titles with [signatures] (core's comparable form), in the order of the playlists. */
    suspend fun of(type: MediaType, signatures: Collection<String>): List<Version> {
        val wanted = signatures.filter { it.isNotBlank() }.distinct()
        if (wanted.isEmpty()) return emptyList()
        val active = activeProfileSources(settings, sourceDao).first()
        val sourceIds = active.sourceIdsFor(type)
        val rows = sourceIds.flatMap { source ->
            wanted.chunked(MAX_SIGNATURES).flatMap { if (type == MediaType.MOVIE) movieDao.trendingExact(source, it) else seriesDao.trendingExact(source, it) }
        }
        if (rows.isEmpty()) return emptyList()
        val custom = customize.observeVisible(active.profileId, type).first()
        val isKids = profileDao.getById(active.profileId)?.isKids == true
        val groups = rows.mapNotNull { it.categoryId }.distinct().mapNotNull { categoryDao.getById(it) }
        val hidden = AdultCategoryClassifier.hiddenCategoryIds(groups, custom.hiddenCategories, isKids) - custom.shownLinkedFolderIds
        val groupNames = groups.associate { it.id to it.name }
        val playlists = active.sources.associate { it.id to it.name }
        return rows.filter { row -> row.categoryId !in hidden && "${row.sourceId}:${row.remoteId ?: row.name}" !in custom.hiddenItems }
            .map { Version(it, it.categoryId?.let(groupNames::get), playlists[it.sourceId]) }
    }

    private companion object {
        /** Well under the number of values SQLite takes in one query. */
        const val MAX_SIGNATURES = 400
    }
}
