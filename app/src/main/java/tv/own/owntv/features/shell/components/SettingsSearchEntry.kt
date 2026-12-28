package tv.own.owntv.features.shell.components

import tv.own.owntv.ui.components.OwnTVIcon

/** One setting as search finds it: by its [title] or its [otherTitle], in the [group] it lives in. */
internal class SettingsSearchEntry(
    val group: String,
    val title: String,
    val icon: OwnTVIcon,
    val chip: String? = null,
    val otherTitle: String? = null,
    val onClick: () -> Unit,
)

/** The settings with [query] in their name. A setting is found by its own name only: "play" lists every setting with "play" in it. */
internal fun matchSettings(entries: List<SettingsSearchEntry>, query: String): List<SettingsSearchEntry> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return entries
        .filter { needle in it.title.lowercase() || it.otherTitle?.lowercase()?.contains(needle) == true }
        .distinctBy { it.group + it.title }
}
