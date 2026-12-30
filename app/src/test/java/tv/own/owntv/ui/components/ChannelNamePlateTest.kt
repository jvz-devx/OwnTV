package tv.own.owntv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelNamePlateTest {
    private fun plate(name: String) = shortName(name).lines.joinToString("/")

    @Test
    fun `a short name stays as it is, without country and quality`() {
        assertEquals("NPO 1", plate("NL| NPO 1 HD"))
        assertEquals("NPO 1", plate("NPO1"))
        assertEquals("RTL 4", plate("NL: RTL 4 FHD"))
        assertEquals("ESPN 1", plate("ESPN 1 ᴴᴰ"))
        assertEquals("RTL Z", plate("RTL Z"))
        assertEquals("TV 2", plate("TV 2"))
    }

    @Test
    fun `a long name becomes one short word or two`() {
        assertEquals("VERO", plate("Veronica HD"))
        assertEquals("EURO 1", plate("Eurosport 1"))
        assertEquals("DISC", plate("Discovery Channel"))
        assertEquals("ZIGGO/SPORT 2", plate("Ziggo Sport 2"))
        assertEquals("ZIGGO/RACING", plate("Ziggo Sport Racing"))
        assertEquals("SKY/NEWS", plate("UK| Sky Sports News"))
        assertEquals("NAT/GEO", plate("National Geographic"))
        assertEquals("NPO 1/EXTRA", plate("NPO 1 Extra"))
        assertEquals("KANAAL/3", plate("Kanaal 3"))
    }

    @Test
    fun `every name gives something to show, and no line is long`() {
        for (name in listOf("", " ", "4K", "|||", "HD", "24", "+", "NL", "МАТЧ ТВ", "الجزيرة الإخبارية", "東京テレビジョン放送")) {
            assertTrue(name, shortName(name).lines.size in 1..2)
            assertTrue(name, shortName(name).lines.all { it.length <= 8 })
        }
    }

    @Test
    fun `channels of one family have one color`() {
        assertEquals(1, listOf("NPO 1 HD", "NPO2", "NL| NPO 3").map { shortName(it).family }.distinct().size)
        assertEquals("rtl", shortName("RTL 7").family)
    }

    @Test
    fun `a cover says the title without what is behind it`() {
        assertEquals("Heat", coverTitle("Heat (1995)"))
        assertEquals("(500) Days of Summer", coverTitle("(500) Days of Summer (2009) [4K]"))
        assertEquals("(2009)", coverTitle("(2009)"))
        assertEquals("BR", initials("Blade Runner 2049"))
        assertEquals("B", initials("The Batman"))
        assertEquals("1", initials("1917"))
        assertEquals("", initials(""))
    }
}
