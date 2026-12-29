package tv.own.owntv.features.subtitles

import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.ui.components.externalSubtitleName

class OnlineSubtitlesTest {
    private fun subtitle(language: String, name: String = "Film") = OnlineSubtitle("$language $name", "u", language, name)

    @Test fun `the addresses are those of the add-ons`() {
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/movie/tt0133093.json", OnlineSubtitlesClient.subtitlesUrl("tt0133093", null, null).toString())
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/series/tt0903747:1:2.json", OnlineSubtitlesClient.subtitlesUrl("tt0903747", 1, 2).toString())
        assertEquals("https://v3-cinemeta.strem.io/catalog/movie/top/search=AC%2FDC%20live%3F.json", OnlineSubtitlesClient.titleUrl("AC/DC live?", false).toString())
    }

    @Test fun `a title keeps its first year, and one without an IMDb id is left out`() {
        val found = parseTitles(JSONObject("""{"metas":[{"id":"tt1","name":"Show","releaseInfo":"2008–2013"},{"id":"../x","name":"No"},{"id":"tt2","name":"New"}]}"""))
        assertEquals(listOf(ImdbTitle("tt1", "Show", 2008), ImdbTitle("tt2", "New", null)), found)
    }

    @Test fun `name and year pick between films of one name`() {
        val found = listOf(ImdbTitle("tt1", "Undercover", 2019), ImdbTitle("tt2", "Undercover", 2011), ImdbTitle("tt3", "Undercover Boss", 2016))
        assertEquals("tt2", bestTitle(found, "undercover", 2011, true)?.id)
        assertEquals("tt1", bestTitle(found, "Undercover", null, true)?.id)
        // The playlist's year for a show can be wrong; the name still holds.
        assertEquals("tt1", bestTitle(found, "Undercover", 2016, true)?.id)
    }

    @Test fun `a film under its Dutch name is found by year, and a wrong film is not taken`() {
        val found = listOf(ImdbTitle("tt1", "Black Book", 2006), ImdbTitle("tt2", "Zwartziek", 1973))
        assertEquals("tt1", bestTitle(found, "Zwartboek", 2006, false)?.id)
        assertNull(bestTitle(found, "Zwartboek", 1990, false))
        assertNull(bestTitle(emptyList(), "Zwartboek", null, false))
    }

    @Test fun `only files of this episode from the add-on's own host are offered`() {
        fun entry(url: String, season: Int, episode: Int) = """{"url":"$url","lang":"dut","season":$season,"episode":$episode,"subtitleFileName":"Show.S01E02.srt"}"""
        val json = JSONObject(
            """{"subtitles":[${entry("https://subs5.strem.io/1", 1, 2)},${entry("https://subs5.strem.io/2", 1, 3)},${entry("https://subs5.strem.io/3", 2, 2)},
              ${entry("https://evil.example/4", 1, 2)},${entry("http://subs5.strem.io/5", 1, 2)},${entry("https://subs5.strem.io/1", 1, 2)}]}""",
        )
        val found = parseSubtitles(json, 1, 2).single()
        assertEquals("https://subs5.strem.io/1", found.downloadUrl)
        assertEquals("nld", found.language)
        assertEquals("Show.S01E02", found.releaseName)
        assertEquals(emptyList<OnlineSubtitle>(), parseSubtitles(JSONObject("{}"), null, null))
    }

    @Test fun `one code per language`() {
        assertEquals(listOf("nld", "nld", "nld"), listOf("nl", "nl-NL", "dut").map(::subtitleLanguageCode))
        assertEquals(listOf("pob", "por", "zht", "zho", "nor", "heb"), listOf("pt-BR", "pt-pt", "zh-tw", "zh-cn", "nb-NO", "he").map(::subtitleLanguageCode))
        assertEquals("Dutch", subtitleLanguageName("nld", Locale.ENGLISH))
        assertEquals("Portuguese (Brazil)", subtitleLanguageName("pob", Locale.ENGLISH))
    }

    @Test fun `a search starts with the user's own languages`() {
        assertEquals(listOf("deu", "nld", "eng"), startLanguages(emptyList(), "ger", Locale.forLanguageTag("nl-NL")))
        assertEquals(listOf("nld", "eng"), startLanguages(emptyList(), "", Locale.forLanguageTag("nl-NL")))
        assertEquals(listOf("fra"), startLanguages(listOf("fr"), "deu", Locale.US))
        val all = listOf(subtitle("eng"), subtitle("spa"), subtitle("nld", "A"), subtitle("nld", "B"))
        assertEquals(listOf("nld A", "nld B", "eng Film"), inLanguages(all, listOf("nld", "eng")).map { it.id })
    }

    @Test fun `each language is counted once`() {
        assertEquals(mapOf("eng" to 2, "nld" to 1), languageCounts(listOf(subtitle("eng"), subtitle("nld"), subtitle("eng", "B"))))
    }

    @Test fun `half a film goes below a whole one`() {
        val names = listOf("Film.DVDRip-CD1", "Film.BluRay", "Film cd 2", "Film.ACD10").map { subtitle("eng", it) }
        assertEquals(listOf("Film.BluRay", "Film.ACD10", "Film.DVDRip-CD1", "Film cd 2"), wholeFirst(names).map { it.releaseName })
    }

    @Test fun `a cinema recording goes below the other copies and above the halves`() {
        val names = listOf("Film.CD1", "Film.V1.1080p.Cam.X264", "Film.1080p.TS.x264", "Film.HDCAM", "Film.CAMRip", "Film.HDTS", "Camelot.BluRay", "Film.x264-ts9")
            .map { subtitle("nld", it) }
        assertEquals(
            listOf("Camelot.BluRay", "Film.x264-ts9", "Film.V1.1080p.Cam.X264", "Film.1080p.TS.x264", "Film.HDCAM", "Film.CAMRip", "Film.HDTS", "Film.CD1"),
            wholeFirst(names).map { it.releaseName },
        )
    }

    @Test fun `the player's list names the language first and hides the engine's marks`() {
        assertEquals("English · …x264-ESiR.ENG", externalSubtitleName("LOCAL_…x264-ESiR.ENG · English.srt"))
        assertEquals("English 2 · …ESiR", externalSubtitleName("LOCAL_…ESiR · English.srt 2"))
        assertEquals("My film - part 2", externalSubtitleName("LOCAL_My film - part 2.srt"))
        assertEquals("Korean · WEB-DL", externalSubtitleName("OS_Korean · WEB-DL"))
        assertEquals("Commentary", externalSubtitleName("Commentary"))
    }

    @Test fun `the file name ends with the language and has no path in it`() {
        assertEquals(".._a_Film.2010 · Dutch.srt", subtitleFileName(subtitle("nld", "../a/Film.2010"), "srt", Locale.ENGLISH))
        assertEquals("Dutch.vtt", subtitleFileName(subtitle("nld", ""), "vtt", Locale.ENGLISH))
        assertEquals("vtt", subtitleFormat("WEBVTT\n".toByteArray()))
        assertEquals("srt", subtitleFormat("1\n00:00".toByteArray()))
    }
}
