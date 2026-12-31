package tv.own.owntv.ui.components

import android.content.ContextWrapper
import android.graphics.Canvas
import coil3.Image
import coil3.ImageLoader
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.disk.DiskCache
import coil3.network.ConnectivityChecker
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.size.Dimension
import coil3.size.Scale
import coil3.size.Size
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureSizeTest {

    private fun px(w: Int, h: Int) = Size(Dimension(w), Dimension(h))

    @Test
    fun `scale fill keeps nonstandard artwork crisp at both 1x and 2x densities`() {
        val jfPrimary = "http://192.168.1.5:8096/Items/abc123/Images/Primary?tag=deadbeef"

        // Series poster 248x372 at 1x: max(248, 372 * 2.4) * 1.05 = 937.4 -> maxWidth=960.
        // A 1:1 square source returns 960x960 (>= 372 rows); a 16:9 source returns 960x540 (>= 372 rows).
        assertEquals(
            "$jfPrimary&maxWidth=960",
            sizedPictureUrl(jfPrimary, px(248, 372), Scale.FILL),
        )
        // Same poster at 2x (496x744): max(496, 744 * 2.4) * 1.05 = 1874.9 -> maxWidth=1920.
        // A 1:1 square source returns 1920x1920 (>= 744 rows); 16:9 returns 1920x1080 (>= 744 rows).
        assertEquals(
            "$jfPrimary&maxWidth=1920",
            sizedPictureUrl(jfPrimary, px(496, 744), Scale.FILL),
        )

        // Small list row 66x99 at 1x: max(66, 99 * 2.4) * 1.05 = 249.5 -> w300 / maxWidth=256.
        assertEquals(
            "https://image.tmdb.org/t/p/w300/row.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w500/row.jpg", px(66, 99), Scale.FILL),
        )
        assertEquals(
            "$jfPrimary&maxWidth=256",
            sizedPictureUrl(jfPrimary, px(66, 99), Scale.FILL),
        )

        // Episode still 285x160 at 1x: max(285, 160 * 2.4) * 1.05 = 403.2 -> w500 / maxWidth=448.
        assertEquals(
            "https://image.tmdb.org/t/p/w500/still.jpg",
            sizedPictureUrl("https://image.tmdb.org/t/p/w780/still.jpg", px(285, 160), Scale.FILL),
        )

        // Full 1280x720 backdrop in Scale.FILL keeps TMDB original untouched so a 2.39:1 source stays crisp.
        val origBackdrop = "https://image.tmdb.org/t/p/original/bg.jpg"
        assertSame(origBackdrop, sizedPictureUrl(origBackdrop, px(1280, 720), Scale.FILL))

        // Series scene 1180x470 at 1x: max(1180, 470 * 2.4) * 1.05 = 1239 -> w1280 (covers 2.39:1 at 535 rows >= 470).
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/bg.jpg",
            sizedPictureUrl(origBackdrop, px(1180, 470), Scale.FILL),
        )

        // Undefined height on Scale.FILL cannot guarantee coverage -> keep original untouched.
        val poster = "https://image.tmdb.org/t/p/w500/poster.jpg"
        assertSame(poster, sizedPictureUrl(poster, Size(Dimension(200), Dimension.Undefined), Scale.FILL))
    }

    @Test
    fun `scale fit sizes by drawn bounds for logos and posters without softness`() {
        // Logo 560x176 in Scale.FIT: 560 * 1.05 = 588 -> w780, Jellyfin maxWidth=640&maxHeight=192.
        assertEquals(
            "https://image.tmdb.org/t/p/w780/logo.png",
            sizedPictureUrl("https://image.tmdb.org/t/p/original/logo.png", px(560, 176), Scale.FIT),
        )
        assertEquals(
            "https://jf.example/Items/item1/Images/Logo?tag=abc&maxWidth=640&maxHeight=192",
            sizedPictureUrl("https://jf.example/Items/item1/Images/Logo?tag=abc", px(560, 176), Scale.FIT),
        )
        // Logo with undefined height still safely fits within width.
        assertEquals(
            "https://jf.example/Items/item1/Images/Logo?tag=abc&maxWidth=512",
            sizedPictureUrl("https://jf.example/Items/item1/Images/Logo?tag=abc", Size(Dimension(460), Dimension.Undefined), Scale.FIT),
        )
        // Banner stays untouched in Scale.FILL (5.4:1 aspect), but can safely resize in Scale.FIT.
        val banner = "https://jf.example/Items/item1/Images/Banner?tag=abc"
        assertSame(banner, sizedPictureUrl(banner, px(400, 120), Scale.FILL))
        assertEquals(
            "$banner&maxWidth=448&maxHeight=128",
            sizedPictureUrl(banner, px(400, 120), Scale.FIT),
        )
    }

    @Test
    fun `tmdb crops, signed urls, query slashes, and unknown proxy urls stay untouched`() {
        listOf(
            // Server-cropped TMDB variants must keep their crop instruction.
            "https://image.tmdb.org/t/p/w600_and_h900_bestv2/feed.jpg",
            "https://image.tmdb.org/t/p/w600_and_h900/feed.jpg",
            "https://image.tmdb.org/t/p/w600_and_h900_face/feed.jpg",
            "https://media.themoviedb.org/t/p/w600_and_h900_bestv2/web.jpg",
            "https://image.tmdb.org/t/p/h632/profile.jpg",
            // Signed or parameterized TMDB / proxy paths.
            "https://image.tmdb.org/t/p/w500/abc.jpg?sig=deadbeef",
            "https://image.tmdb.org/t/p/w500/sig123/abc.jpg",
            // Slash inside query before any path separator.
            "https://image.tmdb.org?next=/t/p/w500/abc.jpg",
            "https://proxy.example?next=/Items/42/Images/Primary?tag=1",
            // Signed Jellyfin proxy URLs or Jellyfin URLs without a tag or with existing size/crop params.
            "https://proxy.example/Items/42/Images/Primary?expires=1&sig=abc",
            "https://proxy.example/Items/42/Images/Primary?tag=1&sig=abc",
            "https://jf.example/Items/item1/Images/Primary",
            "https://jf.example/Items/item1/Images/Primary?tag=abc&maxWidth=480",
            "https://jf.example/Items/item1/Images/Primary?tag=abc&maxHeight=300",
            "https://jf.example/Items/item1/Images/Primary?tag=abc&fillWidth=200",
            // Other hosts and local paths.
            "http://panel.example:8080/logos/channel1.png",
            "https://cdn.example.net/t/p/w500/not-tmdb.jpg",
            "/storage/emulated/0/poster.jpg",
            "content://media/external/images/1",
        ).forEach { url ->
            assertSame("Expected untouched: $url", url, sizedPictureUrl(url, px(66, 99), Scale.FIT))
            assertSame("Expected untouched: $url", url, sizedPictureUrl(url, px(66, 99), Scale.FILL))
            assertFalse("Expected non-resizable: $url", isResizablePictureUrl(url))
        }

        // Eligible plain TMDB and tagged Jellyfin URLs are recognized as resizable.
        assertTrue(isResizablePictureUrl("https://image.tmdb.org/t/p/w500/abc.jpg"))
        assertTrue(isResizablePictureUrl("https://media.themoviedb.org/t/p/original/abc.jpg"))
        assertTrue(isResizablePictureUrl("http://192.168.1.5:8096/Items/abc123/Images/Primary?tag=deadbeef"))
    }

    private object DummyImage : Image {
        override val size: Long = 16L
        override val width: Int = 4
        override val height: Int = 4
        override val shareable: Boolean = true
        override fun draw(canvas: Canvas) = Unit
    }

    @Test
    fun `real Coil loader keeps working small variant after original 404 and recovers after 404 expiry or clear`() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val smallStatus = AtomicInteger(200)
        val origStatus = AtomicInteger(404)
        val payload = byteArrayOf(1, 2, 3, 4)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val rawQuery = exchange.requestURI.rawQuery.orEmpty()
            val fullPath = exchange.requestURI.rawPath + if (rawQuery.isEmpty()) "" else "?$rawQuery"
            requests += fullPath
            val status = if ("maxWidth=" in rawQuery) smallStatus.get() else origStatus.get()
            // Advertise long cacheability on both 200 and 404/410 to prove PictureCacheStrategy
            // caches 200s while keeping negative responses out of the persistent disk cache.
            exchange.responseHeaders.add("Cache-Control", "public, max-age=86400")
            if (status in 200..299) {
                exchange.sendResponseHeaders(status, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            } else {
                exchange.sendResponseHeaders(status, -1)
                exchange.close()
            }
        }
        server.start()

        val cacheDir = Files.createTempDirectory("owntv-picture-cache").toFile()
        var now = 1_000L
        val failed = FailedPictures { now }
        val context = ContextWrapper(null)
        val http = OkHttpClient()
        val diskCache = DiskCache.Builder()
            .directory(cacheDir.toOkioPath())
            .maxSizeBytes(2L * 1024 * 1024)
            .build()
        val loader = ImageLoader.Builder(context)
            .mainCoroutineContext(Dispatchers.Unconfined)
            .memoryCache(null)
            .diskCache(diskCache)
            .components {
                add(PictureSizeInterceptor())
                add(FailedPicturesInterceptor(failed) { true })
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { http },
                        cacheStrategy = { PictureCacheStrategy },
                        connectivityChecker = { ConnectivityChecker.ONLINE },
                    ),
                )
                add(Decoder.Factory { _, _, _ -> Decoder { DecodeResult(DummyImage, isSampled = false) } })
            }
            .build()

        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val item1 = "$base/Items/item1/Images/Primary?tag=abc"
            val item1Small = "$item1&maxWidth=256"

            // 1. Small variant succeeds and is persisted to disk; large original then 404s.
            val firstSmall = loader.execute(
                ImageRequest.Builder(context).data(item1).size(66, 99).scale(Scale.FILL).build(),
            )
            assertTrue("Expected first small load to succeed: $firstSmall", firstSmall is SuccessResult)
            assertEquals(listOf("/Items/item1/Images/Primary?tag=abc&maxWidth=256"), requests)

            val large404 = loader.execute(
                ImageRequest.Builder(context).data(item1).size(Size.ORIGINAL).build(),
            )
            assertTrue(large404 is ErrorResult)
            assertTrue(item1 in failed)
            assertFalse(item1Small in failed)

            // Even if the server now 404s everything, the next small card still serves the cached small variant.
            smallStatus.set(404)
            requests.clear()
            val secondSmall = loader.execute(
                ImageRequest.Builder(context).data(item1).size(66, 99).scale(Scale.FILL).memoryCachePolicy(CachePolicy.DISABLED).build(),
            )
            assertTrue("Working small cache must not be suppressed by failed original: $secondSmall", secondSmall is SuccessResult)
            assertTrue("Expected disk cache hit with 0 network calls, saw $requests", requests.isEmpty())

            // 2. Sized 404 falls back to original 200; next small skips failed sized and serves cached original.
            val item2 = "$base/Items/item2/Images/Primary?tag=def"
            val item2Small = "$item2&maxWidth=256"
            smallStatus.set(404)
            origStatus.set(200)
            requests.clear()
            val fallbackFirst = loader.execute(
                ImageRequest.Builder(context).data(item2).size(66, 99).scale(Scale.FILL).build(),
            )
            assertTrue(fallbackFirst is SuccessResult)
            assertEquals(
                listOf("/Items/item2/Images/Primary?tag=def&maxWidth=256", "/Items/item2/Images/Primary?tag=def"),
                requests,
            )
            assertTrue(item2Small in failed)
            assertFalse(item2 in failed)

            requests.clear()
            val fallbackSecond = loader.execute(
                ImageRequest.Builder(context).data(item2).size(66, 99).scale(Scale.FILL).memoryCachePolicy(CachePolicy.DISABLED).build(),
            )
            assertTrue(fallbackSecond is SuccessResult)
            assertTrue("Expected failed small skip + original disk hit, saw $requests", requests.isEmpty())

            // 3. Both 404: retry is blocked during FailedPictures window, then succeeds after 10-min expiry.
            val item3 = "$base/Items/item3/Images/Primary?tag=ghi"
            smallStatus.set(404)
            origStatus.set(404)
            requests.clear()
            val deadFirst = loader.execute(
                ImageRequest.Builder(context).data(item3).size(66, 99).scale(Scale.FILL).build(),
            )
            assertTrue(deadFirst is ErrorResult)
            assertEquals(2, requests.size)

            requests.clear()
            val deadCached = loader.execute(
                ImageRequest.Builder(context).data(item3).size(66, 99).scale(Scale.FILL).build(),
            )
            assertTrue(deadCached is ErrorResult)
            assertTrue("Expected FailedPictures short-circuit, saw $requests", requests.isEmpty())

            // Server recovers and 10 minutes pass: disk cache did NOT retain the 404, so reload succeeds.
            smallStatus.set(200)
            now += 10 * 60_000L
            val recoveredAfterExpiry = loader.execute(
                ImageRequest.Builder(context).data(item3).size(66, 99).scale(Scale.FILL).build(),
            )
            assertTrue("Expected recovery after expiry without stale cached 404: $recoveredAfterExpiry", recoveredAfterExpiry is SuccessResult)
            assertEquals(listOf("/Items/item3/Images/Primary?tag=ghi&maxWidth=256"), requests)

            // 4. 410 Gone recovers immediately after reconnect clear().
            val item4 = "$base/Items/item4/Images/Primary?tag=jkl"
            smallStatus.set(410)
            origStatus.set(410)
            assertTrue(loader.execute(ImageRequest.Builder(context).data(item4).size(66, 99).scale(Scale.FILL).build()) is ErrorResult)

            smallStatus.set(200)
            failed.clear()
            val recoveredAfterReconnect = loader.execute(
                ImageRequest.Builder(context).data(item4).size(66, 99).scale(Scale.FILL).build(),
            )
            assertTrue("Expected recovery after reconnect clear: $recoveredAfterReconnect", recoveredAfterReconnect is SuccessResult)

            // 5. Even a pre-existing poisoned 404 entry on disk is ignored by PictureCacheStrategy.read().
            val netReq = NetworkRequest(url = item4)
            val readResult = PictureCacheStrategy.read(
                cacheResponse = NetworkResponse(code = 404),
                networkRequest = netReq,
                options = Options(context),
            )
            assertNotNull(readResult.request)
            assertNull(readResult.response)
        } finally {
            loader.shutdown()
            diskCache.shutdown()
            server.stop(0)
            http.dispatcher.executorService.shutdown()
            http.connectionPool.evictAll()
            cacheDir.deleteRecursively()
        }
    }
}
