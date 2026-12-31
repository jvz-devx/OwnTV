package tv.own.owntv.ui.components

import android.content.ContextWrapper
import android.graphics.Canvas
import coil3.Image
import coil3.ImageLoader
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.disk.DiskCache
import coil3.network.ConnectivityChecker
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Scale
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.stage.diskOnly

private const val DAY = 24 * 60 * 60_000L

/** The picture loader as the app builds it, against a server of its own. */
class PictureLoaderTest {

    private object Drawn : Image {
        override val size = 4L
        override val width = 1
        override val height = 1
        override val shareable = true
        override fun draw(canvas: Canvas) = Unit
    }

    @Volatile private var status = 200
    private val asked = CopyOnWriteArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            asked += exchange.requestURI.toString()
            val body = if (status == 200) byteArrayOf(1, 2, 3) else ByteArray(0)
            exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val address = "http://127.0.0.1:${server.address.port}"

    private var now = 1_000L
    private var failed = FailedPictures { now }

    /** How long ago the server's answers came in, by the clock of the device. */
    @Volatile private var answerAge = 0L
    private val context = object : ContextWrapper(null) {
        override fun getApplicationContext() = this
    }
    private val http = OkHttpClient.Builder()
        .addInterceptor {
            it.proceed(it.request().newBuilder().removeHeader("Cache-Control").build()).newBuilder()
                .receivedResponseAtMillis(System.currentTimeMillis() - answerAge).build()
        }
        .build()
    private val folder = Files.createTempDirectory("pictures").toFile()
    private var disk = openDisk()
    private var loader = newLoader()

    private fun openDisk() = DiskCache.Builder().directory(folder.toOkioPath()).maxSizeBytes(1024L * 1024).build()

    private fun newLoader() = ImageLoader.Builder(context)
        .mainCoroutineContext(Dispatchers.Unconfined)
        .memoryCache(null)
        // Without Android every thread looks like the main one to Coil, and it will not use the network there. Switched off
        // it does not look, and says so to the server in a header, which [http] leaves out.
        .networkCachePolicy(CachePolicy.DISABLED)
        .diskCache(disk)
        .components {
            addPictureLoading(failed, online = { true }, connectivityChecker = { ConnectivityChecker.ONLINE }) { http }
            add(Decoder.Factory { _, _, _ -> Decoder { DecodeResult(Drawn, isSampled = false) } })
        }
        .build()

    /** The app starts again: only what is on the disk is still known. */
    private fun restart() {
        loader.shutdown()
        disk.shutdown()
        disk = openDisk()
        failed = FailedPictures { now }
        loader = newLoader()
    }

    @After
    fun close() {
        loader.shutdown()
        disk.shutdown()
        server.stop(0)
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
        folder.deleteRecursively()
    }

    private fun show(path: String, width: Int = 66, height: Int = 99): ImageResult = runBlocking {
        loader.execute(ImageRequest.Builder(context).data(address + path).size(width, height).scale(Scale.FILL).build())
    }

    @Test
    fun `every picture is asked for at the address the playlist gave, and once`() {
        val given = listOf(
            "/Items/42/Images/Primary?tag=x",
            "/signed/abc/Items/42/Images/Primary?tag=x",
            "/t/p/w500/poster.jpg",
        )
        repeat(2) { given.forEach { assertTrue(show(it) is SuccessResult) } }
        assertEquals(given, asked)
    }

    @Test
    fun `a picture that is gone is not asked for again after a start, a reconnect or ten minutes`() {
        for (gone in listOf(404, 410)) {
            val logo = "/logo.png?$gone"
            asked.clear()
            status = gone
            answerAge = 2 * DAY
            assertTrue(show(logo) is ErrorResult)

            restart()
            assertTrue(show(logo) is ErrorResult)
            assertTrue(address + logo in failed) // so its next tile has the fallback from the first frame
            failed.clear()
            assertTrue(show(logo) is ErrorResult)
            now += 10 * 60_000L
            assertTrue(show(logo) is ErrorResult)
            assertEquals(listOf(logo), asked)
        }
    }

    @Test
    fun `a picture that came back is seen after a few days, or at once when the clock was wrong`() {
        for (age in listOf(4 * DAY, -DAY)) {
            val logo = "/logo.png?$age"
            asked.clear()
            status = 404
            answerAge = age
            assertTrue(show(logo) is ErrorResult)

            restart()
            status = 200
            assertTrue(show(logo) is SuccessResult)
            assertFalse(address + logo in failed)
            assertEquals(2, asked.size)
        }
    }

    @Test
    fun `a picture that is still gone after a few days is asked for once, and then left alone again`() {
        status = 404
        answerAge = 4 * DAY
        assertTrue(show("/logo.png") is ErrorResult)
        answerAge = 0
        repeat(3) {
            restart()
            assertTrue(show("/logo.png") is ErrorResult)
        }
        assertEquals(2, asked.size)
    }

    @Test
    fun `a picture on the disk stays when its server loses it`() {
        assertTrue(show("/poster.jpg") is SuccessResult)
        status = 404
        assertTrue(show("/poster.jpg") is SuccessResult)
        assertEquals(1, asked.size)
    }

    @Test
    fun `a picture fetched ahead is on the disk and took no turn on the screen`() {
        // There is no screen here, so whatever wants a turn on it fails.
        assertTrue(show("/other.jpg", width = 1280, height = 720) is ErrorResult)
        assertEquals(listOf("/other.jpg"), asked)

        val ahead = runBlocking { loader.execute(diskOnly(context, "$address/backdrop.jpg")) }
        assertTrue("$ahead", ahead is SuccessResult)
        status = 404
        assertTrue(show("/backdrop.jpg") is SuccessResult)
        assertEquals(1, asked.count { it == "/backdrop.jpg" })
    }
}
