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
) {
    private val names by lazy(LazyThreadSafetyMode.NONE) { listOfNotNull(title.lowercase(), otherTitle?.lowercase()) }
    private val starts by lazy(LazyThreadSafetyMode.NONE) { words.map(String::lowercase) }

    fun matches(needle: String) = names.any { needle in it } || starts.any { it.startsWith(needle) }
}

/**
 * The settings with [query] in their name: "play" lists every setting with "play" in it. The few that go by
 * other words as well are found from the first letters of those.
 */
internal fun matchSettings(entries: List<SettingsSearchEntry>, query: String): List<SettingsSearchEntry> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return entries
        .filter { it.matches(needle) }
        .distinctBy { it.group + it.title }
}
