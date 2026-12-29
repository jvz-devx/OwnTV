package tv.own.owntv.features.episodes

import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.repository.shouldRefreshEpisodes

private const val HOUR_MS = 60L * 60 * 1000
private const val DAY_MS = 24 * HOUR_MS

/** A series counts as followed for this long after something of it was watched. */
internal const val FOLLOW_MS = 90 * DAY_MS

/** More series than anyone keeps up with. The ones watched last come first, so those are the ones kept. */
internal const val FOLLOWED_MAX = 200

/** For a provider that says when a series changed, in case it forgets to. */
private const val STALE_WITH_DATE_MS = 3 * DAY_MS

/** For one that says nothing, or a date that never moves. */
private const val STALE_MS = 12 * HOUR_MS

/**
 * The series a profile follows: what it watched or began in the last 90 days ([watchedAt] by series), the latest
 * first, then the other [favourites].
 */
internal fun followedSeries(favourites: Collection<Long>, watchedAt: Map<Long, Long>, now: Long): List<Long> =
    (watchedAt.filterValues { now - it < FOLLOW_MS }.entries.sortedByDescending { it.value }.map { it.key } + favourites)
        .distinct().take(FOLLOWED_MAX)

/** When the episodes of a series were last read from the provider, and the date it gave the series then. */
internal data class EpisodeCheck(val at: Long, val providerAt: Long?)

/**
 * Whether to ask the provider for the episodes of a series in the background. Core has the first word: it would not
 * ask again within a few hours. A playlist of files brings its episodes along, so there is nothing to ask.
 */
internal fun episodesDue(type: SourceType, stored: Int, syncedAt: Long, addedAt: Long?, last: EpisodeCheck?, now: Long): Boolean {
    if (type != SourceType.XTREAM && type != SourceType.STALKER && type != SourceType.JELLYFIN) return false
    if (!shouldRefreshEpisodes(stored, syncedAt, now)) return false
    if (last == null || stored == 0 || addedAt != last.providerAt) return true
    // The date of Stalker and Jellyfin is when the series itself was added.
    val dated = type == SourceType.XTREAM && addedAt != null
    return now - last.at !in 0 until (if (dated) STALE_WITH_DATE_MS else STALE_MS)
}

/**
 * When the news of a series came, for the order of the row: the date the provider gives, when that lies between the
 * last check and now. Else it is [now], when it was found.
 */
internal fun newsTime(addedAt: Long?, last: EpisodeCheck?, now: Long): Long =
    addedAt?.takeIf { last != null && it in last.at..now } ?: now
