package tv.own.owntv.features.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.parser.EpgDetails

class ProgrammeDayPageTest {

    private fun prog(start: Long, stop: Long, id: Long = 0) =
        EpgProgrammeEntity(id = id, sourceId = 1, epgChannelId = "c", startMs = start, stopMs = stop, title = "P$start")

    private val day = listOf(prog(0, 100), prog(100, 200), prog(200, 300), prog(300, 400))

    @Test
    fun `facts in order, categories are tags not facts`() {
        val d = EpgDetails(categories = "Drama", year = 2023, rating = "FSK 12", lengthMin = 95, episode = "S2 E5")
        assertEquals(listOf("S2 E5", "2023", "FSK 12", "95 min"), programmeFacts(d, "95 min"))
        assertEquals(emptyList<String>(), programmeFacts(EpgDetails.NONE, null))
    }

    @Test
    fun `the page does not open with what the menu read before the guide was written`() {
        val read = DayList(dayStart = 0, programmes = day, guideWrites = 3)
        assertEquals(true, read.opensPage(dayStart = 0, guideWrites = 3, now = 150))
        assertEquals(false, read.opensPage(dayStart = 0, guideWrites = 4, now = 150))
        assertEquals("another day", false, read.opensPage(dayStart = 1_000, guideWrites = 3, now = 150))
        assertEquals("all of it is over", false, read.opensPage(dayStart = 0, guideWrites = 3, now = 400))
    }

    @Test
    fun `past, on now and later against the clock`() {
        assertEquals(ProgrammeTime.PAST, programmeTime(prog(0, 100), now = 100))
        assertEquals(ProgrammeTime.NOW, programmeTime(prog(100, 200), now = 100))
        assertEquals(ProgrammeTime.NOW, programmeTime(prog(100, 200), now = 199))
        assertEquals(ProgrammeTime.LATER, programmeTime(prog(200, 300), now = 199))
    }

    @Test
    fun `opens on the programme asked for, by its start`() {
        assertEquals(3, openingIndex(day, wantedStartMs = 300, now = 150))
    }

    @Test
    fun `opens on the one on now when nothing is asked, or the asked one is gone`() {
        assertEquals(1, openingIndex(day, wantedStartMs = null, now = 150))
        assertEquals(1, openingIndex(day, wantedStartMs = 999, now = 150))
    }

    @Test
    fun `another day opens on the next to start, else the first`() {
        val gap = listOf(prog(0, 100), prog(300, 400))
        assertEquals(1, openingIndex(gap, wantedStartMs = null, now = 150))
        assertEquals(0, openingIndex(day, wantedStartMs = null, now = 10_000))
        assertEquals(0, openingIndex(emptyList(), wantedStartMs = null, now = 0))
    }

    @Test
    fun `the page opens on today or tomorrow, and the menu before it reads that same day`() {
        val today = localMidnight(1_700_000_000_000L)
        val noon = today + 12 * 60 * 60 * 1000L
        val dayMs = 24 * 60 * 60 * 1000L
        assertEquals(0, openingDay(today, null))
        assertEquals(0, openingDay(today, noon))
        assertEquals(1, openingDay(today, noon + dayMs))
        assertEquals(1, openingDay(today, noon + 5 * dayMs))
        assertEquals(0, openingDay(today, noon - dayMs))
    }

    @Test
    fun `the list starts two lines above its programme, unless too little comes after it`() {
        val now = 50L
        val long = (0L..9L).map { prog(it * 100, it * 100 + 100) }
        fun opensAt(index: Int, page: Int, list: List<EpgProgrammeEntity> = long) =
            openingLine(list, buildPageLines(list, page, now, "Earlier", "On now", "Later"), index)
        assertEquals(0, opensAt(index = 0, page = 0))
        assertEquals(5, opensAt(index = 5, page = 0)) // two headings above it
        assertEquals(3, opensAt(index = 5, page = 1))
        assertEquals(null, opensAt(index = 6, page = 0))
        assertEquals(null, opensAt(index = 9, page = 1))
        assertEquals(null, opensAt(index = 0, page = 0, list = emptyList()))
    }

    @Test
    fun `buttons by where the programme sits`() {
        assertEquals(listOf(PageAction.WATCH_FROM_START, PageAction.RECORD_FROM_CATCHUP), pageActions(ProgrammeTime.PAST))
        assertEquals(listOf(PageAction.WATCH, PageAction.WATCH_FROM_START, PageAction.RECORD, PageAction.RECORD_SERIES), pageActions(ProgrammeTime.NOW))
        assertEquals(listOf(PageAction.REMIND, PageAction.RECORD, PageAction.RECORD_SERIES), pageActions(ProgrammeTime.LATER))
    }

    @Test
    fun `the key held to open the page does nothing in it until it is pressed again`() {
        val presses = OwnKeyPresses()
        assertEquals(false, presses.accepts(down = true, repeatCount = 7))
        assertEquals(false, presses.accepts(down = false, repeatCount = 0))
        assertEquals(true, presses.accepts(down = true, repeatCount = 0))
        assertEquals(true, presses.accepts(down = true, repeatCount = 1))
        assertEquals(true, presses.accepts(down = false, repeatCount = 0))
    }

