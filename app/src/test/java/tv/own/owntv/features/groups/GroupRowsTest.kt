package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupRowsTest {

    private val nl = GroupSection.Language("nl")

    private fun rows(sections: List<GroupSection?>, open: Boolean = false, offer: Boolean = true, matches: ((Int) -> Boolean)? = null) =
        groupRows(sections, matches, open, offer)

    @Test
    fun `every part gets one heading and the other languages one folded row`() {
        assertEquals(
            listOf(
                GroupRow.Entry(0),
                GroupRow.Heading(GroupSection.Favourites), GroupRow.Entry(1),
                GroupRow.Heading(nl), GroupRow.Entry(2), GroupRow.Entry(3),
                GroupRow.Others(open = false, groups = 2),
                GroupRow.Languages,
            ),
            rows(listOf(null, GroupSection.Favourites, nl, nl, GroupSection.Others, GroupSection.Others)),
        )
    }

    @Test
    fun `opened, the other languages follow their row`() {
        assertEquals(
            listOf(GroupRow.Heading(nl), GroupRow.Entry(0), GroupRow.Others(open = true, groups = 1), GroupRow.Entry(1), GroupRow.Languages),
            rows(listOf(nl, GroupSection.Others), open = true),
        )
    }

    @Test
    fun `with only other languages nothing is folded away`() {
        assertEquals(
            listOf(GroupRow.Entry(0), GroupRow.Others(open = true, groups = 1), GroupRow.Entry(1)),
            rows(listOf(null, GroupSection.Others), offer = false),
        )
    }

    @Test
    fun `until languages are chosen the question leads the groups`() {
        assertEquals(
            listOf(GroupRow.Entry(0), GroupRow.Languages, GroupRow.Heading(GroupSection.General), GroupRow.Entry(1), GroupRow.Entry(2)),
            rows(listOf(null, GroupSection.General, GroupSection.General)),
        )
    }

    @Test
    fun `a search shows matches from folded languages too, without headings`() {
        assertEquals(
            listOf(GroupRow.Entry(1), GroupRow.Entry(2)),
            rows(listOf(null, nl, GroupSection.Others), matches = { it >= 1 }),
        )
    }

    @Test
    fun `a list without groups is just its entries`() {
        assertEquals(listOf(GroupRow.Entry(0), GroupRow.Entry(1)), rows(listOf(null, null)))
    }
}
