package tv.own.owntv.features.watchback

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.profiles.onProfileSwitch

/** Where the page is. A view model, because the page itself is gone while a program fills the screen on a TV with little memory. */
internal class WatchbackViewModel(settings: SettingsRepository) : ViewModel() {
    val state = WatchbackState()

    // Whoever comes next has other playlists, and may not see everything the last viewer saw.
    init { viewModelScope.onProfileSwitch(settings.activeProfileId) { state.forget() } }
}

/** The three columns, in reading order. The arrows to the side walk through them. */
internal enum class WatchbackColumn { CHANNELS, DAYS, PROGRAMS }

/** One row of the channel column. */
internal sealed interface WatchbackRow {
    val id: String

    data class Heading(val heading: WatchbackHeading) : WatchbackRow {
        override val id get() = "h:$heading"
    }

    data class Channel(val channel: WatchbackChannel) : WatchbackRow {
        override val id get() = "c:${channel.channel.id}"
    }

    /** Folds the channels in other languages out and in. */
    data class Others(val channels: Int, val isOpen: Boolean) : WatchbackRow {
        override val id get() = "others"
    }
}

/** The guide of one channel for the day of television that starts at [from]. [isAsking]: the provider can still fill holes in it. */
internal class WatchbackDay(val channelId: Long, val from: Long, val programmes: List<EpgProgrammeEntity>, val isAsking: Boolean)

/**
 * Everything the page Watch back knows: the channels, the day, the programs of it, and the cursor. The page is one stop for
 * the focus and draws the cursor from here, so it cannot get lost while a list is read or changes.
 *
 * The day and the time the user is at belong to the user and not to a channel: walking over the channels keeps them, also
 * over a channel that does not go back that far.
 */
@Stable
internal class WatchbackState {
    var rows by mutableStateOf<List<WatchbackRow>>(emptyList())
        private set
    var isRead by mutableStateOf(false)
        private set
    var column by mutableStateOf(WatchbackColumn.CHANNELS)
        private set

    /** The cursor in [rows]. */
    var row by mutableIntStateOf(0)
        private set

    /** The channel whose days are on screen. */
    var channel by mutableStateOf<WatchbackChannel?>(null)
        private set

    /** The day the user chose, as days before today. */
    var wantedDay by mutableIntStateOf(0)
        private set
    var entries by mutableStateOf<List<WatchbackEntry>?>(null)
        private set

    /** The cursor in [entries]. */
    var index by mutableIntStateOf(0)
        private set
    var now by mutableLongStateOf(0L)
        private set
    var oldestDay by mutableIntStateOf(0)
        private set

    /** The last move came quickly after the one before it: the user walks on, so nothing is read yet. */
    var isWalking = false
        private set
    private var movedAt = 0L

    /** Channels whose provider had its time to answer. A hole that is still there then is one. */
    val asked = HashSet<Long>()

    private var list = WatchbackList(emptyList(), emptyList())
    private var othersOpen by mutableStateOf(false)
    private var day: WatchbackDay? = null

    /** The moment the user went to, counted from the start of the day. Null until they did. */
    private var at: Long? = null

    /** A channel that was asked for and is in no group, such as one from a group that is hidden. */
    private var extra: WatchbackChannel? = null

    /** The channel does not go back to the day the user chose. */
    val isShort: Boolean get() = channel != null && wantedDay > oldestDay
    val entry: WatchbackEntry? get() = entries?.getOrNull(index)

    fun dayStart(back: Int = wantedDay): Long = dayStart(now, back)
    fun dayEnd(back: Int = wantedDay): Long = if (back == 0) dayStart(now, -1) else dayStart(now, back - 1)

    fun tick(nowMs: Long) {
        now = nowMs
        oldestDay = channel?.let { oldestDayBack(it.channel, nowMs) } ?: 0
        // At six another day begins under the same name. What was read is for the one before.
        if (day?.from != dayStart()) clear() else fill()
    }

