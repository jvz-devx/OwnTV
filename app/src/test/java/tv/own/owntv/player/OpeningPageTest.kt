package tv.own.owntv.player

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the page over a video that opens goes away. */
class OpeningPageTest {
    private fun signs(vararg signs: PictureSign): Flow<PictureSign> = flow {
        signs.forEach { emit(it) }
        awaitCancellation()
    }

    /** Not null when the page went within [ms]. */
    private fun goes(signs: Flow<PictureSign>, ms: Long, oldMs: Long = 60_000, lateMs: Long = 60_000, failedMs: Long = 60_000) =
        runBlocking { withTimeoutOrNull(ms) { signs.awaitPicture(oldMs, lateMs, failedMs) } }

    @Test
    fun `goes with the first picture`() = assertNotNull(goes(signs(PictureSign.NONE, PictureSign.MAYBE, PictureSign.THERE), 2_000))

    @Test
    fun `the picture of what played before does not count`() = assertNull(goes(MutableStateFlow(PictureSign.THERE), 100))

    @Test
    fun `never stays over a player that keeps playing`() {
        assertNotNull(goes(MutableStateFlow(PictureSign.THERE), 2_000, oldMs = 20))
        assertNotNull(goes(signs(PictureSign.NONE, PictureSign.MAYBE), 2_000, lateMs = 20))
    }

    @Test
    fun `a picture that is seen goes before what the player says`() =
        assertNotNull(runBlocking { withTimeoutOrNull(2_000) { signs(PictureSign.NONE, PictureSign.SOON).awaitPicture(60_000, 60_000, 60_000) { } } })

    @Test
    fun `waits while there is nothing yet, and gives way to an error`() {
        assertNull(goes(MutableStateFlow(PictureSign.NONE), 100, lateMs = 1, failedMs = 1))
        assertNotNull(goes(signs(PictureSign.NONE, PictureSign.FAILED), 2_000, failedMs = 20))
    }

    @Test
    fun `detects lit pixels above the dark threshold`() {
        assertFalse(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF141414.toInt())))
        assertTrue(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF150000.toInt())))
        assertTrue(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF001500.toInt())))
        assertTrue(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF000015.toInt())))
    }
}
