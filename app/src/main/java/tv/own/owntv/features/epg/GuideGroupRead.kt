package tv.own.owntv.features.epg

import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey

/** SQLite on older Android takes at most 999 bound values in one statement. */
private const val IDS_PER_READ = 500

/**
 * The channels the list of [filter] is made from: all of the group that are in the guide and fit the search, and for
 * most groups others too, which the caller leaves out. A provider folder, and a short list of [memberIds], are read
 * by themselves, without the up to [limit] channels of [all]. These reads differ in nothing else, so a group is
 * always the part of All that belongs to it.
 *
 * A read of [limit] channels is cut off, and the group can lie past the cut. Then it is read by the ids of
 * [firstOfGroup], its first [limit] channels in its own order.
 */
internal suspend fun guideChannelsOf(
    filter: LiveKey?,
    memberIds: Set<Long>?,
    limit: Int,
    all: suspend () -> List<ChannelEntity>,
    inFolder: suspend (Long) -> List<ChannelEntity>,
    byIds: suspend (List<Long>) -> List<ChannelEntity>,
    firstOfGroup: suspend () -> List<Long>,
): List<ChannelEntity> {
    val read = when {
        filter is LiveKey.Folder -> inFolder(filter.id)
        memberIds != null && memberIds.size <= IDS_PER_READ -> byIds(memberIds.toList())
        else -> all()
    }
    if (read.size < limit || filter == null || filter == LiveKey.All) return read
    val ids = firstOfGroup()
    val found = ids.chunked(IDS_PER_READ).flatMap { byIds(it) }.associateBy { it.id }
    return ids.mapNotNull(found::get)
}
