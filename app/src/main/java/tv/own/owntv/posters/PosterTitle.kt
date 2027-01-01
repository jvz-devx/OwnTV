package tv.own.owntv.posters

import java.util.Locale
import tv.own.owntv.core.catalog.ProviderCatalogMetadataParser
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.model.MediaType

/** A local catalogue entry. Use its id to read the original playlist title before searching. */
data class PosterTitle(val type: MediaType, val name: String, val year: Int?, val id: Long? = null) {
    companion object {
        fun movie(movie: MovieEntity) = PosterTitle(MediaType.MOVIE, movie.name, movie.year ?: movie.parsedYear, movie.id)
        fun series(series: SeriesEntity) = PosterTitle(MediaType.SERIES, series.name, series.year ?: series.parsedYear, series.id)
    }
}

internal data class PosterQuery(val type: MediaType, val name: String, val year: Int?) {
    val key = "$type|$year|${name.titleKey()}"
}

/** Some playlists put a stream address or credentials in the title field. Never search for those. */
private val PRIVATE_TEXT = Regex(
    """(?i)://|www\.|^[/\\]|[\u0000-\u001f]|\b(?:user(?:name)?|pass(?:word)?|api[_-]?key|token|auth|signature)\s*=""",
)
private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
private val YEAR = Regex("""\b(?:19|20)\d{2}\b""")

internal fun String.titleKey(): String = lowercase(Locale.ROOT).replace(NOT_WORD, " ").trim()

internal fun PosterTitle.query(): PosterQuery? {
    if (type != MediaType.MOVIE && type != MediaType.SERIES) return null
    if (name.length > 300 || PRIVATE_TEXT.containsMatchIn(name.trim())) return null

    // Keep numbers in titles like "1917 (2019)" and "Blade Runner 2049 (2017)". Core strips all
    // year-shaped words, so protect the ones that aren't the release year before cleaning IPTV tags.
    val release = year?.takeIf { it in 1888..2099 }
    val raw = name.trim()
    if (YEAR.matches(raw)) return PosterQuery(type, raw, release?.takeUnless { it.toString() == raw })
    val lastYear = YEAR.findAll(name).lastOrNull()
    val protected = YEAR.replace(name) { match ->
        if (match.range == lastYear?.range && (release == null || match.value.toInt() == release)) match.value
        else "${match.value}y"
    }
    val parsed = ProviderCatalogMetadataParser.parse(protected, release)
    val clean = parsed.canonicalTitle.replace(PROTECTED_NUMBER, "$1")
    if (clean.length !in 1..160 || clean.titleKey().isEmpty()) return null
    return PosterQuery(type, clean, parsed.parsedYear)
}

private val PROTECTED_NUMBER = Regex("""\b((?:19|20)\d{2})y\b""")
