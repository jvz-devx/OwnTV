package tv.own.owntv.features.sources

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app may go to another source by itself. Once for the whole app, like the settings around it. In the app
 * rather than in core's settings, like the group preferences; the price is that a backup does not carry it.
 */
class SourceSwitchPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("owntv_sources", Context.MODE_PRIVATE)
    private val held = MutableStateFlow(runCatching { prefs.getBoolean(KEY, true) }.getOrDefault(true))

    val enabled: StateFlow<Boolean> = held.asStateFlow()

    fun setEnabled(on: Boolean) {
        held.value = on
        prefs.edit { putBoolean(KEY, on) }
    }

    private companion object {
        const val KEY = "switch_by_itself"
    }
}
