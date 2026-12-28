package tv.own.owntv.features.shell.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RowsNearTest {

    @Test
    fun `the rows around the screen have their programmes before they are on it`() {
        for (first in 0 until 20_000) {
            val near = rowsNear(first, 20_000)
            assertTrue(near.first <= (first - 200).coerceAtLeast(0))
            assertTrue(near.last >= (first + 200).coerceAtMost(19_999))
            assertTrue(near.first >= 0 && near.last < 20_000)
        }
    }

    @Test
    fun `it is never more than a small part of a long list`() {
        assertEquals(500, (0 until 20_000).maxOf { rowsNear(it, 20_000).count() })
        assertEquals(0..29, rowsNear(12, 30))
    }

    @Test
    fun `steps within a block ask for the same rows`() {
        assertEquals(rowsNear(700, 20_000), rowsNear(799, 20_000))
        assertEquals(600..1_099, rowsNear(800, 20_000))
    }
}
