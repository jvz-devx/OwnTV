package tv.own.owntv.features.live

import androidx.paging.ItemSnapshotList
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey

class LiveListRowsTest {

    private fun channel(id: Long, category: Long = 10) = ChannelEntity(
        id = id, sourceId = 1, categoryId = category, name = "Ch $id", streamUrl = "http://x/$id.ts", remoteId = "$id",
    )
    private fun ids(rows: List<ChannelEntity>) = rows.map { it.id }

    /** A list of [count] channels, read by offset as Room does it. */
    private inner class Stored(private val count: Int) : PagingSource<Int, ChannelEntity>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ChannelEntity> {
            val from = params.key ?: 0
            val to = (from + params.loadSize).coerceAtMost(count)
            return LoadResult.Page(
                (from until to).map { channel(it.toLong()) },
                prevKey = from.takeIf { it > 0 }, nextKey = to.takeIf { it < count }, itemsBefore = from, itemsAfter = count - to,
            )
        }
        override fun getRefreshKey(state: PagingState<Int, ChannelEntity>): Int? = 7
    }

    @Test
    fun `a row counts the rows above it that are not loaded`() {
        val rows = ItemSnapshotList(placeholdersBefore = 200, placeholdersAfter = 50, items = listOf("a", "b", "c"))
        assertEquals(201, rows.rowOf { it == "b" })
        assertEquals("b", rows[201])
        assertEquals(-1, rows.rowOf { it == "x" })
    }

    @Test
    fun `a long list is read around the channel that plays`() = runBlocking {
        val window = Stored(1_000).windowAround(100) { it.id == 505L }
        assertEquals((455L until 555L).toList(), ids(window))
    }

    @Test
    fun `near an end the window holds what there is`() = runBlocking {
        assertEquals((0L until 100L).toList(), ids(Stored(1_000).windowAround(100) { it.id == 0L }))
        assertEquals((949L until 1_000L).toList(), ids(Stored(1_000).windowAround(100) { it.id == 999L }))
        assertEquals((0L until 30L).toList(), ids(Stored(30).windowAround(100) { it.id == 12L }))
    }

    @Test
    fun `without that channel it is the start of the list`() = runBlocking {
        assertEquals((0L until 100L).toList(), ids(Stored(1_000).windowAround(100) { false }))
        assertEquals(emptyList<Long>(), ids(Stored(0).windowAround(100) { false }))
    }

    @Test
    fun `the place of a channel is the one in the query`() = runBlocking {
        val places = ChannelPlaces()
        val source = places.over(Stored(1_000))
        source.load(PagingSource.LoadParams.Refresh(240, 120, true))
        assertEquals(300, places.of(300))
        assertNull(places.of(10))
        places.clear()
        assertNull(places.of(300))
    }

    @Test
    fun `a change in the database reaches the list, both ways`() {
        val stored = Stored(1)
        val over = ChannelPlaces().over(stored)
        stored.invalidate()
        assertTrue(over.invalid)
        val other = Stored(1)
        ChannelPlaces().over(other).invalidate()
        assertTrue(other.invalid)
    }

    @Test
    fun `hidden, moved and renamed channels are as in Live TV`() {
        fun key(id: Long) = CustomizeKeys.channel(channel(id))
        val cust = SectionCustomizations(
            hiddenItems = mapOf(key(1) to "Ch 1"),
            itemNames = mapOf(key(2) to "Mine"),
            movedFromOrigin = mapOf(key(3) to "folder", key(4) to "elsewhere"),
        )
        val all = listOf(channel(1), channel(2), channel(3), channel(4))
        val folder = all.asListed(LiveKey.Folder(10), cust, emptySet(), folderKey = "folder")
        assertEquals(listOf(2L, 4L), ids(folder))
        assertEquals("Mine", folder.first().name)
        assertEquals(listOf(2L, 3L, 4L), ids(all.asListed(LiveKey.All, cust, emptySet())))
    }

    @Test
    fun `a favorite stays when its folder is hidden, not when it is locked`() {
        val all = listOf(channel(1, category = 10), channel(2, category = 20), channel(3, category = 30))
        // A locked folder is among the hidden ones as well.
        val hidden = setOf(20L, 30L)
        val cust = SectionCustomizations(sealedCategories = setOf("locked"), sealedCategoryIds = setOf(30L))
        assertEquals(listOf(1L, 2L), ids(all.asListed(LiveKey.Favorites, cust, hidden)))
        assertEquals(listOf(1L), ids(all.asListed(LiveKey.All, cust, hidden)))
    }
}
