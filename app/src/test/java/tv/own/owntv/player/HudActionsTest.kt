package tv.own.owntv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudActionsTest {
    private val live = HudAction.entries.toSet() - HudAction.PREVIOUS_ITEM - HudAction.NEXT_ITEM

    private fun split(available: Set<HudAction>, room: Int, width: Int = 200) =
        splitHudActions(available, room, gap = 10, moreWidth = 160) { width }

    @Test
    fun theRowStartsWithPauseAndTheHeartIsOnePressToItsRight() {
        val bar = split(live, room = 1220).bar
        assertEquals(listOf(HudAction.PLAY_PAUSE, HudAction.FAVOURITE), bar.take(2))
    }

    @Test
    fun theRowStopsWhereTheNextButtonWouldNotFitBesideMore() {
        // More 160, then five times a gap and a button: 160 + 5 * 210 = 1210.
        assertEquals(5, split(live, room = 1220).bar.size)
        assertEquals(4, split(live, room = 1209).bar.size)
    }

    @Test
    fun pauseAndTheHeartStayHoweverLongTheirNamesAre() {
        assertEquals(listOf(HudAction.PLAY_PAUSE, HudAction.FAVOURITE), split(live, room = 1220, width = 900).bar)
    }

    @Test
    fun everyControlIsInExactlyOneOfTheTwoPlaces() {
        val split = split(live, room = 1220)
        assertEquals(live, (split.bar + split.more).toSet())
        assertEquals(live.size, split.bar.size + split.more.size)
    }

    @Test
    fun aToolThatChangesItsTextIsNeverInTheRow() {
        val split = split(live, room = 100_000)
        assertTrue(HudAction.ASPECT in split.more)
        assertTrue(HudAction.ENGINE in split.more)
        assertFalse(HudAction.ASPECT in split.bar)
    }

    @Test
    fun moreListsWhatDidNotFitFirstAndThenTheToolsInTheSharedOrder() {
        val more = split(live, room = 1220).more
        assertEquals(listOf(HudAction.SUBTITLES, HudAction.CHANNELS), more.take(2))
        assertTrue(more.indexOf(HudAction.REWIND) < more.indexOf(HudAction.VOLUME))
        assertTrue(more.indexOf(HudAction.VOLUME) < more.indexOf(HudAction.SPEED))
        assertTrue(more.indexOf(HudAction.SLEEP_TIMER) < more.indexOf(HudAction.INFO))
    }

    @Test
    fun aFilmWithoutAHeartStillStartsOnPause() {
        val film = setOf(HudAction.PLAY_PAUSE, HudAction.SUBTITLES, HudAction.AUDIO, HudAction.REWIND, HudAction.FORWARD, HudAction.VOLUME)
        val split = split(film, room = 1220)
        assertEquals(HudAction.PLAY_PAUSE, split.bar.first())
        assertEquals(listOf(HudAction.VOLUME), split.more)
    }
}
