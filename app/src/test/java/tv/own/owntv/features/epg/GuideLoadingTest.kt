package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity

class GuideLoadingTest {
    private fun channel(id: Long, name: String = "C$id", category: Long = 10) =
        ChannelEntity(id = id, sourceId = 1, categoryId = category, name = name, streamUrl = "http://x/$id.ts", remoteId = "$id")

    private val list = (1L..30L).map(::channel)

    private fun ids(channels: List<ChannelEntity>) = channels.map { it.id }

    @Test
    fun `the rows below are read ahead`() {
        assertEquals((6L..15L).toList(), ids(channelsAfter(list, 5, 4, 10)))
        assertEquals(listOf(29L, 30L), ids(channelsAfter(list, 28, 27, 10)))
        assertEquals(emptyList<Long>(), ids(channelsAfter(list, 30, 29, 10)))
    }

    @Test
    fun `a row of the list before finds its channel in the new one`() {
        assertEquals(listOf(6L, 7L), ids(channelsAfter(list.drop(2), 5, 4, 2)))
        assertEquals(listOf(6L, 7L), ids(channelsAfter(list, 5, 99, 2)))
        assertEquals(emptyList<Long>(), ids(channelsAfter(list.take(3), 5, 4, 2)))
        assertEquals(emptyList<Long>(), ids(channelsAfter(emptyList(), 5, 4, 2)))
    }
}
