package tv.own.owntv.features.live

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey

/**
 * The channel browser's right-hand list. Loads are released by hand on an unconfined scope, so the
 * order in which they finish is chosen by the test, not by timing.
 */
class LiveCategoryPeekTest {

    private fun channel(id: Long, category: Long = 10) = ChannelEntity(
        id = id, sourceId = 1, categoryId = category, name = "Ch $id",
        streamUrl = "http://x/$id.ts", remoteId = "$id",
    )

    private val zap = listOf(channel(1), channel(2))
    private val news = LiveKey.Folder(20)
    private val sport = LiveKey.Folder(30)
    private fun peek() = LiveCategoryPeek(CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun `opens on the CH± list`() {
        val p = peek()
        p.start(zap, LiveKey.Folder(10))
        assertEquals(zap, p.channels.value)
        assertEquals(LiveKey.Folder(10), p.key.value)
    }

    @Test
    fun `a category shows once loaded`() {
        val p = peek()
        p.start(zap, null)
        val gate = CompletableDeferred<List<ChannelEntity>>()
        p.load(news) { gate.await() }
        assertEquals(zap, p.channels.value) // nothing changes before the load lands
        gate.complete(listOf(channel(5, 20)))
        assertEquals(listOf(5L), p.channels.value.map { it.id })
        assertEquals(news, p.key.value)
    }

    @Test
    fun `a newer pick wins even when the older load lands last`() {
        val p = peek()
        p.start(zap, null)
        val slow = CompletableDeferred<List<ChannelEntity>>()
        // An older load that ignores cancellation, as a database read already under way would.
        p.load(news) { withContext(NonCancellable) { slow.await() } }
        p.load(sport) { listOf(channel(7, 30)) }
        slow.complete(listOf(channel(5, 20)))
        assertEquals(listOf(7L), p.channels.value.map { it.id })
        assertEquals(sport, p.key.value)
    }

    @Test
    fun `an empty category shows as empty`() {
        val p = peek()
        p.start(zap, null)
        p.load(news) { emptyList() }
        assertEquals(emptyList<ChannelEntity>(), p.channels.value)
        assertEquals(news, p.key.value)
    }

    @Test
    fun `each category remembers its focused channel, else the playing one`() {
        val p = peek()
        p.start(zap, null)
        assertEquals(2L, p.entryChannel(playingId = 2))
        p.rememberFocus(1)
        p.load(news) { listOf(channel(5, 20), channel(6, 20)) }
        assertEquals(2L, p.entryChannel(playingId = 2))
        p.rememberFocus(6)
        p.start(zap, null)
        assertEquals(1L, p.entryChannel(playingId = 2))
        p.load(news) { listOf(channel(5, 20), channel(6, 20)) }
        assertEquals(6L, p.entryChannel(playingId = 2))
    }

    @Test
    fun `a shown folder locked while open goes back to the CH± list`() {
        val p = peek()
        p.start(zap, LiveKey.Folder(10))
        p.load(news) { listOf(channel(5, 20)) }
        p.dropCategories(setOf(20))
        assertEquals(zap, p.channels.value)
        assertEquals(LiveKey.Folder(10), p.key.value)
    }

    @Test
    fun `the CH± list is let go when the browser closes, a group that was read stays`() {
        val p = peek()
        p.start(zap, LiveKey.Folder(10))
        p.close()
        assertEquals(emptyList<ChannelEntity>(), p.channels.value)
        assertNull(p.key.value)

        p.start(zap, LiveKey.Folder(10))
        p.load(news) { listOf(channel(5, 20)) }
        p.close()
        assertEquals(listOf(5L), p.channels.value.map { it.id })
        assertEquals(news, p.key.value)
        p.dropCategories(setOf(20))
        assertEquals(emptyList<ChannelEntity>(), p.channels.value)
    }

    @Test
    fun `a group still being read when the browser closes comes in place of the CH± list`() {
        val p = peek()
        val gate = CompletableDeferred<List<ChannelEntity>>()
        p.open(zap, news, playingFolder = 20) { gate.await() }
        p.close()
        gate.complete(listOf(channel(5, 20)))
        assertEquals(listOf(5L), p.channels.value.map { it.id })
    }

    @Test
    fun `a mixed list loses only the locked folder's channels`() {
        val p = peek()
        p.start(zap, null)
        p.load(LiveKey.Favorites) { listOf(channel(5, 20), channel(6, 30)) }
        p.dropCategories(setOf(20))
        assertEquals(listOf(6L), p.channels.value.map { it.id })
        assertEquals(LiveKey.Favorites, p.key.value)
    }

    @Test
    fun `the whole group is read after a typed number`() {
        val group = (1L..400L).map { channel(it) }
        val tuned = group[299]
        val window = group.subList(249, 350)
        var playing = 900L
        val list = LiveZapList(
            scope = CoroutineScope(Dispatchers.Unconfined),
            playingChannelId = { playing },
            loadForChannel = { group },
            loadWindowAround = { window },
            categoryName = { "Sports" },
        )
        list.armFromBrowse(listOf(channel(900, 90), channel(901, 90)), title = null, key = LiveKey.Favorites, categoryId = null)
        runBlocking { list.directTune(playing, tuned) { playing = it.id } }
        assertEquals(window, list.channels.value)

        val p = peek()
        val gate = CompletableDeferred<List<ChannelEntity>>()
        p.open(list.channels.value, list.key.value, tuned.categoryId) { key -> assertEquals(LiveKey.Folder(10), key); gate.await() }
        assertEquals(window, p.channels.value) // something to see at once
        assertFalse(p.whole)
        gate.complete(group)
        assertEquals(group, p.channels.value)
        assertEquals(LiveKey.Folder(10), p.key.value)
        assertTrue(p.whole)
    }

    @Test
    fun `a list without a key does not stand under the name of a group`() {
        val p = peek()
        val gate = CompletableDeferred<List<ChannelEntity>>()
        p.open(listOf(channel(1), channel(5, 20), channel(2)), zapKey = null, playingFolder = 20) { gate.await() }
        assertEquals(news, p.key.value)
        assertEquals(listOf(5L), p.channels.value.map { it.id })
        gate.complete(listOf(channel(4, 20), channel(5, 20)))
        assertEquals(listOf(4L, 5L), p.channels.value.map { it.id })
    }

    @Test
    fun `a list without a key or a group stays as it is`() {
        val p = peek()
        p.open(zap, zapKey = null, playingFolder = null) { throw AssertionError("nothing to load") }
        assertEquals(zap, p.channels.value)
        assertNull(p.key.value)
    }

    @Test
    fun `a group that cannot be read keeps the CH± list`() {
        val p = peek()
        p.open(zap, LiveKey.Folder(10), playingFolder = 10) { emptyList() }
        assertEquals(zap, p.channels.value)
        assertFalse(p.whole)
    }

    @Test
    fun `going into the shown group drops the load of one that was only passed`() {
        val p = peek()
        p.load(news) { listOf(channel(5, 20)) }
        val slow = CompletableDeferred<List<ChannelEntity>>()
        p.load(sport) { withContext(NonCancellable) { slow.await() } }
        assertTrue(p.staysOn(news))
        slow.complete(listOf(channel(7, 30)))
        assertEquals(news, p.key.value)
        assertFalse(p.staysOn(sport))
    }

    @Test
    fun `a group on its way is not read again, a part of one is`() {
        val p = peek()
        val gate = CompletableDeferred<List<ChannelEntity>>()
        p.open(zap, news, playingFolder = 20) { gate.await() }
        assertTrue(p.staysOn(news))
        p.load(sport) { listOf(channel(7, 30)) }
        p.start(zap, news)
        assertFalse(p.staysOn(news))
    }
}
