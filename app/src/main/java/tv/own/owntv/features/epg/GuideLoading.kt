@file:OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class) // debounce, flatMapLatest

package tv.own.owntv.features.epg

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.seals
import tv.own.owntv.core.customize.sealsItemIn
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey
import java.util.IdentityHashMap

/**
 * The stored programmes changed under the open guide and the writing has stopped for [settleMs]: a feed was added,
 * read again or deleted. What was there when the guide opened is no change, unless a feed was being read then.
 *
 * A count walks every programme of a feed and Room repeats it after each batch that is written, so nothing is
 * counted while a feed is being read, nor while the guide is not on screen: it reads its list when it opens.
 */
internal fun guideDataChanges(
    onScreen: Flow<Boolean>,
    feeds: Flow<List<Long>>,
    reading: Flow<Boolean>,
    count: (Long) -> Flow<Int>,
    /** The count waits this long, so it does not compete with the guide that is opening. */
    startMs: Long,
    settleMs: Long,
): Flow<Int> = onScreen.distinctUntilChanged().flatMapLatest { shown ->
    if (!shown) return@flatMapLatest emptyFlow()
    var wasReading = false
    var first = true
    combine(feeds.distinctUntilChanged(), reading.distinctUntilChanged(), ::Pair)
        .flatMapLatest { (ids, busy) ->
            when {
                busy -> { wasReading = true; emptyFlow() }
                ids.isEmpty() -> flowOf(0)
                else -> combine(ids.map(count)) { it.sum() }.onStart { delay(startMs) }
            }
        }
        .distinctUntilChanged()
        // Before the pause and not after it: a change soon after the opening would be taken for the first count.
        .filter { (!first || wasReading).also { first = false } }
        .debounce(settleMs)
}

/**
 * Has [letGo] called [afterMs] after the user left the guide, or after a list was read for a guide that then was not
 * opened. In the guide it never is, also not when a list is still being read for it as it opens.
 */
internal class GuideListKeeper(private val scope: CoroutineScope, private val afterMs: Long, private val letGo: () -> Unit) {
    private var inGuide = false
    private var job: Job? = null

    /** The user came to the guide or left it. The player over the guide is not leaving it. */
    fun place(inGuide: Boolean) {
        this.inGuide = inGuide
        startOver()
    }

    /** A list was read just now: the time starts again. */
    fun startOver() {
        job?.cancel()
        job = if (inGuide) null else scope.launch {
            delay(afterMs)
            letGo()
        }
    }
}

/** The list of [category] and [query], read before the guide opened on it. */
internal class GuideReadAhead(private val query: String, val category: LiveKey?) {
    /** When it was there; null while it is being read. */
    var readAt: Long? = null

    fun serves(category: LiveKey?, query: String, now: Long): Boolean =
        category == this.category && query == this.query && readAt.let { it == null || now - it < FRESH_MS }

    private companion object {
        /** From the menu to the guide. After that the guide reads its list again behind the one that is there. */
        const val FRESH_MS = 5_000L
    }
}

/** A–Z for [channels]. Each name is made lower case once: the sort compares it some fourteen times in a long list. */
internal fun byNameIgnoringCase(channels: List<ChannelEntity>): Comparator<ChannelEntity> {
    val names = IdentityHashMap<ChannelEntity, String>(channels.size)
    channels.associateWithTo(names) { it.name.lowercase() }
    return compareBy { names[it] ?: it.name.lowercase() }
}

/** Without the channels behind a lock that closed. With none left it waits for the new list, as it does at first. */
internal fun EpgUiState.withoutLocked(cust: SectionCustomizations): EpgUiState {
    val left = if (cust.seals(category)) emptyList() else channels.filterNot { cust.sealsItemIn(it.categoryId) }
    return when {
        left.size == channels.size -> this
        left.isEmpty() -> copy(channels = left, loading = true, message = null)
        else -> copy(channels = left)
    }
}
