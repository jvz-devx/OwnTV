package tv.own.owntv.features.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeMovesTest {

    private val row = HomeShape("row", List(10) { "r$it" }, width = 296f, gap = 4f, height = 258f)
    private val grid = HomeShape("grid", List(5) { "g$it" }, width = 410f, gap = 6f, height = 212f, columns = 3)
    private val shapes = listOf(row, grid, row.copy(id = "last"))

    @Test
    fun aGridIsWalkedRowByRow() {
        assertEquals(HomeStep.Inside(3), homeStep(shapes, 1, 0, down = true))
        // The second row is shorter: its last item is still reached from the third column.
        assertEquals(HomeStep.Inside(4), homeStep(shapes, 1, 2, down = true))
        assertEquals(HomeStep.Inside(1), homeStep(shapes, 1, 4, down = false))
        assertEquals(HomeStep.Section(2), homeStep(shapes, 1, 3, down = true))
        assertEquals(HomeStep.Section(0), homeStep(shapes, 1, 1, down = false))
    }

    @Test
    fun theEndsAreEdges() {
        assertEquals(HomeStep.Edge, homeStep(shapes, 0, 4, down = false))
        assertEquals(HomeStep.Edge, homeStep(shapes, 2, 4, down = true))
    }

    @Test
    fun theFocusLandsStraightBelow() {
        assertEquals(1, landing(grid, row.middle(2, 0f), down = true, scroll = 0f))
        assertEquals(4, landing(grid, row.middle(3, 0f), down = false, scroll = 0f))
        assertEquals(3, landing(grid, 0f, down = false, scroll = 0f))
        // A row that is scrolled keeps its place, so the item that is now under the focus is the one.
        assertEquals(6, landing(row, grid.middle(1, 0f), down = false, scroll = 1300f))
        assertEquals(9, landing(row, 1200f, down = true, scroll = 5000f))
    }

    @Test
    fun thePageStopsAtAHeading() {
        val heights = listOf(258, 212, 258, 386, 386)
        fun top(now: Int, target: Int) = snapTop(now, target, room = 856) { heights[it] }
        assertEquals(0, top(0, 2))
        // 258 + 212 + 258 + 386 does not fit, 212 + 258 + 386 just does.
        assertEquals(1, top(0, 3))
        assertEquals(3, top(1, 4))
        assertEquals(2, top(3, 2))
        // A section that does not fit at all still has its heading on top.
        assertEquals(1, snapTop(0, 1, room = 100) { 300 })
    }

    @Test
    fun theFocusFollowsItsItemAndElseItsPlace() {
        assertEquals(1 to 2, locate(shapes, HomeSpot("grid", 1, "g2", 0)))
        assertEquals(1 to 4, locate(shapes, HomeSpot("grid", 1, "gone", 7)))
        assertEquals(2 to 0, locate(shapes, HomeSpot("gone", 5, "x", 3)))
        assertEquals(0 to 0, locate(shapes, null))
        assertNull(locate(emptyList(), null))
    }
}
