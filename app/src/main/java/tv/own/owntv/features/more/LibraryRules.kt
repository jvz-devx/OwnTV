package tv.own.owntv.features.more

import tv.own.owntv.core.customize.ItemCategory
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.shell.MainSection

/** The pages of the Library, top to bottom. [DEVELOPER] exists only in local builds (BuildConfig.DEV_TOOLS). */
enum class LibraryPage { FAVORITES, HISTORY, DOWNLOADS, FILES, CUSTOMIZE, BACKUP, LOCAL_SYNC, ERROR_LOG, ABOUT, DEVELOPER }

/** The pages that ask for the Settings PIN when it is on: each of them can change or copy settings. */
internal val LibraryPinPages = setOf(LibraryPage.CUSTOMIZE, LibraryPage.BACKUP, LibraryPage.LOCAL_SYNC, LibraryPage.DEVELOPER)

/**
 * The page that is open. Downloads and Files are sections of their own, because the player and the remote
 * shortcuts know them as such; every other page belongs to the Library section and is [chosen] in it.
 */
internal fun libraryPageFor(section: MainSection, chosen: LibraryPage): LibraryPage = when (section) {
    MainSection.DOWNLOADS -> LibraryPage.DOWNLOADS
    MainSection.FILES -> LibraryPage.FILES
    else -> if (chosen == LibraryPage.DOWNLOADS || chosen == LibraryPage.FILES) LibraryPage.FAVORITES else chosen
}

/** The section that shows [page]. */
internal fun LibraryPage.section(): MainSection = when (this) {
    LibraryPage.DOWNLOADS -> MainSection.DOWNLOADS
    LibraryPage.FILES -> MainSection.FILES
    else -> MainSection.MORE
}

/**
 * A list that keeps what the user took out of it. [now] is what is stored, [before] what was on screen. An
 * item of [before] that is gone from [now] stays at its place when [kept] holds its id, so a favorite that
 * was removed by mistake can be put back with the same press.
 */
internal fun <T> keepListed(before: List<T>, now: List<T>, kept: Set<Long>, id: (T) -> Long): List<T> {
    if (kept.isEmpty() || before.isEmpty()) return now
    val stored = now.mapTo(HashSet(), id)
    val result = now.toMutableList()
    before.forEachIndexed { i, item ->
        if (id(item) in stored || id(item) !in kept) return@forEachIndexed
        // After the item it followed on screen. That one is in the result by now if it is kept as well.
        val previous = before.subList(0, i).lastOrNull { b -> result.any { id(it) == id(b) } }
        result.add(if (previous == null) 0 else result.indexOfFirst { id(it) == id(previous) } + 1, item)
    }
    return result
}

/**
 * These stored favorites with what the user took out of them, see [keepListed]. A channel that is only kept listed
 * keeps its programme too, because the guide was not asked about it. For a stored one, no answer means nothing is on.
 */
internal fun FavouriteLists.keeping(before: FavouriteLists, touched: Set<FavouriteKey>): FavouriteLists {
    fun ids(type: MediaType) = touched.filter { it.first == type }.mapTo(HashSet()) { it.second }
    val gone = ids(MediaType.LIVE) - live.mapTo(HashSet()) { it.id }
    return copy(
        live = keepListed(before.live, live, ids(MediaType.LIVE)) { it.id },
        movies = keepListed(before.movies, movies, ids(MediaType.MOVIE)) { it.id },
        series = keepListed(before.series, series, ids(MediaType.SERIES)) { it.id },
        onNow = before.onNow.filterKeys { it in gone } + onNow,
    )
}

/**
 * Those of these favorites that [view] may not show any more: a playlist dropped them, or moved them to a locked
 * folder. What is only kept listed still says the folder it was in before, so [categoryOf] has to look it up.
 */
internal suspend fun Set<FavouriteKey>.goneFrom(view: LibraryView, categoryOf: suspend (FavouriteKey) -> ItemCategory): Set<FavouriteKey> =
    filterTo(HashSet()) { key ->
        when (val category = categoryOf(key)) {
            is ItemCategory.Found -> view.holds(key.first, category.id)
            ItemCategory.Unresolved -> true
        }
    }

/** Whether [lists] still have every title this Move names. */
internal fun FavouriteMove.isIn(lists: FavouriteLists): Boolean = when (type) {
    MediaType.LIVE -> lists.live.map { it.id }
    MediaType.MOVIE -> lists.movies.map { it.id }
    else -> lists.series.map { it.id }
}.toHashSet().containsAll(ids)

/** Where focus goes when the item at [index] leaves a list: the next one, or the one before it at the end. */
internal fun <T> neighbourOf(list: List<T>, index: Int): T? = list.getOrNull(index + 1) ?: list.getOrNull(index - 1)

/**
 * Who gets the focus of [gone], a row of [before] that is not in [now]: the first row after it that is still there,
 * else the last one before it. Null when none of them is left.
 */
internal fun <T> heirOf(before: List<T>, now: List<T>, gone: T): T? {
    val at = before.indexOf(gone)
    if (at < 0) return now.firstOrNull()
    val left = now.toSet()
    return before.drop(at + 1).firstOrNull { it in left } ?: before.take(at).lastOrNull { it in left } ?: now.firstOrNull()
}

/**
 * Which item of the Favorites list shows entry [index]. Every channel is an item of its own. The posters after
 * them are [perRow] to an item, and have a heading above them when there are channels. Below zero stays below zero.
 */
internal fun favouriteItemOf(index: Int, channels: Int, perRow: Int): Int =
    if (index < channels) index else channels + (if (channels > 0) 1 else 0) + (index - channels) / perRow

/** OK on this entry plays it. A show without a watched episode has nothing to go on with, so OK opens its page. */
internal val HistoryEntry.plays: Boolean get() = type != MediaType.SERIES || episode != null

/** Everything watched, newest first, whatever it is. */
internal fun HistoryLists.newestFirst(): List<HistoryEntry> = (live + movies + series).sortedByDescending { it.watchedAt }
