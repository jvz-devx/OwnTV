package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideVisitTest {
    @Test
    fun `a removed favourite stays listed, in its place`() {
        val visit = GuideVisit("fav", setOf(1, 2, 3))
        visit.keepPlaces(mapOf(3L to 0, 1L to 1, 2L to 2))
        assertEquals(setOf(1L, 2L, 3L), visit.listed(setOf(3, 2)))
        assertEquals(mapOf(3L to 0, 1L to 1, 2L to 2), visit.keepPlaces(mapOf(3L to 0, 2L to 1)))
    }

    @Test
    fun `a new favourite comes after the others`() {
        val visit = GuideVisit("fav", setOf(1, 2))
        visit.keepPlaces(mapOf(1L to 0, 2L to 1))
        assertEquals(mapOf(1L to 0, 2L to 1, 9L to 2), visit.keepPlaces(mapOf(9L to 0, 1L to 1, 2L to 2)))
        assertEquals(setOf(1L, 2L, 9L), visit.listed(setOf(1, 2, 9)))
    }
}
