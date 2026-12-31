package tv.own.owntv.features.watchback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.live.LiveRailItem

class WatchbackStateTest {

    private val now = System.currentTimeMillis()
    private val favKey = LiveKey.Favorites
    private val nlKey = LiveKey.Folder(1)
    private val genKey = LiveKey.Folder(4)
    private val deKey = LiveKey.Folder(3)

    private fun channel(id: Long, group: Long? = 1, days: Int = 7) = WatchbackChannel(
        ChannelEntity(id = id, sourceId = 1, categoryId = group, name = "C$id", streamUrl = "http://x/$id.ts", remoteId = "$id", catchup = true, catchupDays = days),
        "C$id",
        setOf(id, id + 100),
    )

    private fun watchbackList(
        withFavorites: Boolean = true,
        nlSealed: Boolean = false,
        nlChannels: List<WatchbackChannel> = listOf(channel(1), channel(2, days = 2)),
        genChannels: List<WatchbackChannel> = listOf(channel(3, group = 4)),
        deChannels: List<WatchbackChannel> = listOf(channel(4, group = 3)),
    ): WatchbackList {
        val rail = buildList {
            if (withFavorites) add(LiveRailItem(favKey))
            if (nlChannels.isNotEmpty() || nlSealed) {
                add(LiveRailItem(nlKey, "Algemeen", locked = nlSealed, sealed = nlSealed, section = GroupSection.Language("nl")))
            }
            if (genChannels.isNotEmpty()) add(LiveRailItem(genKey, "VIP", section = GroupSection.General))
            if (deChannels.isNotEmpty()) add(LiveRailItem(deKey, "Allgemein", section = GroupSection.OtherLanguage("de")))
        }
        val groups = buildMap {
            if (withFavorites) put(favKey, listOf(channel(1), channel(2, days = 2)))
            if (!nlSealed && nlChannels.isNotEmpty()) put(nlKey, nlChannels)
            if (genChannels.isNotEmpty()) put(genKey, genChannels)
            if (deChannels.isNotEmpty()) put(deKey, deChannels)
        }
        val sealedIds = if (nlSealed) setOf(1L) else emptySet()
        return WatchbackList(rail, groups, groups.mapValues { it.value.size }, sealedIds)
    }

    private fun state(list: WatchbackList = watchbackList()) = WatchbackState().apply {
        tick(now)
        take(list)
    }

    /** A day of programs of an hour each. */
    private fun WatchbackState.read() {
        val from = dayStart()
        val list = (0 until 24).map { h -> EpgProgrammeEntity(sourceId = 1, epgChannelId = "c", startMs = from + h * HOUR, stopMs = from + (h + 1) * HOUR, title = "P$h") }
        loaded(WatchbackDay(channel!!.channel.id, from, list, isAsking = false))
    }

    @Test
    fun `opens in group view on favourites, else first own language, never another language`() {
        val withFavs = state()
        assertEquals(WatchbackView.GROUPS, withFavs.view)
        assertEquals(favKey, withFavs.group)
        assertEquals(1L, withFavs.channel?.channel?.id)

        val ownLang = state(watchbackList(withFavorites = false))
        assertEquals(WatchbackView.GROUPS, ownLang.view)
        assertEquals(nlKey, ownLang.group)
        assertEquals(1L, ownLang.channel?.channel?.id)

        val onlyOther = state(watchbackList(withFavorites = false, nlChannels = emptyList(), genChannels = emptyList()))
        assertEquals(WatchbackView.GROUPS, onlyOther.view)
        assertNull(onlyOther.group)
        assertNull(onlyOther.channel)
        assertTrue(onlyOther.channels.isEmpty())
    }

    @Test
    fun `selecting a group switches channels and remembers the channel per group`() {
        val s = state()
        s.step(1)
        assertEquals(2L, s.channel?.channel?.id)
        s.selectGroup(genKey)
        assertEquals(genKey, s.group)
        assertEquals(3L, s.channel?.channel?.id)
        s.selectGroup(favKey)
        assertEquals(favKey, s.group)
        assertEquals(2L, s.channel?.channel?.id)
    }

    @Test
    fun `Back and Left step up level by level from programs to days, channels and group view`() {
        val s = state()
        s.step(1)
        assertEquals(2L, s.channel?.channel?.id)

        // OK or Right on a channel in group view enters the channel view on its days.
        s.forward()
        assertEquals(WatchbackView.CHANNEL, s.view)
        assertEquals(WatchbackColumn.DAYS, s.column)
        s.forward()
        assertEquals("nothing is read yet", WatchbackColumn.DAYS, s.column)
        s.read()
        s.forward()
        assertEquals(WatchbackColumn.PROGRAMS, s.column)

        // Stepping back walks Programs -> Days -> Channels -> group view on the same channel and group.
        assertTrue(s.back()); assertEquals(WatchbackColumn.DAYS, s.column)
        assertTrue(s.back()); assertEquals(WatchbackColumn.CHANNELS, s.column)
        assertTrue(s.back()); assertEquals(WatchbackView.GROUPS, s.view)
        assertEquals(favKey, s.group)
        assertEquals(1, s.row)
        assertEquals(2L, s.channel?.channel?.id)
        assertFalse(s.back())
    }

