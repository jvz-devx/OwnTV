package tv.own.owntv.features.live

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.i18n.HorizontalDirection.END
import tv.own.owntv.core.i18n.HorizontalDirection.START

class LiveRowKeysTest {

    @Test
    fun `the heart is one press past the channel and one press back`() {
        assertEquals(RowMove.TO_HEART, rowMove(END, RowPart.CHANNEL))
        assertEquals(RowMove.TO_CHANNEL, rowMove(START, RowPart.HEART))
    }

    @Test
    fun `past the channel and past the heart the row is left`() {
        assertEquals(RowMove.OUT_START, rowMove(START, RowPart.CHANNEL))
        assertEquals(RowMove.OUT_END, rowMove(END, RowPart.HEART))
    }

    @Test
    fun `a row without a heart is left at once`() {
        assertEquals(RowMove.OUT_END, rowMove(END, RowPart.CHANNEL, hasHeart = false))
        assertEquals(RowMove.OUT_START, rowMove(START, RowPart.CHANNEL, hasHeart = false))
    }

    @Test
    fun `time left is in minutes up to two digits and in whole hours above`() {
        assertEquals(TimeLeft.Minutes(0), timeLeftInRow(0))
        assertEquals(TimeLeft.Minutes(99), timeLeftInRow(99))
        assertEquals(TimeLeft.Hours(2), timeLeftInRow(100))
        assertEquals(TimeLeft.Hours(2), timeLeftInRow(149))
        assertEquals(TimeLeft.Hours(3), timeLeftInRow(150))
        assertEquals(TimeLeft.Hours(24), timeLeftInRow(24 * 60))
    }

    @Test
    fun `the row on the place of a lost one gets the focus`() {
        assertEquals(3, rowAfterLoss(3, 10))
        assertEquals(2, rowAfterLoss(3, 3))
        assertEquals(null, rowAfterLoss(0, 0))
    }
}
