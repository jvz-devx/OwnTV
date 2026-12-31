package tv.own.owntv.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.content.AirDate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class TimeFormatTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val instant = Date(1_704_110_400_000L) // 2024-01-01 12:00:00 UTC

    @Test
    fun `12-hour and 24-hour patterns produce different hour cycles`() {
        val twelveHour = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = utc }.format(instant)
        val twentyFourHour = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = utc }.format(instant)

        assertTrue(twelveHour.contains("PM"))
        assertEquals("12:00", twentyFourHour)
        assertEquals("dMMMhm", combinedDateTimeSkeleton("dMMM", is24Hour = false))
        assertEquals("dMMMHm", combinedDateTimeSkeleton("dMMM", is24Hour = true))
    }

    @Test
    fun `a time already in the date skeleton is replaced, never doubled`() {
        // "dMMMjm" + "Hm" was "dMMMjmHm": Android rejects two hour fields and the Error log and Backup
        // screens crashed on every 24-hour device.
        assertEquals("dMMMHm", combinedDateTimeSkeleton("dMMMjm", is24Hour = true))
        assertEquals("dMMMyyyyhm", combinedDateTimeSkeleton("dMMMyyyyjm", is24Hour = false))
        assertEquals("EEEdMMMHm", combinedDateTimeSkeleton("EEEdMMMahmss", is24Hour = true))
    }

    @Test
    fun `locale-specific date patterns keep their date ordering`() {
        val us = SimpleDateFormat("MMM d, yyyy", Locale.US).apply { timeZone = utc }.format(instant)
        val german = SimpleDateFormat("d. MMM yyyy", Locale.GERMANY).apply { timeZone = utc }.format(instant)

        assertTrue(us.startsWith("Jan"))
        assertTrue(german.startsWith("1."))
    }

    @Test
    fun `locale is part of the remembered formatter key`() {
        val us = DateFormatterKey(Locale.US, "EEEdMMM", utc.id)
        val german = DateFormatterKey(Locale.GERMANY, "EEEdMMM", utc.id)

        assertNotEquals(us, german)
    }

    @Test
    fun `the day of an episode never shares the format of a time zone`() {
        // Air dates are written in UTC. West of it the zone of the device would show the day before.
        val airDate = DateFormatterKey(Locale.US, "yMMMd", AirDate.UTC.id)

        assertNotEquals(airDate, DateFormatterKey(Locale.US, "yMMMd", "America/New_York"))
    }

    @Test
    fun `a writer gives what its format gives, also for a time it had before and after many others`() {
        val format = { SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = utc } }
        val write = TimeWriter(format())
        val times = List(400) { instant.time + it * 60_000L }

        assertEquals("12:00", write(instant.time))
        assertEquals(times.map { format().format(Date(it)) }, times.map(write))
        assertEquals("12:00", write(instant.time))
    }
}
