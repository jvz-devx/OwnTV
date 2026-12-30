package tv.own.owntv.features.sources

import java.text.Normalizer
import java.util.Locale
import tv.own.owntv.features.groups.GroupLanguage

/** One film as [SameFilm] compares it. [signature] is core's comparable form of the title. */
internal data class FilmLabel(
    val name: String,
    val group: String?,
    val signature: String,
    val year: Int?,
    val sourceId: Long,
    val categoryId: Long?,
) {
    private val plain = PictureMarks.strip(name)

    /** The language it is for: a code in its name, or else its group. Words in a title say nothing about its language. */
    val voice: String?
    val groupVoice: String? = group?.let { GroupLanguage.withCountry(it) }?.let(SameFilm::spoken)

    init {
        voice = GroupLanguage.withCountry(plain, words = false)?.let(SameFilm::spoken) ?: groupVoice
    }

    /** See [SameChannel.tongue]. */
    val tongue: String? = SameChannel.tongue(voice, group)

    /** What else the name says about this version: dubbed or subtitled, a longer cut, a recording in a cinema. */
    val extras: Set<String> = SameFilm.extrasOf(plain)
}

/** When two films in the playlists are certainly the same film in the same language. */
internal object SameFilm {

    fun certain(a: FilmLabel, b: FilmLabel): Boolean {
        if (a.signature.isBlank() || a.signature != b.signature || a.extras != b.extras) return false
        val sameGroup = a.sourceId == b.sourceId && a.categoryId != null && a.categoryId == b.categoryId
        val sameYear = if (a.year != null && b.year != null) a.year == b.year else a.year == b.year && sameGroup
        if (!sameYear || SameChannel.clash(a.groupVoice, b.groupVoice) || a.tongue != b.tongue) return false
        if (a.voice != null && b.voice != null) return a.voice == b.voice
        return a.voice == null && b.voice == null && sameGroup
    }

    /** The same title, in any language or cut. A remake says another year. */
    fun possible(a: FilmLabel, b: FilmLabel): Boolean =
        a.signature.isNotBlank() && a.signature == b.signature && (a.year == null || b.year == null || a.year == b.year)

    /** A film has one English and one German version, whatever the country. Spanish and Portuguese have two. */
    fun spoken(voice: String): String = if (voice.startsWith("en-") || voice.startsWith("de-")) voice.substringBefore('-') else voice

    fun extrasOf(name: String): Set<String> {
        val inBrackets = brackets.findAll(name).flatMap { wordsOf(it.groupValues[1]) }
            .filterNot { it.length == 4 && it.toIntOrNull() in YEARS }
        val outside = versionWords.findAll(fold(brackets.replace(name, " "))).map { it.value }
        // A code in brackets is the language, and that is compared by itself.
        return (inBrackets + outside).filterNot { it.length <= 3 && GroupLanguage.mark("[${it.uppercase(Locale.ROOT)}]") != null }
            .map { SAME_WORD[it] ?: it }.toSet()
    }

    private fun wordsOf(text: String): Sequence<String> = fold(text).split(notWord).asSequence().filter { it.isNotEmpty() }

    private fun fold(text: String): String =
        accents.replace(Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD), "")

    private val YEARS = 1900..2099
    private val brackets = Regex("""[\[({]([^\[\](){}]*)[\])}]""")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")
    private val accents = Regex("\\p{InCombiningDiacriticalMarks}")
    private val SAME_WORD = mapOf("subbed" to "sub", "subs" to "sub", "dubbed" to "dub", "multisub" to "sub", "ts" to "cam", "hdts" to "cam", "hdcam" to "cam")
    private val versionWords = Regex(
        """\b(?:gesproken|nagesynchroniseerd|ondertiteld|dub|dubbed|subs?|subbed|multi|multisub|dual|vost|vostfr|vf|vff|vfq|""" +
            """truefrench|dublado|legendado|castellano|latino|synchro|omu|""" +
            """extended|uncut|unrated|director s|director's|3d|cam|hdcam|hdts)\b""",
    )
}
