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
import tv.own.owntv.features.search.positionOf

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
): List<ChannelEntity> {
    if (isEmpty()) return this
    val hasMoved = folderKey != null && cust.movedFromOrigin.isNotEmpty()
    val hasRenames = cust.itemNames.isNotEmpty()
    val out = ArrayList<ChannelEntity>(size)
    for (ch in this) {
        if (!isChannelVisible(ch, cust, hiddenCats, key)) continue
        val stableKey = if (hasMoved || hasRenames) CustomizeKeys.channel(ch) else null
        if (hasMoved && cust.movedFromOrigin[stableKey] == folderKey) continue
        val renamed = if (hasRenames) cust.itemNames[stableKey] else null
        out += if (renamed != null) ch.copy(name = renamed) else ch
    }
    return out
}

/**
 * Up to [limit] items of a long list, with the one [isCenter] finds in the middle. The start of the list when it
 * is not in there or when [isCenter] is null. When [hint] names a loaded query position (from [ChannelPlaces]),
 * probes around that offset first so rows before it are not read; falls back to a sequential scan only if the
 * hint missed.
 */
internal suspend fun <T : Any> PagingSource<Int, T>.windowAround(
    limit: Int,
    hint: Int? = null,
    isCenter: ((T) -> Boolean)? = null,
): List<T> {
    if (limit <= 0) return emptyList()
    if (isCenter == null) {
        val out = ArrayList<T>(limit.coerceAtMost(2_000))
        var offset = 0
        while (out.size < limit && offset < MAX_ROWS) {
            val request = minOf(limit - out.size, MAX_ROWS - offset)
            val page = load(PagingSource.LoadParams.Append(offset, request, false)) as? PagingSource.LoadResult.Page
            val items = page?.data.orEmpty()
            if (items.isEmpty()) break
            val take = minOf(items.size, request)
            for (i in 0 until take) out += items[i]
            offset += items.size
            if (page?.nextKey == null) break
        }
        return out
    }
    val half = (limit / 2).coerceAtLeast(1)
    if (hint != null && limit >= 2 && hint in 0 until MAX_ROWS) {
        windowFromHint(limit, half, hint, isCenter)?.let { return it }
    }
    var offset = 0
    var more = true
    suspend fun next(): List<T> {
        val request = minOf(half, MAX_ROWS - offset)
        if (request <= 0) {
            more = false
            return emptyList()
        }
        val page = load(PagingSource.LoadParams.Append(offset, request, false)) as? PagingSource.LoadResult.Page
        val raw = page?.data.orEmpty()
        val items = if (raw.size <= request) raw else raw.subList(0, request)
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

private suspend fun <T : Any> PagingSource<Int, T>.windowFromHint(
    limit: Int,
    half: Int,
    hint: Int,
    isCenter: (T) -> Boolean,
): List<T>? {
    val start = (hint - half).coerceAtLeast(0)
    if (start >= MAX_ROWS) return null
    val firstRequest = minOf(limit, MAX_ROWS - start)
    val first = load(PagingSource.LoadParams.Append(start, firstRequest, false)) as? PagingSource.LoadResult.Page ?: return null
    val data = first.data
    val boundedSize = minOf(data.size, MAX_ROWS - start)
    var at = -1
    for (i in 0 until boundedSize) {
        if (isCenter(data[i])) {
            at = i
            break
        }
    }
    if (at < 0) return null

    val beforeStart = (at - half).coerceAtLeast(0)
    val needBefore = (half - at).coerceAtLeast(0).coerceAtMost(start)
    val window = ArrayList<T>(limit.coerceAtMost(boundedSize + needBefore))
    if (needBefore > 0) {
        var readFrom = start - needBefore
        var remaining = needBefore
        while (remaining > 0) {
            val prev = load(PagingSource.LoadParams.Append(readFrom, remaining, false)) as? PagingSource.LoadResult.Page
            val prevItems = prev?.data.orEmpty()
            if (prevItems.isEmpty()) break
            val take = minOf(prevItems.size, remaining)
            for (i in 0 until take) window += prevItems[i]
            readFrom += prevItems.size
            remaining -= take
        }
    }
    val takeEnd = minOf(boundedSize, beforeStart + (limit - window.size))
    for (i in beforeStart until takeEnd) window += data[i]

    var offset = start + boundedSize
    var more = boundedSize > 0 && first.nextKey != null && offset < MAX_ROWS
    while (more && window.size < limit) {
        val request = minOf(limit - window.size, MAX_ROWS - offset)
        if (request <= 0) break
        val page = load(PagingSource.LoadParams.Append(offset, request, false)) as? PagingSource.LoadResult.Page
        val items = page?.data.orEmpty()
        if (items.isEmpty()) break
        val take = minOf(items.size, request)
        for (i in 0 until take) window += items[i]
        offset += take
        more = page?.nextKey != null && offset < MAX_ROWS
    }
    return window
}

/**
 * Finds [id]'s raw query position in this [PagingSource], verifying [hint] (from [ChannelPlaces]) in a
 * single-row probe within [maxRows] before falling back to scanning from the start via [positionOf].
 */
internal suspend fun <T : Any> PagingSource<Int, T>.positionOfOrHint(
    id: Long,
    hint: Int?,
    idOf: (T) -> Long,
    maxRows: Int = MAX_ROWS,
): Int? {
    if (hint != null && hint in 0 until maxRows) {
        val page = load(PagingSource.LoadParams.Append(hint, 1, false)) as? PagingSource.LoadResult.Page
        val hit = page?.data?.firstOrNull()
        if (hit != null && idOf(hit) == id) return hint
    }
    return positionOf(id, idOf, maxRows)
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
