package tv.own.owntv.features.groups

/** One line of the category sheet as it is drawn: a heading, one of the entries, or one of the two rows of its own. */
internal sealed interface GroupRow {
    data class Heading(val section: GroupSection) : GroupRow

    /** The entry at [index] of the list the screen handed over. */
    data class Entry(val index: Int) : GroupRow

    /** The one row the languages the user did not pick are folded into. */
    data class Others(val open: Boolean, val groups: Int) : GroupRow

    /** Opens the question which languages to put first. */
    data object Languages : GroupRow
}

/**
 * The lines of the category sheet over the player, and of the lists that do not use [GroupColumn] yet. [sections] says for every entry which part it is in (null for Favorites,
 * History and the other built-in lists, which come first). While [matches] narrows the list to a search
 * there are only entries: a match in a folded language must not stay hidden.
 *
 * The other languages are folded unless [othersOpen], or when there is nothing else to show. The languages
 * row leads the groups until languages are chosen, and closes the list after that.
 */
internal fun groupRows(
    sections: List<GroupSection?>,
    matches: ((Int) -> Boolean)?,
    othersOpen: Boolean,
    offerLanguages: Boolean,
): List<GroupRow> {
    if (matches != null) return sections.indices.filter(matches).map { GroupRow.Entry(it) }
    val chosen = sections.any { it is GroupSection.OtherLanguage || it is GroupSection.Language }
    val others = sections.count { it is GroupSection.OtherLanguage }
    val open = othersOpen || sections.none { it != null && it !is GroupSection.OtherLanguage }
    return buildList {
        var current: GroupSection? = null
        sections.forEachIndexed { index, own ->
            // The sheet has one part for all of them.
            val section = if (own is GroupSection.OtherLanguage) GroupSection.Others else own
            if (section != null && section != current) {
                if (current == null && offerLanguages && !chosen) add(GroupRow.Languages)
                current = section
                add(if (section == GroupSection.Others) GroupRow.Others(open, others) else GroupRow.Heading(section))
            }
            if (section != GroupSection.Others || open) add(GroupRow.Entry(index))
        }
        if (offerLanguages && chosen) add(GroupRow.Languages)
    }
}