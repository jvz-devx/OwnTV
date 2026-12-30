package tv.own.owntv.ui.components

import android.os.SystemClock
import android.view.KeyEvent

/**
 * Whether the user holds a key, or presses so fast that it comes to the same. A movement that follows the focus is then
 * left out: the next step comes before it is over. The activity tells it of every key, also those for a page over the app.
 */
object HeldKeys {
    private const val QUICK_MS = 120L

    private var lastDown = 0L

    /** True from the second step in a row on, and until the next press that stands alone. */
    var isHeld = false
        private set

    /** So long nothing was pressed. */
    val quietMs: Long get() = SystemClock.uptimeMillis() - lastDown

    fun seen(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        val now = SystemClock.uptimeMillis()
        isHeld = event.repeatCount > 0 || now - lastDown < QUICK_MS
        lastDown = now
    }
}
