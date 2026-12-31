package tv.own.owntv.features.watchback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.live.ListRules
import tv.own.owntv.features.live.LiveRailItem

class WatchbackChannelsTest {

    private val names = mapOf(
        1L to "NL | Algemeen",
        2L to "UK | General",
        3L to "DE | Allgemein",
        4L to "VIP",
        5L to "NL | Leeg",
    )
    private val rail = listOf(
        LiveRailItem(LiveKey.Favorites),
        LiveRailItem(LiveKey.History),
        LiveRailItem(LiveKey.All),
        LiveRailItem(LiveKey.Folder(1), "Algemeen", section = GroupSection.Language("nl")),
        LiveRailItem(LiveKey.Folder(5), "Leeg", section = GroupSection.Language("nl")),
        LiveRailItem(LiveKey.Folder(4), "VIP", section = GroupSection.General),
        LiveRailItem(LiveKey.Folder(3), "Allgemein", section = GroupSection.OtherLanguage("de")),
    )
    private val open = ListRules(SectionCustomizations(), emptySet())

    private fun channel(id: Long, name: String, group: Long? = 1, days: Int = 7, guide: String? = "g", catchup: Boolean = true) = ChannelEntity(
        id = id, sourceId = 1, categoryId = group, name = name, streamUrl = "http://x/$id.ts", remoteId = "$id",
        catchup = catchup, catchupDays = days, epgChannelId = guide,
    )

    private fun list(
        archive: List<ChannelEntity>,
        favorites: List<ChannelEntity> = emptyList(),
        members: Map<String, Set<Long>> = emptyMap(),
        rail: List<LiveRailItem> = this.rail,
        rules: ListRules = open,
    ) = watchbackList(archive, favorites, members, rail, rules, emptyMap(), names)

    @Test
    fun `only groups with catch-up channels are shown, with counts and rail order kept`() {
        val shown = list(
            archive = listOf(
                channel(1, "Kanaal Een"),
                channel(2, "Kanaal Twee"),
                channel(3, "Rhein TV", group = 3),
                channel(4, "Sport Plus", group = 4),
                channel(5, "Zonder groep", group = null),
            ),
            favorites = listOf(channel(2, "Kanaal Twee")),
        )
        assertEquals(
            listOf(LiveKey.Favorites, LiveKey.Folder(1), LiveKey.Folder(4), LiveKey.Folder(3), LiveKey.All),
            shown.rail.map { it.key },
        )
        assertEquals(
            mapOf(
                LiveKey.Favorites to 1,
                LiveKey.Folder(1) to 2,
                LiveKey.Folder(4) to 1,
                LiveKey.Folder(3) to 1,
                LiveKey.All to 1,
            ),
            shown.counts,
        )
        assertEquals(listOf("Kanaal Twee"), shown.channelsOf(LiveKey.Favorites).map(WatchbackChannel::name))
        assertEquals(listOf("Kanaal Een", "Kanaal Twee"), shown.channelsOf(LiveKey.Folder(1)).map(WatchbackChannel::name))
        assertEquals(listOf("Sport Plus"), shown.channelsOf(LiveKey.Folder(4)).map(WatchbackChannel::name))
        assertEquals(listOf("Rhein TV"), shown.channelsOf(LiveKey.Folder(3)).map(WatchbackChannel::name))
        assertEquals(listOf("Zonder groep"), shown.channelsOf(LiveKey.All).map(WatchbackChannel::name))
    }

    @Test
    fun `one row for a channel, played from the version with a guide that goes back furthest, and counts as one`() {
        val shown = list(listOf(channel(1, "Kanaal Een HD", days = 2), channel(2, "Kanaal Een FHD", days = 7), channel(3, "Kanaal Een 4K", days = 14, guide = null)))
        assertEquals(mapOf(LiveKey.Folder(1) to 1), shown.counts)
        val row = shown.channelsOf(LiveKey.Folder(1)).single()
        assertEquals("Kanaal Een", row.name)
        assertEquals(2L, row.channel.id)
        assertEquals(setOf(1L, 2L, 3L), row.versions)
        assertEquals(row, shown.rowOf(3))
        assertEquals(LiveKey.Folder(1) to row, shown.findChannel(3, categoryId = 1))
    }

    @Test
    fun `a heart on a version that can not go back counts for the channel`() {
        val shown = list(
            archive = listOf(channel(1, "Kanaal Een HD")),
            favorites = listOf(channel(9, "Kanaal Een 4K", catchup = false), channel(8, "Polder TV", catchup = false)),
        )
        assertEquals(listOf("Kanaal Een"), shown.channelsOf(LiveKey.Favorites).map(WatchbackChannel::name))
        assertEquals(1, shown.counts[LiveKey.Favorites])
        assertEquals(1L, shown.rowOf(9)?.channel?.id)
        assertNull(shown.rowOf(8))
    }

