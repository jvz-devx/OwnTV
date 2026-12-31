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
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.profiles.onProfileSwitch

/** Where the page is. A view model, because the page itself is gone while a program fills the screen on a TV with little memory. */
internal class WatchbackViewModel(settings: SettingsRepository) : ViewModel() {
    val state = WatchbackState()

    // Whoever comes next has other playlists, and may not see everything the last viewer saw.
    init { viewModelScope.onProfileSwitch(settings.activeProfileId) { state.forget() } }
}

/** Which of the two views of Watch back is on screen. */
internal enum class WatchbackView {
    /** The group column on the left and the channels of the open group beside it. */
    GROUPS,

    /** The channels of the open group on the left, then the days, then the programs. */
    CHANNEL,
}

/** The three columns of [WatchbackView.CHANNEL], in reading order. The arrows to the side walk through them. */
internal enum class WatchbackColumn { CHANNELS, DAYS, PROGRAMS }

/** The guide of one channel for the day of television that starts at [from]. [isAsking]: the provider can still fill holes in it. */
internal class WatchbackDay(val channelId: Long, val from: Long, val programmes: List<EpgProgrammeEntity>, val isAsking: Boolean)

/**
 * Everything the page Watch back knows: the open group, its channels, the day, the programs of it, and the cursor.
 * In [WatchbackView.GROUPS] the group column sits on the left and the open group's channels beside it; OK or Right
 * on a channel opens [WatchbackView.CHANNEL] with that group's channels on the left, then days, then programs.
 *
 * The day and the time the user is at belong to the user and not to a channel: walking over the channels keeps them, also
 * over a channel that does not go back that far.
 */
@Stable
internal class WatchbackState {
    var view by mutableStateOf(WatchbackView.GROUPS)
        private set
    var rail by mutableStateOf<List<LiveRailItem>>(emptyList())
        private set
    var counts by mutableStateOf<Map<LiveKey, Int>>(emptyMap())
        private set

    /** The group open in both views; null when none opened (empty list, only other languages, or an [extra] channel). */
    var group by mutableStateOf<LiveKey?>(null)
        private set

    /** True while [group] is behind a closed PIN: [channels] stays empty until the PIN opens it. */
    var isSealed by mutableStateOf(false)
        private set

    /** The channels of the open [group], or the single [extra] channel. Empty while [isSealed]. */
    var channels by mutableStateOf<List<WatchbackChannel>>(emptyList())
        private set
    var isRead by mutableStateOf(false)
        private set
    var column by mutableStateOf(WatchbackColumn.CHANNELS)
        private set

    /** The cursor in [channels], shared between both views so leaving [WatchbackView.CHANNEL] lands on the same channel. */
    var row by mutableIntStateOf(0)
        private set

    /** The channel under [row], whose days are on screen in [WatchbackView.CHANNEL]. */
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

    /** The group search field's query, kept for this session and cleared on profile switch. */
    private var groupQuery by mutableStateOf<String?>(null)
    val query: String get() = groupQuery.orEmpty()
    fun setGroupQuery(value: String) { groupQuery = value.ifEmpty { null } }

    /** The last move came quickly after the one before it: the user walks on, so nothing is read yet. */
    var isWalking = false
        private set
    private var movedAt = 0L

    /** Channels whose provider had its time to answer. A hole that is still there then is one. */
    val asked = HashSet<Long>()

    private var list = WatchbackList.Empty
    private var day: WatchbackDay? = null

    /** The moment the user went to, counted from the start of the day. Null until they did. */
    private var at: Long? = null

    /** A channel that was asked for and is in no group, such as one from a group that is hidden. */
    private var extra: WatchbackChannel? = null

    /** True once a group has been picked (by opening rule, user choice, or [open]), so later syncs keep it. */
    private var pickedGroup = false

    /** The group open before [extra] replaced it, so returning to [WatchbackView.GROUPS] restores it. */
    private var groupBeforeExtra: LiveKey? = null

    /** The last channel highlighted in each group during this run. */
    private val lastChannelByGroup = HashMap<LiveKey, Long>()

