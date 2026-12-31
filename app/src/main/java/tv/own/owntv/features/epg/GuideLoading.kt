@file:OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class) // debounce, flatMapLatest

package tv.own.owntv.features.epg

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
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
 * Tracks guide write and sync generations independently of stored programme counts.
 * A load that starts while a sync is still active or before a newer write generation never
 * acknowledges that generation, so equal-count in-place updates and delayed prunes cannot
 * leave stale cached rows on screen.
 */
internal class GuideWriteTracker {
    internal data class LoadToken(
        val genAtStart: Long,
        val busyAtStart: Boolean,
        val needFullCount: Boolean,
    )

    private var writeGen: Long = 0L
    private var acknowledgedGen: Long = -1L
    private var syncBusy: Boolean = false

    /** Records sync busy/idle transitions. Returns true when an active sync just finished. */
    @Synchronized
    fun onSyncActive(active: Boolean): Boolean {
        if (active) {
            syncBusy = true
            writeGen++
            return false
        }
        if (syncBusy) {
            syncBusy = false
            writeGen++
            return true
        }
        return false
    }

    @Synchronized
    fun markWrite() {
        writeGen++
    }

    @Synchronized
    fun reset() {
        writeGen++
        acknowledgedGen = -1L
    }

    @Synchronized
    fun beginLoad(forceFullCount: Boolean, windowOrSourceReset: Boolean): LoadToken {
        val needFull = forceFullCount || syncBusy || writeGen != acknowledgedGen || windowOrSourceReset
        return LoadToken(genAtStart = writeGen, busyAtStart = syncBusy, needFullCount = needFull)
    }

    /**
     * Completes a load started with [token]. Returns true when a write or sync occurred since the
     * last acknowledged load, forcing cached rows to clear even when stored counts and MAX(id) did
     * not move. Acknowledges [token.genAtStart] only when no sync was active and no newer write
     * landed while the load ran.
     */
    @Synchronized
    fun finishLoad(token: LoadToken, fullCountChecked: Boolean): Boolean {
        val changed = token.genAtStart != acknowledgedGen || writeGen != token.genAtStart
        if (fullCountChecked && !token.busyAtStart && !syncBusy && writeGen == token.genAtStart) {
            acknowledgedGen = token.genAtStart
        }
        return changed
    }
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

    /** What was read; null while it is being read. */
    var list: EpgUiState? = null

    fun isFor(category: LiveKey?, query: String): Boolean = category == this.category && query == this.query

    fun serves(category: LiveKey?, query: String, now: Long): Boolean =
        isFor(category, query) && readAt.let { it == null || now - it < FRESH_MS }

    private companion object {
        /** From the menu to the guide. After that the guide reads its list again behind the one that is there. */
        const val FRESH_MS = 5_000L
    }
}

/**
 * The list the guide shows, and the one read ahead for the menu item with the focus. They are apart because Live TV
 * can be a guide too: going past the other one in the menu must not take away the list the user comes back to, nor
 * may a guide open on the channels of the other.
 */
internal class GuideLists {
    val shown = MutableStateFlow(EpgUiState())

    var ahead: GuideReadAhead? = null
        private set

    fun startAhead(ahead: GuideReadAhead) {
        drop()
        this.ahead = ahead
    }

    /** [list] was read, for [readFor] when that was before the guide opened. */
    fun put(list: EpgUiState, readFor: GuideReadAhead?) {
        if (readFor != null && readFor === ahead) {
            readFor.list = list
            // With nothing to keep it goes in place already, so the first frame of the guide has it.
            if (shown.value.channels.isNotEmpty()) return
        }
        shown.value = list
    }

    fun holds(category: LiveKey?, query: String): Boolean =
        listOfNotNull(shown.value, ahead?.list).any { it.channels.isNotEmpty() && it.category == category && it.query == query.trim() }

    /** The guide opens on [category]. One that is still being read for it is put in place when it is there. */
    fun open(category: LiveKey?, query: String) {
        val read = ahead?.takeIf { it.isFor(category, query) } ?: return drop()
        ahead = null
        read.list?.let { shown.value = it }
    }

    /** What was read ahead is not wanted any more. */
    fun drop() {
        val list = ahead?.list
        if (list != null && shown.value === list) shown.value = EpgUiState()
        ahead = null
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

/**
 * Access-ordered LRU cache for guide rows bounded by BOTH row count and total programme count.
 * Rows currently on screen ([setVisibleChannels]) are never evicted, even while prefetching ahead
 * on a low-memory box.
 */
internal class GuideRowCache(
    private val maxRows: Int,
    maxProgrammes: Int,
) {
    private class Entry(val channelId: Long, val rows: List<EpgProgrammeEntity>)

    private var programmeLimit: Int = maxProgrammes
    private var totalProgrammes: Int = 0
    private var visibleIds: LongArray = LongArray(0)
    private val map = LinkedHashMap<String, Entry>(64, 0.75f, true)

    fun get(key: String): List<EpgProgrammeEntity>? = synchronized(this) { map[key]?.rows }

    fun put(key: String, channelId: Long, rows: List<EpgProgrammeEntity>) {
        synchronized(this) {
            val prev = map.put(key, Entry(channelId, rows))
            if (prev != null) totalProgrammes -= prev.rows.size
            totalProgrammes += rows.size
            evictLocked()
        }
    }

    fun setMaxProgrammes(limit: Int) {
        synchronized(this) {
            if (programmeLimit == limit) return
            programmeLimit = limit
            evictLocked()
        }
    }

    fun setVisibleChannels(ids: LongArray) {
        synchronized(this) {
            visibleIds = ids
            evictLocked()
        }
    }

    fun clear() {
        synchronized(this) {
            map.clear()
            totalProgrammes = 0
        }
    }

    fun rowCount(): Int = synchronized(this) { map.size }

    fun programmeCount(): Int = synchronized(this) { totalProgrammes }

    private fun evictLocked() {
        if (map.size <= maxRows && totalProgrammes <= programmeLimit) return
        val it = map.entries.iterator()
        while (it.hasNext() && (map.size > maxRows || totalProgrammes > programmeLimit)) {
            val entry = it.next().value
            if (isVisibleLocked(entry.channelId)) continue
            totalProgrammes -= entry.rows.size
            it.remove()
        }
    }

    private fun isVisibleLocked(channelId: Long): Boolean {
        for (id in visibleIds) if (id == channelId) return true
        return false
    }
}
