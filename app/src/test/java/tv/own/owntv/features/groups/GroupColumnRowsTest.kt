package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.live.LiveRailItem

class GroupColumnRowsTest {

    private val nl = GroupSection.Language("nl")
    private val en = GroupSection.Language("en")
    private val ar = GroupSection.OtherLanguage("ar")
    private val tr = GroupSection.OtherLanguage("tr")

    private val lists = listOf(LiveRailItem(LiveKey.All), LiveRailItem(LiveKey.Favorites), LiveRailItem(LiveKey.History))

    private var nextId = 0L

    private fun group(title: String, section: GroupSection, id: Long = ++nextId) = LiveRailItem(LiveKey.Folder(id), title = title, section = section)

    private fun part(section: GroupSection, prefix: String, count: Int) = List(count) { group("$prefix| Group ${it + 1}", section) }

    /** The rows as short text: a heading "[nl 3]", closed "[nl 3 closed]". */
    private fun List<GroupColumnRow>.drawn(): List<String> = map { row ->
        when (row) {
            is GroupColumnRow.Group -> row.group.label ?: row.group.item.key.toString().substringAfterLast('$').substringBefore('@')
            is GroupColumnRow.Heading -> "[${name(row.section)} ${row.groups}${if (row.open) "" else " closed"}]"
            is GroupColumnRow.More -> "+${row.hidden} ${name(row.section)}"
            GroupColumnRow.Search -> "search"
            GroupColumnRow.Languages -> "languages"
        }
    }

    private fun name(section: GroupSection) = when (section) {
        is GroupSection.Language -> section.code
        is GroupSection.OtherLanguage -> section.code
        else -> section.toString()
    }

    private fun rows(items: List<LiveRailItem>, folds: GroupFolds = GroupFolds(), search: Boolean = false) =
        ColumnGroups(items).let { groupColumnRows(it, folds, search) }

    private fun List<GroupColumnRow>.at(id: String) = indexOfFirst { it.id == id }
    private fun List<GroupColumnRow>.of(item: LiveRailItem) = indexOfFirst { it is GroupColumnRow.Group && it.group.item.key == item.key }

    // Order

    @Test
    fun `favorites lead, then the favourite groups, then the other lists and the languages`() {
        val favourite = group("NL| Sport", GroupSection.Favourites)
        val own = LiveRailItem(LiveKey.Custom("custom:x"), title = "Mine", section = GroupSection.Own)
        val rows = rows(lists + favourite + part(nl, "NL", 2) + part(en, "UK", 1) + own + group("24/7", GroupSection.General) + part(ar, "AR", 2) + part(tr, "TR", 1), search = true)
        assertEquals(LiveKey.Favorites, (rows[0] as GroupColumnRow.Group).group.item.key)
        assertEquals("Sport", (rows[1] as GroupColumnRow.Group).group.label)
        assertEquals(listOf(LiveKey.All, LiveKey.History), rows.subList(2, 4).map { (it as GroupColumnRow.Group).group.item.key })
        assertEquals(
            listOf("[nl 2]", "Group 1", "Group 2", "[en 1]", "Group 1", "[Own 1]", "Mine", "[General 1]", "24/7", "search", "languages", "[Others 3 closed]"),
            rows.drawn().drop(4),
        )
    }

    @Test
    fun `every row has an id of its own`() {
        val items = lists + part(nl, "NL", 30) + part(ar, "AR", 3) + part(tr, "TR", 3)
        val rows = rows(items, GroupFolds(open = mapOf(GroupSection.Others to true, ar to true)), search = true)
        assertEquals(rows.size, rows.map { it.id }.toSet().size)
    }

    @Test
    fun `without chosen languages there is one plain list, led by the question which`() {
        val rows = rows(lists + part(GroupSection.General, "NL", 20)).drop(3)
        assertEquals(GroupColumnRow.Languages, rows[0])
        assertEquals(GroupColumnRow.Heading(GroupSection.General, open = true, groups = 20), rows[1])
        assertEquals(22, rows.size)
    }

    @Test
    fun `the country every group shares is said by the heading only`() {
        val same = ColumnGroups(part(GroupSection.General, "NL", 3))
        assertEquals("NL", same.plainCountry)
        assertEquals("Group 1", same.parts[0].groups[0].label)
        assertNull(ColumnGroups(part(GroupSection.General, "NL", 1) + part(GroupSection.General, "UK", 1)).plainCountry)
    }

    @Test
    fun `an empty playlist leaves the app's own lists`() {
        assertEquals(3, rows(lists, search = true).size)
        assertEquals(emptyList<GroupColumnRow>(), rows(emptyList()))
    }

    // Open and closed

