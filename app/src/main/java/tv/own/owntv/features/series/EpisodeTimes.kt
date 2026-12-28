package tv.own.owntv.features.series

import tv.own.owntv.core.database.entity.EpisodeEntity
import tv.own.owntv.core.database.entity.PlaybackProgressEntity

/** How long an episode is and how far it has been watched. */
internal class EpisodeTimes {
    private var progress: Map<Long, PlaybackProgressEntity> = emptyMap()
    private var completed: Set<Long> = emptySet()

    // Marking an episode as watched replaces its progress by a marker of 1 ms, which would read as "0 min". So the
    // length that playback learned is kept as long as the show is open.
    private val learned = HashMap<Long, Int>()

    fun update(progress: Map<Long, PlaybackProgressEntity>, completed: Set<Long>) {
        this.progress = progress
        this.completed = completed
        progress.forEach { (id, p) -> if (p.durationMs >= 60_000) learned[id] = (p.durationMs / 1000).toInt() }
    }

    /** In seconds: the length of the playlist, or the one playback learned. */
    fun duration(episode: EpisodeEntity): Int? = episode.durationSecs?.takeIf { it > 0 } ?: learned[episode.id]

    /** What is left of an episode that was started, and at least a minute. */
    fun secondsLeft(episode: EpisodeEntity): Int? = progress[episode.id]
        ?.takeIf { it.positionMs > 0 && it.durationMs > 0 && episode.id !in completed }
        ?.let { ((it.durationMs - it.positionMs) / 1000).toInt().coerceAtLeast(60) }

    /** From 0 to 1, or null for an episode that was never started. */
    fun fraction(episode: EpisodeEntity): Float? = progress[episode.id]?.takeIf { it.durationMs > 0 }?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
}
