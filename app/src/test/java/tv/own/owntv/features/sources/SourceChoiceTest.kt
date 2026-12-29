package tv.own.owntv.features.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.live.OpenStreams
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.player.PlaybackFailure

class SourceChoiceTest {

    private fun order(wanted: Int, reason: SwitchReason, vararg ranks: Int) = SourceChoice.ordered(ranks.toList(), wanted, reason) { it }

    @Test
    fun `after a channel that did not open the nearest quality goes first`() {
        assertEquals(listOf(3, 4, 2, 1), order(3, SwitchReason.DID_NOT_OPEN, 4, 3, 2, 1))
        assertEquals(listOf(4, 3, 2), order(4, SwitchReason.DID_NOT_OPEN, 2, 3, 4))
        // No mark counts as HD.
        assertEquals(listOf(2, 3, 4), order(0, SwitchReason.DID_NOT_OPEN, 4, 3, 2))
        assertEquals(listOf(0, 4), order(2, SwitchReason.DID_NOT_OPEN, 4, 0))
    }

    @Test
    fun `after a channel that kept stopping a heavier one goes last`() {
        assertEquals(listOf(3, 2, 1, 4, 5), order(3, SwitchReason.KEPT_STOPPING, 5, 4, 3, 2, 1))
    }

    @Test
    fun `no other source without internet or without a decoder`() {
        listOf(PlaybackFailure.NoInternet, PlaybackFailure.DecoderBusy, PlaybackFailure.DecoderExhausted, PlaybackFailure.CastUnsupported)
            .forEach { assertEquals(SourceReach.NOWHERE, SourceChoice.reach(it, null)) }
    }

    @Test
    fun `a problem with the account asks for another playlist`() {
        assertEquals(SourceReach.OTHER_PLAYLIST, SourceChoice.reach(PlaybackFailure.AccountInUse, null))
        assertEquals(SourceReach.OTHER_PLAYLIST, SourceChoice.reach(PlaybackFailure.Channel, "'News': Response code: 403"))
        assertEquals(SourceReach.OTHER_PLAYLIST, SourceChoice.reach(PlaybackFailure.Raw("Channel limit has been reached."), null))
        assertEquals(SourceReach.OTHER_PLAYLIST, SourceChoice.reach(PlaybackFailure.Raw("Your subscription has expired"), null))
        assertEquals(SourceReach.ANYWHERE, SourceChoice.reach(PlaybackFailure.Channel, "'News': Response code: 404"))
        assertEquals(SourceReach.ANYWHERE, SourceChoice.reach(PlaybackFailure.LostConnection, null))
    }

    private fun playlist(max: Int) = SourceEntity(id = 1, name = "Demo", type = SourceType.M3U, url = "http://playlist.example/list.m3u", maxConnections = max)

    @Test
    fun `connections are counted, and a recording is never put at risk`() {
        val none = OpenStreams()
        val recording = OpenStreams(recording = 1)
        assertTrue(SourceChoice.mayOpen(playlist(1), none, downloadHoldsIt = false, instead = false))
        assertFalse(SourceChoice.mayOpen(playlist(1), recording, downloadHoldsIt = false, instead = false))
        assertTrue(SourceChoice.mayOpen(playlist(2), recording, downloadHoldsIt = false, instead = false))
        assertFalse(SourceChoice.mayOpen(playlist(2), none, downloadHoldsIt = true, instead = false))
        assertFalse(SourceChoice.mayOpen(playlist(0), recording, downloadHoldsIt = false, instead = false))
        assertFalse(SourceChoice.mayOpen(playlist(1).copy(ignoreConnectionLimit = true), recording, downloadHoldsIt = false, instead = false))
        assertTrue(SourceChoice.mayOpen(playlist(0), recording, downloadHoldsIt = false, instead = true))
        assertFalse(SourceChoice.mayOpen(null, none, downloadHoldsIt = false, instead = false))
    }

    @Test
    fun `three stops in a minute are too many`() {
        val stops = StopCounter()
        assertFalse(stops.tooMany(0))
        assertFalse(stops.tooMany(20_000))
        assertTrue(stops.tooMany(59_000))
        stops.clear()
        assertFalse(stops.tooMany(60_000))
        assertFalse(stops.tooMany(100_000))
        assertFalse(stops.tooMany(130_000))
    }
}
