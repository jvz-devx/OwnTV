package tv.own.owntv.features.epg

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity

/** The time line moves in steps of this, and a stretch with nothing on is crossed in steps of this. */
internal const val HALF_HOUR_MS = 30L * 60 * 1000

/** The programme on at [time] in a row, or null in a stretch with nothing on. */
internal fun programmeAt(progs: List<EpgProgrammeEntity>?, time: Long): EpgProgrammeEntity? =
    progs?.firstOrNull { time in it.startMs until it.stopMs }

/**
 * Where a press to the earlier ([dir] -1) or later (+1) side takes the cursor: programme by programme, half
 * an hour at a time across gaps, rather than leaping hours to the next programme.
 */
internal fun cursorStep(progs: List<EpgProgrammeEntity>, cursor: Long, dir: Int, windowStart: Long, windowEnd: Long): Long {
    val cur = programmeAt(progs, cursor)
    val target = if (dir > 0) {
        val from = cur?.stopMs ?: cursor
        val next = progs.firstOrNull { it.startMs >= from && it.startMs > cursor }
        when {
            cur != null && (next == null || next.startMs - cur.stopMs > HALF_HOUR_MS) -> cur.stopMs
            cur != null -> next!!.startMs
            next != null && next.startMs - cursor <= HALF_HOUR_MS -> next.startMs
            else -> cursor + HALF_HOUR_MS
        }
    } else {
        val until = cur?.startMs ?: cursor
        val prev = progs.lastOrNull { it.stopMs <= until }
        when {
            cur != null && (prev == null || cur.startMs - prev.stopMs > HALF_HOUR_MS) -> cur.startMs - HALF_HOUR_MS
            cur != null -> prev!!.startMs
            prev != null && cursor - prev.stopMs <= HALF_HOUR_MS -> prev.startMs
            else -> cursor - HALF_HOUR_MS
        }
    }
    return target.coerceIn(windowStart, windowEnd - 1)
}

/** The half hour [time] is in, counted as the guide's window is. */
internal fun halfHour(time: Long): Long = time - Math.floorMod(time, HALF_HOUR_MS)

/** Where the time line starts while the guide shows now: one half hour before the one we are in. */
internal fun homeView(now: Long, windowStart: Long): Long = maxOf(halfHour(now) - HALF_HOUR_MS, windowStart)

/**
 * The start of the time line that shows [time], moved from [view] by as few half hours as it takes. At the late
 * side a half hour stays free after [time], so the title of what starts there can be read.
 */
internal fun viewShowing(time: Long, view: Long, span: Long): Long {
    val last = view + (span - HALF_HOUR_MS).coerceAtLeast(0L)
    return when {
        time < view -> halfHour(time)
        time > last -> view + (time - last + HALF_HOUR_MS - 1) / HALF_HOUR_MS * HALF_HOUR_MS
        else -> view
    }
}

/** The first row on screen that keeps row [index] on it, moved from [first] no further than needed. */
internal fun firstRowShowing(index: Int, first: Int, visible: Int, count: Int): Int =
    first.coerceIn((index - visible + 1).coerceAtLeast(0), index.coerceAtLeast(0)).coerceIn(0, (count - visible).coerceAtLeast(0))

/** How many whole rows fit in [height]: a row that would be cut in half is left out. */
internal fun rowsThatFit(height: Float, row: Float, gap: Float): Int = ((height + gap) / (row + gap) + 0.01f).toInt().coerceAtLeast(1)

/** The row that keeps the focus after the list changed: the same channel, or the one that took its place. */
internal fun rowAfterReload(focused: Long?, index: Int, ids: List<Long>): Int {
    val same = if (focused == null) -1 else ids.indexOf(focused)
    return if (same >= 0) same else index.coerceIn(0, (ids.size - 1).coerceAtLeast(0))
}

/**
 * Where the guide's grid is: the row and the time under the cursor, and what part of the list and of the day is
 * on screen. The grid holds the D-pad focus as one element and draws it from here, so the focus cannot get
 * lost when the list loads, changes or gets shorter.
 */
@Stable
internal class GuideGridState {
    var channels by mutableStateOf<List<ChannelEntity>>(emptyList())
        private set
    var row by mutableIntStateOf(0)
        private set
    var firstRow by mutableIntStateOf(0)
        private set
    var visibleRows by mutableIntStateOf(1)
        private set
    var cursor by mutableLongStateOf(0L)
        private set
    var viewStart by mutableLongStateOf(0L)
        private set

