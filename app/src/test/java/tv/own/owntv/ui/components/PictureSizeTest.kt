package tv.own.owntv.ui.components

import android.content.ContextWrapper
import android.graphics.Canvas
import coil3.Image
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Dimension
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureSizeTest {

    @Test
    fun `tmdb posters, stills, w600_and_h900 and original shrink to the smallest width times 1_05`() {
        // 223 * 1.05 = 234.15 -> w300
        assertEquals(
            "https://image.tmdb.org/t/p/w300/abc.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w500/abc.jpg", 223),
        )
        // 285 * 1.05 = 299.25 -> w300; 286 * 1.05 = 300.3 -> w342
        assertEquals(
            "https://image.tmdb.org/t/p/w300/still.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w780/still.jpg", 285),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w342/still.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w780/still.jpg", 286),
        )
        // Small list row: 66 * 1.05 = 69.3 -> w92
        assertEquals(
            "https://image.tmdb.org/t/p/w92/row.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w500/row.jpg", 66),
        )
        // w600_and_h900 and w600_and_h900_bestv2
        assertEquals(
            "https://image.tmdb.org/t/p/w300/feed.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w600_and_h900_bestv2/feed.jpg", 223),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/feed.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w600_and_h900/feed.jpg", 380),
        )
        // original shrinks when <= 1280, stays original when wider
        assertEquals(
            "https://image.tmdb.org/t/p/w500/orig.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/original/orig.jpg", 380),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/orig.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/original/orig.jpg", 960),
        )
        val orig = "https://image.tmdb.org/t/p/original/orig.jpg"
        assertSame(orig, sizedPictureUrl(orig, 1280))
        // media.themoviedb.org uses the same path scheme
        assertEquals(
            "https://media.themoviedb.org/t/p/w300/web.jpg",
            sizedPictureUrl("https://media.themoviedb.org/t/p/w600_and_h900_bestv2/web.jpg", 223),
        )
    }

    @Test
    fun `tmdb addresses are never upscaled or rewritten when already small enough`() {
        val w500 = "https://image.tmdb.org/t/p/w500/abc.jpg"
        assertSame(w500, sizedPictureUrl(w500, 380)) // 380 * 1.05 = 399 -> w500
        assertSame(w500, sizedPictureUrl(w500, 760)) // never upscale w500
        val w1280 = "https://image.tmdb.org/t/p/w1280/bg.jpg"
        assertSame(w1280, sizedPictureUrl(w1280, 1280)) // never upscale w1280 to original
        val h632 = "https://image.tmdb.org/t/p/h632/profile.jpg"
        assertSame(h632, sizedPictureUrl(h632, 200))
    }

    @Test
    fun `jellyfin image addresses get maxWidth unless already sized`() {
        assertEquals(
            "http://192.168.1.5:8096/Items/abc123/Images/Primary?tag=deadbeef&maxWidth=256",
            sizedPictureUrl("http://192.168.1.5:8096/Items/abc123/Images/Primary?tag=deadbeef", 223),
        )
        assertEquals(
            "https://tv.home.example/jellyfin/Items/9f8e7d/Images/Backdrop/0?tag=1234&maxWidth=1344",
            sizedPictureUrl("https://tv.home.example/jellyfin/Items/9f8e7d/Images/Backdrop/0?tag=1234", 1280),
        )
        assertEquals(
            "https://jf.example/Items/item1/Images/Primary?maxWidth=448",
            sizedPictureUrl("https://jf.example/Items/item1/Images/Primary", 380),
        )
        // Already has a width parameter: untouched.
        val already = "https://jf.example/Items/item1/Images/Primary?tag=abc&maxWidth=480"
        assertSame(already, sizedPictureUrl(already, 223))
        val byHeight = "https://jf.example/Items/item1/Images/Primary?tag=abc&maxHeight=300"
        assertSame(byHeight, sizedPictureUrl(byHeight, 223))
    }

    @Test
    fun `unknown hosts and non-http addresses stay untouched`() {
        listOf(
            "http://panel.example:8080/logos/channel1.png",
            "https://cdn.example.net/t/p/w500/not-tmdb.jpg",
            "https://example.com/posters/movie.jpg?size=large",
            "https://example.com/Items/123/Images/UnknownKind?tag=1",
            "/storage/emulated/0/poster.jpg",
            "content://media/external/images/1",
        ).forEach { url ->
            assertSame(url, sizedPictureUrl(url, 223))
        }
        val tmdb = "https://image.tmdb.org/t/p/w500/abc.jpg"
        assertSame(tmdb, sizedPictureUrl(tmdb, 0))
    }

    private object DummyImage : Image {
        override val size: Long = 0L
        override val width: Int = 1
        override val height: Int = 1
        override val shareable: Boolean = true
        override fun draw(canvas: Canvas) = Unit
    }

    private class FakeChain(
        override val request: ImageRequest,
        override val size: Size,
        private val asked: MutableList<String>,
        private val answer: (String, ImageRequest) -> ImageResult,
    ) : Interceptor.Chain {
        override fun withRequest(request: ImageRequest) = FakeChain(request, size, asked, answer)
        override fun withSize(size: Size) = FakeChain(request, size, asked, answer)
        override suspend fun proceed(): ImageResult {
            val url = request.data.toString()
            asked += url
            return answer(url, request)
        }
    }

    @Test
    fun `interceptor falls back to original on failure and notes failures per address really asked`() = runBlocking {
        val failed = FailedPictures { 1_000L }
        val interceptor = PictureSizeInterceptor(failed) { true }
        val original = "https://image.tmdb.org/t/p/w500/poster.jpg"
        val sized = "https://image.tmdb.org/t/p/w300/poster.jpg"
        val asked = mutableListOf<String>()
        val request = ImageRequest.Builder(ContextWrapper(null)).data(original).build()
        val size = Size(Dimension(223), Dimension(317))

        // First try: sized returns 404, original succeeds -> sized is noted, original is not.
        val first = interceptor.intercept(
            FakeChain(request, size, asked) { url, req ->
                if (url == sized) ErrorResult(null, req, HttpException(NetworkResponse(code = 404)))
                else SuccessResult(DummyImage, req, DataSource.NETWORK)
            },
        )
        assertTrue(first is SuccessResult)
        assertEquals(listOf(sized, original), asked)
        assertTrue(sized in failed)
        assertFalse(original in failed)

        // Second try: sized is already known failed, so original is asked straight away.
        asked.clear()
        val second = interceptor.intercept(
            FakeChain(request, size, asked) { _, req -> SuccessResult(DummyImage, req, DataSource.NETWORK) },
        )
        assertTrue(second is SuccessResult)
        assertEquals(listOf(original), asked)
    }

    @Test
    fun `interceptor leaves original size requests untouched`() = runBlocking {
        val interceptor = PictureSizeInterceptor(FailedPictures { 1_000L }) { true }
        val original = "https://image.tmdb.org/t/p/w500/poster.jpg"
        val asked = mutableListOf<String>()
        val request = ImageRequest.Builder(ContextWrapper(null)).data(original).build()

        val result = interceptor.intercept(
            FakeChain(request, Size.ORIGINAL, asked) { _, req -> SuccessResult(DummyImage, req, DataSource.NETWORK) },
        )
        assertTrue(result is SuccessResult)
        assertEquals(listOf(original), asked)
    }

    @Test
    fun `chained after FailedPicturesInterceptor both sized and original 404s are remembered`() = runBlocking {
        val failed = FailedPictures { 1_000L }
        val failedInterceptor = FailedPicturesInterceptor(failed) { true }
        val sizeInterceptor = PictureSizeInterceptor(failed) { true }
        val original = "https://image.tmdb.org/t/p/w500/dead.jpg"
        val sized = "https://image.tmdb.org/t/p/w300/dead.jpg"
        val asked = mutableListOf<String>()
        val request = ImageRequest.Builder(ContextWrapper(null)).data(original).build()
        val size = Size(Dimension(223), Dimension(317))

        fun runThroughPipeline(answer: (String, ImageRequest) -> ImageResult): ImageResult = runBlocking {
            val inner = FakeChain(request, size, asked, answer)
            val outer = object : Interceptor.Chain {
                override val request = inner.request
                override val size = inner.size
                override fun withRequest(request: ImageRequest) = inner.withRequest(request)
                override fun withSize(size: Size) = inner.withSize(size)
                override suspend fun proceed() = sizeInterceptor.intercept(inner)
            }
            failedInterceptor.intercept(outer)
        }

        val first = runThroughPipeline { _, req -> ErrorResult(null, req, HttpException(NetworkResponse(code = 404))) }
        assertTrue(first is ErrorResult)
        assertEquals(listOf(sized, original), asked)
        assertTrue(sized in failed)
        assertTrue(original in failed)

        asked.clear()
        val second = runThroughPipeline { _, req -> SuccessResult(DummyImage, req, DataSource.NETWORK) }
        assertTrue(second is ErrorResult)
        assertTrue(asked.isEmpty())
    }
}
