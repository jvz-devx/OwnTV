package tv.own.owntv.features.home

import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.HomeConfig
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.live.LiveRailItem

/** Home for someone who never moved a row: what is on now, what they were watching, then films and series. */
private val DefaultOrder = listOf(
    HomeRow.FAVORITE_CHANNELS,
    HomeRow.HERO,
    HomeRow.LIVE_SPORTS,
    HomeRow.RECENT_CHANNELS,
    HomeRow.CONTINUE_MOVIES,
    HomeRow.CONTINUE_SERIES,
    HomeRow.FAVORITE_MOVIES,
    HomeRow.FAVORITE_SERIES,
)

/**
 * The rows of Home from top to bottom, without the ones the user switched off. An order the user made is kept.
 * Trending is not a row they can move, so it goes with the other TMDB lists: in front of the first one, or
 * last. It never opens Home.
 */
internal fun homeRowOrder(config: HomeConfig): List<HomeRow> {
    val own = config.order != HomeConfig().order
    val rows = (if (own) config.order else DefaultOrder + HomeRow.tmdbLists).filter { it != HomeRow.TRENDING && it.implemented }
    val firstList = rows.indexOfFirst { it in HomeRow.tmdbLists }
    // With a list of TMDB at the very top, Trending goes under it.
    val place = if (firstList < 0) rows.size else firstList.coerceAtLeast(1).coerceAtMost(rows.size)
    return (rows.take(place) + HomeRow.TRENDING + rows.drop(place)).filterNot { it in config.hidden }
}

/**
 * The group whose channels Home shows under the favourites: the user's first favourite group, else the first
 * one in the language they watch most. [rail] has both in the user's order. A category of their own counts
 * when it is a favourite. Null when they chose neither, and a group behind a PIN is passed over.
 */
internal fun homeGroup(rail: List<LiveRailItem>): LiveRailItem? {
    val groups = rail.filter { (it.key is LiveKey.Folder || it.key is LiveKey.Custom) && !it.sealed }
    return groups.firstOrNull { it.section == GroupSection.Favourites } ?: groups.firstOrNull { it.section is GroupSection.Language }
}

/** [channels] with the ones that have a programme on now first. */
internal fun <T> onNowFirst(channels: List<T>, onNow: (T) -> Boolean): List<T> {
    val (on, off) = channels.partition(onNow)
    return on + off
}

/** The first [count] of [channels] that are not in the row above already ([above]). Empty when that has them all. */
internal fun <T> besideFavourites(channels: List<T>, above: Set<Long>, count: Int, id: (T) -> Long): List<T> =
    channels.filter { id(it) !in above }.take(count)

/**
 * What the row to continue films or series shows ([items] of [row]): not what Keep watching has already ([kept])
 * when that is one of the [rows] above it. When it comes later, or is off, everything stays.
 */
internal fun <T> beyondKeepWatching(rows: List<HomeRow>, row: HomeRow, items: List<T>, kept: Set<String>, key: (T) -> String): List<T> =
    if (rows.indexOf(HomeRow.HERO) in 0 until rows.indexOf(row)) items.filter { key(it) !in kept } else items

/** [items] without the ones whose [nextEpisode] the row of new episodes shows ([fresh]). */
internal fun <T> besideNews(items: List<T>, fresh: Set<Long>, nextEpisode: (T) -> Long?): List<T> = items.filterNot { nextEpisode(it) in fresh }

/**
 * What Keep watching shows of [items], the newest first: every film and episode, and of the channels only the last
 * one. After zapping along a few, the film would be pushed out of sight, and Recently watched has them all.
 */
internal fun <T> keepWatching(items: List<T>, isChannel: (T) -> Boolean): List<T> {
    val last = items.indexOfFirst(isChannel)
    return items.filterIndexed { i, item -> i == last || !isChannel(item) }
}

/** [items] in the order of [ids]. One that is not in there comes last, in the order it had. */
internal fun <T> inOrderOf(items: List<T>, ids: List<Long>, id: (T) -> Long): List<T> {
    val places = ids.withIndex().associate { (place, it) -> it to place }
    return items.sortedBy { places[id(it)] ?: Int.MAX_VALUE }
}

/**
 * The favourites to show: [fresh], and those of [removed] that were in [shown], each still behind the channel
 * it stood behind. So the row does not close up under the user's finger when they take a favourite away.
 */
internal fun <T> keepRemoved(shown: List<T>, fresh: List<T>, removed: Set<Long>, id: (T) -> Long): List<T> {
    val now = fresh.mapTo(HashSet(), id)
    if (shown.none { id(it) in removed && id(it) !in now }) return fresh
    val result = fresh.toMutableList()
    shown.forEachIndexed { i, item ->
        if (id(item) !in removed || id(item) in now) return@forEachIndexed
        val before = shown.getOrNull(i - 1)?.let(id)
        result.add(result.indexOfFirst { id(it) == before } + 1, item)
    }
    return result
}

/** The programme on a channel tile. */
internal data class OnNow(val title: String, val startMs: Long, val stopMs: Long) {
    fun progress(now: Long): Float = ((now - startMs).toFloat() / (stopMs - startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
}

/** What is on at [now]: from the hours of guide Home loaded with its rows, else from the guide Live TV reads. */
internal fun onNow(slice: List<EpgProgrammeEntity>?, live: XtEpgEntry?, now: Long): OnNow? =
    slice?.firstOrNull { now in it.startMs until it.stopMs }?.let { OnNow(it.title, it.startMs, it.stopMs) }
        ?: live?.takeIf { now in it.startMs until it.stopMs }?.let { OnNow(it.title, it.startMs, it.stopMs) }
