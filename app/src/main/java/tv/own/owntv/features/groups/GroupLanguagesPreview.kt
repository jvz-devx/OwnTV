package tv.own.owntv.features.groups

import tv.own.owntv.core.live.ProviderTags

/** One group of the playlist: its name as the provider writes it, and how many channels are in it (0 for films and series). */
internal data class NamedGroup(val name: String, val channels: Int = 0)

/** A language found in the playlist: how much of it there is, and the first few group names to show for it. */
data class LanguageFound(val code: String, val groups: Int, val channels: Int = 0, val examples: List<String> = emptyList())

/** The languages of [groups], the one with most groups first. The examples keep the playlist's own order. */
internal fun languagesFound(groups: List<NamedGroup>): List<LanguageFound> {
    val byCode = groups.groupBy { GroupLanguage.of(it.name) }
    return GroupLanguage.count(groups.map { it.name }).map { (code, count) ->
        val own = byCode.getValue(code)
        LanguageFound(
            code, count, own.sumOf { it.channels },
            own.asSequence().map { ProviderTags.parse(it.name).name }.distinct().take(PREVIEW_GROUPS).toList(),
        )
    }
}

/** What the group list will look like: the first languages with some of their groups, and the rest by name only. */
internal data class GroupListPreview(val shown: List<LanguageFound>, val rest: List<String>)

/**
 * The preview for the languages [picked], in their order. It has room for three languages, and for fewer
 * groups in each when there are three.
 */
internal fun groupListPreview(picked: List<String>, found: List<LanguageFound>): GroupListPreview {
    val perLanguage = if (picked.size > 2) PREVIEW_GROUPS - 1 else PREVIEW_GROUPS
    val byCode = found.associateBy { it.code }
    return GroupListPreview(
        shown = picked.take(PREVIEW_LANGUAGES).mapNotNull { code -> byCode[code]?.let { it.copy(examples = it.examples.take(perLanguage)) } },
        rest = picked.drop(PREVIEW_LANGUAGES),
    )
}

/** The languages already picked when the page opens: the user's own, or the app's language the first time. */
internal fun languagesPicked(state: GroupLanguagesState, appLanguage: String): List<String> =
    if (state.answered) state.chosen else listOf(appLanguage).filter { code -> state.found.any { it.code == code } }

/**
 * [found] with the languages that were [shown] already in the places they had, and new ones after them. While a
 * playlist comes in the counts change all the time, and a row must not move away under the focus.
 */
internal fun steadyOrder(shown: List<String>, found: List<LanguageFound>): List<LanguageFound> {
    val place = shown.withIndex().associate { (i, code) -> code to i }
    return found.sortedBy { place[it.code] ?: Int.MAX_VALUE }
}

private const val PREVIEW_LANGUAGES = 3
private const val PREVIEW_GROUPS = 3
