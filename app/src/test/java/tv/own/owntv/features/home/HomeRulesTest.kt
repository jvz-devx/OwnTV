package tv.own.owntv.features.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Keep watching pictures: the TMDB backdrop, then the provider's backdrop, then the poster. */
class HomeRulesTest {

    @Test
    fun tmdbBackdropWins() = assertEquals("tmdb", homeStill("tmdb", "prov", "poster"))

    @Test
    fun providerBackdropWhenNoTmdb() = assertEquals("prov", homeStill(null, "prov", "poster"))

    @Test
    fun posterWhenNoBackdrop() = assertEquals("poster", homeStill(" ", null, "poster"))

    @Test
    fun nothingAtAll() = assertNull(homeStill(null, "", null))
}
