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
 * What is being asked is not asked a second time meanwhile. When the guide itself moves, a new [round] begins:
 * everything is asked again, and answers to questions of the round before no longer count.
 *
 * [onOtherGuide] hears of a channel that has another guide id than its answer, before it is asked again: what was
 * kept for it elsewhere is of the old guide too.
 *
 * May be used from any thread.
 */
internal class NowPlaying(private val limit: Int, private val onOtherGuide: (Long) -> Unit = {}) {
    /** What was found for a channel under the guide id it had then. */
    private class Answer(val guideId: String?, val programme: XtEpgEntry?)

    /** Channels that were asked about and have no guide are in here without a programme, so they are not asked again. */
    private val known = object : LinkedHashMap<Long, Answer>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Answer>?): Boolean {
            if (size <= limit) return false
            if (eldest?.value?.programme != null) changed = true
            return true
        }
    }

    /** Channels that are being asked about now, with the guide id they are asked under. */
    private val inFlight = HashMap<Long, String?>()

    /** This channel is being asked about under another guide id, so what was asked for [ch] no longer counts. */
    private fun askedOtherwise(ch: ChannelEntity) = ch.id in inFlight && inFlight[ch.id] != ch.epgChannelId

    /** Channels whose programme was read before the guide moved. It stays on their row until there is another answer. */
    private val outdated = HashSet<Long>()

    /** What the rows show is no longer what [programmes] says. */
    private var changed = false

    private val _programmes = MutableStateFlow<Map<Long, XtEpgEntry>>(emptyMap())

    /** Channel id → the programme airing now. A channel without one has no entry, and its row no second line. */
    val programmes: StateFlow<Map<Long, XtEpgEntry>> = _programmes.asStateFlow()

    private val _round = MutableStateFlow(0)

    /** A list that is on screen asks again for its rows when this changes. */
    val round: StateFlow<Int> = _round.asStateFlow()

    /**
     * Those of [channels] that have to be asked, with the round to give to [answered], or to [release] when no answer
     * came. A programme that has ended counts as missing: otherwise a list kept open (the in-player channel list) shows
     * it for good. So does the answer for a channel that an update gave another guide id, also one that is still to come.
     */
    fun claimMissing(channels: List<ChannelEntity>, nowMs: Long): Pair<Int, List<ChannelEntity>> = synchronized(known) {
        _round.value to channels.filter { ch ->
            val answer = known[ch.id]
            val ended = answer?.programme?.let { it.stopMs <= nowMs } == true
            val otherGuide = (answer != null && answer.guideId != ch.epgChannelId) || askedOtherwise(ch)
            if (otherGuide) onOtherGuide(ch.id)
            val ask = (ended || ch.id in outdated || answer == null || otherGuide) && (ch.id !in inFlight || askedOtherwise(ch))
            if (ask) inFlight[ch.id] = ch.epgChannelId
            ask
        }
    }

    /** No answer came for [asked]: they may be asked again. */
    fun release(asked: List<ChannelEntity>, askedIn: Int): Unit = synchronized(known) {
        if (askedIn == _round.value) asked.forEach { if (!askedOtherwise(it)) inFlight.remove(it.id) }
    }

    /**
     * Keeps the answer for [asked]. The rows hear of it only when it is another one than they show.
     *
     * An answer to what [claimMissing] gave counts only while that question is open: one under another guide id may
     * have taken its place and be answered already. The refresh on the minute claims nothing: [claimed] is false.
     */
    fun answered(asked: List<ChannelEntity>, found: Map<Long, XtEpgEntry>, askedIn: Int, claimed: Boolean = true): Unit = synchronized(known) {
        if (askedIn != _round.value) return
        changed = false
        asked.filter { !askedOtherwise(it) && (!claimed || it.id in inFlight) }.forEach { ch ->
            if (claimed) inFlight.remove(ch.id)
            outdated.remove(ch.id)
            val now = found[ch.id]
            if (known.put(ch.id, Answer(ch.epgChannelId, now))?.programme != now) changed = true
        }
        if (changed) _programmes.value = buildMap { known.forEach { (id, answer) -> if (answer.programme != null) put(id, answer.programme) } }
    }

    /** The guide moved (a match, a shift): everything is asked again, and the rows keep what they show until then. */
    fun askAgain(): Unit = synchronized(known) {
        outdated.clear()
        outdated.addAll(known.keys)
        inFlight.clear()
        _round.value++
    }

    /** Forget everything: this is another profile. */
    fun clear(): Unit = synchronized(known) {
        known.clear()
        outdated.clear()
        inFlight.clear()
        _programmes.value = emptyMap()
        _round.value++
    }
}
