package tv.own.owntv.features.epg

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey

/** Which channels are read for a group of the guide. That the reads themselves agree is tested on the database, in core. */
class GuideGroupReadTest {
    private fun channel(id: Long) = ChannelEntity(id = id, sourceId = 1, categoryId = id % 10, name = "C$id", streamUrl = "u")

    /** The channels that are in the guide, in the order of All. The last of them lie past a list that is cut at [limit]. */
    private val guide = (1L..3_000L).filter { it % 3 != 0L }.map(::channel)
    private val reads = mutableListOf<String>()

    private fun read(filter: LiveKey?, members: Set<Long>? = null, limit: Int = 20_000, first: List<Long> = members.orEmpty().toList()): List<Long> = runBlocking {
        guideChannelsOf(
            filter, members, limit,
            all = { reads += "all"; guide.take(limit) },
            inFolder = { id -> reads += "folder"; guide.filter { it.categoryId == id }.take(limit) },
            byIds = { ids -> check(ids.size <= 900); reads += "ids"; guide.filter { it.id in ids } },
            firstOfGroup = { first.take(limit) },
        ).map { it.id }
    }

    @Test
    fun `a folder and a short list are read without all channels`() {
        assertEquals(guide.filter { it.categoryId == 7L }.map { it.id }, read(LiveKey.Folder(7)))
        assertEquals(listOf(4L, 8L), read(LiveKey.Favorites, setOf(8, 4, 9)))
        assertEquals(emptyList<Long>(), read(LiveKey.History, emptySet()))
        assertEquals(listOf("folder", "ids", "ids"), reads)
    }

    @Test
    fun `every member of a long group is read, whether All is cut off or not`() {
        val members = (1_000L..3_000L).toSet()
        val inGuide = members.filter { it % 3 != 0L }
        for (limit in listOf(20_000, guide.size)) {
            assertEquals("$limit", inGuide, read(LiveKey.Custom("own"), members, limit).filter { it in members })
        }
    }

    @Test
    fun `a group past the cut gives its first channels in its own order`() {
        val ownOrder = (3_000L downTo 1L).toList()
        val expected = ownOrder.take(1_500).filter { it % 3 != 0L }
        assertEquals(expected, read(LiveKey.Catchup, limit = 1_500, first = ownOrder))
        assertEquals(listOf(27L, 17L, 7L).filter { it % 3 != 0L }, read(LiveKey.Folder(7), limit = 3, first = listOf(27, 17, 7)))
    }

    @Test
    fun `All is cut off as it always was`() {
        assertEquals(guide.take(100).map { it.id }, read(null, limit = 100))
        assertEquals(guide.take(100).map { it.id }, read(LiveKey.All, limit = 100))
        assertEquals(listOf("all", "all"), reads)
    }
}
