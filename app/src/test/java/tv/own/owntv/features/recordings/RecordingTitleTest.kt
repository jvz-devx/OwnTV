package tv.own.owntv.features.recordings

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.database.entity.RecordingEntity

class RecordingTitleTest {

    private fun recording(title: String) = RecordingEntity(
        profileId = 1, sourceId = 1, channelId = 1, channelName = "NL| Kanaal 1 HD", streamUrl = "http://x/1.ts",
        title = title, programmeStartMs = 0, programmeStopMs = 1, startMs = 0, stopMs = 1,
    )

    @Test
    fun `without a program it has the channel's name as the lists show it`() =
        assertEquals("Kanaal 1 HD", recording("NL| Kanaal 1 HD").shownTitle())

    @Test
    fun `a program keeps its own title`() = assertEquals("IT: Chapter Two", recording("IT: Chapter Two").shownTitle())
}
