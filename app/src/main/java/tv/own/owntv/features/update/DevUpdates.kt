package tv.own.owntv.features.update

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Updates for a dev build (`UPDATE_CHANNEL` is "dev"). Loaded last, and only in a dev build, so it takes the place of
 * the updater of a stable build there. A stable build has no part of this.
 *
 * [AppUpdater] asks GitHub for the newest release, and GitHub leaves pre-releases out of that answer. That is what keeps dev
 * builds away from a stable app. A dev build asks the same question, and [DevReleases] answers it with the newest dev
 * build. It never offers a stable release: installing one would silently take the TV off the dev builds.
 */
val devUpdateModule: Module = module {
    single {
        val client = get<OkHttpClient>().newBuilder().addInterceptor(DevReleases).build()
        AppUpdater(androidContext(), client, get())
    }
}

/** Turns the question for the newest release into one for all releases, and answers with the newest dev build. */
internal object DevReleases : Interceptor {

    private const val LATEST = "/releases/latest"

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.host != "api.github.com" || !url.encodedPath.endsWith(LATEST)) return chain.proceed(request)
        val all = url.newBuilder()
            .encodedPath(url.encodedPath.removeSuffix("/latest"))
            .addQueryParameter("per_page", "100")
            .build()
        val response = chain.proceed(request.newBuilder().url(all).build())
        if (!response.isSuccessful) return response
        // An answer that cannot be read goes on empty: there is a message for that.
        val newest = response.use { runCatching { newestDevRelease(it.body.string()) }.getOrNull() }
        return response.newBuilder()
            .removeHeader("Content-Length")
            .body(newest?.toString().orEmpty().toResponseBody(response.body.contentType()))
            .build()
    }
}

/** `0.3.3-dev.4`. [isNewerVersion] compares the four numbers, so the last one makes the next dev build newer. */
private val DEV_TAG = Regex("""(\d+)\.(\d+)\.(\d+)-dev\.(\d+)""")

/** How a dev build's file ends on GitHub. No stable app takes a file that does not end in `.apk`. */
private const val DEV_FILE = ".apk.dev"

/** The newest dev build in GitHub's list of [releases], in the shape of a single release, or null when there is none. */
internal fun newestDevRelease(releases: String): JSONObject? {
    val list = JSONArray(releases)
    val newest = (0 until list.length()).mapNotNull(list::optJSONObject)
        .filter { it.optBoolean("prerelease") && !it.optBoolean("draft") && it.devFiles().isNotEmpty() }
        .mapNotNull { release -> devNumbers(release.optString("tag_name"))?.let { it to release } }
        .maxWithOrNull { a, b -> compareNumbers(a.first, b.first) }
        ?.second ?: return null
    return JSONObject()
        .put("tag_name", newest.optString("tag_name"))
        .put("body", newest.optString("body"))
        .put("assets", JSONArray(newest.devFiles() + newest.compileLists()))
}

private fun JSONObject.devFiles(): List<JSONObject> {
    val assets = optJSONArray("assets") ?: return emptyList()
    return (0 until assets.length()).mapNotNull(assets::optJSONObject)
        .filter { it.optString("name").endsWith(DEV_FILE) }
        .map {
            JSONObject()
                .put("name", it.optString("name").removeSuffix(".dev"))
                .put("browser_download_url", it.optString("browser_download_url"))
        }
}

private fun JSONObject.compileLists(): List<JSONObject> {
    val assets = optJSONArray("assets") ?: return emptyList()
    return (0 until assets.length()).mapNotNull(assets::optJSONObject).filter { it.optString("name").endsWith(".dm") }
}

private fun devNumbers(tag: String): List<Int>? =
    DEV_TAG.matchEntire(tag)?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: return null }

private fun compareNumbers(a: List<Int>, b: List<Int>): Int =
    a.zip(b) { x, y -> x.compareTo(y) }.firstOrNull { it != 0 } ?: 0
