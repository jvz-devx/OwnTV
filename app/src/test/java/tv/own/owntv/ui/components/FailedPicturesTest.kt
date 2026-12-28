package tv.own.owntv.ui.components

import android.content.ContextWrapper
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class FailedPicturesTest {

    private var now = 1_000L
    private var online = true
    private val failed = FailedPictures { now }
    private val logo = "http://panel.example/logo.png"

    private fun http(code: Int) = HttpException(NetworkResponse(code = code))
    private fun note(error: Throwable, address: String = logo) = failed.note(address, error) { online }

    @Test
    fun `a picture that is gone is not asked for again for ten minutes`() {
        for (code in listOf(404, 410)) {
            failed.clear()
            note(http(code))
            assertTrue(logo in failed)
            now += 10 * 60_000L - 1
            assertTrue(logo in failed)
            now += 1
            assertFalse(logo in failed)
        }
    }

    @Test
    fun `a server that does not exist is left alone for a minute`() {
        note(UnknownHostException())
        assertTrue(logo in failed)
        now += 60_000L
        assertFalse(logo in failed)
    }

    @Test
    fun `offline nothing is held against a server`() {
        online = false
        note(UnknownHostException())
        assertFalse(logo in failed)
    }

    @Test
    fun `a failure that may pass is tried again`() {
        listOf(http(403), http(500), http(503), http(504), SocketTimeoutException(), ConnectException(), IOException("reset"))
            .forEach { note(it) }
        assertFalse(logo in failed)
    }

    @Test
    fun `only the address that failed is kept back, until the network returns`() {
        note(http(404))
        assertFalse("http://panel.example/other.png" in failed)
        assertFalse(null in failed)
        failed.clear()
        assertFalse(logo in failed)
    }

    @Test
    fun `it does not grow without limit, and drops what was seen longest ago`() {
        note(http(404))
        note(http(404), "second")
        repeat(1_998) { note(http(404), "http://x/$it") }
        assertTrue(logo in failed) // looked at again, so "second" is now the oldest
        note(http(404), "one more")
        assertTrue(logo in failed)
        assertFalse("second" in failed)
    }

    /** What the loader itself does: counts the requests that get through, and fails each one. */
    private inner class Loader(override val request: ImageRequest, private val error: Throwable) : Interceptor.Chain {
        var asked = 0
        override val size: Size = Size.ORIGINAL
        override fun withRequest(request: ImageRequest) = this
        override fun withSize(size: Size) = this
        override suspend fun proceed(): ImageResult {
            asked++
            return ErrorResult(null, request, error)
        }
    }

    private fun load(data: Any, error: Throwable, times: Int): Int = runBlocking {
        val loader = Loader(ImageRequest.Builder(ContextWrapper(null)).data(data).build(), error)
        val interceptor = FailedPicturesInterceptor(failed) { online }
        repeat(times) { assertTrue(interceptor.intercept(loader) is ErrorResult) }
        loader.asked
    }

    @Test
    fun `a dead picture is asked for once and still ends in an error each time`() {
        assertEquals(1, load(logo, http(404), times = 3))
        assertEquals(3, load("http://busy.example/logo.png", http(503), times = 3))
    }

    @Test
    fun `files of the device are always read`() {
        assertEquals(3, load("/storage/picture.png", http(404), times = 3))
    }
}
