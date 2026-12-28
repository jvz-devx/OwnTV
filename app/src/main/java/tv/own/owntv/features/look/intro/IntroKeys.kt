package tv.own.owntv.features.look.intro

import android.view.KeyEvent
import tv.own.owntv.features.look.LookKey

/** The key of the remote behind a key code; null for one that does nothing here. */
internal fun introKeyOf(code: Int, isRtl: Boolean): LookKey? = when (code) {
    KeyEvent.KEYCODE_DPAD_UP -> LookKey.UP
    KeyEvent.KEYCODE_DPAD_DOWN -> LookKey.DOWN
    KeyEvent.KEYCODE_DPAD_LEFT -> if (isRtl) LookKey.END else LookKey.START
    KeyEvent.KEYCODE_DPAD_RIGHT -> if (isRtl) LookKey.START else LookKey.END
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_SPACE -> LookKey.OK
    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> LookKey.BACK
    else -> null
}

/** Keys that are for the television and not for what is on it. */
private val SYSTEM_KEYS = setOf(
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_HOME,
    KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_ASSIST,
)

/**
 * Stands before the whole window while the introduction is there, so no page under it gets a key. A key that went down
 * here also comes up here, whatever is on the screen by then; one that was held before the introduction opened does nothing.
 */
internal class IntroKeys(private val intro: () -> Introduction?, private val isRtl: () -> Boolean, private val press: (LookKey, Boolean) -> Unit) {
    private val held = HashSet<Int>()

    /** The last key that came too early for the page of the app, which gets it when it has the focus. */
    var pending: Int? = null
        private set

    /** True when the key is taken. */
    fun take(code: Int, isDown: Boolean, repeat: Int): Boolean {
        val intro = intro()?.takeIf { it.hasKeys }
        if (intro == null || code in SYSTEM_KEYS) return if (isDown) code in held && repeat > 0 else held.remove(code)
        val key = introKeyOf(code, isRtl())
        // Back counts when it comes up, and only when it went down here.
        val counts = if (key == LookKey.BACK) !isDown && code in held else isDown && (repeat == 0 || code in held)
        if (isDown && repeat == 0) held += code
        if (!isDown) held -= code
        if (key != null && counts) {
            if (intro.mode == Introduction.Mode.ENDING && repeat == 0) pending = code
            press(key, repeat > 0)
        }
        return true
    }

    fun takePending(): Int? = pending.also { pending = null }
}
