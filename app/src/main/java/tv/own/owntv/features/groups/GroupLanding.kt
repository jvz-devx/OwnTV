package tv.own.owntv.features.groups

import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.live.LiveRailItem

/** A group list with what it was built for, so a list left from before a change is not taken for the new one. */
internal data class ArrangedRail(
    val profileId: Long,
    val sourceIds: List<Long>,
    val languages: List<String>,
    val items: List<LiveRailItem>,
)

/**
 * Where a section opens for someone who has no category to go back to: their favourites when they have any
 * ([hasFavourites]), else their first favourite group, else the first group in a language they watch. Null
 * when they chose none of these, and the section opens on everything as before.
 *
 * [rail] is the arranged group list, so its first group of a kind is the one at the top of the screen.
 */
internal fun preferredLanding(rail: List<LiveRailItem>, hasFavourites: Boolean): LiveKey? {
    if (hasFavourites && rail.any { it.key == LiveKey.Favorites }) return LiveKey.Favorites
    val open = rail.filterNot { it.sealed }
    return (open.firstOrNull { it.section == GroupSection.Favourites } ?: open.firstOrNull { it.section is GroupSection.Language })?.key
}
