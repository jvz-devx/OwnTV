package tv.own.owntv.features.vod

import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import tv.own.owntv.core.database.entity.nameKeyOf

/**
 * [fresh], with the titles of [kept] still where they are in [shown], the list on screen. The ones that left
 * [fresh] stay in place, and the ones that came back do not jump to the front.
 */
internal fun <T> keepInPlace(shown: List<T>, fresh: List<T>, kept: Set<Long>, id: (T) -> Long): List<T> {
    val held = shown.mapNotNullTo(HashSet()) { title -> id(title).takeIf { it in kept } }
    if (held.isEmpty()) return fresh
    val newest = fresh.associateBy(id)
    // Each one goes behind the title that was in front of it, or to the start (null).
    val behind = HashMap<Long?, MutableList<T>>()
    var front: Long? = null
    for (title in shown) {
        val key = id(title)
        if (key in held) behind.getOrPut(front) { ArrayList() } += newest[key] ?: title
        else if (key in newest) front = key
    }
    val result = ArrayList(behind[null].orEmpty())
    for (title in fresh) {
        val key = id(title)
        if (key in held) continue
        result += title
        behind[key]?.let(result::addAll)
    }
    return result
}

/**
 * The Favorites list of Movies or Series. A title that stops being a favourite stays where it is, with an empty
 * heart, until the user leaves the list: a mistake can be undone at once and the focus has nowhere to jump to.
 *
 * It is read whole and not in pages, because keeping a title in its place needs the list around it. A list of
 * favourites is made by hand, so it stays short.
 */
internal class FavouriteTitles<T : Any>(private val id: (T) -> Long, private val name: (T) -> String) {
    private val toggled = HashSet<Long>()
    private var shown: List<T> = emptyList()
    private var shownFor: Any? = null
    private var generation = 0
    private val readAgain = MutableStateFlow(0)

    /** The heart of [id] is about to change while the list is open. */
    fun onToggled(id: Long) { toggled += id }

    /** The user left the list. The next visit starts from what is a favourite then. */
    fun leave() { toggled.clear(); shown = emptyList(); generation++; refresh() }

    /** Something changed that [titles] is not told about, such as the order. */
    fun refresh() { readAgain.value++ }

    /** Current shown snapshot (for unit tests verifying leave/owner resets). */
    internal fun currentShown(): List<T> = shown

    /** The list of [owner], a profile with its playlists, for [query]. Read again after each of [changes]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun titles(owner: Any, query: String, changes: Flow<Any>, read: suspend () -> List<T>): Flow<PagingData<T>> {
        if (owner != shownFor) {
            toggled.clear()
            shown = emptyList()
            shownFor = owner
            generation++
        }
        return combine(changes, readAgain) { _, _ -> }
            .mapLatest {
                val gen = generation
                val fresh = read()
                // Drop a DB snapshot whose leave() or profile/playlist change happened while read() suspended.
                if (gen != generation) null
                else keepInPlace(shown, fresh, toggled, id).also { shown = it }
            }
            .filterNotNull()
            .distinctUntilChanged()
            .map { titles -> PagingData.from(if (query.isBlank()) titles else withContext(Dispatchers.Default) { titles.named(query) }, Loaded) }
    }

    private fun List<T>.named(query: String): List<T> {
        val wanted = nameKeyOf(query)
        return filter { wanted in nameKeyOf(name(it)) }
    }

    private companion object {
        // Without these a list that is not paged never says it has loaded, and an empty one looks busy for ever.
        val Loaded = LoadState.NotLoading(endOfPaginationReached = true).let { LoadStates(it, it, it) }
    }
}
