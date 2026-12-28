package tv.own.owntv.features.vod

import android.os.SystemClock

/**
 * How often what plays is handed to the launcher's Watch Next row. The resume position is saved every ten
 * seconds, but the launcher takes one a minute, and working that out reads every episode of the show. So the
 * saves in between stay here, unless the row would change: something else plays, or it became long enough
 * to continue or finished.
 */
internal class WatchNextPace(private val now: () -> Long = SystemClock::elapsedRealtime) {

    private enum class Stage { STARTED, UNDER_WAY, FINISHED }

    private data class Published(val profileId: Long, val itemId: Long, val stage: Stage)

    private var last: Published? = null
    private var lastAt = 0L

    /** Runs [publish] when it is due, and always for a save that may be the last one ([atOnce]). */
    suspend fun publish(profileId: Long, itemId: Long, positionMs: Long, durationMs: Long, atOnce: Boolean, publish: suspend () -> Unit) {
        val next = Published(profileId, itemId, stageOf(positionMs, durationMs))
        val due = next != last || now() - lastAt >= INTERVAL_MS
        if (!due && !atOnce) return
        publish()
        // The launcher may turn down one within its minute, so that one does not start a new minute here.
        if (!due) return
        last = next
        // After it, not before: the launcher counts its minute from when it wrote the row, and a call a
        // moment too early would be turned down and cost another minute.
        lastAt = now()
    }

    /** The same limits as the launcher rows themselves (core's LauncherRecommendationPlanner). */
    private fun stageOf(positionMs: Long, durationMs: Long): Stage = when {
        positionMs >= (durationMs * 0.95f).toLong() -> Stage.FINISHED
        positionMs < 10_000L -> Stage.STARTED
        else -> Stage.UNDER_WAY
    }

    private companion object {
        const val INTERVAL_MS = 60_000L
    }
}
