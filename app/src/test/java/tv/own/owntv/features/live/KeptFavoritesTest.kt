package tv.own.owntv.features.live

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity

class KeptFavoritesTest {

    private fun channel(id: Long, name: String = "Ch $id") = ChannelEntity(
        id = id, sourceId = 1, categoryId = 10, name = name, streamUrl = "http://x/$id.ts", remoteId = "$id",
    )
    private fun list(vararg ids: Long) = ids.map { channel(it) }
    private fun ids(rows: List<ChannelEntity>) = rows.map { it.id }

    @Test
    fun `nothing touched shows what is stored`() {
        assertEquals(listOf(3L, 1L), ids(keepTouched(list(3, 1), list(1, 2, 3), emptySet())))
    }

    @Test
    fun `a removed favorite keeps its place`() {
        assertEquals(listOf(1L, 2L, 3L), ids(keepTouched(list(1, 3), list(1, 2, 3), setOf(2))))
        assertEquals(listOf(1L, 2L, 3L), ids(keepTouched(list(2, 3), list(1, 2, 3), setOf(1))))
        assertEquals(listOf(1L, 2L, 3L), ids(keepTouched(list(1, 2), list(1, 2, 3), setOf(3))))
    }

    @Test
    fun `several removed in a row stay in order, also when nothing is left`() {
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(keepTouched(list(1, 4), list(1, 2, 3, 4), setOf(2, 3))))
        assertEquals(listOf(1L, 2L), ids(keepTouched(emptyList(), list(1, 2), setOf(1, 2))))
    }

    @Test
    fun `one that got its heart back stays where it was, though it is stored on top`() {
        assertEquals(listOf(1L, 2L, 3L), ids(keepTouched(list(3, 1, 2), list(1, 2, 3), setOf(3))))
    }

    @Test
    fun `a kept row takes over what changed about the channel`() {
        val rows = keepTouched(listOf(channel(1), channel(2, "New name")), list(1, 2), setOf(2))
        assertEquals("New name", rows[1].name)
    }

    @Test
    fun `a channel that went for another reason is not kept`() {
        assertEquals(listOf(2L, 3L), ids(keepTouched(list(3), list(1, 2, 3), setOf(2))))
    }

    /** The favorites in the database: [rows] can change, and every change makes the sources over it old. */
    private class Stored(var rows: List<ChannelEntity>) : PagingSource<Int, ChannelEntity>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ChannelEntity> = LoadResult.Page(rows, null, null)
        override fun getRefreshKey(state: PagingState<Int, ChannelEntity>): Int? = null
    }
    private fun read(source: PagingSource<Int, ChannelEntity>) = runBlocking {
        ids((source.load(PagingSource.LoadParams.Refresh(null, 20, false)) as PagingSource.LoadResult.Page).data)
    }

    @Test
    fun `the row stays until the list is left`() {
        val kept = KeptFavorites()
        assertEquals(listOf(1L, 2L, 3L), read(kept.over(Stored(list(1, 2, 3)), "")))
        kept.touch(2)
        val after = kept.over(Stored(list(1, 3)), "")
        assertEquals(listOf(1L, 2L, 3L), read(after))
        kept.clear()
        assertTrue(after.invalid)
        assertEquals(listOf(1L, 3L), read(kept.over(Stored(list(1, 3)), "")))
    }

    @Test
    fun `a change in the database reaches the list`() {
        val stored = Stored(list(1))
        val source = KeptFavorites().over(stored, "")
        assertFalse(source.invalid)
        stored.invalidate()
        assertTrue(source.invalid)
    }

    @Test
    fun `a search has its own rows`() {
        val kept = KeptFavorites()
        read(kept.over(Stored(list(1, 2)), ""))
        kept.touch(2)
        assertEquals(listOf(1L), read(kept.over(Stored(list(1)), "one")))
        assertEquals(listOf(1L, 2L), read(kept.over(Stored(list(1)), "")))
    }
}
