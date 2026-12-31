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
        var loads = 0
            private set
        var rowsRead = 0
            private set

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ChannelEntity> {
            loads++
            val from = (params.key ?: 0).coerceAtLeast(0)
            val to = (from + params.loadSize).coerceAtMost(count).coerceAtLeast(from)
            val page = (from until to).map { channel(it.toLong()) }
            rowsRead += page.size
            return LoadResult.Page(
                page,
                prevKey = from.takeIf { it > 0 && page.isNotEmpty() },
                nextKey = to.takeIf { it < count },
                itemsBefore = from.coerceAtMost(count),
                itemsAfter = (count - to).coerceAtLeast(0),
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
    fun `a known place skips reading rows before the channel`() = runBlocking {
        val places = ChannelPlaces()
        val loaded = Stored(20_000)
        places.over(loaded).load(PagingSource.LoadParams.Refresh(17_950, 120, true))
        val hint = places.of(18_000L)
        assertEquals(18_000, hint)

        val stored = Stored(20_000)
        val window = stored.windowAround(2_000, hint = hint) { it.id == 18_000L }
        assertEquals((17_000L until 19_000L).toList(), ids(window))
        assertEquals(1, stored.loads)
        assertEquals(2_000, stored.rowsRead)
    }

    @Test
    fun `a slightly shifted hint still returns the exact centered window`() = runBlocking {
        // Hint too high (rows removed before center)
        val high = Stored(1_000)
        assertEquals((455L until 555L).toList(), ids(high.windowAround(100, hint = 520) { it.id == 505L }))
        assertEquals(2, high.loads)

        // Hint too low (rows inserted before center)
        val low = Stored(1_000)
        assertEquals((455L until 555L).toList(), ids(low.windowAround(100, hint = 490) { it.id == 505L }))
        assertEquals(2, low.loads)

        // Hint near start and end
        val nearStart = Stored(1_000)
        assertEquals((0L until 100L).toList(), ids(nearStart.windowAround(100, hint = 65) { it.id == 40L }))
        val nearEnd = Stored(1_000)
        assertEquals((949L until 1_000L).toList(), ids(nearEnd.windowAround(100, hint = 999) { it.id == 999L }))
        assertEquals(1, nearEnd.loads)
    }

    @Test
    fun `a stale hint falls back to scanning from the start`() = runBlocking {
        val far = Stored(1_000)
        assertEquals((455L until 555L).toList(), ids(far.windowAround(100, hint = 900) { it.id == 505L }))

        val pastEnd = Stored(1_000)
        assertEquals((455L until 555L).toList(), ids(pastEnd.windowAround(100, hint = 5_000) { it.id == 505L }))
    }

    @Test
    fun `without a target channel only the first window is read`() = runBlocking {
        val stored = Stored(20_000)
        val window = stored.windowAround(100, hint = null, isCenter = null)
        assertEquals((0L until 100L).toList(), ids(window))
        assertEquals(1, stored.loads)
        assertEquals(100, stored.rowsRead)
    }

    @Test
    fun `hinted window respects the 250000 row cutoff identically to an unhinted scan`() = runBlocking {
        // Exact hint at the last row before MAX_ROWS (249,999 in a 251,000-row list).
        val unhintedAtEdge = Stored(251_000).windowAround(2_000) { it.id == 249_999L }
        val hintedEdgeSource = Stored(251_000)
        val hintedAtEdge = hintedEdgeSource.windowAround(2_000, hint = 249_999) { it.id == 249_999L }
        assertEquals((248_999L..249_999L).toList(), ids(unhintedAtEdge))
        assertEquals(ids(unhintedAtEdge), ids(hintedAtEdge))
        assertEquals(1, hintedEdgeSource.loads)
        assertEquals(1_001, hintedEdgeSource.rowsRead)

        // Shifted target just beyond MAX_ROWS (250,005 with stale hint 249,999): neither path crosses the cutoff.
        val unhintedPastEdge = Stored(251_000).windowAround(2_000) { it.id == 250_005L }
        val hintedPastEdge = Stored(251_000).windowAround(2_000, hint = 249_999) { it.id == 250_005L }
        assertEquals((0L until 2_000L).toList(), ids(unhintedPastEdge))
        assertEquals(ids(unhintedPastEdge), ids(hintedPastEdge))
    }

    @Test
    fun `positionOfOrHint verifies a known place in one row before falling back`() = runBlocking {
        val exact = Stored(20_000)
        assertEquals(18_000, exact.positionOfOrHint(18_000L, hint = 18_000, idOf = { it.id }))
        assertEquals(1, exact.loads)
        assertEquals(1, exact.rowsRead)

        val shifted = Stored(5_000)
        assertEquals(2_500, shifted.positionOfOrHint(2_500L, hint = 2_495, idOf = { it.id }))

        val beyondCutoff = Stored(3_000)
        assertNull(beyondCutoff.positionOfOrHint(2_500L, hint = 2_500, idOf = { it.id }, maxRows = 2_000))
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