    /** How much time fits on screen. */
    var span by mutableLongStateOf(0L)
        private set

    /** The cursor is on what is on now, and the time line at its place for now. It then moves on with the clock. */
    var onNow by mutableStateOf(true)
        private set

    /** The programmes of the rows that are or were on screen. The keys follow what the user sees there. */
    private val loaded = mutableStateMapOf<Long, List<EpgProgrammeEntity>>()

    private var list: Any? = NoList
    private var query = ""
    private var windowStart = 0L
    private var windowEnd = 0L

    val channel: ChannelEntity? get() = channels.getOrNull(row)

    /**
     * The programme under the cursor, as far as its row is loaded. Derived, because [loaded] is watched as a whole:
     * every other row that finishes loading would redraw what shows this one.
     */
    val programme: EpgProgrammeEntity? by derivedStateOf { channel?.let { programmeAt(loaded[it.id], cursor) } }

    fun programmesOf(index: Int): List<EpgProgrammeEntity> = channels.getOrNull(index)?.let { loaded[it.id] }.orEmpty()

    /** What the row of this channel showed last, or null when it was not on screen. */
    fun programmesOfChannel(channelId: Long): List<EpgProgrammeEntity>? = loaded[channelId]

    /** Called by a row for what it shows. */
    fun loaded(channelId: Long, programmes: List<EpgProgrammeEntity>?) {
        if (programmes == null || loaded[channelId] === programmes) return
        // Keep the visible rows plus a small bidirectional buffer so reversing scroll does not blank
        // rows that just left the viewport, while still dropping distant rows evicted from the LRU.
        val keepStart = (firstRow - LOADED_BUFFER_ROWS).coerceAtLeast(0)
        val keepEnd = minOf(firstRow + visibleRows + LOADED_BUFFER_ROWS, channels.size)
        if (loaded.size >= maxOf(visibleRows + LOADED_BUFFER_ROWS * 2 + 4, 24)) {
            val keep = HashSet<Long>((keepEnd - keepStart + 2) * 2)
            for (i in keepStart until keepEnd) keep.add(channels[i].id)
            keep.add(channelId)
            loaded.keys.retainAll(keep)
        }
        loaded[channelId] = programmes
    }

    /**
     * Takes over what is loaded and what fits on screen. [list] says which list it is: another one starts at the
     * top and at now, a newer version of the same one keeps the channel under the cursor. [query] is the search the
     * channels were found with: what another search finds starts at the top too, at the time that was on screen.
     * Without a search the channel that was found stays under the cursor. Called while composing.
     */
    fun update(list: Any?, channels: List<ChannelEntity>, visibleRows: Int, span: Long, windowStart: Long, windowEnd: Long, now: Long, query: String = "") =
        Snapshot.withoutReadObservation {
            this.windowStart = windowStart
            this.windowEnd = windowEnd
            this.span = span
            this.visibleRows = visibleRows
            val other = list != this.list
            val found = query != this.query && query.isNotEmpty()
            this.query = query
            if (other || found) {
                this.list = list
                row = 0
                firstRow = 0
            } else if (channels !== this.channels) {
                row = rowAfterReload(channel?.id, row, channels.map { it.id })
            }
            this.channels = channels
            firstRow = firstRowShowing(row, firstRow, visibleRows, channels.size)
            if (windowEnd > windowStart) {
                if (other || onNow || cursor == 0L) showNow(now)
                else {
                    cursor = cursor.coerceIn(windowStart, windowEnd - 1)
                    viewStart = inWindow(viewStart)
                }
            }
        }

    private fun inWindow(view: Long): Long = view.coerceIn(windowStart, maxOf(windowStart, halfHour(windowEnd - span)))

    fun moveTo(index: Int) {
        if (channels.isEmpty()) return
        row = index.coerceIn(0, channels.lastIndex)
        firstRow = firstRowShowing(row, firstRow, visibleRows, channels.size)
    }

    /** One row up or down. False at the end of the list. */
    fun step(delta: Int): Boolean {
        val to = row + delta
        if (to !in channels.indices) return false
        moveTo(to)
        return true
    }

