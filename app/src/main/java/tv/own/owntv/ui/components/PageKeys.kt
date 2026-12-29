package tv.own.owntv.ui.components

import android.view.KeyEvent

/** What becomes of a key that nothing on the page wanted. */
internal enum class UnwantedKey {
    /** It closes the page. */
    BACK,

    /** The page is so new that nothing on it has the focus. The first key gives it to something. */
    FOCUS,

    /** It ends here. Android would look for something to focus, and find the app under the page. */
    NOTHING,

    /** Volume, media keys and the like: those are for Android, as in every window. */
    SYSTEM,
}

/** The keys of a page over the app. None of them is for the app: see [PageLayer]. */
internal class PageKeys {
    private val down = mutableSetOf<Int>()

    /** False for the rest of a press that began before the page opened. Every key comes by here. */
    fun isOwn(code: Int, isDown: Boolean, repeatCount: Int): Boolean = when {
        !isDown -> down.remove(code)
        repeatCount == 0 -> { down += code; true }
        else -> code in down
    }

    /** [isWhole] for a press that began on this page and was not called off. */
    fun unwanted(code: Int, isDown: Boolean, repeatCount: Int, isWhole: Boolean, hasFocus: Boolean): UnwantedKey = when (code) {
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> if (!isDown && isWhole) UnwantedKey.BACK else UnwantedKey.NOTHING
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_TAB ->
            if (isDown && repeatCount == 0 && !hasFocus) UnwantedKey.FOCUS else UnwantedKey.NOTHING
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> UnwantedKey.NOTHING
        else -> UnwantedKey.SYSTEM
    }
}