    @Test
    fun `a language shows its first groups and says how many more there are`() {
        val rows = rows(part(nl, "NL", 13)).drawn()
        assertEquals("[nl 13]", rows[0])
        assertEquals("Group $GROUPS_SHOWN_FIRST", rows[GROUPS_SHOWN_FIRST])
        assertEquals("+5 nl", rows[GROUPS_SHOWN_FIRST + 1])
    }

    @Test
    fun `one group over the limit is shown instead of a row that says one more`() {
        assertEquals(1 + GROUPS_SHOWN_FIRST + 1, rows(part(nl, "NL", GROUPS_SHOWN_FIRST + 1)).count { it !is GroupColumnRow.Languages })
    }

    @Test
    fun `show more shows all of that language only`() {
        val rows = rows(part(nl, "NL", 13) + part(en, "UK", 12), GroupFolds().withAll(nl)).drawn()
        assertFalse("+5 nl" in rows)
        assertTrue("+4 en" in rows)
    }

    @Test
    fun `the user's own categories are never cut short`() {
        assertFalse(rows(part(nl, "NL", 1) + part(GroupSection.Own, "", 20)).any { it is GroupColumnRow.More })
    }

    @Test
    fun `closing a language leaves its heading, and opening it starts short again`() {
        val items = part(nl, "NL", 13) + part(ar, "AR", 1)
        val groups = ColumnGroups(items)
        val closed = GroupFolds().withAll(nl).with(nl, open = false)
        assertEquals(listOf("[nl 13 closed]", "languages", "[Others 1 closed]"), rows(items, closed).drawn())
        assertTrue("+5 nl" in rows(items, closed.with(nl, open = true)).drawn())
    }

    @Test
    fun `other languages opens to a closed heading per language`() {
        val items = part(nl, "NL", 1) + part(ar, "AR", 2) + part(tr, "TR", 1)
        val groups = ColumnGroups(items)
        val open = GroupFolds().with(GroupSection.Others, open = true)
        assertEquals(listOf("[Others 3]", "[ar 2 closed]", "[tr 1 closed]"), rows(items, open).drawn().takeLast(3))
        assertEquals(
            listOf("[Others 3]", "[ar 2]", "Group 1", "Group 2", "[tr 1 closed]"),
            rows(items, open.with(ar, open = true)).drawn().takeLast(5),
        )
    }

    @Test
    fun `with nothing but other languages they are not hidden behind one row`() {
        assertEquals(listOf("languages", "[Others 2]", "[ar 2 closed]"), rows(part(ar, "AR", 2)).drawn())
    }

    // The open group stays in sight

    @Test
    fun `the part of the open group opens and shows it`() {
        val items = part(nl, "NL", 20) + part(ar, "AR", 3)
        val groups = ColumnGroups(items)
        val deep = GroupFolds().showing(items[15].key, groups)
        assertTrue(nl in deep.all)
        val other = GroupFolds().showing(items[21].key, groups)
        assertTrue(rows(items, other).of(items[21]) >= 0)
        assertSame("nothing to change", deep, deep.showing(items[15].key, groups))
        assertEquals(GroupFolds(), GroupFolds().showing(items[2].key, groups))
        assertEquals(GroupFolds(), GroupFolds().showing(LiveKey.Folder(999), groups))
    }

    @Test
    fun `a part the user closed stays closed and its heading stands for the open group`() {
        val items = part(nl, "NL", 3) + part(ar, "AR", 3)
        val groups = ColumnGroups(items)
        val closed = GroupFolds().with(nl, open = false)
        assertEquals(closed, closed.showing(items[1].key, groups))
        val rows = groupColumnRows(groups, closed, offerSearch = false)
        assertEquals(rows.at("heading:nl"), openRowOf(rows, items[1].key, groups))
        assertEquals("folded away twice", rows.at("heading:others"), openRowOf(rows, items[4].key, groups))
        assertNull(openRowOf(rows, LiveKey.Folder(999), groups))
        assertNull(openRowOf(rows, null, groups))
    }

    @Test
    fun `another language that opened for the open group closes again, one the user opened stays`() {
        val items = part(nl, "NL", 3) + part(ar, "AR", 3) + part(tr, "TR", 3)
        val groups = ColumnGroups(items)
        keepGroupFoldsFor(101)
        keepGroupFoldsFor(102)
        val state = GroupColumnState(MediaType.LIVE)
        val inArabic = state.foldsShowing(items[4].key, groups)
        assertTrue(inArabic.isOpen(GroupSection.Others, groups) && inArabic.isOpen(ar, groups))
        assertEquals("nothing to remember", GroupFolds(), state.folds)
        assertTrue("it does not close under the user", state.foldsShowing(items[7].key, groups).isOpen(ar, groups))
        assertFalse(state.foldsShowing(items[0].key, groups).isOpen(GroupSection.Others, groups))

        state.foldsShowing(items[4].key, groups)
        state.toggle(GroupColumnRow.Heading(ar, open = true, groups = 3))
        assertFalse("closed by the user", state.foldsShowing(items[4].key, groups).isOpen(ar, groups))
        state.toggle(GroupColumnRow.Heading(tr, open = false, groups = 3))
        assertTrue(state.foldsShowing(items[0].key, groups).isOpen(tr, groups))
        keepGroupFoldsFor(101)
    }

