package tv.own.owntv.ui.components

import coil3.Extras
import coil3.intercept.Interceptor
import coil3.network.CacheStrategy
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.Options
import coil3.size.Dimension
import coil3.size.Scale
import coil3.size.Size
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil
import kotlin.math.max

/** Marks disk-only prefetch requests so [PictureTurnsInterceptor] does not make visible pictures wait. */
internal val DiskPrefetchExtra = Extras.Key(default = false)

/**
 * Rewrites eligible TMDB and Jellyfin picture addresses to match the drawn bounds before Coil checks
 * its caches or hits the network. Placed BEFORE [FailedPicturesInterceptor] so each actual candidate
 * (sized and fallback original) is checked and noted independently.
 */
internal class PictureSizeInterceptor : Interceptor {

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val original = chain.request.data as? String ?: return chain.proceed()
        val scale = chain.request.defined.scale ?: Scale.FILL
        val sized = sizedPictureUrl(original, chain.size, scale)
        if (sized === original) return chain.proceed()
        val result = chain.withRequest(chain.request.newBuilder().data(sized).build()).proceed()
        if (result !is ErrorResult) return result
        if (result.throwable is CancellationException) throw result.throwable
        return chain.proceed()
    }
}

/**
 * Delegates to Coil's default HTTP cache strategy while refusing to read or persist negative HTTP
 * responses (such as 404 or 410) in the image disk cache, so [FailedPictures]'s retry timer and
 * reconnect recovery can succeed once the source returns.
 */
internal object PictureCacheStrategy : CacheStrategy {
    override suspend fun read(
        cacheResponse: NetworkResponse,
        networkRequest: NetworkRequest,
        options: Options,
    ): CacheStrategy.ReadResult {
        if (cacheResponse.code !in 200..299) {
            return CacheStrategy.ReadResult(networkRequest)
        }
        return CacheStrategy.DEFAULT.read(cacheResponse, networkRequest, options)
    }

    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): CacheStrategy.WriteResult {
        if (networkResponse.code !in 200..299 && networkResponse.code != 304) {
            return CacheStrategy.WriteResult.DISABLED
        }
        return CacheStrategy.DEFAULT.write(cacheResponse, networkRequest, networkResponse, options)
    }
}

/**
 * True when [url] is an eligible TMDB or Jellyfin address that [PictureSizeInterceptor] may rewrite
 * to a smaller variant. Prechecks against [FailedPictures] skip short-circuiting these URLs so a
 * failed original never hides a cached or working sized variant.
 */
internal fun isResizablePictureUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return sizedPictureUrl(url, Size(Dimension(1), Dimension(1)), Scale.FIT) !== url
}

/**
 * Returns a smaller variant of [url] when it is a safe, unsigned TMDB or Jellyfin picture address
 * larger than needed for [size] and [scale]; otherwise returns [url] itself with no allocations.
 *
 * For [Scale.FIT], width-based bounds cover every aspect ratio without softness.
 * For [Scale.FILL], both dimensions must be concrete pixels and width is sized to cover nonstandard
 * aspect ratios up to [MAX_FILL_ASPECT] (square, 16:9, 2.39:1) so cropped art is never softer.
 */
internal fun sizedPictureUrl(url: String, size: Size, scale: Scale): String {
    val widthPx = (size.width as? Dimension.Pixels)?.px ?: return url
    if (widthPx <= 0) return url
    val heightPx = (size.height as? Dimension.Pixels)?.px
    if (scale == Scale.FILL && (heightPx == null || heightPx <= 0)) return url

    val hostStart = when {
        url.startsWith(HTTPS, ignoreCase = true) -> HTTPS.length
        url.startsWith(HTTP, ignoreCase = true) -> HTTP.length
        else -> return url
    }
    val authorityEnd = findAuthorityEnd(url, hostStart)
    if (authorityEnd <= hostStart || authorityEnd >= url.length || url[authorityEnd] != '/') return url

    val neededWidth = when (scale) {
        Scale.FIT -> ceil(widthPx * WIDTH_MARGIN).toInt()
        Scale.FILL -> ceil(max(widthPx.toDouble(), heightPx!! * MAX_FILL_ASPECT) * WIDTH_MARGIN).toInt()
    }
    val neededHeight = if (scale == Scale.FIT && heightPx != null && heightPx > 0) {
        ceil(heightPx * WIDTH_MARGIN).toInt()
    } else {
        0
    }

    if (isTmdbHost(url, hostStart, authorityEnd)) {
        return sizeTmdbUrl(url, authorityEnd, neededWidth)
    }
    return sizeJellyfinUrl(url, authorityEnd, neededWidth, neededHeight, scale)
}

