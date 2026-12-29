package tv.own.owntv.features.sources

import java.text.Normalizer
import java.util.Locale
import tv.own.owntv.features.groups.GroupLanguage

/** One channel as [SameChannel] compares it: [name] and [group] as the provider wrote them. */
internal data class ChannelLabel(
    val name: String,
    val group: String?,
    val sourceId: Long,
    val categoryId: Long?,
    val guideId: String? = null,
) {
    private val plain = PictureMarks.strip(name)

    /** The language and country it is for: the code in its name, or else its group. Null when neither says. */
    val voice: String?

    /** What the group alone says, to catch two groups that contradict what their names agree on. */
    val groupVoice: String? = group?.let { GroupLanguage.withCountry(it) }

    init {
        // A word in the name is what the channel is about: "France 24" is there in French, English and Arabic.
        val named = GroupLanguage.withCountry(plain, words = false)
        voice = when {
            groupVoice == null -> named
            // Letters alone say less than the group: Bulgarian is written in Cyrillic too.
            named == null || GroupLanguage.mark(plain) == null -> groupVoice
            // "EN|" in a group for the United Kingdom is the British one.
            groupVoice.startsWith("$named-") -> groupVoice
            else -> named
        }
    }

    /** See [SameChannel.tongue]. */
    val tongue: String? = SameChannel.tongue(voice, group)

    /** Its name without the language code and without how the picture looks, in one way of writing. */
    val key: String = SameChannel.keyOf(plain)
}

/**
 * When two channels are certainly the same one, so that the app may go from one to the other by itself. Stricter
 * than the list the user picks from ([tv.own.owntv.core.live.ChannelVersions]): a wrong channel in the
 * wrong language is worse than an error.
 */
internal object SameChannel {

    /**
     * The same name, and known to be in the same language and country. When the language of one of them is not known,
     * only a twin in the same group of the same playlist counts, and only when neither says a language.
     */
    fun certain(a: ChannelLabel, b: ChannelLabel): Boolean {
        if (!isName(a.key) || a.key != b.key) return false
        val guideA = guideCountry(a.guideId)
        val guideB = guideCountry(b.guideId)
        if (guideA != null && guideB != null && guideA != guideB) return false
        if (clash(a.groupVoice, b.groupVoice) || a.tongue != b.tongue) return false
        // "EN" does not say which country, and another playlist can mean another one by it.
        if (a.voice == ENGLISH && a.sourceId != b.sourceId) return false
        if (a.voice != null && b.voice != null) return a.voice == b.voice
        return a.voice == null && b.voice == null && a.sourceId == b.sourceId && a.categoryId != null && a.categoryId == b.categoryId
    }

    /**
     * Two groups for different languages. The start of a name can look like a code ("IT - Chapter Two"), and then
     * the groups still tell the two apart. A country with several languages contradicts none of those.
     */
    fun clash(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        return spoken(a).none { it in spoken(b) }
    }

    private fun spoken(voice: String): List<String> = voice.substringBefore('-').let { listOf(it) + WatchedLanguages.spokenIn(it) }

    /**
     * Which of its languages, when [voice] is a country with several: Belgium has a Dutch and a French channel under
     * one name. Where the group does not say it either this is the group itself, so only the same group is the same.
     */
    fun tongue(voice: String?, group: String?): String? {
        if (voice == null || group == null || voice.first().isLowerCase()) return null
        val name = PictureMarks.strip(group)
        return GroupLanguage.of(withoutCode(name)) ?: keyOf(name)
    }

    private fun isName(key: String): Boolean = key.length >= 2 && key.any { it.isLetter() }

    /** [name] is one that [PictureMarks] has cleaned. Every word that stays counts: a sister channel or a region has one more. */
    fun keyOf(name: String): String {
        val folded = accents.replace(Normalizer.normalize(withoutCode(name).lowercase(Locale.ROOT), Normalizer.Form.NFD), "")
        val out = StringBuilder()
        var last = Kind.GAP
        fun add(kind: Kind, text: String) {
            // "NPO1" is "NPO 1", and the plus of "Discovery +1" is a word of its own.
            if (kind != Kind.GAP && kind != last && out.isNotEmpty() || kind == Kind.PLUS && last == Kind.PLUS) out.append(' ')
            if (kind != Kind.GAP) out.append(text)
            last = kind
        }
        for (c in Normalizer.normalize(folded, Normalizer.Form.NFC)) when {
            c.isDigit() -> add(Kind.DIGIT, Character.digit(c, 10).toString())
            c.isLetter() || c.category in VOWEL_SIGNS -> add(Kind.LETTER, c.toString())
            c == '+' -> add(Kind.PLUS, "plus")
            else -> add(Kind.GAP, "")
        }
        return out.toString()
    }

    /** [name] without the code that says its language. Another code that says something else stays in the name. */
    private fun withoutCode(name: String): String {
        val first = GroupLanguage.mark(name)?.said ?: return name
        var rest = name
        repeat(MAX_CODES) {
            val mark = GroupLanguage.mark(rest)?.takeIf { it.said == first } ?: return rest
            val at = mark.at
            val next = if (at == null) flags.replace(rest, " ") else rest.replaceRange(at, " ")
            if (next.none { it.isLetterOrDigit() }) return "" // only a code and marks: no name to compare
            rest = next
        }
        return rest
    }

    /** "bbcone.uk" is for the United Kingdom. ".tv" is no country here. */
    private fun guideCountry(guideId: String?): String? =
        guideId?.substringAfterLast('.', "")?.trim()?.uppercase(Locale.ROOT)
            ?.let { if (it == "UK") "GB" else it }?.takeIf { it in countries }

    private enum class Kind { GAP, LETTER, DIGIT, PLUS }

    private const val MAX_CODES = 3
    private const val ENGLISH = "en"
    private val accents = Regex("[\\p{InCombiningDiacriticalMarks}\\u064B-\\u065F\\u0670\\u0640]")
    private val flags = Regex("[\\x{1F1E6}-\\x{1F1FF}]{2}")
    private val countries: Set<String> = Locale.getISOCountries().toSet() - "TV"
    // Signs that are part of a word in Hindi or Thai.
    private val VOWEL_SIGNS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK)
}
