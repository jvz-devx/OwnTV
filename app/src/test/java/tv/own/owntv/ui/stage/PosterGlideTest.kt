package tv.own.owntv.ui.stage

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterGlideTest {
    private val card = Rect(1500f, 300f, 1700f, 600f)
    private val page = Rect(28f, 600f, 276f, 972f)

    @Test
    fun `a poster goes from its card to its place on the page`() {
        assertEquals(card, between(card, page, 0f))
        assertEquals(page, between(card, page, 1f))
    }

    @Test
    fun `a poster from far away takes longer, within bounds`() {
        val near = posterGlideMs(page.translate(10f, 0f), page)
        assertTrue(posterGlideMs(card, page) > near)
        assertTrue(near >= 340)
        assertEquals(440, posterGlideMs(card.translate(9000f, 0f), page))
    }
}
