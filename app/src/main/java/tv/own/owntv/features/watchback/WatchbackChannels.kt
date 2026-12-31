package tv.own.owntv.features.watchback

import androidx.compose.runtime.Immutable
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.sealsItemIn
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.matchName
import tv.own.owntv.core.live.CatchupWindow
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.groups.preferredLanding
import tv.own.owntv.features.live.ListRules
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.asListed
import tv.own.owntv.features.sources.ChannelLabel
import tv.own.owntv.features.sources.PictureMarks
import tv.own.owntv.features.sources.SameChannel
import tv.own.owntv.ui.format.providerName

/**
 * One channel of the list. A playlist has the same channel in HD, FHD and 4K, and each keeps its own past or none. They are
 * one row here: [channel] is the one that is played, [versions] are the ids of all of them.
 */
@Immutable
internal data class WatchbackChannel(val channel: ChannelEntity, val name: String, val versions: Set<Long>) {
    /** How many days it goes back. */
    val days: Int get() = CatchupWindow.days(channel.catchupDays)
}

/**
 * The channels that can go back, arranged in the groups of Live TV. [rail] holds only the groups that have at least one
 * channel that can go back (including locked ones, whose channels stay empty until the PIN opens them). [groups] maps
 * each open group's key to its channels, [counts] gives the count behind each group, and [sealedCategoryIds] are the
 * folder ids behind a closed PIN.
 */
@Immutable
internal data class WatchbackList(
    val rail: List<LiveRailItem>,
    val groups: Map<LiveKey, List<WatchbackChannel>>,
    val counts: Map<LiveKey, Int> = groups.mapValues { it.value.size },
    val sealedCategoryIds: Set<Long> = emptySet(),
) {
    val isEmpty: Boolean get() = rail.isEmpty()

    fun channelsOf(key: LiveKey?): List<WatchbackChannel> = key?.let(groups::get).orEmpty()

    fun itemOf(key: LiveKey?): LiveRailItem? = key?.let { k -> rail.firstOrNull { it.key == k } }

    fun isSealed(key: LiveKey?): Boolean = itemOf(key)?.sealed == true

    /** The group and row a channel is in, whichever version of it is asked for. Its own folder first. */
    fun findChannel(channelId: Long, categoryId: Long? = null): Pair<LiveKey, WatchbackChannel>? {
        if (categoryId != null) {
            val own = LiveKey.Folder(categoryId)
            groups[own]?.firstOrNull { channelId in it.versions }?.let { return own to it }
        }
        for (item in rail) {
            val found = groups[item.key]?.firstOrNull { channelId in it.versions }
            if (found != null) return item.key to found
        }
        return null
    }

    /** The row a channel is in, whichever version of it is asked for. */
    fun rowOf(channelId: Long): WatchbackChannel? = findChannel(channelId)?.second

    companion object {
        val Empty = WatchbackList(emptyList(), emptyMap(), emptyMap(), emptySet())
    }
}

/**
 * The group Watch back opens on the first time: Favourites when they have channels that can go back, else the first
 * unsealed favourite group or the first unsealed group in a language the user watches. Never a group in another
 * language. When no languages are chosen, opens on the first unsealed group.
 */
internal fun openingGroup(rail: List<LiveRailItem>): LiveKey? {
    preferredLanding(rail, hasFavourites = true)?.let { return it }
    val open = rail.filterNot { it.sealed }
    val languagesChosen = rail.any { it.section is GroupSection.Language || it.section is GroupSection.OtherLanguage }
    if (languagesChosen) return open.firstOrNull { it.section == GroupSection.Own }?.key
    return open.firstOrNull { it.section == GroupSection.Own || it.section == GroupSection.General }?.key
        ?: open.firstOrNull { it.key == LiveKey.All }?.key
}