    // Search

    @Test
    fun `a search finds folded groups and the app's lists by the name on screen`() {
        val hidden = group("AR| Sport", ar)
        val groups = ColumnGroups(lists + group("NL| Sport", nl) + group("NL| News", nl) + hidden)
        assertEquals(listOf("Sport", "Sport"), groupSearchRows(groups, "SPORT") { "list" }.drawn())
        assertEquals(3, groupSearchRows(groups, "lis") { "list" }.size)
        assertEquals(0, groupSearchRows(groups, "zzz") { "list" }.size)
    }

    // Moving

    @Test
    fun `a press goes round at both ends`() {
        assertEquals(9, stepRow(0, 10, down = false, held = false))
        assertEquals(0, stepRow(9, 10, down = true, held = false))
        assertEquals(5, stepRow(4, 10, down = true, held = false))
    }

    @Test
    fun `a key held down stops at the ends`() {
        assertEquals(0, stepRow(0, 10, down = false, held = true))
        assertEquals(9, stepRow(9, 10, down = true, held = true))
        assertEquals(3, stepRow(4, 10, down = false, held = true))
    }

    @Test
    fun `an empty list has nowhere to go`() {
        assertEquals(0, stepRow(0, 0, down = true, held = false))
        assertEquals(0, stepRow(0, 0, down = false, held = false))
    }

    // Focus after a change

    private fun LiveRailItem.favourite() = copy(section = GroupSection.Favourites)

    @Test
    fun `after a group becomes a favourite the focus is on the next group`() {
        val g = part(nl, "NL", 4)
        val old = rows(lists + g)
        val new = rows(lists + g[1].favourite() + g[0] + g[2] + g[3])
        assertEquals(new.of(g[2]), rowAfterChange(old, old.of(g[1]), new))
        // And once more from there.
        val third = rows(lists + g[1].favourite() + g[2].favourite() + g[0] + g[3])
        assertEquals(third.of(g[3]), rowAfterChange(new, new.of(g[2]), third))
    }

    @Test
    fun `after the last group of a part becomes a favourite the focus is on the one before`() {
        val g = part(nl, "NL", 3)
        val old = rows(lists + g)
        val new = rows(lists + g[2].favourite() + g[0] + g[1])
        assertEquals(new.of(g[1]), rowAfterChange(old, old.of(g[2]), new))
    }

    @Test
    fun `a favourite taken out leaves the focus on the next favourite`() {
        val g = part(nl, "NL", 3)
        val old = rows(lists + g[0].favourite() + g[1].favourite() + g[2])
        val new = rows(lists + g[1].favourite() + g[0] + g[2])
        assertEquals(new.of(g[1]), rowAfterChange(old, old.of(g[0]), new))
    }

    @Test
    fun `the last favourite taken out leaves the focus on Favorites`() {
        val g = part(nl, "NL", 2)
        val old = rows(lists + g[0].favourite() + g[1])
        val new = rows(lists + g[0] + g[1])
        assertEquals(0, rowAfterChange(old, old.of(g[0]), new))
    }

    @Test
    fun `a hidden group leaves the focus on the next one`() {
        val g = part(nl, "NL", 3)
        val old = rows(lists + g)
        val new = rows(lists + g[0] + g[2])
        assertEquals(new.of(g[2]), rowAfterChange(old, old.of(g[1]), new))
    }

    @Test
    fun `the focus stays on its row while the list around it changes`() {
        val g = part(nl, "NL", 3)
        val old = rows(lists + g)
        val new = rows(lists + part(nl, "NL", 2) + g)
        assertEquals(new.of(g[1]), rowAfterChange(old, old.of(g[1]), new))
    }

    @Test
    fun `after show more the focus is on the first group that was hidden`() {
        val g = part(nl, "NL", 13)
        val old = rows(g)
        val new = rows(g, GroupFolds().withAll(nl))
        assertEquals(new.of(g[GROUPS_SHOWN_FIRST]), rowAfterChange(old, old.at("more:nl"), new))
    }