    @Test
    fun `phase key stays equal within a programme and changes at programme boundaries and gaps`() {
        val withGap = listOf(prog(0, 100), prog(100, 200), prog(300, 400))
        assertEquals(programmePhaseKey(withGap, 110), programmePhaseKey(withGap, 199))
        assertNotEquals(programmePhaseKey(withGap, 199), programmePhaseKey(withGap, 200))
        assertEquals(programmePhaseKey(withGap, 200), programmePhaseKey(withGap, 299))
        assertNotEquals(programmePhaseKey(withGap, 299), programmePhaseKey(withGap, 300))
        assertEquals(programmePhaseKey(withGap, 300), programmePhaseKey(withGap, 399))
        assertNotEquals(programmePhaseKey(withGap, 399), programmePhaseKey(withGap, 400))
    }

    @Test
    fun `lines group today by phase and omit headings for tomorrow`() {
        val today = buildPageLines(day, day = 0, now = 150, earlierHeading = "EARLIER", onNowHeading = "ON NOW", laterHeading = "LATER")
        assertEquals(
            listOf(
                PageLine.Heading("EARLIER"),
                PageLine.Programme(0),
                PageLine.Heading("ON NOW"),
                PageLine.Programme(1),
                PageLine.Heading("LATER"),
                PageLine.Programme(2),
                PageLine.Programme(3),
            ),
            today,
        )
        val tomorrow = buildPageLines(day, day = 1, now = 150, earlierHeading = "EARLIER", onNowHeading = "ON NOW", laterHeading = "LATER")
        assertEquals(
            listOf(PageLine.Programme(0), PageLine.Programme(1), PageLine.Programme(2), PageLine.Programme(3)),
            tomorrow,
        )
    }

    @Test
    fun `off-minute programme transition updates phase and actions on 30-second tick`() {
        val t1200 = 12L * 3_600_000L
        val a = prog(t1200 - 1_800_000L, t1200 + 15_000L, id = 1)
        val b = prog(t1200 + 15_000L, t1200 + 1_800_000L, id = 2)
        val schedule = listOf(a, b)

        val openAt = t1200 + 2_000L
        assertEquals(ProgrammeTime.NOW, programmeTime(a, openAt))
        assertEquals(ProgrammeTime.LATER, programmeTime(b, openAt))
        assertEquals(PageAction.REMIND, pageActions(programmeTime(b, openAt)).first())

        val nextTick = openAt + 30_000L
        assertNotEquals(programmePhaseKey(schedule, openAt), programmePhaseKey(schedule, nextTick))
        assertEquals(ProgrammeTime.PAST, programmeTime(a, nextTick))
        assertEquals(ProgrammeTime.NOW, programmeTime(b, nextTick))
        assertEquals(PageAction.WATCH, pageActions(programmeTime(b, nextTick)).first())
    }

    @Test
    fun `day switch between ticks uses the same clock for filter, selection and headings`() {
        val t1200 = 12L * 3_600_000L
        val a = prog(t1200 - 1_800_000L, t1200 + 15_000L, id = 1)
        val b = prog(t1200 + 15_000L, t1200 + 1_800_000L, id = 2)
        val raw = listOf(a, b)

        // Page clock is still at 12:00:02 when the user returns to Today at 12:00:20.
        val pageClock = t1200 + 2_000L
        val filtered = filterDayProgrammes(raw, pageClock)
        assertEquals(listOf(a, b), filtered)
        val selected = openingIndex(filtered, wantedStartMs = null, now = pageClock)
        assertEquals(0, selected)
        val lines = buildPageLines(filtered, day = 0, now = pageClock, earlierHeading = "EARLIER", onNowHeading = "ON NOW", laterHeading = "LATER")
        assertEquals(
            listOf(
                PageLine.Heading("ON NOW"),
                PageLine.Programme(0),
                PageLine.Heading("LATER"),
                PageLine.Programme(1),
            ),
            lines,
        )
    }

    @Test
    fun `scroll key stays stationary on idle ticks and adjusts when heading changes shift the selected row`() {
        val schedule = listOf(prog(0, 100, 1), prog(100, 200, 2), prog(200, 300, 3), prog(300, 400, 4), prog(400, 500, 5))
        val selectedIndex = 3 // D

        // While A is running: [ON NOW, A(0), LATER, B(1), C(2), D(3), E(4)] -> D is at line 5, scroll target = 3.
        val before = buildPageLines(schedule, day = 0, now = 50, earlierHeading = "EARLIER", onNowHeading = "ON NOW", laterHeading = "LATER")
        val sameTick = buildPageLines(schedule, day = 0, now = 80, earlierHeading = "EARLIER", onNowHeading = "ON NOW", laterHeading = "LATER")
        val keyBefore = programmeScrollKey(before, selectedIndex)
        assertEquals(keyBefore, programmeScrollKey(sameTick, selectedIndex))
        assertEquals(3, programmeScrollTargetFromKey(keyBefore))

        // After A ends and B starts: [EARLIER, A(0), ON NOW, B(1), LATER, C(2), D(3), E(4)] -> D moves to line 6, target = 4.
        val after = buildPageLines(schedule, day = 0, now = 150, earlierHeading = "EARLIER", onNowHeading = "ON NOW", laterHeading = "LATER")
        val keyAfter = programmeScrollKey(after, selectedIndex)
        assertNotEquals(keyBefore, keyAfter)
        assertEquals(4, programmeScrollTargetFromKey(keyAfter))
    }
}
