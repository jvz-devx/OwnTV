package tv.own.owntv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.parser.XtEpgEntry

class PlayerHudGuideTest {
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val news = XtEpgEntry("Evening News", "The day in half an hour.", now - 10 * minute, now + 20 * minute)
    private val guide = EpgNowNext(now = news, next = null)
    private val timeline = listOf(
        LiveProgramme(now - 70 * minute, now - 10 * minute, "Cooking"),
        LiveProgramme(now - 10 * minute, now + 20 * minute, "Evening News"),
    )

    @Test
    fun atTheLiveEdgeItIsWhatIsOnNow() {
        assertEquals(HudProgramme("Evening News", news.startMs, news.stopMs, news.description), programmeOnScreen(guide, timeline, now, 0))
    }

    @Test
    fun rewoundItIsTheProgrammeAtThatMomentWithoutTheOtherOnesText() {
        val then = programmeOnScreen(guide, timeline, now, 30 * 60)
        assertEquals("Cooking", then?.title)
        assertNull(then?.description)
    }

    @Test
    fun rewoundWithinTheSameProgrammeKeepsItsText() {
        assertEquals(news.description, programmeOnScreen(guide, timeline, now, 5 * 60)?.description)
    }

    @Test
    fun withoutATimelineTheGuideAnswersForTheWatchedMoment() {
        assertEquals("Evening News", programmeOnScreen(guide, emptyList(), now, 30 * 60)?.title)
    }

    @Test
    fun noGuideAndAnEmptyTitleAreBothNoProgramme() {
        assertNull(programmeOnScreen(null, emptyList(), now, 0))
        assertNull(programmeOnScreen(EpgNowNext(now = news.copy(title = " "), next = null), emptyList(), now, 0))
    }

    @Test
    fun progressStaysWithinTheBar() {
        val programme = HudProgramme("Evening News", now, now + 40 * minute)
        assertEquals(0f, programme.progressAt(now - minute), 0f)
        assertEquals(0.25f, programme.progressAt(now + 10 * minute), 0.001f)
        assertEquals(1f, programme.progressAt(now + 90 * minute), 0f)
        assertEquals(1f, HudProgramme("", now, now).progressAt(now + minute), 0f)
    }
}
