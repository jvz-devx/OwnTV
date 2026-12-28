package tv.own.owntv.features.live

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelCountTest {

    private val before = Locale.getDefault()

    @After
    fun restore() = Locale.setDefault(before)

    @Test
    fun theCountIsGroupedInTheLanguageOfTheApp() {
        Locale.setDefault(Locale.US)
        assertEquals("55,118 channels", withGroupedCount("%1\$d channels", 55_118))
        Locale.setDefault(Locale.forLanguageTag("nl"))
        assertEquals("55.118 zenders", withGroupedCount("%1\$d zenders", 55_118))
        assertEquals("7 zenders", withGroupedCount("%1\$d zenders", 7))
    }
}
