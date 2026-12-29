package tv.own.owntv.features.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.dao.TrendingCatalogRow
import tv.own.owntv.core.sports.SportsConfig
import tv.own.owntv.features.home.bestVersion

class WatchedLanguagesTest {

    private val dutchApp = WatchedLanguages(emptyList(), "nl")

    @Test
    fun `without a choice the app's language and English`() {
        assertEquals(0, dutchApp.rank("nl"))
        assertEquals(1, dutchApp.rank("en"))
        assertEquals("not known stays, after the rest", 2, dutchApp.rank(null))
        assertNull(dutchApp.rank("ar"))
        assertNull(dutchApp.rank("de"))
        assertEquals("an English app has one language", 1, WatchedLanguages(emptyList(), "en").rank(null))
    }

    @Test
    fun `with a choice only the chosen languages, in their order`() {
        val chosen = WatchedLanguages(listOf("tr", "nl"), "nl")
        assertEquals(0, chosen.rank("tr"))
        assertEquals(1, chosen.rank("nl"))
        assertNull(chosen.rank("en"))
    }

    @Test
    fun `a country with several languages`() {
        assertNotNull("Belgium is also Dutch", dutchApp.rank("BE"))
        assertNull(WatchedLanguages(listOf("ar"), "nl").rank("BE"))
        assertNotNull(WatchedLanguages(listOf("BE"), "en").rank("fr"))
        assertNull(dutchApp.rank("142"))
    }

    @Test
    fun `the language of a title`() {
        assertEquals("nl", WatchedLanguages.of("NL| The Quiet Harbor", "Movies"))
        assertEquals("ar", WatchedLanguages.of("The Quiet Harbor", "AR| FILMS"))
        assertEquals("en", WatchedLanguages.of("US| The Quiet Harbor", null))
        assertEquals("ar", WatchedLanguages.of("ميناء هادئ", "Movies"))
        assertNull(WatchedLanguages.of("The Italian Harbor", "Movies"))
    }

    private fun version(id: Long, name: String, group: String? = null, year: Int? = 1999, quality: Int = 2) =
        VodVersions.Version(TrendingCatalogRow(id, 1, 10, name, year, "$id", 0, "", "thequietharbor", null, null, quality, null), group, "Demo")

    private fun best(vararg versions: VodVersions.Version, year: Int? = 1999) = bestVersion(versions.toList(), year, dutchApp)?.row?.id

    @Test
    fun `the best version is in the first language, then in the best picture`() {
        val arabic = version(1, "AR| The Quiet Harbor", quality = 4)
        val english = version(2, "EN| The Quiet Harbor", quality = 4)
        val dutch = version(3, "The Quiet Harbor", group = "NL| FILMS")
        val dutch4k = version(4, "The Quiet Harbor", group = "NL| FILMS", quality = 4)
        assertEquals(3L, best(arabic, english, dutch))
        assertEquals(4L, best(arabic, english, dutch, dutch4k))
        assertEquals(2L, best(arabic, english, version(5, "The Quiet Harbor", group = "Movies")))
        assertNull(best(arabic))
        assertNull(best(version(6, "NL| The Quiet Harbor", year = 2020)))
        assertEquals(6L, best(version(6, "NL| The Quiet Harbor", year = null)))
    }

    @Test
    fun `sports follows the groups until it has languages of its own`() {
        assertEquals(setOf("NL", "TR"), WatchedLanguages.forSports(SportsConfig(), listOf("nl", "tr")).languages)
        assertEquals(setOf("NL", "FR"), WatchedLanguages.forSports(SportsConfig(), listOf("BE")).languages)
        assertNull(WatchedLanguages.forSports(SportsConfig(), emptyList()).languages)
        assertNull(WatchedLanguages.forSports(SportsConfig(), listOf("142")).languages)
        assertTrue(WatchedLanguages.forSports(SportsConfig(languages = emptySet()), listOf("nl")).languages!!.isEmpty())
    }
}