    @Test
    fun `another channel with nearly the same name keeps its own row`() {
        val shown = list(listOf(channel(1, "Kanaal 1 HD"), channel(2, "Kanaal 2 HD"), channel(3, "Kanaal 1 Extra HD")))
        assertEquals(listOf("Kanaal 1", "Kanaal 2", "Kanaal 1 Extra"), shown.channelsOf(LiveKey.Folder(1)).map(WatchbackChannel::name))
        assertEquals(3, shown.counts[LiveKey.Folder(1)])
    }

    @Test
    fun `a hidden group is omitted and a locked group shows neither channels nor count`() {
        val archive = listOf(channel(1, "Kanaal Een"), channel(4, "Sport Plus", group = 4))
        val hidden = list(archive, rules = open.copy(hiddenCats = setOf(1L)))
        assertEquals(listOf(LiveKey.Folder(4)), hidden.rail.map { it.key })
        assertTrue(hidden.channelsOf(LiveKey.Folder(1)).isEmpty())

        val sealedRail = rail.map {
            when (it.key) {
                LiveKey.Folder(1), LiveKey.Folder(5) -> it.copy(locked = true, sealed = true)
                else -> it
            }
        }
        val sealed = list(archive, favorites = listOf(channel(1, "Kanaal Een")), rail = sealedRail)
        // Folder 1 stays in the rail as sealed (it has a catch-up channel); empty Folder 5 is omitted.
        assertEquals(listOf(LiveKey.Folder(1), LiveKey.Folder(4)), sealed.rail.map { it.key })
        assertTrue(sealed.isSealed(LiveKey.Folder(1)))
        assertTrue(sealed.channelsOf(LiveKey.Folder(1)).isEmpty())
        assertNull(sealed.counts[LiveKey.Folder(1)])
        // Sealed channels never leak into Favourites either.
        assertFalse(sealed.rail.any { it.key == LiveKey.Favorites })
        assertEquals(listOf("Sport Plus"), sealed.channelsOf(LiveKey.Folder(4)).map(WatchbackChannel::name))
    }

    @Test
    fun `custom categories keep their catch-up channels and respect locks`() {
        val customKey = LiveKey.Custom("custom:news")
        val customRail = rail + LiveRailItem(customKey, "Nieuws", section = GroupSection.Own)
        val archive = listOf(channel(1, "Kanaal Een"), channel(4, "Sport Plus", group = 4))
        val shown = list(archive, members = mapOf("custom:news" to setOf(1L, 4L)), rail = customRail)
        assertEquals(2, shown.counts[customKey])
        assertEquals(listOf("Kanaal Een", "Sport Plus"), shown.channelsOf(customKey).map(WatchbackChannel::name))

        val sealedRail = customRail.map { if (it.key == customKey) it.copy(locked = true, sealed = true) else it }
        val sealed = list(archive, members = mapOf("custom:news" to setOf(1L)), rail = sealedRail)
        assertTrue(sealed.isSealed(customKey))
        assertTrue(sealed.channelsOf(customKey).isEmpty())
        assertNull(sealed.counts[customKey])
    }

    @Test
    fun `opening group picks favourites first, then first own language, never another language`() {
        val fav = LiveRailItem(LiveKey.Favorites)
        val favGroup = LiveRailItem(LiveKey.Folder(10), "Top", section = GroupSection.Favourites)
        val nl = LiveRailItem(LiveKey.Folder(1), "Algemeen", section = GroupSection.Language("nl"))
        val en = LiveRailItem(LiveKey.Folder(2), "General", section = GroupSection.Language("en"))
        val own = LiveRailItem(LiveKey.Custom("custom:1"), "Eigen", section = GroupSection.Own)
        val general = LiveRailItem(LiveKey.Folder(4), "VIP", section = GroupSection.General)
        val de = LiveRailItem(LiveKey.Folder(3), "Allgemein", section = GroupSection.OtherLanguage("de"))

        assertEquals(LiveKey.Favorites, openingGroup(listOf(fav, favGroup, nl, de)))
        assertEquals(favGroup.key, openingGroup(listOf(favGroup, nl, de)))
        assertEquals(nl.key, openingGroup(listOf(nl, en, de)))
        assertEquals(en.key, openingGroup(listOf(nl.copy(locked = true, sealed = true), en, de)))
        assertEquals(own.key, openingGroup(listOf(own, de)))
        assertNull(openingGroup(listOf(de)))
        assertNull(openingGroup(listOf(nl.copy(locked = true, sealed = true), de)))
        assertNull(openingGroup(emptyList()))
        // Without chosen languages, the first unsealed general group opens.
        assertEquals(general.key, openingGroup(listOf(general)))
    }

    @Test
    fun `findChannel prefers the channel's own folder when it is also in favourites`() {
        val shown = list(
            archive = listOf(channel(1, "Kanaal Een"), channel(2, "Kanaal Twee")),
            favorites = listOf(channel(1, "Kanaal Een")),
        )
        assertEquals(LiveKey.Folder(1), shown.findChannel(1L, categoryId = 1L)?.first)
        assertEquals(LiveKey.Favorites, shown.findChannel(1L, categoryId = null)?.first)
    }
}
