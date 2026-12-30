package tv.own.owntv.features.watchback

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.EpgProgrammeEntity

class WatchbackDaysTest {

    private val zone = TimeZone.getTimeZone("Europe/Amsterdam")
    private fun at(text: String) = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).apply { timeZone = zone }.parse(text)!!.time
    private fun prog(start: String, stop: String) = EpgProgrammeEntity(sourceId = 1, epgChannelId = "c", startMs = at(start), stopMs = at(stop), title = start)
    private fun starts(entries: List<WatchbackEntry>) = entries.map { (if (it is WatchbackEntry.Time) "~" else "") + java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).apply { timeZone = zone }.format(it.startMs) }

    @Test
    fun `the evening goes on after midnight, until six`() {
        assertEquals(at("2026-12-30 06:00"), dayStart(at("2026-12-31 00:20"), 0, zone))
        assertEquals(at("2026-12-31 06:00"), dayStart(at("2026-12-31 06:00"), 0, zone))
        assertEquals(at("2026-12-29 06:00"), dayStart(at("2026-12-31 05:59"), 1, zone))
        assertEquals(1, daysBack(at("2026-12-30 22:30"), at("2026-12-30 01:00"), zone))
        assertEquals(0, daysBack(at("2026-12-30 22:30"), at("2026-12-30 06:00"), zone))
    }

    @Test
    fun `a day on which the clock changes begins at six as well`() {
        assertEquals(at("2026-03-28 06:00"), dayStart(at("2026-03-29 12:00"), 1, zone))
        assertEquals(at("2026-10-24 06:00"), dayStart(at("2026-10-25 12:00"), 1, zone))
        assertEquals(at("2026-10-25 20:00"), eveningOf(at("2026-10-25 06:00"), zone))
    }

    @Test
    fun `today ends with what is on now`() {
        val day = listOf(prog("2026-12-30 05:00", "2026-12-30 07:00"), prog("2026-12-30 07:00", "2026-12-30 08:00"), prog("2026-12-30 08:00", "2026-12-30 09:00"), prog("2026-12-30 09:00", "2026-12-30 10:00"))
        val entries = watchbackEntries(day, at("2026-12-30 06:00"), at("2026-12-31 06:00"), since = 0, nowMs = at("2026-12-30 08:30"))
        assertEquals(listOf("07:00", "08:00"), starts(entries))
        assertEquals(1, openingEntry(entries, isToday = true, at = null, evening = at("2026-12-30 20:00")))
    }

    @Test
    fun `an older day opens in the evening, or where the user was`() {
        val entries = watchbackEntries(
            listOf(prog("2026-12-29 06:00", "2026-12-29 19:30"), prog("2026-12-29 19:30", "2026-12-29 20:15"), prog("2026-12-29 20:15", "2026-12-30 06:00")),
            at("2026-12-29 06:00"), at("2026-12-30 06:00"), since = 0, nowMs = at("2026-12-30 22:00"),
        )
        val evening = at("2026-12-29 20:00")
        assertEquals("on since half past seven", 1, openingEntry(entries, false, null, evening))
        assertEquals(2, openingEntry(entries, false, null, at("2026-12-29 20:15")))
        assertEquals(0, openingEntry(entries, false, at("2026-12-29 12:00"), evening))
        assertEquals(0, openingEntry(entries, false, at("2026-12-29 05:00"), evening))
        assertEquals(1, openingEntry(entries.take(2), false, null, evening))
        assertEquals(0, openingEntry(emptyList(), false, null, evening))
    }

    @Test
    fun `a hole in the guide becomes hours`() {
        val from = at("2026-12-29 18:00"); val to = at("2026-12-29 23:30"); val now = at("2026-12-30 12:00")
        assertEquals(listOf("~18:00", "~19:00", "~20:00", "~21:00", "~22:00", "~23:00"), starts(watchbackEntries(emptyList(), from, to, 0, now)))
        val some = listOf(prog("2026-12-29 18:00", "2026-12-29 20:10"), prog("2026-12-29 22:15", "2026-12-29 23:30"))
        val entries = watchbackEntries(some, from, to, 0, now)
        assertEquals(listOf("18:00", "~20:10", "~21:00", "~22:00", "22:15"), starts(entries))
        assertEquals(at("2026-12-29 22:15"), entries[3].stopMs)
        assertTrue(hasHoles(some, from, to, 0, now))
        assertEquals(listOf("18:00", "22:15"), starts(watchbackEntries(some, from, to, 0, now, holes = false)))
        // A few minutes between two programs is no hole.
        assertFalse(hasHoles(listOf(prog("2026-12-29 18:00", "2026-12-29 20:10"), prog("2026-12-29 20:20", "2026-12-29 23:30")), from, to, 0, now))
    }

    @Test
    fun `what is no longer kept is left out`() {
        val from = at("2026-12-23 06:00"); val to = at("2026-12-24 06:00")
        val day = listOf(prog("2026-12-23 21:00", "2026-12-23 22:45"), prog("2026-12-23 22:45", "2026-12-24 06:00"))
        assertEquals(listOf("22:45"), starts(watchbackEntries(day, from, to, since = at("2026-12-23 22:30"), nowMs = at("2026-12-30 22:30"))))
        assertEquals(listOf("~23:00"), starts(watchbackEntries(emptyList(), from, at("2026-12-24 00:00"), since = at("2026-12-23 22:31"), nowMs = at("2026-12-30 22:31"))))
    }

    @Test
    fun `two titles for one moment are one line`() {
        val day = listOf(prog("2026-12-29 20:00", "2026-12-29 21:00"), prog("2026-12-29 20:00", "2026-12-29 21:30"), prog("2026-12-29 21:30", "2026-12-29 21:30"))
        assertEquals(listOf("20:00", "21:30"), starts(watchbackEntries(day, at("2026-12-29 20:00"), at("2026-12-29 22:45"), 0, at("2026-12-30 12:00"))).filter { !it.startsWith("~") })
        assertEquals(starts(watchbackEntries(day, at("2026-12-29 20:00"), at("2026-12-29 22:45"), 0, at("2026-12-30 12:00"))).map { it.removePrefix("~") }.toSet().size, watchbackEntries(day, at("2026-12-29 20:00"), at("2026-12-29 22:45"), 0, at("2026-12-30 12:00")).size)
    }

    @Test
    fun `parts of the day`() {
        assertEquals(
            listOf(DayPart.MORNING, DayPart.AFTERNOON, DayPart.EVENING, DayPart.NIGHT, DayPart.NIGHT),
            listOf("06:00", "12:00", "18:00", "00:00", "05:59").map { dayPart(at("2026-12-29 $it"), zone) },
        )
    }
}
