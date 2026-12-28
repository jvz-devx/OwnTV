package tv.own.owntv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaMetaPresentationTest {

    @Test
    fun `a channel is shown without the prefix of the provider`() =
        assertEquals("Kanaal 1 HD", MediaMeta(title = "NL: Kanaal 1 HD").shownTitle(isChannel = true))

    @Test
    fun `a channel and its archive are known by their key`() {
        assertEquals("Kanaal 1", MediaMeta(title = "NL| Kanaal 1", contentKey = "3:LIVE:12").shownTitle())
        assertEquals("Kanaal 1", MediaMeta(title = "NL| Kanaal 1", contentKey = "3:CATCHUP:12").shownTitle())
    }

    @Test
    fun `a film keeps its own title`() {
        assertEquals("IT: Chapter Two", MediaMeta(title = "IT: Chapter Two", contentKey = "3:MOVIE:12").shownTitle())
        assertEquals("IT: Chapter Two", MediaMeta(title = "IT: Chapter Two").shownTitle())
        assertEquals("IT: Chapter Two", MediaMeta(title = "IT: Chapter Two", contentKey = "https://example.test/a.mkv").shownTitle())
    }

    @Test
    fun `nothing playing has no title`() = assertNull(MediaMeta().shownTitle(isChannel = true))
}
