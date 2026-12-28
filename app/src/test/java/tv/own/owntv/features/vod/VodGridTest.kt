package tv.own.owntv.features.vod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VodGridTest {

    @Test
    fun `five posters fill the main part`() {
        val grid = posterGrid(1220f)
        assertEquals(5, grid.columns)
        assertEquals(223.2f, grid.width, 0.01f)
        assertEquals(317f, grid.height, 0.1f)
    }

    @Test
    fun `rounding on the way to pixels does not cost a column`() {
        assertEquals(5, posterGrid(1218.5f).columns)
    }

    @Test
    fun `another width has other columns and is filled as well`() {
        val wide = posterGrid(1500f)
        assertEquals(6, wide.columns)
        assertEquals(1500f, wide.width * 6 + POSTER_GAP * 5, 0.01f)
        assertEquals(1, posterGrid(100f).columns)
    }

    @Test
    fun `up from the first row and start from the first column leave the grid`() {
        assertNull(gridStep(3, 5, 12, GridMove.Up))
        assertNull(gridStep(5, 5, 12, GridMove.Start))
        assertEquals(1, gridStep(6, 5, 12, GridMove.Up))
        assertEquals(5, gridStep(6, 5, 12, GridMove.Start))
    }

    @Test
    fun `down reaches a last row that is not full from every column`() {
        assertEquals(11, gridStep(6, 5, 12, GridMove.Down))
        assertEquals(11, gridStep(9, 5, 12, GridMove.Down))
        assertEquals(10, gridStep(10, 5, 12, GridMove.Down))
    }

    @Test
    fun `end stops at the last column and at the last title`() {
        assertEquals(4, gridStep(3, 5, 12, GridMove.End))
        assertEquals(4, gridStep(4, 5, 12, GridMove.End))
        assertEquals(11, gridStep(11, 5, 12, GridMove.End))
    }

    @Test
    fun `a list is a grid of one column`() {
        assertNull(gridStep(2, 1, 5, GridMove.Start))
        assertEquals(2, gridStep(2, 1, 5, GridMove.End))
        assertEquals(3, gridStep(2, 1, 5, GridMove.Down))
    }

    @Test
    fun `the list scrolls only as far as it has to`() {
        assertEquals(0, scrollToShow(top = 100, height = 200, room = 10, start = 0, end = 500))
        assertEquals(20, scrollToShow(top = 310, height = 200, room = 10, start = 0, end = 500))
        assertEquals(-60, scrollToShow(top = -50, height = 200, room = 10, start = 0, end = 500))
    }
}
