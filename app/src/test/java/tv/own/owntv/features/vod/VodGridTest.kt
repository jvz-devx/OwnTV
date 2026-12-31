package tv.own.owntv.features.vod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.live.LiveKey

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

    @Test
    fun `rail counts reject mismatched playlist or profile generations and reuse matching folders`() {
        val foldersA = mapOf<LiveKey, Int>(LiveKey.Folder(10L) to 5)
        val foldersB = mapOf<LiveKey, Int>(LiveKey.Folder(20L) to 9)
        val singlesA = mapOf<LiveKey, Int>(LiveKey.All to 5, LiveKey.Favorites to 1)
        val singlesB = mapOf<LiveKey, Int>(LiveKey.All to 9, LiveKey.Favorites to 2)

        // Playlist B folders arrived before playlist B totals -> must not mix with A totals.
        assertNull(mergeRailCounts(1L, listOf(2L), listOf(2L), foldersB, 1L, listOf(1L), singlesA))
        // Playlist B totals arrived before playlist B folders -> must not mix with A folders.
        assertNull(mergeRailCounts(1L, listOf(2L), listOf(1L), foldersA, 1L, listOf(2L), singlesB))
        // Profile switched to 2 on same playlist 1: old profile 1 totals rejected.
        assertNull(mergeRailCounts(2L, listOf(1L), listOf(1L), foldersA, 1L, listOf(1L), singlesA))
        // Matching profile 2 and playlist 1 merges cached foldersA with profile 2 totals.
        assertEquals(
            mapOf<LiveKey, Int>(LiveKey.Folder(10L) to 5, LiveKey.All to 9, LiveKey.Favorites to 2),
            mergeRailCounts(2L, listOf(1L), listOf(1L), foldersA, 2L, listOf(1L), singlesB),
        )
    }

    @Test
    fun `moved-out title leaves its origin folder once folder keys are paired with rules`() {
        val cust = SectionCustomizations(movedFromOrigin = mapOf("m:1" to "cat:10"))
        // Still visible in All, hidden from its origin folder when folderKeys supplies cat:10.
        assertTrue(isVodItemVisible(LiveKey.All, 10L, { "m:1" }, cust, emptySet(), mapOf(10L to "cat:10")))
        assertFalse(isVodItemVisible(LiveKey.Folder(10L), 10L, { "m:1" }, cust, emptySet(), mapOf(10L to "cat:10")))
        // Another title in the same folder stays visible.
        assertTrue(isVodItemVisible(LiveKey.Folder(10L), 10L, { "m:2" }, cust, emptySet(), mapOf(10L to "cat:10")))
    }

    @Test
    fun `visible window compares snapshots by reference identity without iterating elements`() {
        var reads = 0
        fun trackedList(): List<String?> = object : AbstractList<String?>() {
            override val size: Int = 10_000
            override fun get(index: Int): String? {
                reads++
                return null
            }
        }
        val first = trackedList()
        val second = trackedList()
        assertEquals(VisibleWindow(0, 15, first), VisibleWindow(0, 15, first))
        assertNotEquals(VisibleWindow(0, 15, first), VisibleWindow(0, 15, second))
        assertEquals(0, reads)
    }
}