    /** The rail item of [group], for its title and lock state. */
    val groupItem: LiveRailItem? get() = list.itemOf(group)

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
        list = WatchbackList.Empty
        rail = emptyList()
        counts = emptyMap()
        group = null
        isSealed = false
        channels = emptyList()
        isRead = false
        view = WatchbackView.GROUPS
        pickedGroup = false
        groupBeforeExtra = null
        groupQuery = null
        lastChannelByGroup.clear()
        channel = null
        extra = null
        at = null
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
        rail = list.rail
        counts = list.counts
        reconcile()
    }

    /** Opens [key] in the group column, remembering which channel was last highlighted in it. */
    fun selectGroup(key: LiveKey) {
        if (key == group && extra == null) return
        extra = null
        groupBeforeExtra = null
        group = key
        pickedGroup = true
        reconcile(rememberedForGroup = true)
    }

    /** Enters [WatchbackView.CHANNEL] on channel [at] (default: the cursor), landing on its days. */
    fun enterChannel(at: Int = row): Boolean {
        if (isSealed || channels.isEmpty()) return false
        moveToChannel(at)
        if (channel == null) return false
        view = WatchbackView.CHANNEL
        column = WatchbackColumn.DAYS
        if (isShort) goToDay(oldestDay)
        return true
    }

    /** Opens straight into [WatchbackView.CHANNEL] on [channel], with its group open behind it. [evening]: yesterday evening. */
    fun open(channel: ChannelEntity, atMs: Long? = null, evening: Boolean = false) {
        val found = list.findChannel(channel.id, channel.categoryId)
        val wanted = if (found != null) {
            extra = null
            groupBeforeExtra = null
            group = found.first
            pickedGroup = true
            found.second
        } else {
            if (extra == null) groupBeforeExtra = group
            val placed = WatchbackChannel(channel, channel.name, setOf(channel.id))
            extra = placed
            group = null
            placed
        }
        now = System.currentTimeMillis()
        wantedDay = if (evening) 1 else atMs?.let { daysBack(now, it) } ?: 0
        at = atMs?.let { it - dayStart() }
        view = WatchbackView.CHANNEL
        column = WatchbackColumn.PROGRAMS
        show(wanted)
        // Also for the channel that was here before: the cursor belongs to the visit before this one.
        clear()
        reconcile()
    }

    private fun reconcile(rememberedForGroup: Boolean = false) {
        val activeExtra = extra
        if (activeExtra != null) {
            if (activeExtra.channel.categoryId in list.sealedCategoryIds) {
                extra = null
                group = groupBeforeExtra
                groupBeforeExtra = null
                view = WatchbackView.GROUPS
                column = WatchbackColumn.CHANNELS
            } else {
                // Asked for before the list was there, or its group is now visible: switch to its real group.
                val found = list.findChannel(activeExtra.channel.id, activeExtra.channel.categoryId)
                if (found != null) {
                    extra = null
                    groupBeforeExtra = null
                    group = found.first
                    pickedGroup = true
                    show(found.second)
                } else {
                    isSealed = false
                    channels = listOf(activeExtra)
                    row = 0
                    show(activeExtra)
                    return
                }
            }
        }

        var groupChanged = rememberedForGroup
        if (!pickedGroup) {
            group = openingGroup(list.rail)
            if (group != null) {
                pickedGroup = true
                groupChanged = true
            }
        } else if (group != null && list.itemOf(group) == null) {
            // The open group vanished (hidden or emptied by a sync).
            group = openingGroup(list.rail)
            if (group == null) pickedGroup = false
            groupChanged = true
            if (view == WatchbackView.CHANNEL) {
                view = WatchbackView.GROUPS
                column = WatchbackColumn.CHANNELS
            }
        } else if (group == null) {
            group = openingGroup(list.rail)
            if (group != null) {
                pickedGroup = true
                groupChanged = true
            }
        }

        isSealed = list.isSealed(group)
        if (isSealed) {
            channels = emptyList()
            row = 0
            channel = null
            clear()
            if (view == WatchbackView.CHANNEL) {
                view = WatchbackView.GROUPS
                column = WatchbackColumn.CHANNELS
            }
            return
        }

        val before = channel
        val next = list.channelsOf(group)
        channels = next
        if (next.isEmpty()) {
            row = 0
            channel = null
            clear()
            if (view == WatchbackView.CHANNEL) {
                view = WatchbackView.GROUPS
                column = WatchbackColumn.CHANNELS
            }
            return
        }

        val chosen = if (groupChanged || before == null) {
            group?.let(lastChannelByGroup::get)?.let { id -> next.indexOfFirst { id in it.versions }.takeIf { it >= 0 } } ?: 0
        } else {
            next.indexOfFirst { before.channel.id in it.versions }.takeIf { it >= 0 } ?: row.coerceIn(0, next.lastIndex)
        }
        row = chosen
        val picked = next[chosen]
        show(picked)
        group?.let { lastChannelByGroup[it] = picked.channel.id }
    }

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
        val held = entry?.startMs?.takeIf { !first && view == WatchbackView.CHANNEL && column == WatchbackColumn.PROGRAMS }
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
        if (view == WatchbackView.GROUPS) {
            moveToChannel(row + by)
            return
        }
        when (column) {
            WatchbackColumn.CHANNELS -> moveToChannel(row + by)
            WatchbackColumn.DAYS -> goToDay((if (isShort) oldestDay + 1 else wantedDay) + by)
            WatchbackColumn.PROGRAMS -> moveTo(index + by)
        }
    }

    /** The place of the cursor in its column, and how far that goes: for the keys that skip a page. */
    val place: Int get() = if (view == WatchbackView.GROUPS) row else when (column) {
        WatchbackColumn.CHANNELS -> row
        WatchbackColumn.DAYS -> wantedDay
        WatchbackColumn.PROGRAMS -> index
    }
    val last: Int get() = if (view == WatchbackView.GROUPS) channels.lastIndex else when (column) {
        WatchbackColumn.CHANNELS -> channels.lastIndex
        WatchbackColumn.DAYS -> oldestDay
        WatchbackColumn.PROGRAMS -> entries?.lastIndex ?: -1
    }

    fun moveTo(to: Int) {
        if (view == WatchbackView.GROUPS || column == WatchbackColumn.CHANNELS) {
            moveToChannel(to)
            return
        }
        when (column) {
            WatchbackColumn.CHANNELS -> Unit
            WatchbackColumn.DAYS -> goToDay(to)
            WatchbackColumn.PROGRAMS -> {
                val size = entries?.size ?: return
                if (size == 0) return
                index = to.coerceIn(0, size - 1)
                at = entry?.let { it.startMs - dayStart() }
            }
        }
    }

    private fun moveToChannel(to: Int) {
        if (channels.isEmpty()) return
        val i = to.coerceIn(0, channels.lastIndex)
        row = i
        val picked = channels[i]
        show(picked)
        if (extra == null) group?.let { lastChannelByGroup[it] = picked.channel.id }
    }

    private fun goToDay(back: Int) {
        val to = back.coerceIn(0, oldestDay)
        if (to == wantedDay) return
        wantedDay = to
        // Another day opens in the evening again, and today on now.
        at = null
        clear()
    }

    /** To the column after this one. From [WatchbackView.GROUPS] opens [WatchbackView.CHANNEL] on its days. */
    fun forward() {
        if (view == WatchbackView.GROUPS) {
            enterChannel()
            return
        }
        when (column) {
            WatchbackColumn.CHANNELS -> if (channel != null) {
                column = WatchbackColumn.DAYS
                if (isShort) goToDay(oldestDay)
            }
            WatchbackColumn.DAYS -> if (!entries.isNullOrEmpty()) column = WatchbackColumn.PROGRAMS
            WatchbackColumn.PROGRAMS -> Unit
        }
    }

    /** Whether [back] will move one level up instead of leaving this view. */
    fun canBack(allowGroups: Boolean = true): Boolean =
        view == WatchbackView.CHANNEL && (column != WatchbackColumn.CHANNELS || (allowGroups && rail.isNotEmpty()))

    /**
     * One level up: Programs -> Days -> Channels -> [WatchbackView.GROUPS] (when [allowGroups] and there are groups).
     * False when already at the top of this state.
     */
    fun back(allowGroups: Boolean = true): Boolean {
        if (view == WatchbackView.GROUPS) return false
        when (column) {
            WatchbackColumn.PROGRAMS -> column = WatchbackColumn.DAYS
            WatchbackColumn.DAYS -> column = WatchbackColumn.CHANNELS
            WatchbackColumn.CHANNELS -> {
                if (!allowGroups || rail.isEmpty()) return false
                view = WatchbackView.GROUPS
                if (extra != null) {
                    extra = null
                    group = groupBeforeExtra
                    groupBeforeExtra = null
                    reconcile(rememberedForGroup = true)
                }
            }
        }
        return true
    }

    /** OK. The line to play, or null when OK only went on. */
    fun press(): WatchbackEntry? {
        if (view == WatchbackView.GROUPS) {
            enterChannel()
            return null
        }
        if (column == WatchbackColumn.PROGRAMS) return entry
        forward()
        return null
    }

    /** A finger or a mouse on row [at] of [column] in [WatchbackView.CHANNEL]. True when the cursor was there already. */
    fun point(column: WatchbackColumn, at: Int): Boolean {
        val there = this.column == column && place == at
        this.column = column
        if (!there) moveTo(at)
        return there
    }

    private companion object {
        /** A held arrow comes many times a second. */
        const val WALK_MS = 300L
    }
}
