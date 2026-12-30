package tv.own.owntv.ui.stage

import android.content.ContextWrapper
import androidx.compose.ui.unit.IntSize
import coil3.decode.BlackholeDecoder
import coil3.getExtra
import coil3.request.CachePolicy
import coil3.size.Dimension
import coil3.size.Scale
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.components.DiskPrefetchExtra

class ScenePictureTest {
    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b

    private fun picture(vararg parts: Pair<Int, Int>) = parts.flatMap { (color, count) -> List(count) { color } }.toIntArray()

    @Test
    fun `gray, black and white have no hue`() {
        assertNull(tellingColor(picture(rgb(128, 128, 128) to 300, rgb(0, 0, 0) to 200, rgb(255, 255, 255) to 76)))
    }

    @Test
    fun `the color of a part wins from a lot of gray`() {
        assertEquals(rgb(220, 110, 20), tellingColor(picture(rgb(120, 120, 120) to 500, rgb(220, 110, 20) to 76)))
    }

    @Test
    fun `a few colored specks do not count`() {
        assertNull(tellingColor(picture(rgb(20, 20, 20) to 573, rgb(255, 0, 0) to 3)))
    }

    @Test
    fun `a picture keeps less of itself the more it looks like the text on it`() {
        val white = picture(rgb(250, 250, 250) to 576)
        val black = picture(rgb(5, 5, 5) to 576)
        assertEquals(1f, calmUnderText(black, isLight = false), 0.001f)
        assertEquals(0.5f, calmUnderText(white, isLight = false), 0.001f)
        assertEquals(0.5f, calmUnderText(black, isLight = true), 0.001f)
        assertTrue(calmUnderText(picture(rgb(250, 250, 250) to 100, rgb(5, 5, 5) to 476), isLight = false) > 0.5f)
    }

    @Test
    fun `fetchAhead marks disk-only requests, preserves scale, and avoids memory cache`() = runBlocking {
        val logoReq = fetchAheadRequest(ContextWrapper(null), "https://image.tmdb.org/t/p/original/logo.png", 560, 176, Scale.FIT)
        assertEquals(Size(Dimension(560), Dimension(176)), logoReq.sizeResolver.size())
        assertEquals(Scale.FIT, logoReq.scale)
        assertEquals(Scale.FIT, logoReq.defined.scale)
        assertEquals(CachePolicy.DISABLED, logoReq.memoryCachePolicy)
        assertTrue(logoReq.decoderFactory is BlackholeDecoder.Factory)
        assertTrue(logoReq.getExtra(DiskPrefetchExtra))

        val sceneReq = fetchAheadRequest(ContextWrapper(null), "https://image.tmdb.org/t/p/w1280/bg.jpg", 1280, 720, Scale.FILL)
        assertEquals(Size(Dimension(1280), Dimension(720)), sceneReq.sizeResolver.size())
        assertEquals(Scale.FILL, sceneReq.scale)
        assertEquals(Scale.FILL, sceneReq.defined.scale)
        assertTrue(sceneReq.getExtra(DiskPrefetchExtra))
    }

    @Test
    fun `sceneSize caps width to 1280 normally and 960 on small devices`() {
        assertEquals(IntSize(1280, 719), sceneSize(1640, 922, smallDevice = false))
        assertEquals(IntSize(960, 539), sceneSize(1640, 922, smallDevice = true))
        assertEquals(IntSize(1180, 470), sceneSize(1180, 470, smallDevice = false))
        assertEquals(IntSize(960, 382), sceneSize(1180, 470, smallDevice = true))
    }
}
