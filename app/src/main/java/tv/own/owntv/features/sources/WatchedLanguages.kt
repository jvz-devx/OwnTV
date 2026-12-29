package tv.own.owntv.features.sources

import java.util.Locale
import tv.own.owntv.core.sports.SportsConfig
import tv.own.owntv.features.groups.GroupLanguage

/**
 * The languages the app may suggest something in: those the user chose for the groups, best first, and without a choice
 * the app's own language and English. Only for what the app picks itself. What the user searches for or kept is theirs.
 */
internal class WatchedLanguages(chosen: List<String>, appLanguage: String) {

    private val codes: List<String> = (if (chosen.isEmpty()) listOf(plain(appLanguage), ENGLISH) else chosen.flatMap { listOf(it) + spokenIn(it) }).distinct()

    /** The place of [language] in the user's order, lower is better. Not known goes last, and null is a language they do not watch. */
    fun rank(language: String?): Int? {
        if (language == null) return codes.size
        val at = (listOf(language) + spokenIn(language)).map(codes::indexOf).filter { it >= 0 }.minOrNull()
        return at
    }

    companion object {
        private const val ENGLISH = "en"

        /** What a title is in: the code in its name, or else its group. A word in a title says nothing. */
        fun of(name: String, group: String?): String? =
            (GroupLanguage.withCountry(PictureMarks.strip(name), words = false) ?: group?.let { GroupLanguage.withCountry(it) })?.let(::plain)

        private fun plain(code: String): String = code.substringBefore('-').ifEmpty { ENGLISH }

        /** A group for one of these says the country and not which of its languages. */
        private fun spokenIn(code: String): List<String> = COUNTRIES[code].orEmpty()

        private val COUNTRIES = mapOf(
            "BE" to listOf("nl", "fr"), "CH" to listOf("de", "fr", "it"), "EXYU" to listOf("sr", "hr", "bs", "sl", "mk"),
        )

        /**
         * Sports settings with the languages the user chose for the groups, for as long as they chose none for sports.
         * Sports writes a language as "NL", and a channel for Belgium has "NL" or "FR".
         */
        fun forSports(config: SportsConfig, chosen: List<String>): SportsConfig {
            if (config.languages != null) return config
            val languages = chosen.flatMap { if (it.first().isLowerCase()) listOf(it) else spokenIn(it) }.map { it.uppercase(Locale.ROOT) }.toSet()
            return if (languages.isEmpty()) config else config.copy(languages = languages)
        }
    }
}
