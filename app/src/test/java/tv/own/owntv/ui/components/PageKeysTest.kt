package tv.own.owntv.ui.components

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_ESCAPE
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import android.view.KeyEvent.KEYCODE_VOLUME_UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageKeysTest {

    private val keys = PageKeys()

    /** What becomes of a key that nothing on the page took. */
    private fun unwanted(code: Int, isDown: Boolean, repeatCount: Int = 0, hasFocus: Boolean = true): UnwantedKey =
        keys.unwanted(code, isDown, repeatCount, keys.isOwn(code, isDown, repeatCount), hasFocus)

    @Test
    fun `back closes the page when it is let go`() {
        assertEquals(UnwantedKey.NOTHING, unwanted(KEYCODE_BACK, isDown = true))
        assertEquals(UnwantedKey.BACK, unwanted(KEYCODE_BACK, isDown = false))
        assertEquals(UnwantedKey.NOTHING, unwanted(KEYCODE_ESCAPE, isDown = true))
        assertEquals(UnwantedKey.BACK, unwanted(KEYCODE_ESCAPE, isDown = false))
    }

    @Test
    fun `the rest of a press from before the page does nothing on it`() {
        assertFalse(keys.isOwn(KEYCODE_DPAD_CENTER, isDown = true, repeatCount = 3))
        assertFalse(keys.isOwn(KEYCODE_DPAD_CENTER, isDown = false, repeatCount = 0))
        assertEquals(UnwantedKey.NOTHING, unwanted(KEYCODE_BACK, isDown = false))
        // The next press is its own again, and only until it is let go.
        assertTrue(keys.isOwn(KEYCODE_BACK, isDown = true, repeatCount = 0))
        assertTrue(keys.isOwn(KEYCODE_BACK, isDown = true, repeatCount = 1))
        assertTrue(keys.isOwn(KEYCODE_BACK, isDown = false, repeatCount = 0))
        assertFalse(keys.isOwn(KEYCODE_BACK, isDown = false, repeatCount = 0))
    }

    @Test
    fun `an arrow or OK never goes past the page`() {
        for (isDown in listOf(true, false)) {
            assertEquals(UnwantedKey.NOTHING, unwanted(KEYCODE_DPAD_DOWN, isDown))
            assertEquals(UnwantedKey.NOTHING, unwanted(KEYCODE_DPAD_CENTER, isDown))
        }
    }

    @Test
    fun `the first arrow gives a new page the focus`() {
        assertEquals(UnwantedKey.FOCUS, unwanted(KEYCODE_DPAD_DOWN, isDown = true, hasFocus = false))
        assertEquals(UnwantedKey.NOTHING, unwanted(KEYCODE_DPAD_DOWN, isDown = true, repeatCount = 1, hasFocus = false))
        assertEquals(UnwantedKey.NOTHING, unwanted(KEYCODE_DPAD_DOWN, isDown = false, hasFocus = false))
    }

    @Test
    fun `volume and media keys are for Android`() {
        assertEquals(UnwantedKey.SYSTEM, unwanted(KEYCODE_VOLUME_UP, isDown = true))
        assertEquals(UnwantedKey.SYSTEM, unwanted(KEYCODE_MEDIA_PLAY_PAUSE, isDown = false))
    }
}
