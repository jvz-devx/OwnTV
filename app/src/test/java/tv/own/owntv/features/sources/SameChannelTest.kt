package tv.own.owntv.features.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SameChannelTest {

    private fun channel(name: String, group: String? = null, source: Long = 1, category: Long = 10, guide: String? = null) =
        ChannelLabel(name, group, source, category, guide)

    private fun same(a: ChannelLabel, b: ChannelLabel) {
        assertTrue("$a and $b", SameChannel.certain(a, b))
        assertTrue("$b and $a", SameChannel.certain(b, a))
    }

    private fun different(a: ChannelLabel, b: ChannelLabel) {
        assertFalse("$a and $b", SameChannel.certain(a, b))
        assertFalse("$b and $a", SameChannel.certain(b, a))
    }

    /** Two names in other groups and playlists, so that only the names can make them the same. */
    private fun same(a: String, b: String) = same(channel(a), channel(b, source = 2, category = 20))
    private fun different(a: String, b: String) = different(channel(a), channel(b, source = 2, category = 20))

    @Test
    fun `the same channel in another quality or way of writing`() {
        same("NL| NPO 1 HD", "NL | NPO 1 FHD")
        same("NL| NPO 1 HD", "NL: NPO1 4K")
        same("NL| NPO 1 ᴴᴰ", "NL| NPO 1 ᴿᴬᵂ ⱽᴵᴾ")
        same("NL| NPO 1", "[NL] NPO 1 1080p50 HEVC")
        same("NL| NPO 1", "NPO 1 (NL)")
        same("NL| NPO 1 HD", "NPO 1 NL FHD")
        same("NL| NPO 1", "\uD83C\uDDF3\uD83C\uDDF1 NPO 1 H.265")
        same("NL| NPO 1", "UHD | NL | NPO 1 HD RAW")
        same("FR| Télé 5", "FR| TELE 5 SD")
        same("UK| Discovery HD", "UK: Discovery UHD")
        same("DE| Canal+ Film", "DE| CANAL + FILM FHD")
        same("AR| MBC 1 HD", "AR| MBC1 SD")
        same("BE| VTM", "BE| VTM HD")
    }

    @Test
    fun `another language or country is never the same channel`() {
        different("NL| NPO 1", "AR| NPO 1")
        different("UK| Discovery", "US| Discovery")
        different("UK| Discovery", "NL| Discovery")
        different("BE| VTM", "NL| VTM")
        different("ES| Cine", "MX| Cine")
        different("PT| Globo", "BR| Globo")
        different("AR| MBC 1", "EG| MBC 1")
        different("NL| Discovery", "\uD83C\uDDE9\uD83C\uDDEA Discovery")
    }

    @Test
    fun `a sister channel is another channel`() {
        different("UK| Discovery", "UK| Discovery +1")
        different("UK| Discovery", "UK| Discovery⁺¹")
        different("UK| Discovery 1", "UK| Discovery +1")
        different("US| ESPN", "US| ESPN 2")
        different("US| ESPN", "US| ESPN News")
        different("NL| NPO 1", "NL| NPO 2")
        different("NL| NPO 1", "NL| NPO 1 Extra")
        different("UK| BBC One", "UK| BBC One London")
        different("UK| BBC One London", "UK| BBC One Wales")
        different("DE| Canal", "DE| Canal+")
        different("US| WWE", "US| WWE RAW")
        different("UK| Discovery", "UK| Discovery US")
    }

    @Test
    fun `the group says the language when the name does not`() {
        same(channel("NPO 1 HD", "NL| ALGEMEEN"), channel("NPO 1 FHD", "Nederland", source = 2, category = 20))
        same(channel("NL| NPO 1"), channel("NPO 1", "NL| SPORT", source = 2, category = 20))
        different(channel("Discovery", "UK| DOCUMENTARY"), channel("Discovery", "US| DOCUMENTARY", category = 20))
        different(channel("Discovery", "NL| KIJKEN"), channel("Discovery", "AR| DOCUMENTARY", category = 20))
        // The name goes first.
        same(channel("NL| Discovery", "Documentary"), channel("Discovery", "NL| KIJKEN", category = 20))
    }

    @Test
    fun `groups in two languages are never the same, whatever the names look like`() {
        different(channel("IT - Live", "NL| FILMS"), channel("IT - Live", "AR| FILMS", category = 20))
    }

    @Test
    fun `a code without a country takes it from the group`() {
        different(channel("EN| Discovery", "UK| DOCUMENTARY"), channel("EN| Discovery", "US| DOCUMENTARY", category = 20))
        different(channel("EN| Discovery", "UK| DOCUMENTARY"), channel("EN| Discovery", "Documentary", category = 20))
        different(channel("DE| Pro7", "DE| SENDER"), channel("DE| Pro7", "AT| SENDER", category = 20))
        // Two playlists can mean another country by it.
        different("EN| Discovery", "EN| Discovery HD")
        same(channel("EN| Discovery"), channel("EN| Discovery HD", category = 20))
    }

    @Test
    fun `a word in the name is what a channel is about`() {
        different(channel("France 24", "News"), channel("France 24", "AR| NEWS", category = 20))
        different(channel("France 24", "News"), channel("France 24", "News", source = 2))
    }

    @Test
    fun `a country with several languages needs the language too`() {
        different(channel("BE| Nickelodeon", "BE| VLAAMS"), channel("BE| Nickelodeon", "BE| FRANCAIS", category = 20))
        different(channel("BE| Nickelodeon", "BE| NL"), channel("BE| Nickelodeon", "BE| KIDS", category = 20))
        different(channel("BE| Nickelodeon", "BE| WALLONIE"), channel("BE| Nickelodeon", "BE| KIDS", category = 20))
        same(channel("BE| VTM", "BE| VLAAMS"), channel("BE| VTM FHD", "BE| NL FHD", source = 2, category = 20))
        same(channel("BE| VTM", "BE| ALGEMEEN"), channel("BE| VTM FHD", "BE| ALGEMEEN 4K", category = 20))
        different(channel("IT - Live", "BE| FILMS"), channel("IT - Live", "AR| FILMS", category = 20))
    }

    @Test
    fun `the group goes before the letters of the name`() {
        different(channel("Нова", "BG| ТВ"), channel("Нова", null, category = 20))
        same(channel("Нова", "BG| ТВ"), channel("Нова HD", "BG| ТВ HD", category = 20))
    }

    @Test
    fun `the plus of HD+ belongs to the mark`() {
        different("DE| RTL HD+", "DE| RTL+")
        same("DE| RTL HD+", "DE| RTL")
        different("DE| RTL HD+1", "DE| RTL")
        different("DE| RTL HD +1", "DE| RTL")
        same("DE| RTL+ HD", "DE| RTL+")
    }

    @Test
    fun `without a language only a twin in the same group counts`() {
        same(channel("Discovery HD", "Documentary"), channel("Discovery FHD", "Documentary"))
        different(channel("Discovery", "Documentary"), channel("Discovery", "Documentary", source = 2))
        different(channel("Discovery", "Documentary"), channel("Discovery", "Science", category = 20))
        different(channel("Discovery", "Documentary"), channel("NL| Discovery", "Documentary"))
        different(channel("Discovery", "Documentary"), channel("Discovery", "NL| Documentary", category = 20))
    }

    @Test
    fun `names in Arabic letters`() {
        same("الجزيرة HD", "الجزيرة FHD")
        same("AR| الجزيرة", "AR| الجَزِيرة 4K")
        different("الجزيرة", "الجزيرة مباشر")
        different("AR| قناة ١", "AR| قناة ٢")
        same("AR| قناة ١", "AR| قناة 1")
    }

    @Test
    fun `a guide in another country says no`() {
        different(channel("EN| Discovery", guide = "discovery.uk"), channel("EN| Discovery", category = 20, guide = "discovery.us"))
        same(channel("UK| Discovery", guide = "discovery.uk"), channel("UK| Discovery", category = 20, guide = "discovery.gb"))
        same(channel("UK| Discovery", guide = "discovery.tv"), channel("UK| Discovery", category = 20, guide = "discovery.uk"))
    }

    @Test
    fun `a name of only marks or numbers is no name`() {
        different(channel("NL| 4K", "NL| UHD"), channel("NL| HD", "NL| UHD"))
        different(channel("NL| 24", "NL| UHD"), channel("NL| 24 HD", "NL| UHD"))
    }

    @Test
    fun `the key keeps every word of the name`() {
        assertEquals("npo 1", ChannelLabel("NL| NPO 1 ᴴᴰ", null, 1, 1).key)
        assertEquals("discovery plus 1", ChannelLabel("Discovery +1 FHD", null, 1, 1).key)
        assertEquals("a e", ChannelLabel("US| A&E HD", null, 1, 1).key)
        assertEquals("24 7 comedy", ChannelLabel("24/7 Comedy", null, 1, 1).key)
    }
}
