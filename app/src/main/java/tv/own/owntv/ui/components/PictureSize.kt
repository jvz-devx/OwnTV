package tv.own.owntv.ui.components

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.size.Dimension
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Rewrites TMDB and Jellyfin picture addresses to match the drawn width before Coil checks its caches
 * or hits the network. On failure, asks for the original address and notes failures against the
 * address that was actually requested.
 */
internal class PictureSizeInterceptor(
    private val failed: FailedPictures? = null,
    private val online: () -> Boolean = { true },
) : Interceptor {

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val original = chain.request.data as? String ?: return chain.proceed()
        val widthPx = (chain.size.width as? Dimension.Pixels)?.px ?: return chain.proceed()
        val sized = sizedPictureUrl(original, widthPx)
        if (sized === original) return chain.proceed()
        if (failed != null && sized in failed) return chain.proceed()
        val result = chain.withRequest(chain.request.newBuilder().data(sized).build()).proceed()
        if (result !is ErrorResult) return result
        if (result.throwable is CancellationException) throw result.throwable
        if (failed != null) {
            withContext(Dispatchers.IO) { failed.note(sized, result.throwable, online) }
        }
        return chain.proceed()
    }
}

/**
 * Returns a smaller-width variant of [url] when it is a TMDB or Jellyfin picture address wider than
 * needed for [widthPx]; otherwise returns [url] itself with no allocations.
 */
internal fun sizedPictureUrl(url: String, widthPx: Int): String {
    if (widthPx <= 0) return url
    val hostStart = when {
        url.startsWith(HTTPS, ignoreCase = true) -> HTTPS.length
        url.startsWith(HTTP, ignoreCase = true) -> HTTP.length
        else -> return url
    }
    val pathStart = url.indexOf('/', hostStart)
    if (pathStart <= hostStart) return url

    if (isTmdbHost(url, hostStart, pathStart)) {
        return sizeTmdbUrl(url, pathStart, widthPx)
    }
    return sizeJellyfinUrl(url, pathStart, widthPx)
}

private fun isTmdbHost(url: String, start: Int, end: Int): Boolean {
    val len = end - start
    return (len == TMDB_HOST.length && url.regionMatches(start, TMDB_HOST, 0, len, ignoreCase = true)) ||
        (len == TMDB_MEDIA_HOST.length && url.regionMatches(start, TMDB_MEDIA_HOST, 0, len, ignoreCase = true))
}

private fun sizeTmdbUrl(url: String, pathStart: Int, widthPx: Int): String {
    if (!url.regionMatches(pathStart, TMDB_PREFIX, 0, TMDB_PREFIX.length)) return url
    val segStart = pathStart + TMDB_PREFIX.length
    val segEnd = url.indexOf('/', segStart)
    if (segEnd <= segStart || segEnd + 1 >= url.length) return url
    val next = url[segEnd + 1]
    if (next == '?' || next == '#') return url

    val existingWidth = parseTmdbWidth(url, segStart, segEnd) ?: return url
    val needed = ceil(widthPx * WIDTH_MARGIN).toInt()
    val picked = smallestTmdbWidth(needed) ?: return url
    if (picked >= existingWidth) return url

    return StringBuilder(url.length)
        .append(url, 0, segStart)
        .append('w')
        .append(picked)
        .append(url, segEnd, url.length)
        .toString()
}

/** Width represented by a TMDB size segment ("w500", "w600_and_h900_bestv2", "original"), or null if unrecognized. */
private fun parseTmdbWidth(url: String, start: Int, end: Int): Int? {
    val len = end - start
    if (len == ORIGINAL.length && url.regionMatches(start, ORIGINAL, 0, len)) return Int.MAX_VALUE
    if (len < 2 || url[start] != 'w') return null
    var i = start + 1
    var value = 0
    while (i < end) {
        val c = url[i]
        if (c !in '0'..'9') break
        if (value > 100_000) return null
        value = value * 10 + (c - '0')
        i++
    }
    if (i == start + 1 || value <= 0) return null
    if (i == end) return value
    // Also accept w600_and_h900 and w600_and_h900_bestv2 (common in Xtream/M3U feeds).
    if (!url.regionMatches(i, AND_H, 0, AND_H.length)) return null
    i += AND_H.length
    val hStart = i
    while (i < end && url[i] in '0'..'9') i++
    if (i == hStart) return null
    return if (i == end || url[i] == '_') value else null
}

