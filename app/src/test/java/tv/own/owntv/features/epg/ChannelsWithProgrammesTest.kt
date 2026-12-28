package tv.own.owntv.features.epg

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity

class ChannelsWithProgrammesTest {
    private fun channel(id: Long, guide: String?) =
        ChannelEntity(id = id, sourceId = 1, name = "C$id", streamUrl = "http://x/$id.ts", epgChannelId = guide)

    @Test
    fun `only channels with programmes stay, in their order`() = runBlocking {
        val list = listOf(channel(1, "b"), channel(2, null), channel(3, " A "), channel(4, "c"), channel(5, ""))
        val shown = channelsWithProgrammes(list) { ids -> ids.filter { it == "a" || it == "b" } }
        assertEquals(listOf(1L, 3L), shown.map { it.id })
    }

    @Test
    fun `a long list is asked for in parts the database can take`() = runBlocking {
        val sizes = mutableListOf<Int>()
        val shown = channelsWithProgrammes((1L..1_200L).map { channel(it, "g$it") }) { ids -> sizes += ids.size; ids }
        assertEquals(1_200, shown.size)
        assertTrue(sizes.all { it <= 999 })
        assertEquals(1_200, sizes.sum())
    }
}
