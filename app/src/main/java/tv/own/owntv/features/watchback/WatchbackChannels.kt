package tv.own.owntv.features.watchback

import androidx.compose.runtime.Immutable
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.matchName
import tv.own.owntv.core.live.CatchupWindow
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.live.ListRules
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.asListed
import tv.own.owntv.features.sources.ChannelLabel
import tv.own.owntv.features.sources.PictureMarks
import tv.own.owntv.features.sources.SameChannel
import tv.own.owntv.ui.format.providerName

/** What stands above a few channels of the list. */
internal sealed interface WatchbackHeading {
    data object Favorites : WatchbackHeading

    /** A part of the group list: a language, the user's own categories, the groups that name no language. */
    data class Section(val section: GroupSection) : WatchbackHeading

    /** One group by its own name, for a list that is not split into languages. */
    data class Group(val key: LiveKey, val title: String) : WatchbackHeading
}

/**
 * One channel of the list. A playlist has the same channel in HD, FHD and 4K, and each keeps its own past or none. They are
 * one row here: [channel] is the one that is played, [versions] are the ids of all of them.
 */
@Immutable
internal data class WatchbackChannel(val channel: ChannelEntity, val name: String, val versions: Set<Long>) {
    /** How many days it goes back. */
    val days: Int get() = CatchupWindow.days(channel.catchupDays)
}

@Immutable
internal data class WatchbackGroup(val heading: WatchbackHeading, val channels: List<WatchbackChannel>)

/** The channels that can go back: [groups] in the order of the group column, [others] in languages the user did not pick. */
@Immutable
internal data class WatchbackList(val groups: List<WatchbackGroup>, val others: List<WatchbackGroup>) {
    /** The row a channel is in, whichever version of it is asked for. */
    fun rowOf(channelId: Long): WatchbackChannel? =
        (groups + others).firstNotNullOfOrNull { group -> group.channels.firstOrNull { channelId in it.versions } }

    fun isOther(channel: WatchbackChannel): Boolean = others.any { group -> group.channels.any { it.channel.id == channel.channel.id } }

    val isEmpty: Boolean get() = groups.isEmpty() && others.isEmpty()
}

/**
 * Builds the list. [archive] has every channel that can go back in playlist order, [favorites] every favourite in the
 * user's order, also those that cannot: a heart on the 4K version puts the channel among the favourites. [rail] is the
 * group list of Live TV, [members] the channels of the user's own categories, [groupNames] the provider's names.
 *
 * A channel stands in one place, the first it belongs to. [alphabetical] as Live TV sorts a group.
 */
internal fun watchbackList(
    archive: List<ChannelEntity>,
    favorites: List<ChannelEntity>,
    members: Map<String, Set<Long>>,
    rail: List<LiveRailItem>,
    rules: ListRules,
    folderKeys: Map<Long, String>,
    groupNames: Map<Long, String>,
    alphabetical: Boolean = false,
): WatchbackList {
    val rows = Rows(groupNames, namesOf = { channels, key, folder -> channels.asListed(key, rules.cust, rules.hiddenCats, folder) })
    favorites.asListed(LiveKey.Favorites, rules.cust, rules.hiddenCats).forEach { rows.add(it, WatchbackHeading.Favorites) }
    val byFolder = archive.groupBy { it.categoryId }
    val split = rail.any { it.section is GroupSection.Language || it.section is GroupSection.OtherLanguage }
    for (item in rail) {
        if (item.sealed) continue
        val key = item.key
        val inGroup = when (key) {
            is LiveKey.Folder -> rows.namesOf(byFolder[key.id].orEmpty(), key, folderKeys[key.id])
            is LiveKey.Custom -> members[key.id].orEmpty().let { ids -> if (ids.isEmpty()) emptyList() else rows.namesOf(archive.filter { it.id in ids }, key, null) }
            else -> emptyList()
        }
        if (inGroup.isEmpty()) continue
        val section = item.section
        val heading = if (split && section != null) WatchbackHeading.Section(section) else WatchbackHeading.Group(key, item.title.orEmpty())
        (if (alphabetical) inGroup.sortedBy { it.nameKey } else inGroup).forEach { rows.add(it, heading) }
    }
    val loose = if (split) WatchbackHeading.Section(GroupSection.General) else WatchbackHeading.Group(LiveKey.All, "")
    rows.namesOf(byFolder[null].orEmpty(), LiveKey.All, null).forEach { rows.add(it, loose) }

    val groups = rows.groups()
    val (others, own) = groups.partition { (it.heading as? WatchbackHeading.Section)?.section is GroupSection.OtherLanguage }
    // With nothing else to show there is nothing to fold them under.
    return if (own.isEmpty()) WatchbackList(others, emptyList()) else WatchbackList(own, others)
}

/** Puts each channel with the versions of it that are there already. */
private class Rows(
    private val groupNames: Map<Long, String>,
    val namesOf: (List<ChannelEntity>, LiveKey, String?) -> List<ChannelEntity>,
) {
    private class Row(val label: ChannelLabel, val heading: WatchbackHeading) {
        val versions = ArrayList<ChannelEntity>()
    }

    private val byKey = HashMap<String, MutableList<Row>>()
    private val placed = HashSet<Long>()
    private val rows = ArrayList<Row>()

    fun add(channel: ChannelEntity, heading: WatchbackHeading) {
        if (!placed.add(channel.id)) return
        val label = ChannelLabel(channel.matchName, channel.categoryId?.let(groupNames::get), channel.sourceId, channel.categoryId, channel.epgChannelId)
        val alike = byKey.getOrPut(label.key) { ArrayList(1) }
        val row = alike.firstOrNull { SameChannel.certain(it.label, label) } ?: Row(label, heading).also { alike += it; rows += it }
        row.versions += channel
    }

    fun groups(): List<WatchbackGroup> {
        // The one with a guide first, then the one that goes back furthest.
        val best = compareByDescending<ChannelEntity> { !it.epgChannelId.isNullOrBlank() }.thenByDescending { CatchupWindow.days(it.catchupDays) }
        val shown = rows.mapNotNull { row ->
            val played = row.versions.filter { it.catchup }.sortedWith(best).firstOrNull() ?: return@mapNotNull null
            val full = providerName(played.name).name
            // A name the user gave stays as it is.
            val plain = if (played.name == played.matchName) PictureMarks.strip(full).ifEmpty { full } else full
            Triple(row, WatchbackChannel(played, plain, row.versions.mapTo(HashSet()) { it.id }), full)
        }
        val twice = shown.groupingBy { it.second.name }.eachCount()
        return shown
            .groupBy({ it.first.heading }) { (_, channel, full) -> if (twice.getValue(channel.name) > 1) channel.copy(name = full) else channel }
            .map { (heading, channels) -> WatchbackGroup(heading, channels) }
    }
}