private fun smallestTmdbWidth(needed: Int): Int? {
    for (i in TMDB_WIDTHS.indices) {
        val w = TMDB_WIDTHS[i]
        if (w >= needed) return w
    }
    return null
}

private fun sizeJellyfinUrl(url: String, pathStart: Int, widthPx: Int): String {
    val fragStart = url.indexOf('#', pathStart).let { if (it < 0) url.length else it }
    val queryStart = url.indexOf('?', pathStart).let { if (it < 0 || it > fragStart) fragStart else it }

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
    if (!isJellyfinImageKind(url, kindStart, indexSlash)) return url
    if (indexSlash < queryStart) {
        val idxStart = indexSlash + 1
        if (idxStart >= queryStart) return url
        for (i in idxStart until queryStart) {
            if (url[i] !in '0'..'9') return url
        }
    }

    if (queryStart < fragStart && hasSizeParam(url, queryStart + 1, fragStart)) return url

    val needed = ceil(widthPx * WIDTH_MARGIN).toInt()
    val maxWidth = ((needed + JELLYFIN_STEP - 1) / JELLYFIN_STEP) * JELLYFIN_STEP
    val sep = when {
        queryStart == fragStart -> '?'
        url[fragStart - 1] == '?' || url[fragStart - 1] == '&' -> '\u0000'
        else -> '&'
    }
    return StringBuilder(url.length + 18)
        .append(url, 0, fragStart)
        .apply { if (sep != '\u0000') append(sep) }
        .append(MAX_WIDTH_PARAM)
        .append(maxWidth)
        .append(url, fragStart, url.length)
        .toString()
}

private fun isJellyfinImageKind(url: String, start: Int, end: Int): Boolean {
    val len = end - start
    for (i in JELLYFIN_KINDS.indices) {
        val kind = JELLYFIN_KINDS[i]
        if (len == kind.length && url.regionMatches(start, kind, 0, len, ignoreCase = true)) return true
    }
    return false
}

private fun hasSizeParam(url: String, queryBodyStart: Int, queryEnd: Int): Boolean {
    var pos = queryBodyStart
    while (pos < queryEnd) {
        val amp = url.indexOf('&', pos).let { if (it < 0 || it > queryEnd) queryEnd else it }
        val eq = url.indexOf('=', pos).let { if (it < 0 || it > amp) amp else it }
        val nameLen = eq - pos
        for (i in SIZE_PARAMS.indices) {
            val param = SIZE_PARAMS[i]
            if (nameLen == param.length && url.regionMatches(pos, param, 0, nameLen, ignoreCase = true)) {
                return true
            }
        }
        pos = amp + 1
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
private const val AND_H = "_and_h"
private const val JELLYFIN_ITEMS = "/Items/"
private const val JELLYFIN_IMAGES = "/Images/"
private const val MAX_WIDTH_PARAM = "maxWidth="

/** Small margin above drawn pixels so focus scale stays crisp without over-fetching. */
private const val WIDTH_MARGIN = 1.05

/** Jellyfin maxWidth buckets so nearby tile widths share server and disk caches. */
private const val JELLYFIN_STEP = 64

private val TMDB_WIDTHS = intArrayOf(92, 154, 185, 300, 342, 500, 780, 1280)

private val JELLYFIN_KINDS = arrayOf(
    "Primary",
    "Backdrop",
    "Thumb",
    "Logo",
    "Banner",
    "Art",
    "Disc",
    "Box",
    "BoxRear",
    "Screenshot",
    "Menu",
    "Chapter",
)

private val SIZE_PARAMS = arrayOf("maxWidth", "maxHeight", "width", "height")