/**
 * Builds the groups and channels for Watch back. [archive] has every channel that can go back in playlist order,
 * [favorites] every favourite in the user's order, also those that cannot: a heart on the 4K version puts the channel
 * among the favourites. [rail] is the group list of Live TV, [members] the channels of the user's own categories,
 * [groupNames] the provider's names.
 *
 * Only groups with at least one channel that can go back are kept. Sealed groups keep their place in [WatchbackList.rail]
 * when they have channels that can go back, but expose neither channels nor counts until the PIN opens them.
 * [alphabetical] sorts each group as Live TV does.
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
    val sealedFolderIds = rules.cust.sealedCategoryIds +
        rail.mapNotNull { item -> (item.key as? LiveKey.Folder)?.id?.takeIf { item.sealed } }
    val byFolder = archive.groupBy { it.categoryId }
    val labels = HashMap<Long, ChannelLabel>()
    fun labelOf(channel: ChannelEntity): ChannelLabel = labels.getOrPut(channel.id) {
        ChannelLabel(channel.matchName, channel.categoryId?.let(groupNames::get), channel.sourceId, channel.categoryId, channel.epgChannelId)
    }
    fun deduplicate(channels: List<ChannelEntity>, mergeFrom: List<ChannelEntity> = emptyList()): List<WatchbackChannel> {
        val rows = GroupRows(::labelOf)
        channels.forEach(rows::add)
        mergeFrom.forEach(rows::mergeExisting)
        return rows.build()
    }

    val outRail = ArrayList<LiveRailItem>(rail.size)
    val outGroups = LinkedHashMap<LiveKey, List<WatchbackChannel>>()

    for (item in rail) {
        when (val key = item.key) {
            LiveKey.Favorites -> {
                val listed = favorites.asListed(LiveKey.Favorites, rules.cust, rules.hiddenCats)
                    .filterNot { it.categoryId in sealedFolderIds }
                if (listed.isEmpty()) continue
                val visibleArchive = archive.asListed(LiveKey.Favorites, rules.cust, rules.hiddenCats)
                    .filterNot { it.categoryId in sealedFolderIds }
                val channels = deduplicate(listed, mergeFrom = visibleArchive)
                if (channels.isNotEmpty()) {
                    outRail += item
                    outGroups[key] = channels
                }
            }
            is LiveKey.Folder -> {
                val raw = byFolder[key.id].orEmpty()
                if (raw.isEmpty()) continue
                val folderKey = folderKeys[key.id]
                if (item.sealed) {
                    val hiddenByUser = key.id in (rules.hiddenCats - sealedFolderIds)
                    val hasAny = !hiddenByUser && raw.any { ch ->
                        val stable = CustomizeKeys.channel(ch)
                        stable !in rules.cust.hiddenItems && (folderKey == null || rules.cust.movedFromOrigin[stable] != folderKey)
                    }
                    if (hasAny) outRail += item
                } else {
                    val listed = raw.asListed(key, rules.cust, rules.hiddenCats, folderKey)
                    val ordered = if (alphabetical) listed.sortedBy { it.nameKey } else listed
                    val channels = deduplicate(ordered)
                    if (channels.isNotEmpty()) {
                        outRail += item
                        outGroups[key] = channels
                    }
                }
            }
            is LiveKey.Custom -> {
                val ids = members[key.id].orEmpty()
                if (ids.isEmpty()) continue
                if (item.sealed) {
                    val hasAny = archive.any { ch ->
                        ch.id in ids && CustomizeKeys.channel(ch) !in rules.cust.hiddenItems &&
                            !rules.cust.sealsItemIn(ch.categoryId) && ch.categoryId !in sealedFolderIds
                    }
                    if (hasAny) outRail += item
                } else {
                    val listed = archive.filter { it.id in ids && it.categoryId !in sealedFolderIds }
                        .asListed(key, rules.cust, rules.hiddenCats, null)
                    val ordered = if (alphabetical) listed.sortedBy { it.nameKey } else listed
                    val channels = deduplicate(ordered)
                    if (channels.isNotEmpty()) {
                        outRail += item
                        outGroups[key] = channels
                    }
                }
            }
            LiveKey.History, LiveKey.Catchup, LiveKey.All -> Unit
        }
    }

    val loose = byFolder[null].orEmpty().asListed(LiveKey.All, rules.cust, rules.hiddenCats, null)
    if (loose.isNotEmpty()) {
        val ordered = if (alphabetical) loose.sortedBy { it.nameKey } else loose
        val channels = deduplicate(ordered)
        if (channels.isNotEmpty()) {
            outRail += rail.firstOrNull { it.key == LiveKey.All } ?: LiveRailItem(LiveKey.All)
            outGroups[LiveKey.All] = channels
        }
    }

    return WatchbackList(outRail, outGroups, outGroups.mapValues { it.value.size }, sealedFolderIds)
}

/** Puts each channel in a group with the versions of it that are there already. */
private class GroupRows(private val labelOf: (ChannelEntity) -> ChannelLabel) {
    private class Row(val label: ChannelLabel) {
        val versions = ArrayList<ChannelEntity>()
    }

    private val byKey = HashMap<String, MutableList<Row>>()
    private val placed = HashSet<Long>()
    private val rows = ArrayList<Row>()

    fun add(channel: ChannelEntity) {
        if (!placed.add(channel.id)) return
        val label = labelOf(channel)
        val alike = byKey.getOrPut(label.key) { ArrayList(1) }
        val row = alike.firstOrNull { SameChannel.certain(it.label, label) } ?: Row(label).also { alike += it; rows += it }
        row.versions += channel
    }

    /** Adds [channel] only when it matches a channel already in [rows], so a heart on a non-catchup version still counts. */
    fun mergeExisting(channel: ChannelEntity) {
        if (channel.id in placed) return
        val label = labelOf(channel)
        val alike = byKey[label.key] ?: return
        val row = alike.firstOrNull { SameChannel.certain(it.label, label) } ?: return
        placed += channel.id
        row.versions += channel
    }

    fun build(): List<WatchbackChannel> {
        // The one with a guide first, then the one that goes back furthest.
        val best = compareByDescending<ChannelEntity> { !it.epgChannelId.isNullOrBlank() }.thenByDescending { CatchupWindow.days(it.catchupDays) }
        val shown = rows.mapNotNull { row ->
            val played = row.versions.filter { it.catchup }.sortedWith(best).firstOrNull() ?: return@mapNotNull null
            val full = providerName(played.name).name
            // A name the user gave stays as it is.
            val plain = if (played.name == played.matchName) PictureMarks.strip(full).ifEmpty { full } else full
            WatchbackChannel(played, plain, row.versions.mapTo(HashSet()) { it.id }) to full
        }
        val twice = shown.groupingBy { it.first.name }.eachCount()
        return shown.map { (channel, full) -> if (twice.getValue(channel.name) > 1) channel.copy(name = full) else channel }
    }
}
