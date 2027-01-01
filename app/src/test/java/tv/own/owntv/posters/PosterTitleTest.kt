package tv.own.owntv.posters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.MediaType.MOVIE
import tv.own.owntv.core.model.MediaType.SERIES

class PosterTitleTest {
    @Test fun `playlist tags are removed and only a URL encoded title is sent`() {
        val movie = MovieEntity(
            id = 321, sourceId = 931, name = "NL| 4K| Bill & Ted's Excellent Adventure (1989) [HD]",
            streamUrl = "https://panel.invalid/movie/u/p/321", remoteId = "provider-id",
        )
        val query = PosterTitle.movie(movie).query()!!
        assertEquals(PosterQuery(MOVIE, "Bill & Ted's Excellent Adventure", 1989), query)
        val url = query.searchUrl()
        assertEquals("https", url.scheme)
        assertEquals("freeapi.pro", url.host)
        assertEquals("/api/msearch", url.encodedPath)
        assertEquals(1, url.querySize)
        assertEquals(query.name, url.queryParameter("q"))
    }

    @Test fun `series use the show title and premiere year even with a season suffix`() {
        val show = SeriesEntity(id = 9, sourceId = 1, name = "NL| Flikken Maastricht S02", parsedYear = 2007)
        val query = PosterTitle.series(show).query()!!
        assertEquals(PosterQuery(SERIES, "Flikken Maastricht", 2007), query)
        assertEquals("https://api.tvmaze.com/search/shows?q=Flikken%20Maastricht", query.searchUrl().toString())
    }

    @Test fun `numbers which are part of the name survive a separate release year`() {
        assertEquals(PosterQuery(MOVIE, "1917", 2019), PosterTitle(MOVIE, "1917 (2019)", null).query())
        assertEquals(PosterQuery(MOVIE, "Blade Runner 2049", 2017), PosterTitle(MOVIE, "Blade Runner 2049", 2017).query())
        assertEquals(PosterQuery(SERIES, "1923", null), PosterTitle(SERIES, "1923", 1923).query())
        assertEquals(PosterQuery(MOVIE, "1917", 2019), PosterTitle(MOVIE, "1917", 2019).query())
    }

    @Test fun `quality variants share a key but remakes and different media types do not`() {
        val first = PosterTitle(MOVIE, "Dune (1984)", null, 2).query()!!
        val second = PosterTitle(MOVIE, "EN| DUNE 4K", 1984, 33).query()!!
        assertEquals(first.key, second.key)
        assertNotEquals(first.key, second.copy(year = 2021).key)
        assertNotEquals(first.key, second.copy(type = SERIES).key)
        assertNotEquals(first.key, second.copy(year = null).key)
    }

    @Test fun `no lookup for credentials addresses excessive names or non titles`() {
        val skipped = listOf(
            "", "  ", "[HD] (2020)", "!!!", "X".repeat(301), "https://panel.invalid/movie/u/p/3",
            "NL| rtsp://host/secret", "Show token=123", "user=me&password=123", " /storage/Download/foo",
            "Series\nsecret", "www.example.com/show",
        )
        skipped.forEach { assertNull(it, PosterTitle(MOVIE, it, null).query()) }
        assertNull(PosterTitle(MediaType.EPISODE, "Dune", 2000).query())
        assertNull(PosterTitle(MediaType.LIVE, "Channel", null).query())
    }
}
