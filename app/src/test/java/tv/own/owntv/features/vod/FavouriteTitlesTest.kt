package tv.own.owntv.features.vod

import org.junit.Assert.assertEquals
import org.junit.Test

class FavouriteTitlesTest {

    private fun keep(shown: List<Long>, fresh: List<Long>, vararg kept: Long) = keepInPlace(shown, fresh, kept.toSet()) { it }

    @Test
    fun `a title that is no favourite any more stays where it was`() {
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(1, 3), 2))
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(2, 3), 1))
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(1, 2), 3))
    }

    @Test
    fun `one that is made a favourite again does not jump to the front`() {
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(3, 1, 2), 3))
    }

    @Test
    fun `two in a row keep their order`() {
        assertEquals(listOf(1L, 2L, 3L, 4L), keep(shown = listOf(1, 2, 3, 4), fresh = listOf(1, 4), 2, 3))
    }

    @Test
    fun `the last favourite stays as well`() {
        assertEquals(listOf(1L), keep(shown = listOf(1), fresh = emptyList(), 1))
    }

    @Test
    fun `new favourites come in and others go when they were not touched here`() {
        assertEquals(listOf(9L, 1L, 2L), keep(shown = listOf(1, 2, 3), fresh = listOf(9, 1), 2))
    }

    @Test
    fun `without a touched title the list is the new one`() {
        assertEquals(listOf(3L, 1L), keep(shown = listOf(1, 2, 3), fresh = listOf(3, 1)))
        assertEquals(listOf(3L, 1L), keep(shown = emptyList(), fresh = listOf(3, 1), 7))
    }
}
