package tv.own.owntv.features.sports

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.sports.GuideSport
import tv.own.owntv.core.sports.GuideSportItem

class OnChannelsShownTest {
    private fun items(sport: GuideSport, count: Int) = List(count) { GuideSportItem(sport, "$sport ${it + 1}", it.toLong(), it + 1L, emptyList()) }

    @Test fun `darts is shown on a busy football day`() {
        val shown = onChannelsShown(linkedMapOf(GuideSport.FOOTBALL to items(GuideSport.FOOTBALL, 20), GuideSport.DARTS to items(GuideSport.DARTS, 2)))
        assertEquals(listOf("FOOTBALL 1", "DARTS 1", "FOOTBALL 2", "DARTS 2", "FOOTBALL 3"), shown.take(5).map { it.title })
        assertEquals(ON_CHANNELS_MAX, shown.size)
    }

    @Test fun `nothing on is an empty row`() = assertEquals(emptyList<GuideSportItem>(), onChannelsShown(emptyMap()))
}
