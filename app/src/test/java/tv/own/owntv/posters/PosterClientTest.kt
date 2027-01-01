package tv.own.owntv.posters

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.model.MediaType.MOVIE
import tv.own.owntv.core.model.MediaType.SERIES

class PosterClientTest {
    private val movie = PosterQuery(MOVIE, "Dune", 1984)
    private val show = PosterQuery(SERIES, "The Office", 2001)
    private val movieArt = "https://m.media-amazon.com/images/M/1984.jpg"
    private val showArt = "https://static.tvmaze.com/uploads/images/medium_portrait/1/2001.jpg"
    private val films = """
        {"success":true,"results":[
          {"title":"Dune","year":2021,"type":"Movie","poster":"https://m.media-amazon.com/images/M/2021.jpg"},
          {"title":"Planet Dune","year":1984,"type":"Movie","poster":"https://m.media-amazon.com/images/M/wrong.jpg"},
          {"title":"Dune","year":2000,"type":"Mini Series","poster":"https://m.media-amazon.com/images/M/2000.jpg"},
          {"title":"Dune","year":"1984","type":"Movie","poster":"$movieArt","watchUrl":"https://invalid.invalid/"}
        ]}
    """.trimIndent()
    private val shows = """
        [
          {"score":1,"show":{"name":"The Office","premiered":"2005-03-24","image":null}},
          {"score":0.8,"show":{"name":"The Office","premiered":"2001-07-09","image":{
             "medium":"$showArt","original":"https://static.tvmaze.com/uploads/images/original_untouched/1/2001.jpg"}}}
        ]
    """.trimIndent()

    @Test fun `FreeAPI chooses the right film including when a miniseries is present`() {
        assertEquals(movieArt, movie.match(films))
        assertNull(movie.copy(year = 2000).match(films))
        assertNull(movie.copy(year = 1985).match(films))
        assertNull(movie.copy(year = null).match(films))
        assertNull(movie.copy(name = "Dune 2").match(films))
        assertNull(movie.match(films.replace(movieArt, "")))
        assertNull(movie.match(films.replace("2021", "1984")))
        assertEquals(movieArt, movie.match(films.replace("\"Movie\"", "\"TV Movie\"")))
    }

    @Test fun `TVmaze uses premiere year and ignores popularity and missing art when deciding ambiguity`() {
        assertEquals(showArt, show.match(shows))
        assertNull(show.copy(year = 2005).match(shows))
        assertNull(show.copy(year = null).match(shows))
        assertNull(show.copy(year = 2004).match(shows))
        assertNull(show.match(shows.replace("2001-07-09", "")))
        assertEquals(showArt.replace("medium_portrait", "original_untouched"), show.match(shows.replace(showArt, "")))
    }

    @Test fun `without a year a single exact title in the correct category is sufficient`() {
        val body = """{"success":true,"results":[{"title":"Spider-Man","type":"Movie","poster":"$movieArt"}]}"""
        assertEquals(movieArt, PosterQuery(MOVIE, "SPIDER MAN", null).match(body))
        assertNull(PosterQuery(MOVIE, "Spider", null).match(body))
        assertNull(PosterQuery(MOVIE, "SPIDER MAN", 2002).match(body))
        assertNull(movie.match("""{"success":true,"results":[]}"""))
        assertNull(show.match("[]"))
    }

    @Test fun `malformed or unsuccessful responses are not valid misses`() {
        listOf("", "not json", "{}", """{"results":[]}""", """{"success":false,"results":[]}""",
            """{"success":true,"results":"error"}""").forEach { body ->
            assertThrows(JSONException::class.java) { movie.match(body) }
        }
        listOf("{}", "[null]", """[{"show":null}]""").forEach { body ->
            assertThrows(JSONException::class.java) { show.match(body) }
        }
    }

    @Test fun `replies cannot direct the image loader to arbitrary addresses or watch links`() {
        val unsafe = listOf(
            "http://m.media-amazon.com/images/M/wrong.jpg", "https://m.media-amazon.com.attacker.invalid/images/p.jpg",
            "file:///data/local/art.jpg", "content://posters/1", "https://localhost/a.jpg", "https://127.0.0.1/art",
            "https://m.media-amazon.com@evil.invalid/images/M/1", "https://x:y@m.media-amazon.com/images/M/1",
            "https://m.media-amazon.com:1234/images/M/1", "https://m.media-amazon.com/watch/1",
            "https://m.media-amazon.com/images/../bad", showArt, "null",
        )
        unsafe.forEach { assertNull(it, movie.match(films.replace(movieArt, it))) }
        assertNull(SERIES.posterUrl(movieArt))
        assertNull(SERIES.posterUrl("https://static.tvmaze.com/uploads/images-elsewhere/test.jpg"))
    }

    @Test fun `request has no credentials and never uses an unexpected service`() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = PosterClient(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            reply(request, 200, if (request.url.host == "api.tvmaze.com") shows else films)
        }.build())
        assertEquals(movieArt, client.search(movie))
        assertEquals(showArt, client.search(show))
        assertEquals(listOf(movie.searchUrl(), show.searchUrl()), requests.map { it.url })
        requests.forEach {
            assertEquals("GET", it.method)
            assertEquals(setOf("User-Agent", "Accept"), it.headers.names())
            assertEquals(setOf("q"), it.url.queryParameterNames)
            assertNull(it.body)
        }
    }

    @Test fun `busy servers oversized bodies and HTTP errors are failures`() {
        fun get(status: Int, body: String) = runBlocking {
            PosterClient(OkHttpClient.Builder().addInterceptor { chain ->
                reply(chain.request(), status, body).newBuilder().header("Retry-After", "90").build()
            }.build()).search(movie)
        }
        val busy = assertThrows(PosterServiceBusy::class.java) { get(429, "") }
        assertEquals(90L, busy.retryAfterSeconds)
        assertThrows(PosterServiceBusy::class.java) { get(503, "") }
        assertThrows(IOException::class.java) { get(302, films) }
        assertThrows(IOException::class.java) { get(404, films) }
        assertThrows(IOException::class.java) { get(500, films) }
        assertThrows(IOException::class.java) { get(200, films + " ".repeat(512 * 1024)) }
    }

    @Test fun `cancelling a lookup cancels its actual OkHttp call`() = runBlocking {
        val entered = CompletableDeferred<Call>()
        val finish = CountDownLatch(1)
        val client = PosterClient(OkHttpClient.Builder().addInterceptor { chain ->
            entered.complete(chain.call())
            finish.await(5, TimeUnit.SECONDS)
            reply(chain.request(), 200, films)
        }.build())
        val pending = async { client.search(movie) }
        try {
            val call = withTimeout(5_000) { entered.await() }
            pending.cancelAndJoin()
            assertTrue(call.isCanceled())
        } finally {
            finish.countDown()
        }
    }

    private fun reply(request: Request, code: Int, body: String): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message("Test").body(body.toResponseBody()).build()
}