    /** Moves the rows by [delta] and takes the cursor along when its row leaves the screen: a wheel or a finger. */
    fun scrollRows(delta: Int) {
        firstRow = (firstRow + delta).coerceIn(0, (channels.size - visibleRows).coerceAtLeast(0))
        if (channels.isNotEmpty()) row = row.coerceIn(firstRow, (firstRow + visibleRows - 1).coerceAtMost(channels.lastIndex))
    }

    fun showNow(now: Long) {
        viewStart = inWindow(homeView(now, windowStart))
        cursor = now.coerceIn(windowStart, windowEnd - 1)
        onNow = true
    }

    /** Another part of the week: [time] on screen, with the half hour before it. */
    fun showTime(time: Long) {
        cursor = time.coerceIn(windowStart, windowEnd - 1)
        viewStart = inWindow(halfHour(cursor) - HALF_HOUR_MS)
        onNow = false
    }

    /** To the next programme of [progs]. At the end of the guide nothing moves. */
    fun later(progs: List<EpgProgrammeEntity>, now: Long) {
        val target = cursorStep(progs, cursor, +1, windowStart, windowEnd)
        val from = programmeAt(progs, cursor)
        if (from != null && from === programmeAt(progs, target)) return
        goTo(progs, target, now, windowStart)
    }

    /** To the programme before it in [progs]. False when there is nothing earlier to go to: the press leaves the grid. */
    fun earlier(progs: List<EpgProgrammeEntity>, now: Long): Boolean {
        val target = earlierTarget(progs, now) ?: return false
        goTo(progs, target, now, if (cursor >= homeView(now, windowStart)) homeView(now, windowStart) else windowStart)
        return true
    }

    /** True when a press to the earlier side leaves the grid. */
    fun leavesEarlier(progs: List<EpgProgrammeEntity>, now: Long): Boolean = earlierTarget(progs, now) == null

    /**
     * From now or later the way back ends at the start of the time line for now, so the first column is never far
     * away. What was on before that is reached through the day menu, and from there on it goes back freely.
     */
    private fun earlierTarget(progs: List<EpgProgrammeEntity>, now: Long): Long? {
        val from = programmeAt(progs, cursor)?.startMs ?: cursor
        if (from <= windowStart) return null
        val target = cursorStep(progs, cursor, -1, windowStart, windowEnd)
        val home = homeView(now, windowStart)
        // Nothing on before the cursor and now is reached: there is no use in walking through the gap.
        if (cursor in home..now && progs.none { it.stopMs > home && it.startMs < from }) return null
        if (cursor < home || target >= home) return target
        return home.takeIf { from > home && (programmeAt(progs, target)?.stopMs ?: 0L) > home }
    }

    private fun goTo(progs: List<EpgProgrammeEntity>, target: Long, now: Long, earliest: Long) {
        val p = programmeAt(progs, target)
        val start = p?.startMs ?: target
        // Coming back through a stretch with nothing on, the half hour that holds now counts as now.
        if (now in start until (p?.stopMs ?: (start + HALF_HOUR_MS))) return showNow(now)
        viewStart = inWindow(viewShowing(maxOf(start, earliest), viewStart, span))
        cursor = maxOf(start, viewStart).coerceIn(windowStart, windowEnd - 1)
        onNow = false
    }

    /** Moves the time line by [halfHours] and takes the cursor along when it would leave the screen: a finger. */
    fun scrollTime(halfHours: Int, now: Long) {
        viewStart = inWindow(viewStart + halfHours * HALF_HOUR_MS)
        cursor = cursor.coerceIn(viewStart, viewStart + (span - HALF_HOUR_MS).coerceAtLeast(0L))
        onNow = cursor == now && viewStart == homeView(now, windowStart)
    }

    /**
     * The row and the time a pointer pressed. True when the cursor was there already, so the press means OK.
     * [time] is null on the channel itself.
     */
    fun point(index: Int, time: Long?, progs: List<EpgProgrammeEntity>, now: Long): Boolean {
        if (index !in channels.indices) return false
        val at = time ?: cursor
        val there = index == row && (time == null || programmeAt(progs, at) == programmeAt(progs, cursor))
        moveTo(index)
        if (!there && time != null) {
            val p = programmeAt(progs, at)
            val running = p != null && now in p.startMs until p.stopMs
            cursor = (if (running) now else at).coerceIn(windowStart, windowEnd - 1)
            onNow = running && viewStart == homeView(now, windowStart)
        }
        return there
    }

    private object NoList

    private companion object {
        const val LOADED_BUFFER_ROWS = 4
    }
}
