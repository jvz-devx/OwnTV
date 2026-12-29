package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupLanguageCountryTest {

    @Test
    fun `countries with the same language are told apart`() {
        mapOf(
            "UK| SPORT" to "en-GB", "US| SPORT" to "en-US", "EN| SPORT" to "en", "British films" to "en-GB",
            "PT| GLOBO" to "pt", "BR| GLOBO" to "pt-BR", "ES| CINE" to "es", "LATAM| CINE" to "es-419",
            "AR| MBC" to "ar", "EG| MBC" to "ar-EG", "NL| FILMS" to "nl", "Vlaamse zenders" to "nl-BE", "BE| VTM" to "BE",
            "EX-YU| SPORT" to "EXYU", "\uD83C\uDDFA\uD83C\uDDF8 News" to "en-US",
        ).forEach { (name, voice) -> assertEquals(name, voice, GroupLanguage.withCountry(name)) }
    }

    @Test
    fun `words can be left out`() {
        assertEquals("it", GroupLanguage.withCountry("The Italian Harbor"))
        assertNull(GroupLanguage.withCountry("The Italian Harbor", words = false))
        assertEquals("ar", GroupLanguage.withCountry("الجزيرة", words = false))
    }
}
