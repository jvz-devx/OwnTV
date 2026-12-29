package tv.own.owntv.features.sources

import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.live.OpenStreams
import tv.own.owntv.core.live.StreamGrant
import tv.own.owntv.core.live.StreamPurpose
import tv.own.owntv.core.live.connectionBudget
import tv.own.owntv.player.PlaybackFailure
import tv.own.owntv.player.PlayerErrors

/** Why another source is wanted. */
enum class SwitchReason { DID_NOT_OPEN, KEPT_STOPPING }

/** Where another source may be looked for after a failure. */
internal enum class SourceReach {
    /** Another source would not help: there is no internet, or the device itself cannot go on. */
    NOWHERE,

    /** The account is the problem, so another version from the same playlist would fail too. */
    OTHER_PLAYLIST,
    ANYWHERE,
}

/** Which source comes next, and whether there may be a next one. */
internal object SourceChoice {

    /**
     * The order to try them in. After a channel that did not open the nearest quality goes first, as that is what the
     * user chose. After one that kept stopping the same or a lower one, because a heavier stream would stop too.
     * Equal ones stay in the order of [options].
     */
    fun <T> ordered(options: List<T>, wanted: Int, reason: SwitchReason, rankOf: (T) -> Int): List<T> {
        val from = known(wanted)
        return options.sortedBy { option ->
            val rank = known(rankOf(option))
            val distance = kotlin.math.abs(rank - from)
            if (reason == SwitchReason.KEPT_STOPPING && rank > from) TOO_HEAVY + distance else distance
        }
    }

    /** A name without a mark is mostly HD, core's rank 2. */
    private fun known(rank: Int): Int = if (rank <= 0) HD else rank

    fun reach(failure: PlaybackFailure, raw: String?): SourceReach = when (failure) {
        PlaybackFailure.NoInternet, PlaybackFailure.DecoderBusy, PlaybackFailure.DecoderExhausted,
        PlaybackFailure.CastUnsupported, PlaybackFailure.CastConnectionLost,
        is PlaybackFailure.HardwareFallback, is PlaybackFailure.HardwareDisabled,
        -> SourceReach.NOWHERE
        PlaybackFailure.AccountInUse -> SourceReach.OTHER_PLAYLIST
        else -> {
            val said = listOfNotNull(raw, (failure as? PlaybackFailure.Raw)?.message)
            if (said.any { text -> PlayerErrors.httpStatusIn(text) in ACCOUNT_STATUS || accountWords.containsMatchIn(text) }) {
                SourceReach.OTHER_PLAYLIST
            } else {
                SourceReach.ANYWHERE
            }
        }
    }

    /**
     * May a stream from [source] take the place of the one that failed? Counted as everywhere in the app
     * ([connectionBudget]). [instead] says that the failed stream came from the same playlist, so it asks for no extra
     * connection. A playlist that never said how many it allows, or whose limit the user ignores, is left alone while it
     * is recording.
     */
    fun mayOpen(source: SourceEntity?, open: OpenStreams, downloadHoldsIt: Boolean, instead: Boolean): Boolean {
        if (source == null || downloadHoldsIt) return false
        if (!instead && open.recording > 0 && (source.maxConnections <= 0 || source.ignoreConnectionLimit)) return false
        return connectionBudget(source, open, StreamPurpose.WATCHING) is StreamGrant.Allowed
    }

    private const val HD = 2
    private const val TOO_HEAVY = 100

    // Refused, forbidden, paid for no longer, too many requests, busy elsewhere, over the limit.
    private val ACCOUNT_STATUS = setOf(401, 402, 403, 407, 429, 456, 458, 509)
    private val accountWords = Regex(
        """\b(?:expired|subscription|unauthori[sz]ed|max(?:imum)? connections?|too many|limit (?:has been )?reached|active streams?)\b""",
        RegexOption.IGNORE_CASE,
    )
}

/**
 * When a channel that plays stops too often: three stops in a minute. One stop that does not end is counted by the
 * caller, after [ENDLESS_MS]. A stop shorter than [COUNTS_AFTER_MS] is only a hitch.
 */
internal class StopCounter {
    private val stops = ArrayDeque<Long>()

    /** Another stop at [nowMs]; true when it is one too many. */
    fun tooMany(nowMs: Long): Boolean {
        stops.addLast(nowMs)
        while (nowMs - stops.first() > WITHIN_MS) stops.removeFirst()
        return stops.size >= TOO_MANY
    }

    fun clear() = stops.clear()

    companion object {
        const val COUNTS_AFTER_MS = 1_000L
        const val ENDLESS_MS = 30_000L
        private const val WITHIN_MS = 60_000L
        private const val TOO_MANY = 3
    }
}
