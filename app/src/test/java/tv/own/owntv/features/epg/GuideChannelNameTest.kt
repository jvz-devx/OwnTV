package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideChannelNameTest {
    @Test
    fun `the name of the group is left out`() {
        assertEquals("Highlights", guideChannelName("Cinema Highlights", "Cinema"))
        assertEquals("Highlights", guideChannelName("CINEMA Highlights", "Cinema"))
    }

    @Test
    fun `a name that only looks like the group stays whole`() {
        assertEquals("Cinemas", guideChannelName("Cinemas", "Cinema"))
        assertEquals("Cinema", guideChannelName("Cinema", "Cinema"))
        assertEquals("Cinema Highlights", guideChannelName("Cinema Highlights", null))
    }

    @Test
    fun `the provider's tags are left out`() {
        assertEquals("News One", guideChannelName("UK| News One", null))
    }
}
