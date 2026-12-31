package tv.own.owntv.features.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.features.episodes.SeriesNews

class HomeStageTest {

    private fun channel(id: Long) = ChannelEntity(id = id, sourceId = 1, name = "Channel $id", streamUrl = "")
    private val series = SeriesEntity(id = 7, sourceId = 1, name = "Series")

    @Test
    fun aChannelIsTheSameItemInEveryRow() {
        val favourite = HomeSection.Channels(HomeRow.FAVORITE_CHANNELS, listOf(channel(1), channel(2)), withProgramme = true).stageItem(1)
        val kept = HomeSection.KeepWatching(listOf(HeroItem.LiveHero(channel(2), watchedAt = 9))).stageItem(0)
        assertEquals(favourite, kept)
        assertEquals("live:2", (kept?.hero as HeroItem.LiveHero).let { "live:${it.channel.id}" })
    }

    @Test
    fun theWelcomeCardAndAPlaceThatIsGoneShowNothing() {
        assertNull(HomeSection.Welcome().stageItem(0))
        assertNull(HomeSection.Movies(emptyList()).stageItem(0))
        assertNull(HomeSection.Series(listOf(series), emptyMap()).stageItem(-1))
    }

    @Test
    fun anEpisodeIsAnotherItemButAboutTheSameShow() {
        val show = HomeSection.Series(listOf(series), emptyMap()).stageItem(0) as StageItem.Title
        val news = HomeSection.NewEpisodes(listOf(SeriesNews(series, count = 1, season = 2, number = 3, episodeId = 4))).stageItem(0) as StageItem.Title
        assertEquals(show.about, news.about)
        assertNotEquals(show.key, news.key)
    }

    @Test
    fun aYearInBracketsHasItsOwnPlace() {
        assertEquals("1917", "1917 (2019)".withoutYear())
        assertEquals("Blade Runner 2049", "Blade Runner 2049 [2017] ".trim().withoutYear())
        assertEquals("(2012)", "(2012)".withoutYear())
        assertEquals("Blade Runner 2049", "Blade Runner 2049".withoutYear())
    }

    @Test
    fun whatThePlaylistSaysIsThereWithoutAsking() {
        val movie = MovieEntity(id = 1, sourceId = 1, name = "Film", streamUrl = "", backdropUrl = "http://example.invalid/b.jpg", year = 2014, plot = "A plot.")
        val item = HomeSection.Movies(listOf(movie)).stageItem(0) as StageItem.Title
        val info = item.info(null, tmdbWins = false)
        assertEquals("http://example.invalid/b.jpg", info?.backdropUrl)
        assertEquals(2014, info?.year)
        assertEquals("A plot.", info?.plot)
    }

    @Test
    fun logoCacheIsBoundedAndEvictsLeastRecentlyUsed() {
        val cache = BoundedLogoUrls(limit = 3)
        cache.add("u1")
        cache.add("u2")
        cache.add("u3")
        // Touch u1 so u2 becomes the oldest.
        assertTrue("u1" in cache)
        cache.add("u4")

        assertEquals(3, cache.size)
        assertTrue("u1" in cache)
        assertFalse("u2" in cache)
        assertTrue("u3" in cache)
        assertTrue("u4" in cache)
    }

    @Test
    fun evictedLogoStillShowsImmediatelyWhenMetadataOrImageCacheHoldsIt() {
        val cache = BoundedLogoUrls(limit = 2)
        cache.add("logo-1")
        cache.add("logo-2")
        cache.add("logo-3")
        assertFalse("logo-1" in cache)

        // Still known on the bounded metadata cache: resolves immediately without checking image cache.
        var cacheChecks = 0
        assertEquals(
            "logo-1",
            immediateStageLogo("logo-1", cache, knownInMetadata = true) { cacheChecks++; false },
        )
        assertEquals(0, cacheChecks)
        assertTrue("logo-1" in cache)

        // Evict logo-1 again and verify an image-cache hit also resolves immediately.
        cache.add("logo-4")
        cache.add("logo-5")
        assertFalse("logo-1" in cache)
        assertEquals(
            "logo-1",
            immediateStageLogo("logo-1", cache, knownInMetadata = false) { cacheChecks++; true },
        )
        assertEquals(1, cacheChecks)
        assertTrue("logo-1" in cache)

        // Unseen logo with neither metadata knowledge nor image cache returns null.
        assertNull(immediateStageLogo("logo-unseen", cache, knownInMetadata = false) { false })
    }
}
