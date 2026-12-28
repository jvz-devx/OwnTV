package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class GroupLanguageTest {

    private fun assertLanguage(code: String?, vararg names: String) =
        names.forEach { assertEquals(it, code, GroupLanguage.of(it)) }

    @Test
    fun `a prefix says the language, however the provider writes it`() {
        assertLanguage("nl", "NL| SPORT HD/4K", "NL | Films", "|NL| Films", "[NL] Films", "NL: Films", "NL - Films", "┃NL┃ Films", "★ NL ★ Films", "NL ★ FILMS", "NL/BE Films")
        assertLanguage("ar", "AR| NEWS", "[AR] Drama", "EG: Cinema")
        assertLanguage("en", "UK| SKY", "US| NEWS", "UK: Sports")
    }

    @Test
    fun `quality marks around the name do not hide the prefix`() {
        assertLanguage("nl", "NL| ALGEMEEN HD/4K ᴿᴬᵂ ᴳᴼᴸᴰ", "NL| EVENTS PPV ⱽᴵᴾ")
    }

    @Test
    fun `a code without a separator counts only when it is no word`() {
        assertLanguage("nl", "NL SPORT", "FILMS NL", "Films (NL)")
        assertLanguage(null, "IT CROWD", "NO SIGNAL", "IN CONCERT", "DE LUXE", "AL FRESCO")
    }

    @Test
    fun `words in several languages are understood`() {
        assertLanguage("nl", "Nederland", "Dutch movies", "Vlaamse zenders", "Nederlandse films")
        assertLanguage("BE", "België", "Belgique")
        assertLanguage("tr", "Türkiye", "Turkish series")
        assertLanguage("fr", "Français")
    }

    @Test
    fun `a flag and a script say the language too`() {
        assertLanguage("nl", "\uD83C\uDDF3\uD83C\uDDF1 Sport")
        assertLanguage("ar", "قنوات رياضية")
        assertLanguage("fa", "فیلم گ")
        assertLanguage("ru", "Новости")
        assertLanguage("uk", "Новини України")
        assertLanguage("el", "Ειδήσεις")
    }

    @Test
    fun `a label that only looks like a country is not one`() {
        assertLanguage(null, "TV| Shows", "VIP| Movies", "PPV: Events", "24/7", "Sports", "4K UHD", "")
    }

    @Test
    fun `parts of the world that are sold as one are entries of their own`() {
        assertLanguage("EXYU", "EXYU| GENERAL", "EX-YU| SPORT", "EX YU Films", "[EXYU] News")
        assertLanguage("002", "AFR| CANAL", "AFRICA| NEWS")
        assertLanguage("142", "ASIA| MOVIES")
        assertLanguage(null, "24/7 YU-GI-OH")
        assertEquals("Ex-Yu", GroupLanguage.label("EXYU", Locale.ENGLISH))
        assertEquals("Africa", GroupLanguage.label("002", Locale.ENGLISH))
    }

    @Test
    fun `a name asked for again gives the same answer`() {
        repeat(2) {
            assertLanguage("EXYU", "EX-YU| AGAIN", "EXYU| AGAIN")
            assertLanguage("nl", "NL| AGAIN")
            assertLanguage(null, "TV| AGAIN")
        }
    }

    @Test
    fun `a country outside the list is still its own entry`() {
        assertLanguage("PH", "PH| Manila")
        assertEquals("Philippines", GroupLanguage.label("PH", Locale.ENGLISH))
    }

    @Test
    fun `labels follow the app's language`() {
        assertEquals("Dutch", GroupLanguage.label("nl", Locale.ENGLISH))
        assertEquals("Nederlands", GroupLanguage.label("nl", Locale.forLanguageTag("nl")))
        assertEquals("Belgium", GroupLanguage.label("BE", Locale.ENGLISH))
    }

    @Test
    fun `counting lists the biggest language first and skips names that do not say`() {
        assertEquals(
            listOf("ar" to 3, "nl" to 2),
            GroupLanguage.count(listOf("AR| A", "NL| A", "AR| B", "Movies", "NL| B", "AR| C")),
        )
        assertNull(GroupLanguage.count(listOf("Movies")).firstOrNull())
    }
}
