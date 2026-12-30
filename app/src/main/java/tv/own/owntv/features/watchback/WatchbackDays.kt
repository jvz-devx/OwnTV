package tv.own.owntv.features.watchback

import java.util.Calendar
import java.util.TimeZone
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.live.CatchupWindow
import tv.own.owntv.core.live.MAX_CATCHUP_DAYS

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS

/** A day of television begins at six in the morning, so that an evening is not cut in two at midnight. */
internal const val DAY_BEGINS = 6

/** An older day opens where most people look for something: the evening. */
internal const val EVENING_BEGINS = 20

/** A stretch without programs shorter than this is a break in the guide and not a hole. */
internal const val HOLE_MS = 30 * MINUTE_MS

/** The start of the day of television that is [back] days before the one [nowMs] is in. */
internal fun dayStart(nowMs: Long, back: Int, zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).run {
    timeInMillis = nowMs
    if (get(Calendar.HOUR_OF_DAY) < DAY_BEGINS) add(Calendar.DAY_OF_YEAR, -1)
    add(Calendar.DAY_OF_YEAR, -back)
    set(Calendar.HOUR_OF_DAY, DAY_BEGINS); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    timeInMillis
}

/** How many days before today [timeMs] was. */
internal fun daysBack(nowMs: Long, timeMs: Long, zone: TimeZone = TimeZone.getDefault()): Int {
    var back = 0
    while (back < MAX_CATCHUP_DAYS && dayStart(nowMs, back, zone) > timeMs) back++
    return back
}

/** The first moment [channel] still has. */
internal fun keptSince(channel: ChannelEntity, nowMs: Long): Long = nowMs - CatchupWindow.days(channel.catchupDays) * DAY_MS

/** The oldest day of [channel] with something left to play, as days before today. */
internal fun oldestDayBack(channel: ChannelEntity, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Int =
    daysBack(nowMs, keptSince(channel, nowMs), zone)

/** One line of a day: a program, or an hour where the guide has nothing. */
internal sealed interface WatchbackEntry {
    val startMs: Long
    val stopMs: Long

    data class Program(val programme: EpgProgrammeEntity) : WatchbackEntry {
        override val startMs get() = programme.startMs
        override val stopMs get() = programme.stopMs
    }

    /** What was on from here is not known, but the channel can play it. */
    data class Time(override val startMs: Long, override val stopMs: Long) : WatchbackEntry
}

/**
 * What can be played of the day from [from] to [to]: the [programmes] that began in it, up to the one on now, and where the
 * guide has a hole the hours. A program whose beginning is no longer kept ([since]) is left out. With [holes] off the holes
 * stay open: the guide is still being asked for.
 */
internal fun watchbackEntries(
    programmes: List<EpgProgrammeEntity>,
    from: Long,
    to: Long,
    since: Long,
    nowMs: Long,
    holes: Boolean = true,
): List<WatchbackEntry> = buildList {
    val end = minOf(to, nowMs)
    var filledTo = maxOf(from, since)
    fun hoursUntil(until: Long) {
        if (!holes || until - filledTo < HOLE_MS) return
        // Whole hours, because that is how people remember when something was on. The end of the program before it too, when that is well before the hour.
        val first = filledTo + (HOUR_MS - Math.floorMod(filledTo, HOUR_MS)) % HOUR_MS
        val starts = ArrayList<Long>()
        if (first >= until || (filledTo > maxOf(from, since) && first - filledTo >= 20 * MINUTE_MS)) starts += filledTo
        var hour = first
        while (hour < until) { starts += hour; hour += HOUR_MS }
        starts.forEachIndexed { i, start -> add(WatchbackEntry.Time(start, starts.getOrNull(i + 1) ?: until)) }
    }
    // A feed can have two titles for one moment. One line for it: the start is what the lines are told apart by.
    for (p in programmes.sortedBy { it.startMs }.distinctBy { it.startMs }) {
        if (p.startMs > nowMs || p.startMs >= to) break
        if (p.startMs >= from) {
            hoursUntil(p.startMs)
            if (p.startMs >= since) add(WatchbackEntry.Program(p))
        }
        filledTo = maxOf(filledTo, p.stopMs)
    }
    hoursUntil(end)
}.distinctBy { it.startMs }

/** Whether the guide has a hole in what has been on of this day. */
internal fun hasHoles(programmes: List<EpgProgrammeEntity>, from: Long, to: Long, since: Long, nowMs: Long): Boolean =
    watchbackEntries(programmes, from, to, since, nowMs).any { it is WatchbackEntry.Time }

/**
 * The line a day opens on. [at] is the moment the user was at, on this day: the line that ran then. Without it today opens on
 * what is on now, which is the last line, and an older day in the evening.
 */
internal fun openingEntry(entries: List<WatchbackEntry>, isToday: Boolean, at: Long?, evening: Long): Int {
    if (entries.isEmpty()) return 0
    if (at != null) return entries.indexOfLast { it.startMs <= at }.coerceAtLeast(0)
    if (isToday) return entries.lastIndex
    // What was on at that moment, also when it had begun before it.
    return entries.indexOfFirst { it.stopMs > evening }.takeIf { it >= 0 } ?: entries.lastIndex
}

/** Eight in the evening of the day of television that starts at [dayStart]. */
internal fun eveningOf(dayStart: Long, zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).run {
    timeInMillis = dayStart
    set(Calendar.HOUR_OF_DAY, EVENING_BEGINS)
    timeInMillis
}

internal enum class DayPart { MORNING, AFTERNOON, EVENING, NIGHT }

internal fun dayPart(timeMs: Long, zone: TimeZone = TimeZone.getDefault()): DayPart {
    val hour = Calendar.getInstance(zone).run { timeInMillis = timeMs; get(Calendar.HOUR_OF_DAY) }
    return when (hour) {
        in DAY_BEGINS until 12 -> DayPart.MORNING
        in 12 until 18 -> DayPart.AFTERNOON
        in 18 until 24 -> DayPart.EVENING
        else -> DayPart.NIGHT
    }
}
