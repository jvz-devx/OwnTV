package tv.own.owntv.features.multiview

import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.live.hasFixedOrder
import tv.own.owntv.features.live.LiveRailItem

/*
 * What the Multiview picker shows and where it opens. No Compose here, so it can be tested.
 */

/**
 * The groups to pick from: Live TV's own list without the ones still behind the PIN, Favorites on top.
 * [query] narrows it by the names in [labels].
 */
internal fun pickerGroups(items: List<LiveRailItem>, labels: Map<LiveKey, String>, query: String): List<LiveRailItem> {
    val open = items.filterNot { it.sealed }
    val wanted = query.trim()
    val (favorites, others) = open.partition { it.key == LiveKey.Favorites }
    return (favorites + others).filter { wanted.isEmpty() || labels[it.key].orEmpty().contains(wanted, ignoreCase = true) }
}

/**
 * The name of every group. A provider writes its tags into a group's name, and taking them out of thousands of names
 * is work for once per list. [own] has the names the app gives, for the groups without one.
 */
internal fun pickerLabels(items: List<LiveRailItem>, own: Map<LiveKey, String>): Map<LiveKey, String> = items.associate { item ->
    item.key to (own[item.key] ?: item.title.orEmpty().let {
        if (item.key is LiveKey.Folder || item.key is LiveKey.Custom) ProviderTags.parse(it).name else it
    })
}

/**
 * The group the picker opens on: Favorites when there are any, else the group of the channel the tile has
 * now, else the first provider group. Favorites and History can be empty, so they are the last resort.
 */
internal fun openingGroup(groups: List<LiveRailItem>, hasFavorites: Boolean, channelGroup: Long?): LiveKey? {
    val keys = groups.map { it.key }
    return LiveKey.Favorites.takeIf { hasFavorites && it in keys }
        ?: channelGroup?.let { LiveKey.Folder(it) }?.takeIf { it in keys }
        ?: keys.firstOrNull { !it.hasFixedOrder }
        ?: keys.firstOrNull()
}

/**
 * The channels of [key] with the favorites first, each part in the order it came in. Favorites and History
 * have an order of their own and keep it. Work it out once per list: a heart toggled later must not move
 * its row away from under the focus.
 */
internal fun favoritesFirst(channels: List<ChannelEntity>, favorites: Set<Long>, key: LiveKey?): List<ChannelEntity> {
    if (key == null || key.hasFixedOrder) return channels
    val (liked, others) = channels.partition { it.id in favorites }
    return if (liked.isEmpty()) channels else liked + others
}
