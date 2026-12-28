package tv.own.owntv.features.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookPattern

class LookOptionTest {
    @Test
    fun everyPlaceIsAValueOfItsOwn() {
        LookOption.entries.forEach { option ->
            val looks = (0 until option.size).map { option.at(it, LookChoice(LookPattern.SILK)) }
            assertEquals("$option", option.size, looks.toSet().size)
            looks.forEachIndexed { place, look -> assertEquals("$option", place, option.placeIn(look)) }
            assertEquals("$option", option.size, option.valueRes.toSet().size)
        }
    }

    @Test
    fun onlyThePatternIsOpenWithoutOne() {
        assertEquals(listOf(LookOption.PATTERN), LookOption.entries.filter { it.isOpen(LookChoice()) })
        assertTrue(LookOption.entries.all { it.isOpen(LookChoice(LookPattern.GLOW)) })
    }
}