    @Test
    fun `a list that became empty has the focus at its start`() {
        val old = rows(part(nl, "NL", 3))
        assertEquals(0, rowAfterChange(old, 2, emptyList()))
        assertEquals(0, rowAfterChange(emptyList(), 0, old))
    }

    // Scrolling: rows of 54 with 12 above a heading, 900 high

    private val long = lists + part(nl, "NL", 30) + part(en, "UK", 30) + part(ar, "AR", 5)
    private val longRows = rows(long, GroupFolds().withAll(nl).withAll(en))
    private val geometry = GroupColumnGeometry(longRows, 54, 12)

    /** The focused row is free of the edges and of the headings drawn at the bottom. */
    private fun assertInSight(i: Int, scroll: Int, geometry: GroupColumnGeometry = this.geometry) {
        val pinned = geometry.pinned(scroll, 900)
        val free = if (pinned.isEmpty()) 900 else 900 - pinned.size * 54 - 12
        assertTrue("row $i above the edge", geometry.top(i) >= scroll)
        assertTrue("row $i below the edge", i in pinned || geometry.top(i) + 54 - scroll <= free)
    }

    @Test
    fun `every row is in sight on the way down and up`() {
        var scroll = 0
        for (i in longRows.indices + longRows.indices.reversed()) {
            scroll = geometry.scrollFor(i, scroll, 900)
            assertInSight(i, scroll)
        }
        assertEquals(0, scroll)
    }

    @Test
    fun `going round lands in sight at once`() {
        assertInSight(longRows.lastIndex, geometry.scrollFor(longRows.lastIndex, 0, 900))
        assertEquals(geometry.height - 900, geometry.scrollFor(longRows.lastIndex, 0, 900))
        assertEquals(0, geometry.scrollFor(0, geometry.height - 900, 900))
    }

    @Test
    fun `the headings that are further down stay at the bottom, other languages always`() {
        val english = longRows.at("heading:en")
        val others = longRows.at("heading:others")
        assertEquals(listOf(english, others), geometry.pinned(0, 900))
        assertEquals(listOf(others), geometry.pinned(geometry.top(english) - 100, 900))
        assertEquals(emptyList<Int>(), geometry.pinned(geometry.height - 900, 900))
    }

    @Test
    fun `a list that fits does not scroll`() {
        val short = GroupColumnGeometry(rows(lists + part(nl, "NL", 2)), 54, 12)
        assertEquals(0, short.scrollFor(4, 0, 900))
        assertEquals(emptyList<Int>(), short.pinned(0, 900))
    }

    @Test
    fun `an opened part shows as much as fits, with its heading in sight`() {
        val others = longRows.at("heading:others")
        val open = rows(long + part(tr, "TR", 40), GroupFolds(mapOf(GroupSection.Others to true, tr to true)))
        val g = GroupColumnGeometry(open, 54, 12)
        val at = open.at("heading:others")
        val scroll = g.scrollToShowPart(at, 0, 900)
        assertEquals("a long part starts at the top", g.top(at), scroll)
        val small = open.at("heading:other-ar")
        assertInSight(small, g.scrollToShowPart(small, 0, 900), g)
        assertInSight(others, geometry.scrollToShowPart(others, 0, 900))
    }

    @Test
    fun `a scroll becomes a row and an offset and back`() {
        for (y in listOf(0, 1, 53, 54, 200, 1000, geometry.height - 900)) {
            val (item, offset) = geometry.itemAt(y)
            assertEquals(y, geometry.scrollOf(item, offset))
        }
        val empty = GroupColumnGeometry(emptyList(), 54, 12)
        assertEquals(0 to 0, empty.itemAt(100))
        assertEquals(0, empty.scrollFor(0, 0, 900))
    }

    @Test
    fun `a list of thousands of groups keeps every row in sight`() {
        val codes = List(40) { "x$it" }
        val items = lists + part(nl, "NL", 400) + codes.flatMap { part(GroupSection.OtherLanguage(it), "XX", 50) }
        val rows = rows(items, GroupFolds(open = (codes.map { GroupSection.OtherLanguage(it) } + GroupSection.Others).associateWith { true }, all = setOf(nl)))
        assertTrue(rows.size > 2_400)
        val g = GroupColumnGeometry(rows, 54, 12)
        var scroll = 0
        for (i in rows.indices) {
            scroll = g.scrollFor(i, scroll, 900)
            assertInSight(i, scroll, g)
        }
    }

    @Test
    fun `the count of a heading is short where the long one does not fit`() {
        assertEquals("132 groups", shortUnlessItFits("132 groups", "132", room = 10, width = String::length))
        assertEquals("132", shortUnlessItFits("132 groups", "132", room = 9, width = String::length))
    }
}