private fun findAuthorityEnd(url: String, hostStart: Int): Int {
    var i = hostStart
    while (i < url.length) {
        val c = url[i]
        if (c == '/' || c == '?' || c == '#') return i
        i++
    }
    return url.length
}

private fun isTmdbHost(url: String, start: Int, end: Int): Boolean {
    val len = end - start
    return (len == TMDB_HOST.length && url.regionMatches(start, TMDB_HOST, 0, len, ignoreCase = true)) ||
        (len == TMDB_MEDIA_HOST.length && url.regionMatches(start, TMDB_MEDIA_HOST, 0, len, ignoreCase = true))
}

private fun sizeTmdbUrl(url: String, pathStart: Int, neededWidth: Int): String {
    if (!url.regionMatches(pathStart, TMDB_PREFIX, 0, TMDB_PREFIX.length)) return url
    val segStart = pathStart + TMDB_PREFIX.length
    val segEnd = url.indexOf('/', segStart)
    if (segEnd <= segStart || segEnd + 1 >= url.length) return url

    // Reject query strings, fragments, and nested path segments (e.g. signed/proxy variants).
    for (i in segEnd + 1 until url.length) {
        val c = url[i]
        if (c == '/' || c == '?' || c == '#') return url
    }

    val existingWidth = parsePlainTmdbWidth(url, segStart, segEnd) ?: return url
    val picked = smallestTmdbWidth(neededWidth) ?: return url
    if (picked >= existingWidth) return url

    return StringBuilder(url.length)
        .append(url, 0, segStart)
        .append('w')
        .append(picked)
        .append(url, segEnd, url.length)
        .toString()
}

/**
 * Width of an uncropped TMDB size segment ("w500", "original"), or null for cropped or unknown
 * variants such as "w600_and_h900_bestv2" or "w600_and_h900_face" whose framing must be preserved.
 */
private fun parsePlainTmdbWidth(url: String, start: Int, end: Int): Int? {
    val len = end - start
    if (len == ORIGINAL.length && url.regionMatches(start, ORIGINAL, 0, len)) return Int.MAX_VALUE
    if (len < 2 || url[start] != 'w') return null
    var value = 0
    for (i in start + 1 until end) {
        val c = url[i]
        if (c !in '0'..'9') return null
        if (value > 100_000) return null
        value = value * 10 + (c - '0')
    }
    return value.takeIf { it > 0 }
}

private fun smallestTmdbWidth(needed: Int): Int? {
    for (i in TMDB_WIDTHS.indices) {
        val w = TMDB_WIDTHS[i]
        if (w >= needed) return w
    }
    return null
}

private fun sizeJellyfinUrl(
    url: String,
    pathStart: Int,
    neededWidth: Int,
    neededHeight: Int,
    scale: Scale,
): String {
    val fragStart = url.indexOf('#', pathStart).let { if (it < 0) url.length else it }
    val queryStart = url.indexOf('?', pathStart).let { if (it < 0 || it > fragStart) fragStart else it }
    // Require a query string with a tag and only known unsigned Jellyfin parameters so signed/proxy
    // URLs or non-Jellyfin servers with similar paths are never modified.
    if (queryStart >= fragStart || !hasSafeJellyfinQuery(url, queryStart + 1, fragStart)) return url

    val imagesAt = indexOfIgnoreCase(url, JELLYFIN_IMAGES, pathStart, queryStart)
    if (imagesAt < 0) return url
    val idStart = url.lastIndexOf('/', imagesAt - 1) + 1
    if (idStart >= imagesAt || idStart < pathStart + JELLYFIN_ITEMS.length) return url
    if (!url.regionMatches(idStart - JELLYFIN_ITEMS.length, JELLYFIN_ITEMS, 0, JELLYFIN_ITEMS.length, ignoreCase = true)) {
        return url
    }
    for (i in idStart until imagesAt) {
        val c = url[i]
        val ok = c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z' || c == '-' || c == '_'
        if (!ok) return url
    }

    val kindStart = imagesAt + JELLYFIN_IMAGES.length
    if (kindStart >= queryStart) return url
    val indexSlash = url.indexOf('/', kindStart).let { if (it < 0 || it >= queryStart) queryStart else it }
    if (!isResizableJellyfinKind(url, kindStart, indexSlash, scale)) return url
    if (indexSlash < queryStart) {
        val idxStart = indexSlash + 1
        if (idxStart >= queryStart) return url
        for (i in idxStart until queryStart) {
            if (url[i] !in '0'..'9') return url
        }
    }

    val maxWidth = bucket64(neededWidth)
    val maxHeight = if (neededHeight > 0) bucket64(neededHeight) else 0
    val sep = if (url[fragStart - 1] == '?' || url[fragStart - 1] == '&') '\u0000' else '&'
    return StringBuilder(url.length + 34)
        .append(url, 0, fragStart)
        .apply { if (sep != '\u0000') append(sep) }
        .append(MAX_WIDTH_PARAM)
        .append(maxWidth)
        .apply {
            if (maxHeight > 0) {
                append('&')
                append(MAX_HEIGHT_PARAM)
                append(maxHeight)
            }
        }
        .append(url, fragStart, url.length)
        .toString()
}

