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
    private val failed = FailedPictures { now }
    private val context = object : ContextWrapper(null) {
        override fun getApplicationContext() = this
    }
    private val http = OkHttpClient.Builder()
        .addInterceptor { it.proceed(it.request().newBuilder().removeHeader("Cache-Control").build()) }
        .build()
    private val folder = Files.createTempDirectory("pictures").toFile()
    private val disk = DiskCache.Builder().directory(folder.toOkioPath()).maxSizeBytes(1024L * 1024).build()
    private val loader = ImageLoader.Builder(context)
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
    fun `a picture that was gone is asked for again after a while, also when it is back only then`() {
        val logo = "/logo.png"
        for (gone in listOf(404, 410)) {
            asked.clear()
            status = gone
            repeat(3) { assertTrue(show("$logo?$gone") is ErrorResult) }
            assertEquals(1, asked.size)

            status = 200
            now += 10 * 60_000L
            assertTrue(show("$logo?$gone") is SuccessResult)
            assertEquals(2, asked.size)
            assertFalse("$address$logo?$gone" in failed)
        }
    }

    @Test
    fun `a picture that was gone is there again after a reconnect`() {
        status = 404
        assertTrue(show("/logo.png") is ErrorResult)
        status = 200
        failed.clear()
        assertTrue(show("/logo.png") is SuccessResult)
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
