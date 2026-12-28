package tv.own.owntv.features.vod

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchNextPaceTest {

    private var now = 5_000L
    private val pace = WatchNextPace { now }
    private val hour = 3_600_000L

    /** One save; true when it reached the launcher. */
    private fun save(position: Long, item: Long = 1, profile: Long = 1, atOnce: Boolean = false): Boolean = runBlocking {
        var sent = false
        pace.publish(profile, item, position, hour, atOnce) { sent = true }
        sent
    }

    /** Plays on from [from] with a save every ten seconds, and gives the seconds at which one was sent. */
    private fun play(from: Long, seconds: Int): List<Int> = (10..seconds step 10).filter {
        now += 10_000
        save(from + it * 1_000L)
    }

    @Test
    fun `while it plays the launcher hears of it once a minute`() {
        assertEquals(listOf(10, 70, 130, 190), play(from = 600_000, seconds = 240))
    }

    @Test
    fun `a pause or leaving the player is passed on at once`() {
        assertEquals(true, save(600_000))
        assertEquals(false, save(610_000))
        assertEquals(true, save(611_000, atOnce = true))
    }

    @Test
    fun `a pause in between does not put off the next one`() {
        assertEquals(true, save(600_000))
        now += 50_000
        assertEquals(true, save(650_000, atOnce = true))
        now += 10_000
        assertEquals(true, save(660_000))
    }

    @Test
    fun `going back to the start or in from the end is passed on at once`() {
        assertEquals(true, save((hour * 0.96).toLong()))
        assertEquals(true, save(hour / 2))
        assertEquals(true, save(4_000))
        assertEquals(true, save(14_000))
        assertEquals(false, save(24_000))
    }

    @Test
    fun `another episode or another profile is passed on at once`() {
        assertEquals(true, save(600_000))
        assertEquals(true, save(600_000, item = 2))
        assertEquals(true, save(600_000, item = 2, profile = 2))
        assertEquals(false, save(610_000, item = 2, profile = 2))
    }

    @Test
    fun `the row appears and moves to the next episode without delay`() {
        assertEquals(true, save(5_000))
        assertEquals(true, save(10_000))
        assertEquals(false, save(20_000))
        assertEquals(true, save((hour * 0.96).toLong()))
        assertEquals(false, save((hour * 0.97).toLong()))
    }

    @Test
    fun `the minute counts from when the row was written`() = runBlocking {
        pace.publish(1, 1, 600_000, hour, atOnce = false) { now += 800 }
        now += 59_900
        assertEquals(false, save(660_000))
        now += 100
        assertEquals(true, save(660_100))
    }

    @Test
    fun `one that failed is tried again`() {
        runBlocking { runCatching { pace.publish(1, 1, 600_000, hour, atOnce = false) { error("no launcher") } } }
        assertEquals(true, save(610_000))
    }
}
