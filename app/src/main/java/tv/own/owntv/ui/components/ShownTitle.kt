package tv.own.owntv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject
import tv.own.owntv.core.content.EpisodeTitles
import tv.own.owntv.core.metadata.HeadlineTitle
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.groups.GroupLanguage
import tv.own.owntv.features.groups.GroupPreferencesStore

/** The mark a provider puts before a title, with everything up to the title itself. */
private class LanguageMark(val language: String, val end: Int)

// "|NL| ", "[NL] ", "(NL) ".
private val Enclosed = Regex("""^\s*[|┃│¦\[({]\s*([A-Z]{2,3})\s*[|┃│¦\])}]\s*""")

// "NL - ", "NL| ", "NL: ", "NL ★ ". A dash needs a space after it, so "UK-Pop" is one word.
private val Leading = Regex("""^\s*([A-Z]{2,3})(?:\s*([|┃│¦:•★✪»])\s*|\s*[-–—]\s+)""")

// The two letters of a flag.
private val Flag = Regex("""^\s*([\x{1F1E6}-\x{1F1FF}]{2})\s*(?:[|┃│¦:•-]\s*)?""")

// These codes are words as well, and a film can be called that: "IT: Chapter Two", "US: ...". A colon after one
// of them belongs to the title more often than to the provider.
private val Words = "AM AT HE ID IN IS IT MA NO PA SO US".split(' ').toSet()

/** The spaces that do not break a line. Not every provider means them, and a pattern does not see them as a space. */
private val OddSpaces = Regex("[\u00A0\u2007\u202F]")

private fun languageMark(title: String): LanguageMark? {
    val text = title.replace(OddSpaces, " ")
    val match = Enclosed.find(text) ?: Leading.find(text) ?: Flag.find(text) ?: return null
    val code = match.groupValues[1]
    if (match.groupValues.getOrNull(2) == ":" && code in Words) return null
    // A name of nothing but a mark is the title.
    if (text.substring(match.range.last + 1).none(Char::isLetterOrDigit)) return null
    // With a bar, because that is how it reads a mark and not a word.
    return GroupLanguage.of("$code|")?.let { LanguageMark(it, match.range.last + 1) }
}

/**
 * [title] without the language mark the provider put before it ("NL - De Laatste Polder"), when that is one of the
 * [languages] the viewer chose: then it says nothing new and takes the room of the title. The mark of any other
 * language stays, because there it is the only thing that says which language it is. So without a choice all stay.
 *
 * Only for what is on screen. Searching, sorting, looking up at TMDB and renaming go by the stored name.
 */
internal fun shownTitle(title: String, languages: Collection<String>): String {
    if (languages.isEmpty()) return title
    val mark = languageMark(title)?.takeIf { it.language in languages } ?: return title
    return title.substring(mark.end).trim()
}

/** How the titles of films and series are shown to a viewer of [languages]. */
@Immutable
data class ShownTitles(private val languages: List<String>) {
    fun of(title: String): String = shownTitle(title, languages)

    /** As a large headline, where a mark that is no language ("|MULTI| ") goes too. */
    fun headline(title: String): String = of(title).let { if (languageMark(it) == null) HeadlineTitle.of(it) else it }

    /** What an episode is called without its show and number in front, or null when nothing else is left. */
    fun episode(name: String, show: String): String? = EpisodeTitles.clean(of(name), of(show))
}

/** What the last screen used. A new one starts with it, or its titles would lose their mark after the first frame. */
private var lastShown = ShownTitles(emptyList())

/** The titles for the languages the open profile chose. Once per list, not per card. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun rememberShownTitles(): ShownTitles {
    val settings: SettingsRepository = koinInject()
    val groups: GroupPreferencesStore = koinInject()
    val shown by remember(settings, groups) {
        settings.activeProfileId.distinctUntilChanged()
            .flatMapLatest { groups.observe(it) }
            .map { ShownTitles(it.languages) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(lastShown)
    SideEffect { lastShown = shown }
    return shown
}
