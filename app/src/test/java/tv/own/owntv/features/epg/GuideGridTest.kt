package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import tv.own.owntv.core.database.entity.EpgProgrammeEntity

class GuideGridTest {

    private fun prog(start: Long, stop: Long, id: Long = start) =
        EpgProgrammeEntity(id = id, sourceId = 1, epgChannelId = "c", startMs = start, stopMs = stop, title = "P$id")

    private data class DrawnCell(val id: Long, val from: Long, val to: Long)

    /** Reference linear walk matching the previous GuideCells loop. */
    private fun linearCells(programmes: List<EpgProgrammeEntity>, view: Long, viewEnd: Long): List<DrawnCell> {
        val out = ArrayList<DrawnCell>()
        var until = view
        for (p in programmes) {
            if (p.startMs >= viewEnd) break
            val from = maxOf(p.startMs, until)
            if (p.stopMs <= from) continue
            until = p.stopMs
            out += DrawnCell(p.id, from, p.stopMs)
        }
        return out
    }

    /** Binary-search walk matching the new GuideCells loop. */
    private fun indexedCells(programmes: List<EpgProgrammeEntity>, view: Long, viewEnd: Long): Pair<List<DrawnCell>, Boolean> {
        val prefix = programmePrefixMaxStops(programmes)
        val firstVisible = firstProgrammeEndingAfter(prefix, view)
        val out = ArrayList<DrawnCell>()
        var until = view
        var i = firstVisible
        while (i < programmes.size) {
            val p = programmes[i]
            if (p.startMs >= viewEnd) break
            val from = maxOf(p.startMs, until)
            if (p.stopMs > from) {
                until = p.stopMs
                out += DrawnCell(p.id, from, p.stopMs)
            }
            i++
        }
        val empty = firstVisible >= programmes.size || programmes[firstVisible].startMs >= viewEnd
        return out to empty
    }

    @Test
    fun `binary search matches linear scan across contiguous schedule, gaps and boundaries`() {
        val progs = listOf(
            prog(0, 60, 1),
            prog(60, 120, 2),
            // Gap from 120 to 200
            prog(200, 260, 3),
            prog(260, 300, 4),
            // Gap from 300 to 500
            prog(500, 600, 5),
        )
        for (view in listOf(-30L, 0L, 59L, 60L, 120L, 150L, 199L, 200L, 299L, 300L, 400L, 550L, 600L, 700L)) {
            val viewEnd = view + 150L
            val (cells, empty) = indexedCells(progs, view, viewEnd)
            assertEquals("view=$view", linearCells(progs, view, viewEnd), cells)
            assertEquals("empty view=$view", progs.none { it.stopMs > view && it.startMs < viewEnd }, empty)
        }
    }

    @Test
    fun `overlapping long earlier programme is still found by prefix max stops`() {
        // P1 spans 0..500, shadowing P2..P4 which end earlier; P5 starts after view.
        val progs = listOf(
            prog(0, 500, 1),
            prog(60, 120, 2),
            prog(120, 180, 3),
            prog(180, 240, 4),
            prog(300, 600, 5),
            prog(600, 700, 6),
        )
        for (view in listOf(0L, 100L, 200L, 250L, 450L, 500L, 550L, 650L, 700L)) {
            val viewEnd = view + 200L
            val (cells, empty) = indexedCells(progs, view, viewEnd)
            assertEquals("view=$view", linearCells(progs, view, viewEnd), cells)
            assertEquals("empty view=$view", progs.none { it.stopMs > view && it.startMs < viewEnd }, empty)
        }
    }

    @Test
    fun `same start time with different stop times matches linear draw order`() {
        val progs = listOf(
            prog(100, 300, 1),
            prog(100, 150, 2),
            prog(150, 200, 3),
            prog(250, 350, 4),
        )
        for (view in listOf(0L, 100L, 120L, 150L, 200L, 280L, 300L, 350L)) {
            val viewEnd = view + 120L
            val (cells, empty) = indexedCells(progs, view, viewEnd)
            assertEquals("view=$view", linearCells(progs, view, viewEnd), cells)
            assertEquals("empty view=$view", progs.none { it.stopMs > view && it.startMs < viewEnd }, empty)
        }
    }

    @Test
    fun `empty list reports empty and finds no programme`() {
        val prefix = programmePrefixMaxStops(emptyList())
        assertEquals(0, firstProgrammeEndingAfter(prefix, 100L))
        assertEquals(0, firstProgrammeStartingAfter(emptyList(), 100L))
        assertNull(programmeAtIndexed(emptyList(), prefix, 100L))
    }

    @Test
    fun `indexed programmeAt matches linear programmeAt across overlaps and gaps`() {
        val progs = listOf(
            prog(10, 200, 1),
            prog(50, 100, 2),
            prog(100, 150, 3),
            // gap 200..250
            prog(250, 300, 4),
            prog(280, 350, 5),
        )
        val prefix = programmePrefixMaxStops(progs)
        for (t in 0L..380L step 10L) {
            val expected = programmeAt(progs, t)
            val actual = programmeAtIndexed(progs, prefix, t)
            if (expected == null) assertNull("t=$t", actual) else assertSame("t=$t", expected, actual)
        }
    }

    @Test
    fun `gap bounds match linear lastOrNull and firstOrNull`() {
        val progs = listOf(
            prog(0, 100, 1),
            prog(10, 60, 2),
            // gap 100..200
            prog(200, 300, 3),
            // gap 300..500
            prog(500, 600, 4),
        )
        val prefix = programmePrefixMaxStops(progs)
        val view = 50L
        val viewEnd = 550L
        for (cursor in listOf(-10L, 120L, 199L, 300L, 450L, 600L, 800L)) {
            assertNull("cursor=$cursor must be in a gap", programmeAtIndexed(progs, prefix, cursor))
            val expectedFrom = progs.lastOrNull { it.stopMs <= cursor }?.stopMs ?: view
            val expectedTo = progs.firstOrNull { it.startMs > cursor }?.startMs ?: (viewEnd + HALF_HOUR_MS)
            val nextIdx = firstProgrammeStartingAfter(progs, cursor)
            assertEquals("from cursor=$cursor", expectedFrom, guideGapStart(progs, cursor, view, nextIdx))
            assertEquals("to cursor=$cursor", expectedTo, guideGapEnd(progs, viewEnd, nextIdx))
        }
    }

    @Test
    fun `mark flags pack and count all combinations without allocation`() {
        for (rec in listOf(false, true)) {
            for (rem in listOf(false, true)) {
                for (rep in listOf(false, true)) {
                    val flags = guideMarkFlags(rec, rem, rep)
                    val expectedCount = (if (rec) 1 else 0) + (if (rem) 1 else 0) + (if (rep) 1 else 0)
                    assertEquals(expectedCount, guideMarkCount(flags))
                    assertEquals(rec, (flags and GUIDE_MARK_REC) != 0)
                    assertEquals(rem, (flags and GUIDE_MARK_REMINDER) != 0)
                    assertEquals(rep, (flags and GUIDE_MARK_REPLAY) != 0)
                }
            }
        }
    }
}
