package tv.own.owntv.features.live

import tv.own.owntv.core.content.AdultCategoryClassifier
import tv.own.owntv.core.customize.ItemCategory
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.ProfileEntity

/**
 * Whether [profile] may play [channel]: its playlist first, then the kids rule, then the locks. The folder that counts
 * is the one the channel is in now, because a sync can have moved it since the list it was picked from was read.
 *
 * Of a channel that is gone nobody knows the folder. A child does not get it, nor does anyone with a lock that is still
 * closed; for the others it plays on, as a sync must not end what they watch.
 *
 * [hasPlaylist] asks whether the profile has a playlist, [stored] and [categoryName] read the database, [seals] asks for
 * a closed lock.
 */
internal suspend fun mayPlay(
    profile: ProfileEntity,
    channel: ChannelEntity,
    hasPlaylist: suspend (sourceId: Long) -> Boolean,
    stored: suspend (channelId: Long) -> ChannelEntity?,
    categoryName: suspend (categoryId: Long) -> String?,
    seals: suspend (ItemCategory) -> Boolean,
): Boolean {
    if (!hasPlaylist(channel.sourceId)) return false
    val now = stored(channel.id)?.takeIf { it.sourceId == channel.sourceId }
    if (profile.isKids && (now == null || AdultCategoryClassifier.isAdult(now.categoryId?.let { categoryName(it) }))) return false
    return !seals(if (now == null) ItemCategory.Unresolved else ItemCategory.Found(now.categoryId))
}
