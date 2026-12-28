package tv.own.owntv.features.live

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.parser.XtEpgEntry

/**
 * The programme on now per channel, shared by the Live list and the lists over the player.
 *
 * Bounded and least-recently-used: any screen may add to it, and none of them prunes on another's
 * behalf. An earlier version had each caller drop everything outside its own list, which made the
 * Live list and the channel-list overlay evict each other's work every time one opened.
 *
 * May be used from any thread.
 */
internal class NowPlaying(private val limit: Int) {
    /** Channels that were asked about and have no guide are in here as null, so they are not asked again. */
    private val known = object : LinkedHashMap<Long, XtEpgEntry?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, XtEpgEntry?>?): Boolean {
            if (size <= limit) return false
            if (eldest?.value != null) changed = true
            return true
        }
    }

    /** What the rows show is no longer what [programmes] says. */
    private var changed = false

    private val _programmes = MutableStateFlow<Map<Long, XtEpgEntry>>(emptyMap())

    /** Channel id → the programme airing now. A channel without one has no entry, and its row no second line. */
    val programmes: StateFlow<Map<Long, XtEpgEntry>> = _programmes.asStateFlow()

    /**
     * Those of [channels] that have to be asked. A programme that has ended counts as missing: otherwise a list
     * kept open (the in-player channel list) shows it for good.
     */
    fun missing(channels: List<ChannelEntity>, nowMs: Long): List<ChannelEntity> = synchronized(known) {
        channels.filter { ch -> !known.containsKey(ch.id) || known[ch.id]?.let { it.stopMs <= nowMs } == true }
    }

    /** Keeps the answer for [asked]. The rows hear of it only when it is another one than they show. */
    fun answered(asked: List<ChannelEntity>, found: Map<Long, XtEpgEntry>): Unit = synchronized(known) {
        changed = false
        asked.forEach { ch ->
            val now = found[ch.id]
            if (known.put(ch.id, now) != now) changed = true
        }
        if (changed) _programmes.value = buildMap { known.forEach { (id, p) -> if (p != null) put(id, p) } }
    }

    /** Forget everything: the guide data or the offset moved underneath it. */
    fun clear(): Unit = synchronized(known) {
        known.clear()
        _programmes.value = emptyMap()
    }
}
