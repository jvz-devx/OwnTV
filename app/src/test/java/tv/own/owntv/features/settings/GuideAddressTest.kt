package tv.own.owntv.features.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.epg.EpgSource
import tv.own.owntv.core.model.SourceType

class GuideAddressTest {

    private val own = { s: SourceEntity -> s.epgUrl ?: "${s.url}/xmltv.php?username=${s.username}&password=${s.password}" }

    private fun xtream(name: String = "TV", url: String = "https://tv.example.org", user: String? = "u", epgUrl: String? = null) =
        SourceEntity(id = 1, name = name, type = SourceType.XTREAM, url = url, username = user, password = "p", epgUrl = epgUrl)

    private fun guide(url: String, name: String = "TV", at: Long? = null, error: String? = "HTTP 401") =
        EpgSource(id = -1, name = name, url = url, lastSyncAt = at, lastError = error)

    @Test
    fun `only a server is an address without a path or a login`() {
        listOf("https://tv.example.org", "https://tv.example.org/", "http://tv.example.org:8080", " tv.example.org ").forEach { assertTrue(it, isServerOnly(it)) }
        listOf(
            "https://tv.example.org/epg.xml", "https://tv.example.org/xmltv.php?username=u&password=p", "https://tv.example.org?key=1",
            "https://u:p@tv.example.org", "", "a guide", "stalker-guide://4",
        ).forEach { assertFalse(it, isServerOnly(it)) }
    }

    @Test
    fun `a playlist with its server in the guide field gives the full address`() {
        val source = xtream(epgUrl = "https://tv.example.org")
        assertEquals(listOf("https://tv.example.org/xmltv.php?username=u&password=p"), fullGuideAddresses(source, listOf("https://tv.example.org"), own))
        // A real guide address, and a server that is not the playlist's, stay as they were typed.
        listOf("https://tv.example.org/epg.xml", "https://guide.example.com").forEach {
            assertEquals(listOf(it), fullGuideAddresses(source, listOf(it), own))
        }
    }

    @Test
    fun `an M3U link carries the same login`() {
        val source = SourceEntity(id = 2, name = "TV", type = SourceType.M3U, url = "http://tv.example.org:80/get.php?username=a%20b&password=c&type=m3u_plus&output=ts")
        assertEquals("http://tv.example.org:80/xmltv.php?username=a%20b&password=c", loginGuideAddress(source, own))
        assertNull(loginGuideAddress(source.copy(url = "http://tv.example.org/list.m3u"), own))
        assertNull(loginGuideAddress(source.copy(url = "http://tv.example.org/get.php?username=&password=c"), own))
    }

    @Test
    fun `a guide that failed on the server's address gets the full one`() {
        assertEquals("https://tv.example.org/xmltv.php?username=u&password=p", repairedGuideAddress(guide("https://tv.example.org/"), listOf(xtream()), own))
        // Two accounts on one server: the one with the guide's name.
        val two = listOf(xtream("Other", user = "other"), xtream("TV"))
        assertEquals("https://tv.example.org/xmltv.php?username=u&password=p", repairedGuideAddress(guide("https://tv.example.org"), two, own))
    }

    @Test
    fun `another server only counts when the playlist names it`() {
        val address = "https://second.example.org"
        assertNull(repairedGuideAddress(guide(address), listOf(xtream()), own))
        assertEquals("https://tv.example.org/xmltv.php?username=u&password=p", repairedGuideAddress(guide(address), listOf(xtream(epgUrl = address)), own))
        assertNull(repairedGuideAddress(guide(address, at = 5), listOf(xtream(epgUrl = address)), own))
    }

    @Test
    fun `a guide that works or is complete is left alone`() {
        assertNull(repairedGuideAddress(guide("https://tv.example.org", at = 5, error = null), listOf(xtream()), own))
        assertNull(repairedGuideAddress(guide("https://tv.example.org/epg.xml"), listOf(xtream()), own))
        assertNull(repairedGuideAddress(guide("https://tv.example.org"), listOf(xtream(user = null)), own))
    }
}
