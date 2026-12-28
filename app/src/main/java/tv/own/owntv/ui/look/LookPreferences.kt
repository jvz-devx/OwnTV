package tv.own.owntv.ui.look

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the [LookChoice] is kept: once for the whole app, like the accent and the theme. In the app rather than in
 * core's settings, like the group preferences; the price is that a backup does not carry it.
 *
 * SharedPreferences, read once and then held: the first frame needs the value, or the page would change color.
 */
class LookPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("owntv_look", Context.MODE_PRIVATE)
    private val held = MutableStateFlow(LookChoice.of { runCatching { prefs.getString(it, null) }.getOrNull() })

    val choice: StateFlow<LookChoice> = held.asStateFlow()

    /** The question whether a still picture is better on this device has been answered for this pattern. */
    var isAnswered: Boolean = runCatching { prefs.getBoolean(ANSWERED, false) }.getOrDefault(false)
        private set

    fun set(choice: LookChoice) {
        // Another pattern asks something else of the device, so the question may come again.
        val isOther = choice.pattern != held.value.pattern
        held.value = choice
        if (isOther) isAnswered = false
        prefs.edit {
            choice.stored().forEach { (key, value) -> putString(key, value) }
            if (isOther) remove(ANSWERED)
        }
    }

    /** The answer to that question: go on with a still picture, or let it move. */
    internal fun answer(movement: LookMovement) {
        isAnswered = true
        prefs.edit { putBoolean(ANSWERED, true) }
        if (movement != choice.value.movement) set(choice.value.copy(movement = movement))
    }

    private companion object {
        const val ANSWERED = "answered"
    }
}
