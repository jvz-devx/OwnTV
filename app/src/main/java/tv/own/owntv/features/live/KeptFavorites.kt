package tv.own.owntv.features.live

import androidx.paging.PagingSource
import androidx.paging.PagingState
import tv.own.owntv.core.database.entity.ChannelEntity

/** Far more than anyone's favorites. The list is read in one go. */
private const val WHOLE_LIST = 50_000

/**
 * The favorites as they are stored ([stored]), with the channels in [touched] on the place they had in [shown].
 *
 * A channel whose heart was taken off is not stored any more, and one that got its heart back is stored on
 * another place. Both would move the row away from under the focus. So a touched channel stays below the
 * channel that was above it.
 */
internal fun keepTouched(stored: List<ChannelEntity>, shown: List<ChannelEntity>, touched: Set<Long>): List<ChannelEntity> {
    val kept = shown.filter { it.id in touched }
    if (kept.isEmpty()) return stored
    val storedById = stored.associateBy { it.id }
    val keptIds = kept.mapTo(HashSet()) { it.id }
    val rows = stored.filterTo(ArrayList(stored.size + kept.size)) { it.id !in keptIds }
    var above: ChannelEntity? = null
    shown.forEach { channel ->
        if (channel.id in keptIds) {
            val at = above?.let { a -> rows.indexOfFirst { it.id == a.id } } ?: -1
            rows.add(at + 1, storedById[channel.id] ?: channel)
            above = channel
        } else if (channel.id in storedById) {
            above = channel
        }
    }
    return rows
}

/** Which channels of the Favorites list stay in it without their heart, until the user leaves that list. */
internal class KeptFavorites {
    private var touched: Set<Long> = emptySet()
    /** What each search in the list showed last, with "" for the whole list. */
    private val shown = HashMap<String, List<ChannelEntity>>()
    private var source: PagingSource<Int, ChannelEntity>? = null

    /** The heart of [channelId] was pressed while the list is open. */
    @Synchronized
    fun touch(channelId: Long) { touched = touched + channelId }

    /** [channelId] goes away for another reason, such as a move to a category. */
    @Synchronized
    fun forget(channelId: Long) { touched = touched - channelId }

    /** The list was left: what lost its heart is gone the next time. */
    @Synchronized
    fun clear() {
        shown.clear()
        if (touched.isEmpty()) return
        touched = emptySet()
        source?.invalidate()
    }

    @Synchronized
    private fun merge(query: String, stored: List<ChannelEntity>): List<ChannelEntity> =
        keepTouched(stored, shown[query].orEmpty(), touched).also { shown[query] = it }

    /** [stored] is the query for the favorites, searched for [query]. It still says when they have changed. */
    @Synchronized
    fun over(stored: PagingSource<Int, ChannelEntity>, query: String): PagingSource<Int, ChannelEntity> =
        Source(stored, query).also { source = it }

    private inner class Source(private val stored: PagingSource<Int, ChannelEntity>, private val query: String) : PagingSource<Int, ChannelEntity>() {
        init {
            stored.registerInvalidatedCallback { invalidate() }
            registerInvalidatedCallback { stored.invalidate() }
        }

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ChannelEntity> =
            when (val all = stored.load(LoadParams.Refresh(null, WHOLE_LIST, placeholdersEnabled = false))) {
                is LoadResult.Page -> LoadResult.Page(merge(query, all.data), prevKey = null, nextKey = null)
                is LoadResult.Error -> LoadResult.Error(all.throwable)
                is LoadResult.Invalid -> LoadResult.Invalid()
            }

        // Always the whole list, so there is no place to start from.
        override fun getRefreshKey(state: PagingState<Int, ChannelEntity>): Int? = null
    }
}