    @Test
    fun `over the player back stops at channels without opening the group view`() {
        val s = state()
        s.open(channel(1).channel)
        assertTrue(s.back(allowGroups = false)); assertEquals(WatchbackColumn.DAYS, s.column)
        assertTrue(s.back(allowGroups = false)); assertEquals(WatchbackColumn.CHANNELS, s.column)
        assertFalse(s.canBack(allowGroups = false))
        assertFalse(s.back(allowGroups = false))
        assertEquals(WatchbackView.CHANNEL, s.view)
    }

    @Test
    fun `last night on the first channel is OK, down, right and OK`() {
        val s = state()
        assertNull(s.press())
        assertEquals(WatchbackView.CHANNEL, s.view)
        assertEquals(WatchbackColumn.DAYS, s.column)
        s.step(1); s.read()
        assertNull(s.press())
        assertEquals("P14", (s.press() as WatchbackEntry.Program).programme.title) // 6 + 14 = 20:00
    }

    @Test
    fun `another channel keeps the day and the time, another day opens in the evening again`() {
        val s = state()
        s.forward(); s.step(1); s.read(); s.forward()
        s.moveTo(5)
        s.back(); s.back(); s.step(1); s.read()
        assertEquals(2L, s.channel?.channel?.id)
        assertEquals(1, s.wantedDay)
        assertEquals(5, s.index)
        s.forward(); s.step(1); s.read()
        assertEquals(2, s.wantedDay)
    }

    @Test
    fun `a channel that does not go back that far does not lose the day`() {
        val s = state()
        s.forward(); repeat(5) { s.step(1) }
        assertEquals(5, s.wantedDay)
        s.back(); s.step(1)
        assertTrue(s.isShort)
        s.step(-1)
        assertFalse(s.isShort)
        assertEquals(5, s.wantedDay)
        // Going into the days of the short one is choosing its oldest day.
        s.step(1); s.forward()
        assertEquals(s.oldestDay, s.wantedDay)
    }

    @Test
    fun `asked for from a channel it opens in the channel view with its group open behind it`() {
        val s = state()
        s.open(channel(3, group = 4).channel.copy(id = 103))
        assertEquals(WatchbackView.CHANNEL, s.view)
        assertEquals(genKey, s.group)
        assertEquals(3L, s.channel?.channel?.id)
        assertEquals(WatchbackColumn.PROGRAMS, s.column)
        s.read()
        assertTrue(now in s.entry!!.startMs until s.entry!!.stopMs)
        // Stepping all the way back to the first view keeps its group and channel.
        assertTrue(s.back()); assertTrue(s.back()); assertTrue(s.back())
        assertEquals(WatchbackView.GROUPS, s.view)
        assertEquals(genKey, s.group)
        assertEquals(3L, s.channel?.channel?.id)
    }

    @Test
    fun `asked for before the list is there it finds its group and row later`() {
        val s = WatchbackState()
        s.open(channel(4, group = 3).channel, evening = true)
        assertEquals(WatchbackView.CHANNEL, s.view)
        assertEquals(1, s.wantedDay)
        s.take(watchbackList())
        assertEquals(deKey, s.group)
        assertEquals(4L, s.channel?.channel?.id)
        assertEquals(1, s.channels.count { it.channel.id == 4L })
    }

    @Test
    fun `asked for a channel in a hidden group keeps extra and can return to the groups`() {
        val s = state()
        val hidden = channel(9, group = 99).channel
        s.open(hidden)
        assertEquals(WatchbackView.CHANNEL, s.view)
        assertNull(s.group)
        assertEquals(listOf(9L), s.channels.map { it.channel.id })
        assertTrue(s.back()); assertTrue(s.back()); assertTrue(s.back())
        assertEquals(WatchbackView.GROUPS, s.view)
        assertEquals(favKey, s.group)
    }

    @Test
    fun `a locked group shows nothing and closes the channel view when sealed`() {
        val s = state(watchbackList(withFavorites = false, nlSealed = true))
        // Never opens on a sealed group or another language.
        assertNull(s.group)
        s.selectGroup(nlKey)
        assertTrue(s.isSealed)
        assertTrue(s.channels.isEmpty())
        assertNull(s.channel)
        assertFalse(s.enterChannel())

        // Once unlocked its channels appear and can be entered.
        s.take(watchbackList(withFavorites = false, nlSealed = false))
        assertFalse(s.isSealed)
        assertEquals(listOf(1L, 2L), s.channels.map { it.channel.id })
        assertTrue(s.enterChannel())
        assertEquals(WatchbackView.CHANNEL, s.view)

        // Leaving the app seals it again: channels vanish and view returns to GROUPS.
        s.take(watchbackList(withFavorites = false, nlSealed = true))
        assertTrue(s.isSealed)
        assertTrue(s.channels.isEmpty())
        assertNull(s.channel)
        assertNull(s.entries)
        assertEquals(WatchbackView.GROUPS, s.view)
    }

