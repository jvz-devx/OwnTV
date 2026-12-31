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

    /** The pattern for which the question whether a still picture is better on this device was answered last. */
    private var answered: String? = runCatching { prefs.getString(ANSWERED, null) }.getOrNull()

    /** It has been answered for the pattern of now. Looking at other patterns and coming back does not change that. */
    val isAnswered: Boolean get() = answered == held.value.pattern.name

    fun set(choice: LookChoice) {
        held.value = choice
        prefs.edit { choice.stored().forEach { (key, value) -> putString(key, value) } }
    }

    /** The number of the last introduction the user saw or skipped; 0 when there was none yet. */
    var introductionSeen: Int = runCatching { prefs.getInt(INTRODUCTION, 0) }.getOrDefault(0)
        set(value) {
            field = value
            prefs.edit { putInt(INTRODUCTION, value) }
        }

    /** The answer to that question: go on with a still picture, or let it move. */
    internal fun answer(movement: LookMovement) {
        // Only for this pattern: another one asks something else of the device.
        answered = choice.value.pattern.name
        prefs.edit { putString(ANSWERED, answered) }
        if (movement != choice.value.movement) set(choice.value.copy(movement = movement))
    }

    /**
     * How long a picture of [what] takes on [device], in ms; 0 when that was never measured. The device is the graphics chip,
     * the version of the app and the size of the picture: with another one of those it says nothing.
     */
    internal fun speedOf(what: String, device: String): Float {
        val (ms, of) = runCatching { prefs.getString(SPEED + what, null) }.getOrNull()?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return 0f
        return if (of == device) ms.toFloatOrNull() ?: 0f else 0f
    }

    internal fun keepSpeed(what: String, device: String, ms: Float) = prefs.edit { putString(SPEED + what, "$ms $device") }

    /** Stored quality tier for a live look on [device], or null when never measured for this GPU + app version. */
    internal fun levelOf(what: String, device: String): LookLevel? {
        val raw = runCatching { prefs.getString(LEVEL + what, null) }.getOrNull() ?: return null
        val parts = raw.split(' ', limit = 2)
        if (parts.size != 2 || parts[1] != device) return null
        return LookLevel.named(parts[0])
    }

    internal fun keepLevel(what: String, device: String, level: LookLevel?) = prefs.edit {
        if (level == null) remove(LEVEL + what) else putString(LEVEL + what, "${level.name} $device")
    }

    private companion object {
        const val SPEED = "speed_"
        const val LEVEL = "level_"
        const val ANSWERED = "answered_for"
        const val INTRODUCTION = "introduction_seen"
    }
}