    /** Everything back to how it was before anybody used it. */
    fun forget() {
        list = WatchbackList(emptyList(), emptyList())
        rows = emptyList()
        isRead = false
        channel = null
        extra = null
        at = null
        othersOpen = false
        column = WatchbackColumn.CHANNELS
        row = 0
        wantedDay = 0
        oldestDay = 0
        asked.clear()
        clear()
    }

    fun take(list: WatchbackList) {
        this.list = list
        isRead = true
        build()
    }

    /** Opens on [channel], on what was on at [atMs], or on what is on now. [evening]: on the evening of yesterday. */
    fun open(channel: ChannelEntity, atMs: Long? = null, evening: Boolean = false) {
        val known = list.rowOf(channel.id)
        extra = if (known == null) WatchbackChannel(channel, channel.name, setOf(channel.id)) else extra
        val wanted = known ?: extra!!
        if (known != null && list.isOther(known)) othersOpen = true
        now = System.currentTimeMillis()
        wantedDay = if (evening) 1 else atMs?.let { daysBack(now, it) } ?: 0
        at = atMs?.let { it - dayStart() }
        column = WatchbackColumn.PROGRAMS
        show(wanted)
        // Also for the channel that was here before: the cursor belongs to the visit before this one.
        clear()
        build()
    }

    private fun build() {
        // Asked for before the list was there: now its own row is known.
        extra?.let { asked -> list.rowOf(asked.channel.id)?.let { extra = null; if (list.isOther(it)) othersOpen = true } }
        val before = channel
        val wasOnOthers = column == WatchbackColumn.CHANNELS && rows.getOrNull(row) is WatchbackRow.Others
        rows = buildList {
            extra?.let { add(WatchbackRow.Channel(it)) }
            fun addGroups(groups: List<WatchbackGroup>) = groups.forEach { group ->
                add(WatchbackRow.Heading(group.heading))
                group.channels.forEach { add(WatchbackRow.Channel(it)) }
            }
            addGroups(list.groups)
            if (list.others.isNotEmpty()) {
                add(WatchbackRow.Others(list.others.sumOf { it.channels.size }, othersOpen))
                if (othersOpen) addGroups(list.others)
            }
        }
        val same = before?.let { rowOf(it.channel.id) }
        val others = if (wasOnOthers) rows.indexOfFirst { it is WatchbackRow.Others } else -1
        // A channel that was folded away under the cursor: the last one above the fold takes its place.
        val shown = same ?: rows.take(others.coerceAtLeast(0)).indexOfLast { it is WatchbackRow.Channel }.takeIf { it >= 0 }
            ?: rows.indexOfFirst { it is WatchbackRow.Channel }.coerceAtLeast(0)
        row = if (others >= 0) others else shown
        when (val it = rows.getOrNull(shown)) {
            is WatchbackRow.Channel -> show(it.channel)
            else -> { channel = null; day = null; entries = null; column = WatchbackColumn.CHANNELS }
        }
    }

    private fun rowOf(channelId: Long): Int? =
        rows.indexOfFirst { it is WatchbackRow.Channel && channelId in it.channel.versions }.takeIf { it >= 0 }

    private fun show(wanted: WatchbackChannel) {
        val other = channel?.channel?.id != wanted.channel.id
        channel = wanted
        oldestDay = oldestDayBack(wanted.channel, now)
        if (other) clear()
    }

    private fun clear() { day = null; entries = null }

    /** What the guide has of the day on screen. An answer for a day that is not on screen any more is of no use. */
    fun loaded(read: WatchbackDay) {
        if (read.channelId != channel?.channel?.id || read.from != dayStart()) return
        val first = day == null
        day = read
        fill(first)
    }

    private fun fill(first: Boolean = false) {
        val day = day ?: return
        val channel = channel?.channel ?: return
        val from = dayStart()
        // The line the user is on. In another column the cursor here is only where the day opened, and more of the guide can change that.
        val held = entry?.startMs?.takeIf { !first && column == WatchbackColumn.PROGRAMS }
        val found = watchbackEntries(day.programmes, from, dayEnd(), keptSince(channel, now), now, holes = !day.isAsking)
        // Still asked for, and nothing yet: say so rather than that there is nothing.
        entries = if (found.isEmpty() && day.isAsking) null else found
        index = openingEntry(found, wantedDay == 0, at?.let { from + it } ?: held, eveningOf(from))
    }

