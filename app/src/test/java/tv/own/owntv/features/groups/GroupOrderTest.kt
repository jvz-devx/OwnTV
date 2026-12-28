package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.customize.CustomCategory
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.MoveKind
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.pinnedAfterMove
import tv.own.owntv.core.customize.railCategories
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.model.MediaType

class GroupOrderTest {

    private val names = listOf("AR| News", "AR| Sport", "UK| Sport", "24/7", "NL| Sport", "TR| Ulusal", "NL| Algemeen")
    private val cats = names.mapIndexed { i, name ->
        CategoryEntity(id = i + 1L, sourceId = 1, mediaType = MediaType.LIVE, name = name, remoteId = "r$i")
    }

    private fun key(name: String) = CustomizeKeys.category(cats.first { it.name == name })

    private fun prefs(vararg languages: String, favourites: List<String> = emptyList()) =
        GroupPreferences(languages.toList(), mapOf(MediaType.LIVE to favourites.map(::key)))

    private fun rail(p: GroupPreferences, c: SectionCustomizations = SectionCustomizations(), alphabetical: Boolean = false) =
        cats.arrangedRail(c, kids = false, alphabetical = alphabetical, type = MediaType.LIVE, prefs = p)

    private fun List<ArrangedGroup<tv.own.owntv.core.customize.CustomizedCategory>>.names() = map { it.row.displayName }

    @Test
    fun `with nothing chosen the list is exactly the one core builds`() {
        val c = SectionCustomizations(
            customCategories = listOf(CustomCategory(id = "custom:x", name = "Mine")),
            categoryPositions = mapOf(key("TR| Ulusal") to 1),
        )
        for (alphabetical in listOf(false, true)) {
            assertEquals(cats.railCategories(c, kids = false, alphabetical = alphabetical), rail(GroupPreferences(), c, alphabetical).map { it.row })
        }
        assertEquals(setOf(GroupSection.General), rail(GroupPreferences(), c).map { it.section }.toSet())
    }

    @Test
    fun `the chosen languages come first in their order, the others last`() {
        val rail = rail(prefs("nl", "en"))
        assertEquals(listOf("NL| Sport", "NL| Algemeen", "UK| Sport", "24/7", "AR| News", "AR| Sport", "TR| Ulusal"), rail.names())
        assertEquals(GroupSection.Language("nl"), rail[0].section)
        assertEquals(GroupSection.General, rail[3].section)
        assertEquals(GroupSection.OtherLanguage("ar"), rail[4].section)
        assertEquals(GroupSection.OtherLanguage("tr"), rail[6].section)
    }

    @Test
    fun `A-Z sorts inside each part`() {
        assertEquals(
            listOf("NL| Algemeen", "NL| Sport", "24/7", "AR| News", "AR| Sport", "TR| Ulusal", "UK| Sport"),
            rail(prefs("nl"), alphabetical = true).names(),
        )
    }

    @Test
    fun `favourite groups lead in the user's order and are not repeated`() {
        val rail = rail(prefs("nl", favourites = listOf("NL| Algemeen", "UK| Sport")))
        assertEquals(listOf("NL| Algemeen", "UK| Sport", "NL| Sport", "24/7", "AR| News", "AR| Sport", "TR| Ulusal"), rail.names())
        assertEquals(listOf(GroupSection.Favourites, GroupSection.Favourites, GroupSection.Language("nl")), rail.take(3).map { it.section })
    }

    @Test
    fun `a renamed group keeps the language of the provider's name`() {
        val c = SectionCustomizations(categoryNames = mapOf(key("NL| Sport") to "My sport"))
        assertEquals("My sport", rail(prefs("nl"), c).first().row.displayName)
    }

    @Test
    fun `the other language with most groups leads the others, whatever comes first in the playlist`() {
        val rows = listOf("TR| Ulusal", "AR| News", "AR| Sport", "DE| Kino")
        val arranged = arrangeGroups(rows, key = { it }, language = { it.take(2).lowercase() }, positions = emptyMap(), favourites = emptyList(), languages = listOf("nl"))
        assertEquals(listOf("AR| News", "AR| Sport", "TR| Ulusal", "DE| Kino"), arranged.map { it.row })
    }

    @Test
    fun `the user's own categories come after the languages and before the groups without one`() {
        val c = SectionCustomizations(customCategories = listOf(CustomCategory(id = "custom:x", name = "Mine")))
        val rail = rail(prefs("nl"), c)
        assertEquals(listOf("NL| Sport", "NL| Algemeen", "Mine", "24/7"), rail.names().take(4))
        assertEquals(GroupSection.Own, rail[2].section)
    }

    @Test
    fun `a group moved by hand keeps its place and joins the part it was put in`() {
        val c = SectionCustomizations(categoryPositions = mapOf(key("TR| Ulusal") to 1))
        val rail = rail(prefs("nl"), c)
        assertEquals(listOf("NL| Sport", "TR| Ulusal", "NL| Algemeen"), rail.names().take(3))
        assertEquals(setOf(GroupSection.Language("nl")), rail.take(3).map { it.section }.toSet())
    }

    @Test
    fun `moving a group ends where it was dropped, with favourites above it`() {
        val p = prefs("nl", favourites = listOf("UK| Sport"))
        val moved = rail(p).beginMove(key("24/7"))!!.moved(MoveKind.TOP)!!
        val c = SectionCustomizations(categoryPositions = pinnedAfterMove(moved.keys, emptySet(), moved.carried))
        assertEquals(listOf("UK| Sport", "24/7", "NL| Sport", "NL| Algemeen"), rail(p, c).names().take(4))
    }

    @Test
    fun `a favourite group moves among the favourites only`() {
        val p = prefs("nl", favourites = listOf("UK| Sport", "NL| Algemeen"))
        val move = rail(p).beginMove(key("NL| Algemeen"))!!
        assertEquals(listOf("UK| Sport", "NL| Algemeen"), move.items)
        val up = move.moved(MoveKind.UP)!!
        assertEquals(listOf(key("NL| Algemeen"), key("UK| Sport")), reorderFavourites(p.favourites.getValue(MediaType.LIVE), up.keys))
        assertNull(rail(p).beginMove("custom:gone"))
    }

    @Test
    fun `a favourite of a switched-off playlist is kept when the visible ones are reordered`() {
        assertEquals(listOf("b", "a", "gone"), reorderFavourites(listOf("a", "gone", "b"), listOf("b", "a")))
    }
}
