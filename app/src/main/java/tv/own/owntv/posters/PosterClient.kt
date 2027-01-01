package tv.own.owntv.posters

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import tv.own.owntv.core.model.MediaType

/** Only the cleaned name goes over the wire. The year and media type are checked locally. */
internal class PosterClient(shared: OkHttpClient) {
    private val http = shared.newBuilder()
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    /** Null means the service answered but there was no unambiguous poster. Failures must not be cached. */
    suspend fun search(query: PosterQuery): String? = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(query.searchUrl())
            .header("User-Agent", "OwnTV")
            .header("Accept", "application/json")
            .build()
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val poster = response.use {
                        if (it.code == 429 || it.code == 503) {
                            throw PosterServiceBusy(it.header("Retry-After")?.toLongOrNull())
                        }
                        if (!it.isSuccessful) throw IOException("Poster search HTTP ${it.code}")
                        val source = it.body.source()
                        if (source.request(512L * 1024 + 1)) throw IOException("Poster search response too large")
                        query.match(source.readUtf8())
                    }
                    continuation.resume(poster)
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            }
        })
    }
}

internal class PosterServiceBusy(val retryAfterSeconds: Long?) : IOException()

internal fun PosterQuery.searchUrl(): HttpUrl {
    val endpoint = when (type) {
        MediaType.SERIES -> "https://api.tvmaze.com/search/shows"
        MediaType.MOVIE -> "https://freeapi.pro/api/msearch"
        else -> error("Only movies and series have posters")
    }
    return endpoint.toHttpUrl().newBuilder().addQueryParameter("q", name).build()
}

/** Do not follow arbitrary URLs in a search result. In particular FreeAPI also returns watch links. */
internal fun MediaType.posterUrl(value: String?): String? {
    val url = value?.takeIf { it.length <= 2048 }?.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    val known = when (this) {
        MediaType.SERIES -> url.host == "static.tvmaze.com" && url.encodedPath.startsWith("/uploads/images/")
        MediaType.MOVIE -> url.host == "m.media-amazon.com" && url.encodedPath.startsWith("/images/")
        else -> false
    }
    return url.toString().takeIf { known }
}

/**
 * A missing image is still a candidate. If two same-name films match, choosing the only one with
 * art would put a remake's cover on the original. A translated title or an uncertain year can wait.
 */
internal fun PosterQuery.match(body: String): String? {
    val shows = type == MediaType.SERIES
    val results = if (shows) JSONArray(body) else {
        val response = JSONObject(body)
        if (!response.getBoolean("success")) throw JSONException("Movie search failed")
        response.getJSONArray("results")
    }
    val wanted = name.titleKey()
    var matched = false
    var poster: String? = null
    for (i in 0 until results.length()) {
        val item = results.getJSONObject(i)
        val entry = if (shows) item.getJSONObject("show") else item
        if (!shows && entry.getString("type") !in MOVIE_TYPES) continue
        if (entry.getString(if (shows) "name" else "title").titleKey() != wanted) continue
        val released = if (shows) entry.optString("premiered").take(4).toIntOrNull() else entry.optInt("year")
        if (year != null && year != released) continue
        if (matched) return null
        matched = true
        poster = if (shows) {
            val image = entry.optJSONObject("image")
            type.posterUrl(image?.optString("medium")) ?: type.posterUrl(image?.optString("original"))
        } else {
            type.posterUrl(entry.optString("poster"))
        }
    }
    return poster
}

private val MOVIE_TYPES = setOf("Movie", "TV Movie")
