package tv.own.owntv.player

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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

    @Test
    fun growingDurationDoesNotReadUpNextWhenNoNextEpisodeCanAdvance() {
        var upNextReads = 0
        var positionReads = 0
        val upNext = mutableStateOf(UpNext(cardAtMs = 70_000L, advanceAtMs = 100_000L, notice = false, coreAdvances = false))
        val pos = mutableLongStateOf(10_000L)
        val prompt = derivedStateOf {
            resolveNextPrompt(
                canAdvance = false,
                hasDuration = true,
                position = { positionReads++; pos.longValue },
                upNext = { upNextReads++; upNext.value },
            )
        }
        assertEquals(NextPrompt.NONE, prompt.value)
        // Simulating a growing recording updating upNext every second.
        upNext.value = UpNext(cardAtMs = 71_000L, advanceAtMs = 101_000L, notice = false, coreAdvances = false)
        pos.longValue = 11_000L
        assertEquals(NextPrompt.NONE, prompt.value)
        assertEquals(0, upNextReads)
        assertEquals(0, positionReads)
    }

    @Test
    fun queuedEpisodeTransitionsBetweenNoneCardAndNotice() {
        val pos = mutableLongStateOf(60_000L)
        val upNext = mutableStateOf(UpNext(cardAtMs = 70_000L, advanceAtMs = 100_000L, notice = false, coreAdvances = false))
        val prompt = derivedStateOf {
            resolveNextPrompt(canAdvance = true, hasDuration = true, position = { pos.longValue }, upNext = { upNext.value })
        }
        assertEquals(NextPrompt.NONE, prompt.value)
        pos.longValue = 70_000L
        assertEquals(NextPrompt.CARD, prompt.value)
        upNext.value = UpNext(cardAtMs = 70_000L, advanceAtMs = 100_000L, notice = true, coreAdvances = true)
        assertEquals(NextPrompt.NOTICE, prompt.value)
        pos.longValue = 100_001L
        assertEquals(NextPrompt.NONE, prompt.value)
    }
}
