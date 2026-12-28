package tv.own.owntv.features.shell.components

import tv.own.owntv.ui.components.OwnTVIcon

/** One setting as search finds it: by its [title], its [otherTitle] or the start of one of its [words], in the [group] it lives in. */
internal class SettingsSearchEntry(
    val group: String,
    val title: String,
    val icon: OwnTVIcon,
    val chip: String? = null,
    val otherTitle: String? = null,
    /** What else a user may call it. */
    val words: List<String> = emptyList(),
    val onClick: () -> Unit,
)

/**
 * The settings with [query] in their name: "play" lists every setting with "play" in it. The few that go by
 * other words as well are found from the first letters of those.
 */
internal fun matchSettings(entries: List<SettingsSearchEntry>, query: String): List<SettingsSearchEntry> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return entries
        .filter { entry ->
            needle in entry.title.lowercase() || entry.otherTitle?.lowercase()?.contains(needle) == true ||
                entry.words.any { it.lowercase().startsWith(needle) }
        }
        .distinctBy { it.group + it.title }
}