    private fun moved() {
        val time = System.nanoTime() / 1_000_000
        isWalking = time - movedAt < WALK_MS
        movedAt = time
    }

    /** Up or down in the column with the cursor. */
    fun step(by: Int) {
        moved()
        when (column) {
            WatchbackColumn.CHANNELS -> {
                var to = row + by
                while (rows.getOrNull(to) is WatchbackRow.Heading) to += by
                if (to in rows.indices) moveTo(to)
            }
            WatchbackColumn.DAYS -> goToDay((if (isShort) oldestDay + 1 else wantedDay) + by)
            WatchbackColumn.PROGRAMS -> moveTo(index + by)
        }
    }

    /** The place of the cursor in its column, and how far that goes: for the keys that skip a page. */
    val place: Int get() = when (column) {
        WatchbackColumn.CHANNELS -> row
        WatchbackColumn.DAYS -> wantedDay
        WatchbackColumn.PROGRAMS -> index
    }
    val last: Int get() = when (column) {
        WatchbackColumn.CHANNELS -> rows.lastIndex
        WatchbackColumn.DAYS -> oldestDay
        WatchbackColumn.PROGRAMS -> entries?.lastIndex ?: -1
    }

    fun moveTo(to: Int) {
        when (column) {
            WatchbackColumn.CHANNELS -> {
                val near = to.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
                // Past a heading in the direction of the move.
                val i = if (rows.getOrNull(near) !is WatchbackRow.Heading) near else if (near in 1 until row) near - 1 else (near + 1).coerceAtMost(rows.lastIndex)
                row = i
                (rows.getOrNull(i) as? WatchbackRow.Channel)?.let { show(it.channel) }
            }
            WatchbackColumn.DAYS -> goToDay(to)
            WatchbackColumn.PROGRAMS -> {
                val size = entries?.size ?: return
                if (size == 0) return
                index = to.coerceIn(0, size - 1)
                at = entry?.let { it.startMs - dayStart() }
            }
        }
    }

    private fun goToDay(back: Int) {
        val to = back.coerceIn(0, oldestDay)
        if (to == wantedDay) return
        wantedDay = to
        // Another day opens in the evening again, and today on now.
        at = null
        clear()
    }

    /** To the column after this one. */
    fun forward() {
        when (column) {
            WatchbackColumn.CHANNELS -> if (channel != null) {
                // From the row that folds the other languages the days are still those of the channel on screen.
                channel?.let { rowOf(it.channel.id) }?.let { row = it }
                column = WatchbackColumn.DAYS
                if (isShort) goToDay(oldestDay)
            }
            WatchbackColumn.DAYS -> if (!entries.isNullOrEmpty()) column = WatchbackColumn.PROGRAMS
            WatchbackColumn.PROGRAMS -> Unit
        }
    }

    /** To the column before this one. False from the first: then the press leaves the page. */
    fun back(): Boolean {
        column = when (column) {
            WatchbackColumn.CHANNELS -> return false
            WatchbackColumn.DAYS -> WatchbackColumn.CHANNELS
            WatchbackColumn.PROGRAMS -> WatchbackColumn.DAYS
        }
        return true
    }

    /** OK. The line to play, or null when OK only went on. */
    fun press(): WatchbackEntry? {
        if (column == WatchbackColumn.PROGRAMS) return entry
        if (column == WatchbackColumn.CHANNELS && rows.getOrNull(row) is WatchbackRow.Others) {
            othersOpen = !othersOpen
            build()
        } else forward()
        return null
    }

    /** A finger or a mouse on row [at] of [column]. True when the cursor was there already, so the press means OK. */
    fun point(column: WatchbackColumn, at: Int): Boolean {
        val there = this.column == column && place == at
        this.column = column
        if (!there) moveTo(at)
        return there || column == WatchbackColumn.CHANNELS && rows.getOrNull(at) is WatchbackRow.Others
    }

    private companion object {
        /** A held arrow comes many times a second. */
        const val WALK_MS = 300L
    }
}
