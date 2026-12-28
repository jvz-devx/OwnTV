package tv.own.owntv.features.vod

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.settings.SettingsRepository.ResumeMode

class VodResumeTest {

    @Test
    fun `resume goes on where the title was left`() {
        assertEquals(60_000, resumePosition(60_000, ResumeMode.AUTO))
        assertEquals(60_000, resumePosition(60_000, ResumeMode.ASK))
    }

    @Test
    fun `there is no resume for the first seconds or when it is off`() {
        assertEquals(0, resumePosition(9_999, ResumeMode.AUTO))
        assertEquals(0, resumePosition(60_000, ResumeMode.NEVER))
    }
}
