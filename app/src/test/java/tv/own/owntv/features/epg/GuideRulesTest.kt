package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.model.RecordingStatus

class GuideRulesTest {

    @Test
    fun `a name is cut only where it does not fit`() {
        assertEquals("Kanaal Een", longestFit("Kanaal Een") { it.length <= 10 })
        assertEquals("Kanaal Ee…", longestFit("Kanaal Een HD") { it.length <= 10 })
        // No space in front of the dots.
        assertEquals("Kanaal…", longestFit("Kanaal Een HD") { it.length <= 8 })
        assertEquals("a…", longestFit("a\uD83D\uDE00b") { it.length <= 3 })
        assertEquals("…", longestFit("Kanaal") { false })
    }

    @Test
    fun `the header writes out less when there is less room`() {
        // What the line has at the default zoom.
        assertEquals(GuideHeaderFit(360f, sortLabel = true, labels = true, title = true), GuideHeaderFit.of(1522f, searching = false))
        assertEquals(GuideHeaderFit(280f, sortLabel = false, labels = true, title = true), GuideHeaderFit.of(1522f, searching = true))
        assertEquals(GuideHeaderFit(280f, sortLabel = false, labels = true, title = true), GuideHeaderFit.of(1300f, searching = false))
        assertEquals(GuideHeaderFit(280f, sortLabel = false, labels = false, title = true), GuideHeaderFit.of(984f, searching = false))
        // Larger text needs more room for the same words.
        assertEquals(GuideHeaderFit(280f, sortLabel = false, labels = true, title = true), GuideHeaderFit.of(1522f, searching = false, textScale = 1.2f))
        assertEquals(GuideHeaderFit(280f, sortLabel = false, labels = false, title = true), GuideHeaderFit.of(1300f, searching = false, textScale = 1.4f))
        // The largest zoom: the name of the group gives way too, so the last tool stays on the line.
        assertEquals(GuideHeaderFit(234f, sortLabel = false, labels = false, title = false), GuideHeaderFit.of(754f, searching = true))
    }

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

    @Test
    fun `recording marks ignore byte updates and exclude cancelled rows from channel starts`() {
        fun row(id: Long, ch: Long, start: Long, status: RecordingStatus, bytes: Long) =
            tv.own.owntv.core.database.entity.RecordingEntity(
                id = id, profileId = 1, sourceId = 1, channelId = ch, channelName = "C$ch",
                streamUrl = "http://x/$ch.ts", title = "Show", programmeStartMs = start,
                programmeStopMs = start + hour, startMs = start, stopMs = start + hour,
                status = status, bytes = bytes, updatedAt = bytes,
            )
        val first = listOf(
            row(1, 10, 1_000, RecordingStatus.RECORDING, 100),
            row(2, 10, 2_000, RecordingStatus.CANCELLED, 0),
            row(3, 20, 3_000, RecordingStatus.SCHEDULED, 0),
        )
        val nextTick = listOf(
            row(1, 10, 1_000, RecordingStatus.RECORDING, 999_999),
            row(2, 10, 2_000, RecordingStatus.CANCELLED, 0),
            row(3, 20, 3_000, RecordingStatus.SCHEDULED, 0),
        )
        val marksA = recordingMarksOf(first)
        val marksB = recordingMarksOf(nextTick)
        assertEquals(marksA, marksB)
        assertEquals(mapOf(10L to setOf(1_000L), 20L to setOf(3_000L)), recordingStartsByChannel(marksA))
    }

    @Test
    fun `series rule matching uses channel id and folded title directly from observed rules`() {
        val rule = tv.own.owntv.core.database.entity.RecordingRuleEntity(
            id = 7L,
            profileId = 1L,
            sourceId = 1L,
            channelId = 10L,
            channelName = "BBC One",
            title = "Evening News",
            titleKey = tv.own.owntv.core.recording.RecordingRuleMatcher.fold("Evening News"),
        )
        assertEquals(rule, seriesRuleIn(listOf(rule), 10L, "  evening   news "))
        assertEquals(null, seriesRuleIn(listOf(rule), 20L, "Evening News"))
        assertEquals(null, seriesRuleIn(emptyList(), 10L, "Evening News"))
    }
}
