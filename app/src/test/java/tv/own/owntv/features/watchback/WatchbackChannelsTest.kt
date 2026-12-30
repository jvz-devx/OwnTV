package tv.own.owntv.features.watchback

import org.junit.Assert.assertEquals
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

    private val names = mapOf(1L to "NL | Algemeen", 2L to "UK | General", 3L to "DE | Allgemein", 4L to "VIP")
    private val rail = listOf(
        LiveRailItem(LiveKey.Favorites), LiveRailItem(LiveKey.All),
        LiveRailItem(LiveKey.Folder(1), "Algemeen", section = GroupSection.Language("nl")),
        LiveRailItem(LiveKey.Folder(4), "VIP", section = GroupSection.General),
        LiveRailItem(LiveKey.Folder(3), "Allgemein", section = GroupSection.OtherLanguage("de")),
    )
    private val open = ListRules(SectionCustomizations(), emptySet())

    private fun channel(id: Long, name: String, group: Long? = 1, days: Int = 7, guide: String? = "g", catchup: Boolean = true) = ChannelEntity(
        id = id, sourceId = 1, categoryId = group, name = name, streamUrl = "http://x/$id.ts", remoteId = "$id",
        catchup = catchup, catchupDays = days, epgChannelId = guide,
    )

    private fun list(archive: List<ChannelEntity>, favorites: List<ChannelEntity> = emptyList(), rail: List<LiveRailItem> = this.rail, rules: ListRules = open) =
        watchbackList(archive, favorites, emptyMap(), rail, rules, emptyMap(), names)

    private fun List<WatchbackGroup>.shown() = associate { it.heading to it.channels.map(WatchbackChannel::name) }

    @Test
    fun `favorites first, then the languages, and the other ones apart`() {
        val shown = list(
            archive = listOf(channel(1, "Kanaal Een"), channel(2, "Kanaal Twee"), channel(3, "Rhein TV", group = 3), channel(4, "Sport Plus", group = 4), channel(5, "Zonder groep", group = null)),
            favorites = listOf(channel(2, "Kanaal Twee")),
        )
        assertEquals(
            mapOf(
                WatchbackHeading.Favorites to listOf("Kanaal Twee"),
                WatchbackHeading.Section(GroupSection.Language("nl")) to listOf("Kanaal Een"),
                WatchbackHeading.Section(GroupSection.General) to listOf("Sport Plus", "Zonder groep"),
            ),
            shown.groups.shown(),
        )
        assertEquals(mapOf(WatchbackHeading.Section(GroupSection.OtherLanguage("de")) to listOf("Rhein TV")), shown.others.shown())
    }

    @Test
    fun `one row for a channel, played from the version with a guide that goes back furthest`() {
        val shown = list(listOf(channel(1, "Kanaal Een HD", days = 2), channel(2, "Kanaal Een FHD", days = 7), channel(3, "Kanaal Een 4K", days = 14, guide = null)))
        val row = shown.groups.single().channels.single()
        assertEquals("Kanaal Een", row.name)
        assertEquals(2L, row.channel.id)
        assertEquals(setOf(1L, 2L, 3L), row.versions)
        assertEquals(row, shown.rowOf(3))
    }

    @Test
    fun `a heart on a version that can not go back counts for the channel`() {
        val shown = list(listOf(channel(1, "Kanaal Een HD")), favorites = listOf(channel(9, "Kanaal Een 4K", catchup = false), channel(8, "Polder TV", catchup = false)))
        assertEquals(mapOf(WatchbackHeading.Favorites to listOf("Kanaal Een")), shown.groups.shown())
        assertEquals(1L, shown.rowOf(9)?.channel?.id)
        assertNull(shown.rowOf(8))
    }

    @Test
    fun `another channel with nearly the same name keeps its own row`() {
        assertEquals(listOf("Kanaal 1", "Kanaal 2", "Kanaal 1 Extra"), list(listOf(channel(1, "Kanaal 1 HD"), channel(2, "Kanaal 2 HD"), channel(3, "Kanaal 1 Extra HD"))).groups.single().channels.map { it.name })
    }

    @Test
    fun `only other languages are not folded away, and no languages means the groups themselves`() {
        val german = listOf(channel(3, "Rhein TV", group = 3))
        assertTrue(list(german).others.isEmpty())
        assertEquals(1, list(german).groups.size)
        val plain = listOf(LiveRailItem(LiveKey.Folder(1), "Algemeen", section = GroupSection.General), LiveRailItem(LiveKey.Folder(3), "Allgemein", section = GroupSection.General))
        assertEquals(
            listOf(WatchbackHeading.Group(LiveKey.Folder(1), "Algemeen"), WatchbackHeading.Group(LiveKey.Folder(3), "Allgemein")),
            list(german + channel(1, "Kanaal Een"), rail = plain).groups.map { it.heading },
        )
    }

    @Test
    fun `a hidden or sealed group shows none of its channels`() {
        val archive = listOf(channel(1, "Kanaal Een"), channel(4, "Sport Plus", group = 4))
        assertEquals(listOf("Sport Plus"), list(archive, rules = open.copy(hiddenCats = setOf(1L))).groups.flatMap { it.channels }.map { it.name })
        val sealed = rail.map { if (it.key == LiveKey.Folder(1)) it.copy(locked = true, sealed = true) else it }
        assertEquals(listOf("Sport Plus"), list(archive, rail = sealed).groups.flatMap { it.channels }.map { it.name })
    }
}
