package tv.own.owntv.features.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.matchName
import tv.own.owntv.core.live.ChannelVersion
import tv.own.owntv.core.live.ChannelVersions
import tv.own.owntv.core.sports.ChannelFacets
import tv.own.owntv.ui.format.providerName

/**
 * The other versions of a channel for the automatic switch. They come from the list behind the Sources button, so
 * hidden, locked and Kids content is out already, and [SameChannel] then keeps the ones that are certain.
 */
class LiveSources(
    private val versions: ChannelVersions,
    private val categoryDao: CategoryDao,
    private val sourceDao: SourceDao,
    val gate: SourceGate,
) {
    /** There is something for the user to choose from. */
    suspend fun hasOthers(channel: ChannelEntity): Boolean = versions.of(channel).any { it.channel.id != channel.id }

    /** Core's quality rank of [channel]; 0 when its name has no mark. */
    fun rankOf(channel: ChannelEntity): Int = ChannelFacets.of(channel.matchName).qualityRank

    /** The next version of [chosen] to try after [failed]; those in [tried] had their turn. Best first. */
    internal suspend fun next(
        chosen: ChannelEntity,
        failed: ChannelEntity,
        tried: Set<Long>,
        reason: SwitchReason,
        reach: SourceReach,
    ): List<ChannelVersion> = withContext(Dispatchers.IO) {
        val all = versions.of(chosen)
        val wanted = all.firstOrNull { it.channel.id == chosen.id }?.qualityRank ?: 0
        val key = ChannelLabel(chosen.matchName, null, chosen.sourceId, null).key
        val groups = HashMap<Long, String?>()
        suspend fun labelOf(channel: ChannelEntity) = ChannelLabel(
            name = channel.matchName,
            group = channel.categoryId?.let { id -> groups.getOrPut(id) { categoryDao.getById(id)?.name } },
            sourceId = channel.sourceId,
            categoryId = channel.categoryId,
            guideId = channel.epgChannelId,
        )
        val mine = labelOf(chosen)
        val playlists = HashMap<Long, Boolean>()
        val certain = all.filter { version ->
            val channel = version.channel
            channel.id !in tried && (reach == SourceReach.ANYWHERE || channel.sourceId != failed.sourceId) &&
                // The name first: only a few versions then need their group read.
                ChannelLabel(channel.matchName, null, channel.sourceId, null).key == key &&
                SameChannel.certain(mine, labelOf(channel)) &&
                playlists.getOrPut(channel.sourceId) { gate.mayOpen(sourceDao.getById(channel.sourceId), failed.sourceId) }
        }
        SourceChoice.ordered(certain, wanted, reason) { it.qualityRank }
    }

    /** Where [now] comes from, in a word the user knows: its playlist, or its group when the playlist is the same. */
    fun placeOf(now: ChannelVersion, before: ChannelEntity): String? = when {
        now.channel.sourceId != before.sourceId -> now.playlistName
        now.channel.categoryId != before.categoryId -> now.categoryName?.let { providerName(it).name }
        else -> null
    }
}
