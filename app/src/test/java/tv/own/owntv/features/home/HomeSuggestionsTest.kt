package tv.own.owntv.features.home

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.database.dao.TrendingCatalogRow
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.database.entity.TrendingItemEntity
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.sources.VodVersions

class HomeSuggestionsTest {

    private fun snapshot(tmdbId: Int, type: MediaType) = TrendingItemEntity(
        sourceId = 1, position = 0, tmdbId = tmdbId, mediaType = type, trendingRank = 0, providerItemId = 900, providerRemoteId = null,
        providerStableKey = "", providerRawName = "AR| Title", canonicalTitle = "", providerLanguage = "ar", advertisedQuality = "4K",
        advertisedCapabilities = null, localizedTitle = "Title", originalTitle = null, year = null, overview = null, posterPath = null,
        backdropPath = null, rating = null, trailerKey = null, generationId = "", refreshedAt = 0,
    )

    private fun film(id: Long) = MovieEntity(id = id, sourceId = 2, name = "NL| Film $id", streamUrl = "")
    private fun show(id: Long) = SeriesEntity(id = id, sourceId = 2, name = "NL| Show $id")

    private fun filmItem(tmdbId: Int) = TrendingHomeItem.Movie(snapshot(tmdbId, MediaType.MOVIE), film(900))
    private fun showItem(tmdbId: Int) = TrendingHomeItem.Series(snapshot(tmdbId, MediaType.SERIES), show(900))

    private fun version(id: Long) =
        VodVersions.Version(TrendingCatalogRow(id, 2, null, "NL| Row $id", null, "r$id", 0, "", "", null, "nl", 2, null), null, null)

    @Test
    fun `every title gets its own version from one query for films and one for shows`() = runBlocking {
        val asked = mutableListOf<List<Long>>()
        // As IN does: in an order of its own, and without what is gone.
        val instead = withVersions(
            listOf(filmItem(1) to version(12), showItem(1) to version(12), filmItem(2) to version(11), filmItem(3) to version(12), filmItem(4) to version(13)),
            films = { ids -> asked += ids; listOf(film(11), film(12)) },
            shows = { ids -> asked += ids; listOf(show(12)) },
        )

        assertEquals(listOf(listOf(12L, 11L, 13L), listOf(12L)), asked)
        assertEquals(setOf("MOVIE:1", "SERIES:1", "MOVIE:2", "MOVIE:3"), instead.keys)
        assertEquals(listOf(12L, 11L, 12L), listOf("MOVIE:1", "MOVIE:2", "MOVIE:3").map { (instead[it] as TrendingHomeItem.Movie).movie.id })
        assertEquals("NL| Show 12", (instead["SERIES:1"] as TrendingHomeItem.Series).series.name)
        val opened = instead.getValue("MOVIE:2").snapshot
        assertEquals(listOf(11L, 2L, "r11", "NL| Row 11", "nl", null), listOf(opened.providerItemId, opened.sourceId, opened.providerRemoteId, opened.providerRawName, opened.providerLanguage, opened.advertisedQuality))
    }

    @Test
    fun `nothing is asked for a kind that needs no version`() = runBlocking {
        var asked = 0
        withVersions(listOf(filmItem(1) to version(11)), films = { asked++; listOf(film(11)) }, shows = { error("no show was replaced") })
        assertEquals(1, asked)
    }
}
