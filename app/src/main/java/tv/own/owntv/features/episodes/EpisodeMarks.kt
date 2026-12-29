package tv.own.owntv.features.episodes

import java.text.Normalizer
import java.util.Locale

/** [text] as a number of 24 bits, never 0: that means there is no text. */
internal fun shortHash(text: String): Int {
    var hash = 0x811C9DC5.toInt()
    for (char in text) hash = (hash xor char.code) * 0x01000193
    return ((hash ushr 24) xor (hash and 0xFFFFFF)).coerceAtLeast(1)
}

/** How the episode [name] of [show] is recognised again. */
internal fun episodeMark(show: String, season: Int, number: Int, remoteId: String?, name: String): EpisodeMark = EpisodeMark(
    season = season.coerceAtLeast(0),
    number = number.coerceAtLeast(0),
    id = remoteId?.takeIf { it.isNotBlank() }?.let(::shortHash) ?: 0,
    title = episodeTitle(show, name)?.let(::shortHash) ?: 0,
)

/**
 * What is left of an episode's [name] that belongs to this episode alone: without the name of the [show], its number,
 * the quality and anything in brackets. When that is nothing, as with "Episode 5", the number written in the name, or
 * null without one.
 */
internal fun episodeTitle(show: String, name: String): String? {
    val number = SeasonEpisode.find(name)
    // With a number in it, what stands before that is the show again, often written in another way: with the
    // language, or without the year. As a title it would be the same for every episode.
    val bare = words((if (number == null) name else name.substring(number.range.last + 1)).replace(Brackets, " "))
    val own = words(show.replace(Brackets, " "))
    // Only at the front: a show called "Friends" can have an episode "The One with the Friends".
    val title = (if (own.isNotEmpty() && bare.take(own.size) == own) bare.drop(own.size) else bare).filterNot(Quality::matches)
    val text = title.filterNot { word -> word.all(Char::isDigit) }
    // "Episode 5", "Aflevering 5", "5": the number says it all, and the number is what a provider changes.
    val numbered = text.size <= 1 && text.size < title.size
    if (!numbered && text.sumOf { it.length } >= MIN_LETTERS) return title.joinToString(" ")
    return number?.let { "s${it.groupValues[1].toInt()}e${it.groupValues[2].toInt()}" }
}

private fun words(text: String): List<String> =
    Normalizer.normalize(text, Normalizer.Form.NFKD).replace(Accents, "").lowercase(Locale.ROOT).split(Separators).filter { it.isNotEmpty() }

/** Shorter than this is more likely a tag than a title. */
private const val MIN_LETTERS = 4

private val SeasonEpisode = Regex("""\bS(\d{1,4})[\s._-]*E(\d{1,5})\b""", RegexOption.IGNORE_CASE)
private val Brackets = Regex("""\[[^]]*]|\([^)]*\)""")
private val Accents = Regex("""\p{Mn}+""")
private val Separators = Regex("""[^\p{L}\p{N}]+""")
private val Quality = Regex("4k|8k|uhd|fhd|hd|sd|hdr|hdr10|hevc|[hx]26[45]|2160p|1080p|720p|480p|web|webrip|bluray")
