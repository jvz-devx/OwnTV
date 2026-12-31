package tv.own.owntv.features.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.parser.XtEpgEntry

class NowPlayingTest {

    private fun channels(ids: Iterable<Int>) = ids.map { ChannelEntity(id = it.toLong(), sourceId = 1, name = "Ch $it", streamUrl = "http://x/$it.ts") }
    private fun on(id: Int, title: String = "P$id", stopMs: Long = 1_000) = id.toLong() to XtEpgEntry(title, null, 0, stopMs)
    private fun ids(rows: List<ChannelEntity>) = rows.map { it.id.toInt() }

    /** A list on screen: asks for its rows and gets [guide] back. What it asked is the result. */
    private fun NowPlaying.show(rows: Iterable<Int>, guide: Map<Long, XtEpgEntry> = emptyMap(), nowMs: Long = 0): List<Int> {
        val (round, missing) = claimMissing(channels(rows), nowMs)
        answered(missing, guide, round)
        return ids(missing)
    }

    @Test
    fun `only what is not known yet is asked, also when there was no guide`() {
        val cache = NowPlaying(100)
        assertEquals(listOf(1, 2), cache.show(1..2, mapOf(on(1))))
        assertEquals(listOf(3), cache.show(1..3))
        assertEquals(mapOf(on(1)), cache.programmes.value)
    }

    @Test
    fun `a programme that has ended is asked again, and stays until there is an answer`() {
        val cache = NowPlaying(100)
        cache.show(1..2, mapOf(on(1, stopMs = 500), on(2, stopMs = 900)))
        assertEquals(emptyList<Int>(), cache.show(1..2, nowMs = 499))
        val (round, ended) = cache.claimMissing(channels(1..2), nowMs = 500)
        assertEquals(listOf(1), ids(ended))
        assertEquals("P1", cache.programmes.value[1L]?.title)
        cache.answered(ended, emptyMap(), round)
        assertEquals(setOf(2L), cache.programmes.value.keys)
    }

    @Test
    fun `a channel with another guide id is asked again, also when it had no programme`() {
        val told = mutableListOf<Long>()
        val cache = NowPlaying(100) { told += it }
        cache.show(1..3, mapOf(on(1), on(3)))
        val updated = channels(1..3).map { if (it.id < 3) it.copy(epgChannelId = "new.${it.id}") else it }
        val (round, asked) = cache.claimMissing(updated, nowMs = 0)
        assertEquals(listOf(1, 2), ids(asked))
        // Only for these is what was kept elsewhere dropped, not for the ones that are new or the same.
        assertEquals(listOf(1L, 2L), told)
        // The row keeps what it shows until the answer is there.
        assertEquals("P1", cache.programmes.value[1L]?.title)
        cache.answered(asked, mapOf(on(1, "New"), on(2)), round)
        assertEquals(listOf("New", "P2", "P3"), (1L..3L).map { cache.programmes.value[it]?.title })
        assertEquals(emptyList<Int>(), ids(cache.claimMissing(updated, nowMs = 0).second))
        assertEquals(listOf(1L, 2L), told)
    }

    @Test
    fun `a channel that gets another guide id while it is asked about is asked again, and the late answer does not count`() {
        val told = mutableListOf<Long>()
        val cache = NowPlaying(100) { told += it }
        val (round, old) = cache.claimMissing(channels(1..2), nowMs = 0)
        val updated = channels(1..2).map { if (it.id == 1L) it.copy(epgChannelId = "new.1") else it }
        val (_, asked) = cache.claimMissing(updated, nowMs = 0)
        assertEquals(listOf(1), ids(asked))
        assertEquals(listOf(1L), told)
        cache.answered(old, mapOf(on(1, "Old"), on(2)), round)
        cache.release(old, round)
        assertEquals(mapOf(on(2)), cache.programmes.value)
        // The new question is still open, so nobody has to ask it a second time.
        assertEquals(emptyList<Int>(), ids(cache.claimMissing(updated, nowMs = 0).second))
        cache.answered(asked, mapOf(on(1, "New")), round)
        assertEquals("New", cache.programmes.value[1L]?.title)
    }

