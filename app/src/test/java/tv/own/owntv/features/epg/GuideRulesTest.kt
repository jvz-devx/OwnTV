package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.model.RecordingStatus

class GuideRulesTest {
    private val hour = 60 * 60 * 1000L

    @Test
    fun `a day of 23 or 25 hours counts as one day`() {
        assertEquals(1L, daysBetween(0, 23 * hour))
        assertEquals(1L, daysBetween(0, 25 * hour))
        assertEquals(-1L, daysBetween(23 * hour, 0))
        assertEquals(2L, daysBetween(0, 47 * hour))
        assertEquals(-7L, daysBetween(7 * 24 * hour + hour, 0))
        assertEquals(0L, daysBetween(5 * hour, 5 * hour))
    }

    @Test
    fun `a recording without a file can be made again from the archive`() {
        assertTrue(canRecordAgain(null))
        assertTrue(canRecordAgain(RecordingStatus.FAILED))
        assertTrue(canRecordAgain(RecordingStatus.MISSED))
        assertFalse(canRecordAgain(RecordingStatus.SCHEDULED))
        assertFalse(canRecordAgain(RecordingStatus.RECORDING))
        assertFalse(canRecordAgain(RecordingStatus.COMPLETED))
    }

    @Test
    fun `the time line starts after the channel cell`() {
        assertEquals(8f, GuideSize.CHANNEL + GuideSize.CHANNEL_OUT - GuideSize.CHANNEL_CELL, 0f)
    }
}
