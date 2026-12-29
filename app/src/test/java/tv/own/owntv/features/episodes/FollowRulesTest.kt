package tv.own.owntv.features.episodes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.model.SourceType

class FollowRulesTest {

    private val hour = 3_600_000L
    private val day = 24 * hour
    private val now = 1_000 * day

    @Test
    fun watchedLastComesFirstThenTheFavourites() {
        val watched = mapOf(1L to now - 5 * day, 2L to now - day, 3L to now - 91 * day)
        assertEquals(listOf(2L, 1L, 4L), followedSeries(listOf(4L, 1L), watched, now))
        // Long ago, but a favourite.
        assertEquals(listOf(2L, 1L, 3L), followedSeries(listOf(3L), watched, now))
        assertEquals(emptyList<Long>(), followedSeries(emptyList(), emptyMap(), now))
    }

    @Test
    fun thereIsAnEndToIt() {
        val followed = followedSeries((1L..1_000L).toList(), mapOf(999L to now), now)
        assertEquals(FOLLOWED_MAX, followed.size)
        assertEquals(999L, followed.first())
    }

    private fun due(
        type: SourceType = SourceType.XTREAM, stored: Int = 8, syncedAt: Long = 0, addedAt: Long? = 5, last: EpisodeCheck? = EpisodeCheck(now - day, 5),
    ) = episodesDue(type, stored, syncedAt, addedAt, last, now)

    @Test
    fun onlyWhatChangedOrGotOldIsAskedFor() {
        assertFalse(due())
        assertTrue(due(addedAt = 6))
        assertTrue(due(last = null))
        assertTrue(due(stored = 0))
        assertTrue(due(last = EpisodeCheck(now - 3 * day, 5)))
        // Without a date of its own the provider is asked twice a day.
        assertTrue(due(addedAt = null, last = EpisodeCheck(now - 13 * hour, null)))
        assertFalse(due(addedAt = null, last = EpisodeCheck(now - 11 * hour, null)))
        assertTrue(due(type = SourceType.STALKER, last = EpisodeCheck(now - 13 * hour, 5)))
        assertFalse(due(type = SourceType.JELLYFIN, last = EpisodeCheck(now - 11 * hour, 5)))
        // A clock that was set back.
        assertTrue(due(last = EpisodeCheck(now + day, 5)))
    }

    @Test
    fun notAgainRightAfterThePageWasOpened() {
        assertFalse(due(syncedAt = now - hour, addedAt = 6))
        assertFalse(due(syncedAt = now - hour, last = null))
    }

    @Test
    fun aPlaylistOfFilesIsNeverAsked() {
        assertFalse(due(type = SourceType.M3U, last = null))
        assertFalse(due(type = SourceType.LOCAL_BACKUP, stored = 0))
    }

    @Test
    fun theDateOfTheProviderOrdersTheRow() {
        val last = EpisodeCheck(now - day, 5)
        assertEquals(now - hour, newsTime(now - hour, last, now))
        assertEquals(now, newsTime(now - 2 * day, last, now))
        assertEquals(now, newsTime(now + hour, last, now))
        assertEquals(now, newsTime(null, last, now))
        assertEquals(now, newsTime(now - hour, null, now))
    }
}
