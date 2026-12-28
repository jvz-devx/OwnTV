package tv.own.owntv.features.series

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.database.entity.EpisodeEntity
import tv.own.owntv.core.database.entity.PlaybackProgressEntity
import tv.own.owntv.core.model.MediaType

class SeriesPageTest {

    private fun episode(season: Int, number: Int, secs: Int? = null) =
        EpisodeEntity(id = season * 100L + number, seriesId = 1, seasonNumber = season, episodeNumber = number, name = "Episode", streamUrl = "", durationSecs = secs)

    private fun progress(episode: EpisodeEntity, positionMs: Long, durationMs: Long) =
        PlaybackProgressEntity(profileId = 1, mediaType = MediaType.EPISODE, itemId = episode.id, positionMs = positionMs, durationMs = durationMs, updatedAt = 0)

    private val show = listOf(episode(2, 1), episode(0, 1), episode(1, 2), episode(1, 1))

    @Test
    fun `specials come last in both orders`() {
        assertEquals(listOf(1, 2, 0), seasonsOf(show, descending = false))
        assertEquals(listOf(2, 1, 0), seasonsOf(show, descending = true))
    }

    @Test
    fun `episodes follow the chosen order`() {
        assertEquals(listOf(1, 2), episodesOf(show, 1, descending = false).map { it.episodeNumber })
        assertEquals(listOf(2, 1), episodesOf(show, 1, descending = true).map { it.episodeNumber })
    }

    @Test
    fun `a show without the wanted season opens on its first regular one`() {
        assertEquals(2, openSeason(listOf(1, 2, 0), 2))
        assertEquals(2, openSeason(listOf(3, 2, 0), 1))
        assertEquals(0, openSeason(listOf(0), 1))
        assertEquals(1, openSeason(emptyList(), 1))
    }

    @Test
    fun `the length that playback learned stays after the episode is marked as watched`() {
        val one = episode(1, 1)
        val times = EpisodeTimes()
        assertNull(times.duration(one))
        times.update(mapOf(one.id to progress(one, 600_000, 1_500_000)), emptySet())
        assertEquals(1500, times.duration(one))
        times.update(mapOf(one.id to progress(one, 1, 1)), setOf(one.id))
        assertEquals(1500, times.duration(one))
        assertNull(times.secondsLeft(one))
    }

    @Test
    fun `what is left is never shown as nothing`() {
        val one = episode(1, 1, secs = 1500)
        val times = EpisodeTimes()
        times.update(mapOf(one.id to progress(one, 1_490_000, 1_500_000)), emptySet())
        assertEquals(60, times.secondsLeft(one))
        times.update(mapOf(one.id to progress(one, 750_000, 1_500_000)), emptySet())
        assertEquals(750, times.secondsLeft(one))
        assertEquals(0.5f, times.fraction(one)!!, 0.001f)
    }
}
