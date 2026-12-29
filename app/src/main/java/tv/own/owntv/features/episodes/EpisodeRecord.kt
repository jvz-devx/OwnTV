package tv.own.owntv.features.episodes

/** What is remembered of one series for one profile. [content] tells whether its stored episodes changed since. */
internal data class EpisodeRecord(val known: KnownEpisodes, val check: EpisodeCheck, val content: Int)

/** News of one series, as Home needs it. [key] survives a resync, [at] is when it came. */
internal data class StoredNews(val key: String, val news: EpisodeNews, val at: Long)

private const val VERSION = "1"
private const val RADIX = 36

/** Ids and titles are kept for the last so many episodes of a show. The others are known by their number. */
private const val HASHED = 400

/** A damaged text must not ask for a list without end. */
private const val EPISODES_MAX = 50_000

private const val DIGITS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
private const val HASH_LENGTH = 4

/**
 * The record as one short line. Episodes are written as "1:1-9,11;2:1-3", so a season costs a few characters, with
 * the ids and titles of the last ones behind them.
 */
internal fun EpisodeRecord.encode(): String = listOf(
    VERSION, check.at.toString(RADIX), check.providerAt?.toString(RADIX).orEmpty(), content.toString(RADIX),
    places(known.present), hashes(known.present), places(known.gone), hashes(known.gone),
).joinToString("|")

/** Null for a text that is damaged or of another version: the series then starts again, with nothing new. */
internal fun decodeRecord(text: String): EpisodeRecord? = runCatching {
    val parts = text.split("|")
    if (parts.size != 8 || parts[0] != VERSION) return null
    EpisodeRecord(
        known = KnownEpisodes(marks(parts[4], parts[5]), marks(parts[6], parts[7])),
        check = EpisodeCheck(parts[1].toLong(RADIX), parts[2].takeIf { it.isNotEmpty() }?.toLong(RADIX)),
        content = parts[3].toInt(RADIX),
    )
}.getOrNull()

internal fun encodeNews(items: List<StoredNews>): String =
    // A line break in a name would be read as the next series.
    items.filterNot { '\n' in it.key }.joinToString("\n") { with(it) { "${news.count}|${news.season}|${news.number}|$at|$key" } }

internal fun decodeNews(text: String): List<StoredNews> = text.split("\n").mapNotNull { line ->
    val parts = line.split("|", limit = 5)
    val numbers = parts.take(4).map { it.toLongOrNull() ?: return@mapNotNull null }
    if (parts.size < 5) null else StoredNews(parts[4], EpisodeNews(numbers[0].toInt(), numbers[1].toInt(), numbers[2].toInt()), numbers[3])
}

private fun places(marks: List<EpisodeMark>): String = buildString {
    var i = 0
    var season = -1
    while (i < marks.size) {
        val first = marks[i]
        var last = i
        while (last + 1 < marks.size && marks[last + 1].season == first.season && marks[last + 1].number == marks[last].number + 1) last++
        if (first.season != season) {
            if (isNotEmpty()) append(';')
            append(first.season).append(':')
            season = first.season
        } else append(',')
        append(first.number)
        if (last > i) append('-').append(marks[last].number)
        i = last + 1
    }
}

private fun hashes(marks: List<EpisodeMark>): String {
    val last = marks.takeLast(HASHED)
    if (last.all { it.id == 0 && it.title == 0 }) return ""
    return buildString { last.forEach { appendHash(it.id); appendHash(it.title) } }
}

/** The lowest 24 bits, in four characters. */
private fun StringBuilder.appendHash(hash: Int) {
    for (shift in 18 downTo 0 step 6) append(DIGITS[(hash ushr shift) and 63])
}

private fun marks(places: String, hashes: String): List<EpisodeMark> {
    if (places.isEmpty()) return emptyList()
    val marks = ArrayList<EpisodeMark>()
    for (group in places.split(";")) {
        val season = group.substringBefore(":").toInt()
        for (range in group.substringAfter(":").split(",")) {
            val from = range.substringBefore("-").toInt()
            val to = range.substringAfter("-").toInt()
            require(to >= from && marks.size + (to.toLong() - from) < EPISODES_MAX)
            for (number in from..to) marks += EpisodeMark(season, number)
        }
    }
    val offset = marks.size - hashes.length / (2 * HASH_LENGTH)
    require(offset >= 0 && hashes.length % (2 * HASH_LENGTH) == 0)
    fun hash(at: Int) = hashes.substring(at, at + HASH_LENGTH).fold(0) { sum, char -> (sum shl 6) or DIGITS.indexOf(char).also { require(it >= 0) } }
    for (i in offset until marks.size) {
        val at = (i - offset) * 2 * HASH_LENGTH
        marks[i] = marks[i].copy(id = hash(at), title = hash(at + HASH_LENGTH))
    }
    return marks
}
