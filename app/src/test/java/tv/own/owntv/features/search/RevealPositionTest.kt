package tv.own.owntv.features.search

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevealPositionTest {

    /** A list of [count] items with their place as id, read by offset as Room does it. */
    private class Stored(private val count: Int) : PagingSource<Int, Long>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Long> {
            val from = params.key ?: 0
            val to = (from + params.loadSize).coerceAtMost(count)
            return LoadResult.Page((from until to).map { it.toLong() }, prevKey = null, nextKey = to.takeIf { it < count })
        }
        override fun getRefreshKey(state: PagingState<Int, Long>): Int? = null
    }

    private fun positionIn(count: Int, id: Long) = runBlocking { Stored(count).positionOf(id, { it }) }

    @Test
    fun `finds an item on the first page and on a later one`() {
        assertEquals(0, positionIn(5_000, 0))
        assertEquals(3_456, positionIn(5_000, 3_456))
        assertEquals(4_999, positionIn(5_000, 4_999))
    }

    @Test
    fun `an item that is not in the list has no place`() {
        assertNull(positionIn(5_000, 5_000))
        assertNull(positionIn(0, 1))
    }

    @Test
    fun `finds an item far down the list of a very large playlist`() {
        assertEquals(60_000, positionIn(100_000, 60_000))
        assertEquals(99_999, positionIn(100_000, 99_999))
    }
}