    @Test
    fun `a sync keeps the channel, clamps when removed, and falls back when a group is hidden while open`() {
        val s = state()
        s.step(1)
        assertEquals(2L, s.channel?.channel?.id)
        // Reordered in the same group: cursor follows channel 2.
        val reordered = WatchbackList(
            listOf(LiveRailItem(favKey), LiveRailItem(genKey, "VIP", section = GroupSection.General)),
            mapOf(favKey to listOf(channel(3), channel(2)), genKey to listOf(channel(4, group = 4))),
        )
        s.take(reordered)
        assertEquals(2L, s.channel?.channel?.id)
        assertEquals(1, s.row)

        // Channel 2 disappears from the open group: cursor clamps to remaining channel.
        val shorter = WatchbackList(
            listOf(LiveRailItem(favKey), LiveRailItem(genKey, "VIP", section = GroupSection.General)),
            mapOf(favKey to listOf(channel(3)), genKey to listOf(channel(4, group = 4))),
        )
        s.take(shorter)
        assertEquals(3L, s.channel?.channel?.id)
        assertEquals(0, s.row)

        // Open group is hidden while in the channel view: drops back to group view on fallback group.
        s.selectGroup(genKey)
        assertTrue(s.enterChannel())
        val withoutGen = WatchbackList(listOf(LiveRailItem(favKey)), mapOf(favKey to listOf(channel(3))))
        s.take(withoutGen)
        assertEquals(WatchbackView.GROUPS, s.view)
        assertEquals(favKey, s.group)
        assertEquals(3L, s.channel?.channel?.id)

        // Empty list clears everything.
        s.take(WatchbackList.Empty)
        assertNull(s.group)
        assertNull(s.channel)
        assertTrue(s.channels.isEmpty())
    }

    @Test
    fun `an answer for a day that is not on screen is not used, and asking shows as not known yet`() {
        val s = state()
        s.enterChannel()
        s.loaded(WatchbackDay(2, s.dayStart(), emptyList(), isAsking = false))
        s.loaded(WatchbackDay(1, s.dayStart(1), emptyList(), isAsking = false))
        assertNull(s.entries)
        s.loaded(WatchbackDay(1, s.dayStart(), emptyList(), isAsking = true))
        assertNull(s.entries)
        s.loaded(WatchbackDay(1, s.dayStart(), emptyList(), isAsking = false))
        assertTrue(s.entries.orEmpty().all { it is WatchbackEntry.Time })
    }

    @Test
    fun `opened again on the same channel it does not stay where the last visit was`() {
        val s = state()
        s.forward(); s.step(1); s.read(); s.forward(); s.moveTo(3)
        s.open(channel(1).channel)
        assertEquals(0, s.wantedDay)
        s.tick(now); s.read()
        assertTrue(now in s.entry!!.startMs until s.entry!!.stopMs)
        s.open(channel(1).channel, evening = true)
        s.tick(now); s.read()
        assertEquals("P14", (s.entry as WatchbackEntry.Program).programme.title)
        s.open(channel(1).channel, atMs = s.dayStart(1) + 9 * HOUR)
        s.read()
        assertEquals("P9", (s.entry as WatchbackEntry.Program).programme.title)
    }

    @Test
    fun `more of the guide moves the cursor to the evening until the user is among the programs`() {
        val s = state()
        s.forward(); s.step(1)
        val from = s.dayStart()
        fun hours(range: IntRange) = range.map { h -> EpgProgrammeEntity(sourceId = 1, epgChannelId = "c", startMs = from + h * HOUR, stopMs = from + (h + 1) * HOUR, title = "P$h") }
        s.loaded(WatchbackDay(1, from, hours(17..23), isAsking = true))
        assertEquals("P17", (s.entry as WatchbackEntry.Program).programme.title)
        s.loaded(WatchbackDay(1, from, hours(0..23), isAsking = false))
        assertEquals("P14", (s.entry as WatchbackEntry.Program).programme.title)
        s.forward()
        s.loaded(WatchbackDay(1, from, hours(3..23), isAsking = false))
        assertEquals("P14", (s.entry as WatchbackEntry.Program).programme.title)
    }

    @Test
    fun `the next viewer finds nothing of the last one`() {
        val s = state()
        s.setGroupQuery("sport")
        s.open(channel(9, group = 99).channel); s.read()
        s.forget()
        assertEquals(WatchbackView.GROUPS, s.view)
        assertNull(s.group)
        assertNull(s.channel)
        assertNull(s.entries)
        assertFalse(s.isRead)
        assertEquals("", s.query)
        s.take(WatchbackList(listOf(LiveRailItem(favKey)), mapOf(favKey to listOf(channel(3)))))
        assertEquals(listOf(3L), s.channels.map { it.channel.id })
    }

    private companion object { const val HOUR = 3_600_000L }
}
