package tv.own.owntv.features.series

/**
 * Whether the position of the playing episode has to go to the launcher's Watch Next row now. That row takes a new
 * position once a minute, but to find that out it reads all episodes of the show, and a position is saved every ten
 * seconds. So what it would turn down is not offered. [now] is in milliseconds.
 */
internal class LauncherProgressGate(private val now: () -> Long) {
    private var offered: Pair<Long, Long>? = null
    private var at = 0L

    /**
     * False within a minute of the last offer for this episode. A start and an end always go: the first puts the row
     * there or takes it away, the second turns it to the next episode.
     */
    fun isDue(profileId: Long, episodeId: Long, positionMs: Long, durationMs: Long): Boolean =
        offered != profileId to episodeId || now() - at >= ROW_INTERVAL_MS || atAnEnd(positionMs, durationMs)

    /** An offer that was due is done. Called after it, as the row counts its minute from when it was written. */
    fun offered(profileId: Long, episodeId: Long, positionMs: Long, durationMs: Long) {
        // From an end the row changes at once again, when the viewer seeks back into the episode.
        offered = (profileId to episodeId).takeUnless { atAnEnd(positionMs, durationMs) }
        at = now()
    }

    private fun atAnEnd(positionMs: Long, durationMs: Long) = positionMs < STARTED_MS || positionMs >= durationMs / 10 * 9

    private companion object {
        /** The interval of the row itself. */
        const val ROW_INTERVAL_MS = 60_000L

        /** From here on the row shows the episode. */
        const val STARTED_MS = 10_000L
    }
}
