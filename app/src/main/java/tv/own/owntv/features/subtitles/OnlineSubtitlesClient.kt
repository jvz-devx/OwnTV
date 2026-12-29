package tv.own.owntv.features.subtitles

import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

/** A film or show as IMDb numbers it. */
data class ImdbTitle(val id: String, val name: String, val year: Int?)

/** One subtitle file the user can pick. */
data class OnlineSubtitle(
    val id: String,
    val downloadUrl: String,
    /** Three letters, "nld"; see [subtitleLanguageCode]. */
    val language: String,
    val releaseName: String,
)

/**
 * OpenSubtitles through Stremio's public add-ons, which take no key and no login: one turns a title into an
 * IMDb id, the other lists every subtitle of that id and serves the files as UTF-8. They are Stremio's servers
 * and come without any promise, so every failure must leave the player as it was.
 *
 * Never log a query: that is the title being watched.
 */
class OnlineSubtitlesClient(okHttpClient: OkHttpClient) {

    class ApiException(val code: Int) : IOException("Subtitles HTTP $code")

    // The shared client does not try a host's second address; these small calls should. Never down to http.
    // The whole call has a limit: someone is waiting in front of the film.
    private val http = okHttpClient.newBuilder().retryOnConnectionFailure(true).followSslRedirects(false)
        .callTimeout(CALL_SECONDS, TimeUnit.SECONDS).build()

    /** The film or show called [title], or null when none is close enough. */
    suspend fun findTitle(title: String, year: Int?, isEpisode: Boolean): ImdbTitle? =
        bestTitle(parseTitles(getJson(titleUrl(title, isEpisode))), title, year, isEpisode)

    /** Every subtitle of a film, or of one episode, in all languages. */
    suspend fun subtitles(imdbId: String, season: Int?, episode: Int?): List<OnlineSubtitle> =
        parseSubtitles(getJson(subtitlesUrl(imdbId, season, episode)), season, episode)

    suspend fun download(subtitle: OnlineSubtitle): ByteArray = withContext(Dispatchers.IO) {
        get(subtitle.downloadUrl.toHttpUrl()) { response ->
            readLimited(response).takeIf { it.isNotEmpty() } ?: throw IOException("Empty subtitle")
        }
    }

    private suspend fun getJson(url: HttpUrl): JSONObject = withContext(Dispatchers.IO) {
        get(url) { response ->
            runCatching { JSONObject(readLimited(response).decodeToString()) }.getOrElse { throw IOException("No JSON in the answer") }
        }
    }

    private fun <T> get(url: HttpUrl, read: (Response) -> T): T =
        http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { response ->
            if (!response.isSuccessful) throw ApiException(response.code)
            read(response)
        }

    private fun readLimited(response: Response): ByteArray {
        val source = response.body.source()
        if (source.request(MAX_BYTES + 1)) throw IOException("Answer too large")
        return source.readByteArray()
    }

    internal companion object {
        private const val TITLES = "https://v3-cinemeta.strem.io"
        private const val SUBTITLES = "https://opensubtitles-v3.strem.io"
        private const val MAX_BYTES = 8L * 1024 * 1024
        private const val CALL_SECONDS = 15L
        private const val USER_AGENT = "OwnTV"

        fun titleUrl(title: String, isEpisode: Boolean): HttpUrl = TITLES.toHttpUrl().newBuilder()
            .addPathSegment("catalog").addPathSegment(if (isEpisode) "series" else "movie").addPathSegment("top")
            .addPathSegment("search=$title.json").build()

        fun subtitlesUrl(imdbId: String, season: Int?, episode: Int?): HttpUrl = SUBTITLES.toHttpUrl().newBuilder()
            .addPathSegment("subtitles")
            .apply {
                if (season != null && episode != null) addPathSegment("series").addPathSegment("$imdbId:$season:$episode.json")
                else addPathSegment("movie").addPathSegment("$imdbId.json")
            }.build()
    }
}

private val IMDB_ID = Regex("tt\\d+")
private val YEAR = Regex("\\d{4}")
private val NOT_NAME = Regex("[^\\p{L}\\p{N}]+")

internal fun isImdbId(id: String?): Boolean = id != null && IMDB_ID.matches(id)

internal fun parseTitles(json: JSONObject): List<ImdbTitle> {
    val metas = json.optJSONArray("metas") ?: return emptyList()
    return (0 until metas.length()).mapNotNull { i ->
        val meta = metas.optJSONObject(i) ?: return@mapNotNull null
        val id = meta.optString("id").takeIf(::isImdbId) ?: return@mapNotNull null
        // "1999" for a film, "2008–2013" for a show.
        ImdbTitle(id, meta.optString("name"), YEAR.find(meta.optString("releaseInfo"))?.value?.toInt())
    }
}

/**
 * The one of [found], best match first, that is [title]. The catalogue also finds a film by its name in another
 * language ("Zwartboek" gives "Black Book"), so the year alone can settle it. A playlist's year for a show is
 * less sure, so there the name goes first. With a year known and nothing that fits, no title beats a wrong one.
 */
internal fun bestTitle(found: List<ImdbTitle>, title: String, year: Int?, isEpisode: Boolean): ImdbTitle? {
    fun String.key() = lowercase(Locale.ROOT).replace(NOT_NAME, " ").trim()
    val wanted = title.key()
    val named = found.filter { it.name.key() == wanted }
    if (year == null) return named.firstOrNull() ?: found.firstOrNull()
    fun ImdbTitle.inYear() = this.year != null && abs(this.year - year) <= 1
    named.firstOrNull { it.year == year }?.let { return it }
    named.firstOrNull { it.inYear() }?.let { return it }
    val byYear = found.firstOrNull { it.inYear() }
    return if (isEpisode) named.firstOrNull() ?: byYear else byYear ?: named.firstOrNull()
}

/** The files in the answer, in its own order. One for another episode, or on another host, is left out. */
internal fun parseSubtitles(json: JSONObject, season: Int?, episode: Int?): List<OnlineSubtitle> {
    val entries = json.optJSONArray("subtitles") ?: return emptyList()
    val found = LinkedHashMap<String, OnlineSubtitle>()
    for (i in 0 until entries.length()) {
        val entry = entries.optJSONObject(i) ?: continue
        val url = entry.optString("url").toHttpUrlOrNull()?.takeIf { it.isHttps && it.host.endsWith(".strem.io") } ?: continue
        val otherEpisode = entry.optInt("episode").let { it > 0 && episode != null && it != episode } ||
            entry.optInt("season").let { it > 0 && season != null && it != season }
        if (otherEpisode) continue
        // The file's name says more than the release's, which can be a whole season or box set.
        val release = entry.text("subtitleFileName")?.let(::withoutExtension) ?: entry.text("movieReleaseName").orEmpty()
        found.getOrPut(url.toString()) {
            OnlineSubtitle(url.toString(), url.toString(), subtitleLanguageCode(entry.optString("lang")), release)
        }
    }
    return wholeFirst(found.values.toList())
}

private val EXTENSION = Regex("\\.[A-Za-z]{3,6}$")

private fun withoutExtension(name: String): String = name.replace(EXTENSION, "")

private fun JSONObject.text(name: String): String? =
    if (isNull(name)) null else optString(name).trim().ifEmpty { null }

/** The server turns every format into SRT except WebVTT, and calls both SRT. */
internal fun subtitleFormat(bytes: ByteArray): String =
    if (bytes.decodeToString(0, minOf(bytes.size, 16)).trimStart('\uFEFF').startsWith("WEBVTT")) "vtt" else "srt"
