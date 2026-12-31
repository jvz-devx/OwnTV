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
 * behalf. Versioned by generation so a late answer from before [clear] (profile switch, EPG match
 * or shift change) is discarded rather than refilling the cleared cache, and tracks in-flight IDs
 * so overlapping requests do not query the same channels twice concurrently.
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

    /** Incremented on [clear] so in-flight lookups started under an earlier profile/shift are ignored. */
    private var gen: Long = 0L

    /** Channel IDs currently being queried, to coalesce overlapping picker or scroll requests. */
    private val inFlight = HashSet<Long>()

    /** What the rows show is no longer what [programmes] says. */
    private var changed = false

    private val _programmes = MutableStateFlow<Map<Long, XtEpgEntry>>(emptyMap())

    /** Channel id → the programme airing now. A channel without one has no entry, and its row no second line. */
    val programmes: StateFlow<Map<Long, XtEpgEntry>> = _programmes.asStateFlow()

    /** Current generation; pass to [answered] so answers arriving after a [clear] are discarded. */
    fun generation(): Long = synchronized(known) { gen }

    /**
     * Those of [channels] that have to be asked. A programme that has ended counts as missing: otherwise a list
     * kept open (the in-player channel list) shows it for good.
     */
    fun missing(channels: List<ChannelEntity>, nowMs: Long): List<ChannelEntity> = synchronized(known) {
        channels.filter { ch -> !known.containsKey(ch.id) || known[ch.id]?.let { it.stopMs <= nowMs } == true }
    }

    /**
     * Atomically claims those of [channels] that are missing and not already in flight, returning
     * the current generation paired with the deduplicated list to query. Callers must call
     * [answered] or [release] in a `finally` block with the returned generation.
     */
    fun claimMissing(channels: List<ChannelEntity>, nowMs: Long): Pair<Long, List<ChannelEntity>> = synchronized(known) {
        val toRead = ArrayList<ChannelEntity>()
        for (ch in channels) {
            val expiredOrUnknown = !known.containsKey(ch.id) || known[ch.id]?.let { it.stopMs <= nowMs } == true
            if (expiredOrUnknown && inFlight.add(ch.id)) toRead.add(ch)
        }
        gen to toRead
    }

    /** Releases claimed IDs if a query was cancelled before [answered] ran. */
    fun release(asked: List<ChannelEntity>, expectedGen: Long): Unit = synchronized(known) {
        if (gen != expectedGen) return
        for (ch in asked) inFlight.remove(ch.id)
    }

    /**
     * Keeps the answer for [asked] if [expectedGen] is still current (defaulting to the current
     * generation for callers that do not span a suspension). The rows hear of it only when it
     * changes what they show.
     */
    fun answered(
        asked: List<ChannelEntity>,
        found: Map<Long, XtEpgEntry>,
        expectedGen: Long = generation(),
    ): Unit = synchronized(known) {
        if (gen != expectedGen) return
        changed = false
        for (ch in asked) {
            inFlight.remove(ch.id)
            val now = found[ch.id]
            if (known.put(ch.id, now) != now) changed = true
        }
        if (changed) _programmes.value = buildMap { known.forEach { (id, p) -> if (p != null) put(id, p) } }
    }

    /** Forget everything: the profile, guide data, match or offset moved underneath it. */
    fun clear(): Unit = synchronized(known) {
        gen++
        known.clear()
        inFlight.clear()
        _programmes.value = emptyMap()
    }
}
