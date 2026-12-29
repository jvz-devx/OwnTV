package tv.own.owntv.features.subtitles

import java.util.Locale

/** The languages offered in Settings, as language tags. */
internal val SUBTITLE_LANGUAGE_TAGS = listOf(
    "ar", "bg", "zh-cn", "zh-tw", "hr", "cs", "da", "nl", "en", "et", "fi", "fr",
    "de", "el", "he", "hi", "hu", "id", "it", "ja", "ko", "lv", "lt", "ms", "no",
    "fa", "pl", "pt-br", "pt-pt", "ro", "ru", "sr", "sk", "sl", "es", "sv", "th",
    "tr", "uk", "vi",
)

// OpenSubtitles writes three letters: the ISO code, or one of its own where a language has two forms.
private const val BRAZIL = "pob"
private const val TAIWAN = "zht"
private val OWN_CODES = mapOf(BRAZIL to "pt-BR", TAIWAN to "zh-TW")

/** Other spellings of the same language: older ISO codes, and forms nobody would pick apart in a list. */
private val SAME = mapOf(
    "dut" to "nld", "fre" to "fra", "ger" to "deu", "cze" to "ces", "gre" to "ell", "per" to "fas", "rum" to "ron",
    "slo" to "slk", "chi" to "zho", "may" to "msa", "ice" to "isl", "alb" to "sqi", "mac" to "mkd", "arm" to "hye",
    "baq" to "eus", "geo" to "kat", "bur" to "mya", "wel" to "cym", "scc" to "srp", "scr" to "hrv", "nob" to "nor",
    "spl" to "spa", "spn" to "spa", "zhe" to "zho", "zhc" to "zho",
)

private val TWO_LETTERS: Map<String, String> by lazy {
    Locale.getISOLanguages().filter { it.length == 2 }.associateBy { iso3(it) }
}

private fun iso3(language: String): String = runCatching { Locale.forLanguageTag(language).isO3Language }.getOrDefault("").ifEmpty { language }

/** One code per language, for a tag of the app ("nl", "pt-br") as well as for a code of OpenSubtitles ("dut"). */
internal fun subtitleLanguageCode(tagOrCode: String): String {
    val lower = tagOrCode.trim().lowercase(Locale.ROOT).replace('_', '-')
    if (lower == "pt-br") return BRAZIL
    if (lower == "zh-tw" || lower.startsWith("zh-hant")) return TAIWAN
    val language = lower.substringBefore('-')
    val code = if (language.length == 2) iso3(language) else language
    return SAME[code] ?: code
}

/** The language's name in the app's language, or the code when Java has no name for it. */
internal fun subtitleLanguageName(code: String, display: Locale): String {
    val tag = OWN_CODES[code] ?: TWO_LETTERS[code] ?: code
    return Locale.forLanguageTag(tag).getDisplayName(display).ifBlank { code }
}

/**
 * The languages a search starts with: [chosen] from Settings, else the profile's own subtitle language
 * ([preferred], a two or three letter code), the app's language and English.
 */
internal fun startLanguages(chosen: List<String>, preferred: String, app: Locale): List<String> {
    if (chosen.isNotEmpty()) return chosen.map(::subtitleLanguageCode).distinct()
    return listOf(preferred, app.toLanguageTag().takeIf { app.language.isNotEmpty() }.orEmpty(), "en")
        .filter { it.isNotBlank() }.map(::subtitleLanguageCode).distinct()
}

/** Those of [all] in [languages], the first language on top. */
internal fun inLanguages(all: List<OnlineSubtitle>, languages: List<String>): List<OnlineSubtitle> =
    all.filter { it.language in languages }.sortedBy { languages.indexOf(it.language) }

internal fun languageCounts(all: List<OnlineSubtitle>): Map<String, Int> = all.groupingBy { it.language }.eachCount()

private val DISC = Regex("(?<![a-z])cd[ ._-]?[1-9](?![0-9])", RegexOption.IGNORE_CASE)

// "TS" only in capitals and "cam" only as a whole word, so that other names keep their place.
private val CINEMA = Regex("(?<![A-Za-z0-9])(?:(?i:(?:hd|hq)?cam(?:[ ._-]?rip)?|hd-?ts|telesync)|TS)(?![A-Za-z0-9])")

/**
 * The files that fit most copies on top. Below them those timed to a recording made in a cinema, and last the
 * halves: old uploads cut a film in two for its CDs.
 */
internal fun wholeFirst(all: List<OnlineSubtitle>): List<OnlineSubtitle> = all.sortedBy {
    when {
        DISC.containsMatchIn(it.releaseName) -> 2
        CINEMA.containsMatchIn(it.releaseName) -> 1
        else -> 0
    }
}