private fun bucket64(pixels: Int): Int = ((pixels + JELLYFIN_STEP - 1) / JELLYFIN_STEP) * JELLYFIN_STEP

private fun isResizableJellyfinKind(url: String, start: Int, end: Int, scale: Scale): Boolean {
    val len = end - start
    if (matchesAny(url, start, len, JELLYFIN_FILL_KINDS)) return true
    return scale == Scale.FIT && matchesAny(url, start, len, JELLYFIN_FIT_ONLY_KINDS)
}

private fun matchesAny(url: String, start: Int, len: Int, candidates: Array<String>): Boolean {
    for (i in candidates.indices) {
        val candidate = candidates[i]
        if (len == candidate.length && url.regionMatches(start, candidate, 0, len, ignoreCase = true)) return true
    }
    return false
}

/**
 * True only when the query contains a non-empty `tag` parameter and every parameter is in the small
 * allowlist of unsigned Jellyfin image parameters (never signatures, expiry tokens, or existing size
 * or crop parameters).
 */
private fun hasSafeJellyfinQuery(url: String, queryBodyStart: Int, queryEnd: Int): Boolean {
    var hasTag = false
    var pos = queryBodyStart
    while (pos < queryEnd) {
        val amp = url.indexOf('&', pos).let { if (it < 0 || it > queryEnd) queryEnd else it }
        if (amp > pos) {
            val eq = url.indexOf('=', pos).let { if (it < 0 || it > amp) amp else it }
            val nameLen = eq - pos
            if (!isAllowedJellyfinParam(url, pos, nameLen)) return false
            if (nameLen == TAG_PARAM.length && url.regionMatches(pos, TAG_PARAM, 0, nameLen, ignoreCase = true)) {
                if (eq + 1 >= amp) return false
                hasTag = true
            }
        }
        pos = amp + 1
    }
    return hasTag
}

private fun isAllowedJellyfinParam(url: String, start: Int, len: Int): Boolean {
    for (i in ALLOWED_JELLYFIN_PARAMS.indices) {
        val param = ALLOWED_JELLYFIN_PARAMS[i]
        if (len == param.length && url.regionMatches(start, param, 0, len, ignoreCase = true)) return true
    }
    return false
}

private fun indexOfIgnoreCase(text: String, needle: String, start: Int, end: Int): Int {
    val limit = end - needle.length
    var i = start
    while (i <= limit) {
        if (text.regionMatches(i, needle, 0, needle.length, ignoreCase = true)) return i
        i++
    }
    return -1
}

private const val HTTP = "http://"
private const val HTTPS = "https://"
private const val TMDB_HOST = "image.tmdb.org"
private const val TMDB_MEDIA_HOST = "media.themoviedb.org"
private const val TMDB_PREFIX = "/t/p/"
private const val ORIGINAL = "original"
private const val JELLYFIN_ITEMS = "/Items/"
private const val JELLYFIN_IMAGES = "/Images/"
private const val MAX_WIDTH_PARAM = "maxWidth="
private const val MAX_HEIGHT_PARAM = "maxHeight="
private const val TAG_PARAM = "tag"

/** Small margin above drawn pixels so focus scale stays crisp without over-fetching. */
private const val WIDTH_MARGIN = 1.05

/** Covers nonstandard artwork up to 2.39:1 widescreen inside any Scale.FILL container without softness. */
private const val MAX_FILL_ASPECT = 2.4

/** Jellyfin maxWidth/maxHeight buckets so nearby tile sizes share server and disk caches. */
private const val JELLYFIN_STEP = 64

private val TMDB_WIDTHS = intArrayOf(92, 154, 185, 300, 342, 500, 780, 1280)

private val JELLYFIN_FILL_KINDS = arrayOf(
    "Primary",
    "Backdrop",
    "Thumb",
    "Box",
    "BoxRear",
    "Screenshot",
    "Chapter",
)

private val JELLYFIN_FIT_ONLY_KINDS = arrayOf(
    "Logo",
    "Banner",
    "Art",
    "Disc",
    "Menu",
)

private val ALLOWED_JELLYFIN_PARAMS = arrayOf(TAG_PARAM, "quality", "format", "api_key")
