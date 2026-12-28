package tv.own.owntv.features.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.parser.XtEpgEntry

class NowPlayingTest {

    private fun channels(ids: Iterable<Int>) = ids.map { ChannelEntity(id = it.toLong(), sourceId = 1, name = "Ch $it", streamUrl = "http://x/$it.ts") }
    private fun on(id: Int, title: String = "P$id", stopMs: Long = 1_000) = id.toLong() to XtEpgEntry(title, null, 0, stopMs)
    private fun ids(rows: List<ChannelEntity>) = rows.map { it.id.toInt() }

    @Test
    fun `only what is not known yet is asked, also when there was no guide`() {
        val cache = NowPlaying(100)
        assertEquals(listOf(1, 2), ids(cache.missing(channels(1..2), nowMs = 0)))
        cache.answered(channels(1..2), mapOf(on(1)))
        assertEquals(listOf(3), ids(cache.missing(channels(1..3), nowMs = 0)))
        assertEquals(mapOf(on(1)), cache.programmes.value)
    }

    @Test
    fun `a programme that has ended is asked again, and stays until there is an answer`() {
        val cache = NowPlaying(100)
        cache.answered(channels(1..2), mapOf(on(1, stopMs = 500), on(2, stopMs = 900)))
        assertEquals(emptyList<Int>(), ids(cache.missing(channels(1..2), nowMs = 499)))
        assertEquals(listOf(1), ids(cache.missing(channels(1..2), nowMs = 500)))
        assertEquals("P1", cache.programmes.value[1L]?.title)
        cache.answered(channels(listOf(1)), emptyMap())
        assertEquals(setOf(2L), cache.programmes.value.keys)
    }

    @Test
    fun `the rows hear only of an answer that changes them`() {
        val cache = NowPlaying(100)
        cache.answered(channels(1..2), mapOf(on(1)))
        val shown = cache.programmes.value
        cache.answered(channels(1..5), mapOf(on(1)))
        assertSame(shown, cache.programmes.value)
        cache.answered(channels(listOf(1)), mapOf(on(1, "Next")))
        assertNotSame(shown, cache.programmes.value)
        // What a list was given before does not change under it.
        assertEquals("P1", shown[1L]?.title)
    }

    @Test
    fun `the channels asked for longest ago go first`() {
        val cache = NowPlaying(3)
        cache.answered(channels(1..3), mapOf(on(1), on(2), on(3)))
        cache.missing(channels(listOf(1)), nowMs = 0)
        cache.answered(channels(listOf(4)), emptyMap())
        assertEquals(setOf(1L, 3L), cache.programmes.value.keys)
        assertEquals(listOf(2), ids(cache.missing(channels(1..4), nowMs = 0)))
    }

    @Test
    fun `nothing is known after it is cleared`() {
        val cache = NowPlaying(3)
        cache.answered(channels(1..2), mapOf(on(1)))
        cache.clear()
        assertEquals(emptyMap<Long, XtEpgEntry>(), cache.programmes.value)
        assertEquals(listOf(1, 2), ids(cache.missing(channels(1..2), nowMs = 0)))
    }
}
