package tv.own.owntv.features.epg

/**
 * What the list on screen was sorted and filtered by when it was opened. A favourite that is removed, or a new
 * one, does not move or disappear under the cursor: the list keeps its order until the user leaves it.
 */
internal class GuideVisit(val list: Any, val favourites: Set<Long>) {
    private var places: Map<Long, Int> = emptyMap()

    /** The channels of the Favorites list: those of now, and those that were in it when it was opened. */
    fun listed(now: Set<Long>): Set<Long> = favourites + now

    /** The order [now] with every channel that already had a place in that place, and new ones after them. */
    fun keepPlaces(now: Map<Long, Int>): Map<Long, Int> {
        val added = now.entries.filter { it.key !in places }.sortedBy { it.value }
        val from = (places.values.maxOrNull() ?: -1) + 1
        places = places + added.mapIndexed { i, e -> e.key to from + i }
        return places
    }
}
