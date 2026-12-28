package tv.own.owntv.features.live

import androidx.paging.ItemSnapshotList
import androidx.paging.PagingSource
import androidx.paging.PagingState
import java.util.concurrent.ConcurrentHashMap
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.isChannelVisible

/** Several times the largest playlists. The search for one channel stops there, so it always ends. */
private const val MAX_ROWS = 250_000

/**
 * The row of the item that [match] finds, or -1 when it is not loaded. The list on screen also counts the rows
 * that are not loaded, so the place among the loaded items alone is too low once the first pages are dropped.
 */
internal fun <T : Any> ItemSnapshotList<T>.rowOf(match: (T) -> Boolean): Int {
    val loaded = items.indexOfFirst(match)
    return if (loaded < 0) -1 else placeholdersBefore + loaded
}

/**
 * These channels as the list of [key] shows them: without the hidden ones, those of a locked group and those
 * moved out of the folder [folderKey], and with the user's own names.
 */
internal fun List<ChannelEntity>.asListed(
    key: LiveKey,
    cust: SectionCustomizations,
    hiddenCats: Set<Long>,
    folderKey: String? = null,
): List<ChannelEntity> = filter { ch ->
    isChannelVisible(ch, cust, hiddenCats, key) && (folderKey == null || cust.movedFromOrigin[CustomizeKeys.channel(ch)] != folderKey)
}.map { ch -> cust.itemNames[CustomizeKeys.channel(ch)]?.let { ch.copy(name = it) } ?: ch }

/**
 * Up to [limit] items of a long list, with the one [isCenter] finds in the middle. The start of the list when it
 * is not in there. Reads page by page and keeps only what the answer can need, so a very long list is not held
 * in memory for it.
 */
internal suspend fun <T : Any> PagingSource<Int, T>.windowAround(limit: Int, isCenter: (T) -> Boolean): List<T> {
    val half = (limit / 2).coerceAtLeast(1)
    var offset = 0
    var more = true
    suspend fun next(): List<T> {
        val page = load(PagingSource.LoadParams.Append(offset, half, false)) as? PagingSource.LoadResult.Page
        val items = page?.data.orEmpty()
        offset += items.size
        more = items.isNotEmpty() && page?.nextKey != null && offset < MAX_ROWS
        return items
    }
    val start = ArrayList<T>()
    var before: List<T> = emptyList()
    while (more) {
        val page = next()
        val at = page.indexOfFirst(isCenter)
        if (at >= 0) {
            val window = ArrayList((before + page.take(at)).takeLast(half))
            window += page.drop(at)
            while (more && window.size < limit) window += next()
            return window.take(limit)
        }
        if (start.size < limit) start += page
        before = page
    }
    return start.take(limit)
}

/**
 * At which place of its own query each channel read so far is. The rows on screen do not say that, because
 * hidden channels are left out after the query. A list that is built again can start there, so the row in
 * focus is in it from the first moment.
 */
internal class ChannelPlaces {
    private val places = ConcurrentHashMap<Long, Int>()

    fun of(channelId: Long): Int? = places[channelId]

    /** Another list comes on screen. */
    fun clear() = places.clear()

    /** [stored] itself, with the places of what it reads written down. */
    fun over(stored: PagingSource<Int, ChannelEntity>): PagingSource<Int, ChannelEntity> = Source(stored)

    private inner class Source(private val stored: PagingSource<Int, ChannelEntity>) : PagingSource<Int, ChannelEntity>() {
        init {
            stored.registerInvalidatedCallback { invalidate() }
            registerInvalidatedCallback { stored.invalidate() }
        }

        override val jumpingSupported: Boolean get() = stored.jumpingSupported
        override val keyReuseSupported: Boolean get() = stored.keyReuseSupported

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ChannelEntity> {
            val result = stored.load(params)
            if (result is LoadResult.Page && result.itemsBefore != LoadResult.Page.COUNT_UNDEFINED) {
                result.data.forEachIndexed { i, channel -> places[channel.id] = result.itemsBefore + i }
            }
            return result
        }

        override fun getRefreshKey(state: PagingState<Int, ChannelEntity>): Int? = stored.getRefreshKey(state)
    }
}