    @Test
    fun `the answer under the old guide id does not count either when it comes after the new one`() {
        val cache = NowPlaying(100)
        val (round, old) = cache.claimMissing(channels(1..2), nowMs = 0)
        val updated = channels(1..2).map { if (it.id == 1L) it.copy(epgChannelId = "new.1") else it }
        val (_, asked) = cache.claimMissing(updated, nowMs = 0)
        cache.answered(asked, mapOf(on(1, "New")), round)
        cache.release(asked, round)
        cache.answered(old, mapOf(on(1, "Old"), on(2)), round)
        cache.release(old, round)
        assertEquals(mapOf(on(1, "New"), on(2)), cache.programmes.value)
        assertEquals(emptyList<Int>(), ids(cache.claimMissing(updated, nowMs = 0).second))
    }

    @Test
    fun `the refresh on the minute leaves an open question open`() {
        val cache = NowPlaying(100)
        val (round, asked) = cache.claimMissing(channels(1..1), nowMs = 0)
        cache.answered(channels(1..1), emptyMap(), round, claimed = false)
        cache.answered(asked, mapOf(on(1)), round)
        assertEquals(mapOf(on(1)), cache.programmes.value)
    }

    @Test
    fun `the rows hear only of an answer that changes them`() {
        val cache = NowPlaying(100)
        cache.show(1..2, mapOf(on(1)))
        val shown = cache.programmes.value
        cache.answered(channels(1..5), mapOf(on(1)), cache.round.value, claimed = false)
        assertSame(shown, cache.programmes.value)
        cache.answered(channels(listOf(1)), mapOf(on(1, "Next")), cache.round.value, claimed = false)
        assertNotSame(shown, cache.programmes.value)
        // What a list was given before does not change under it.
        assertEquals("P1", shown[1L]?.title)
    }

    @Test
    fun `the channels asked for longest ago go first`() {
        val cache = NowPlaying(3)
        cache.show(1..3, mapOf(on(1), on(2), on(3)))
        cache.show(listOf(1))
        cache.show(listOf(4))
        assertEquals(setOf(1L, 3L), cache.programmes.value.keys)
        assertEquals(listOf(2), cache.show(1..4))
    }

    @Test
    fun `after a shift the rows keep their programmes until the new ones are there`() {
        val cache = NowPlaying(100)
        cache.show(1..3, mapOf(on(1), on(2)))
        val round = cache.round.value
        cache.askAgain()
        // The list is told, and nothing on it went blank.
        assertNotEquals(round, cache.round.value)
        assertEquals(setOf(1L, 2L), cache.programmes.value.keys)
        assertEquals(listOf(1, 2, 3), cache.show(1..3, mapOf(on(1, "Shifted"), on(2), on(3))))
        assertEquals(listOf("Shifted", "P2", "P3"), (1L..3L).map { cache.programmes.value[it]?.title })
        assertEquals(emptyList<Int>(), cache.show(1..3))
    }

    @Test
    fun `an answer from before a shift does not count, and its rows are asked again`() {
        val cache = NowPlaying(100)
        val (before, asked) = cache.claimMissing(channels(1..2), nowMs = 0)
        cache.askAgain()
        val (round, again) = cache.claimMissing(channels(1..2), nowMs = 0)
        assertEquals(listOf(1, 2), ids(again))
        cache.answered(asked, mapOf(on(1, "Old")), before)
        cache.release(asked, before)
        assertEquals(emptyMap<Long, XtEpgEntry>(), cache.programmes.value)
        // The new question is still open, so nobody has to ask it a second time.
        assertEquals(emptyList<Int>(), ids(cache.claimMissing(channels(1..2), nowMs = 0).second))
        cache.answered(again, mapOf(on(1, "New")), round)
        assertEquals("New", cache.programmes.value[1L]?.title)
    }

    @Test
    fun `another profile starts with nothing, also when an answer for the one before comes late`() {
        val cache = NowPlaying(100)
        cache.show(1..1, mapOf(on(1)))
        val round = cache.round.value
        val (before, asked) = cache.claimMissing(channels(1..2), nowMs = 0)
        cache.clear()
        cache.answered(asked, mapOf(on(2, "Old")), before)
        assertEquals(emptyMap<Long, XtEpgEntry>(), cache.programmes.value)
        assertNotEquals(round, cache.round.value)
        assertEquals(listOf(1, 2), cache.show(1..2))
    }

    @Test
    fun `what is being asked is not asked twice, unless no answer came`() {
        val cache = NowPlaying(10)
        val (round, first) = cache.claimMissing(channels(1..3), nowMs = 0)
        assertEquals(listOf(4), ids(cache.claimMissing(channels(2..4), nowMs = 0).second))
        cache.release(first, round)
        assertEquals(listOf(1, 2, 3), ids(cache.claimMissing(channels(1..3), nowMs = 0).second))
    }
}
