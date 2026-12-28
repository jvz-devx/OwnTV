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

    fun set(choice: LookChoice) {
        held.value = choice
        prefs.edit { choice.stored().forEach { (key, value) -> putString(key, value) } }
    }
}
