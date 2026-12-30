package tv.own.owntv.features.sources

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SameFilmTest {

    private fun film(name: String, group: String? = null, year: Int? = 1999, source: Long = 1, category: Long = 10, signature: String = "the quiet harbor") =
        FilmLabel(name, group, signature, year, source, category)

    private fun same(a: FilmLabel, b: FilmLabel) = assertTrue("$a and $b", SameFilm.certain(a, b) && SameFilm.certain(b, a))
    private fun different(a: FilmLabel, b: FilmLabel) = assertFalse("$a and $b", SameFilm.certain(a, b) || SameFilm.certain(b, a))

    @Test
    fun `the same film in the same language`() {
        same(film("NL| The Quiet Harbor (1999)"), film("NL - The Quiet Harbor 4K (1999)", source = 2, category = 20))
        same(film("The Quiet Harbor (1999)", "NL| FILMS"), film("The Quiet Harbor (1999) FHD", "NL| FILMS 4K", category = 20))
        same(film("UK| The Quiet Harbor"), film("The Quiet Harbor [EN]", category = 20))
    }

    @Test
    fun `never a film in another language`() {
        different(film("NL| The Quiet Harbor (1999)"), film("AR| The Quiet Harbor (1999)", category = 20))
        different(film("The Quiet Harbor", "NL| FILMS"), film("The Quiet Harbor", "AR| FILMS", category = 20))
        different(film("EN| The Quiet Harbor"), film("The Quiet Harbor", "Movies", category = 20))
        different(film("ES| The Quiet Harbor"), film("LATAM| The Quiet Harbor", category = 20))
    }

    @Test
    fun `a film for a country with several languages needs the language too`() {
        different(film("BE| The Quiet Harbor", "BE| FILMS NL"), film("BE| The Quiet Harbor", "BE| FILMS FR", category = 20))
        same(film("BE| The Quiet Harbor", "BE| FILMS NL"), film("BE| The Quiet Harbor", "BE| VLAAMS", category = 20))
    }

    @Test
    fun `the user may pick another language, but not another film`() {
        assertTrue(SameFilm.possible(film("NL| The Quiet Harbor"), film("AR| The Quiet Harbor", category = 20)))
        assertTrue(SameFilm.possible(film("NL| The Quiet Harbor"), film("The Quiet Harbor Extended", year = null, source = 2)))
        assertFalse(SameFilm.possible(film("NL| The Quiet Harbor"), film("NL| The Quiet Harbor", year = 2020)))
        assertFalse(SameFilm.possible(film("NL| The Quiet Harbor"), film("NL| The Quiet Harbor 2", signature = "the quiet harbor 2")))
        assertFalse(SameFilm.possible(film("NL| The Quiet Harbor", signature = ""), film("NL| The Quiet Harbor", signature = "")))
    }

    @Test
    fun `a word in a title is no language`() {
        val job = film("The Italian Harbor", "Movies")
        assertTrue(job.voice == null)
        different(job, film("The Italian Harbor", "Drama", category = 20))
    }

    @Test
    fun `an unmarked film only goes to an unmarked one in the same group`() {
        same(film("The Quiet Harbor HD", "Movies"), film("The Quiet Harbor 4K", "Movies"))
        different(film("The Quiet Harbor", "Movies"), film("The Quiet Harbor", "Movies", source = 2))
        different(film("The Quiet Harbor", "Movies"), film("NL| The Quiet Harbor", "Movies"))
    }

    @Test
    fun `another year or title is another film`() {
        different(film("NL| The Quiet Harbor", year = 1999), film("NL| The Quiet Harbor", year = 2020, category = 20))
        different(film("NL| The Quiet Harbor", year = 1999), film("NL| The Quiet Harbor", year = null))
        different(film("NL| The Quiet Harbor", year = null), film("NL| The Quiet Harbor", year = null, category = 20))
        same(film("NL| The Quiet Harbor", year = null), film("NL| The Quiet Harbor 4K", year = null))
        different(film("NL| The Quiet Harbor", signature = ""), film("NL| The Quiet Harbor", signature = ""))
        different(film("NL| The Quiet Harbor"), film("NL| The Quiet Harbor 2", signature = "the quiet harbor 2"))
    }

    @Test
    fun `dubbed, subtitled and longer versions stay apart`() {
        different(film("NL| The Quiet Harbor"), film("NL| The Quiet Harbor (NL Gesproken)", category = 20))
        different(film("NL| The Quiet Harbor"), film("NL| The Quiet Harbor gesproken", category = 20))
        different(film("FR| The Quiet Harbor"), film("FR| The Quiet Harbor VOSTFR", category = 20))
        different(film("NL| The Quiet Harbor"), film("NL| The Quiet Harbor Extended", category = 20))
        different(film("NL| The Quiet Harbor"), film("NL| The Quiet Harbor HDCAM", category = 20))
        same(film("NL| The Quiet Harbor [MULTI-SUB]"), film("NL| The Quiet Harbor (Multi Subs) 4K", category = 20))
        same(film("NL| The Quiet Harbor (1999) [HD]"), film("NL| The Quiet Harbor", category = 20))
    }
}
