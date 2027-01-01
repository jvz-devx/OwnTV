package tv.own.owntv.ui.look

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import tv.own.owntv.BuildConfig

/** Version number shared by GL-keyed level entries and GL-free STILL verdicts; bump to re-measure all devices. */
internal const val LOOK_VERDICT_VERSION = 6

/** GL-free stamp combining verdict schema version, app version code, and OS build fingerprint. */
internal fun lookDeviceStamp(
    fingerprint: String? = Build.FINGERPRINT,
    versionCode: Int = BuildConfig.VERSION_CODE,
    verdictVersion: Int = LOOK_VERDICT_VERSION,
): String = "$verdictVersion $versionCode ${fingerprint.orEmpty()}"

internal var lookStampProvider: () -> String = ::lookDeviceStamp

/**
 * Where the [LookChoice] is kept: once for the whole app, like the accent and the theme. In the app rather than in
 * core's settings, like the group preferences; the price is that a backup does not carry it.
 *
 * SharedPreferences, read once and then held: the first frame needs the value, or the page would change color.
 */
class LookPreferences(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("owntv_look", Context.MODE_PRIVATE)
    private val held = MutableStateFlow(LookChoice.of { runCatching { prefs.getString(it, null) }.getOrNull() })

    val choice: StateFlow<LookChoice> = held.asStateFlow()

    // Null on upgrade: respect a previously selected fixed accent until the user chooses a mode.
    private val follows = MutableStateFlow(if (prefs.contains("autoAccent")) prefs.getBoolean("autoAccent", true) else null)
    val automaticAccent = follows.asStateFlow()

    fun followBackground(on: Boolean) {
        follows.value = on
        prefs.edit { putBoolean("autoAccent", on) }
    }

    private fun readSlots() = List(3) { index ->
        val prefix = "preset.$index."
        if (!prefs.contains(prefix + "pattern")) null else LookChoice.of { prefs.getString(prefix + it, null) }
    }

    private val slots = MutableStateFlow(readSlots())
    val savedLooks = slots.asStateFlow()

    fun saveLook(index: Int, look: LookChoice) {
        require(index in slots.value.indices)
        prefs.edit { look.stored().forEach { (key, value) -> putString("preset.$index.$key", value) } }
        slots.value = readSlots()
    }

    /** The pattern for which the question whether a still picture is better on this device was answered last. */
    private var answered: String? = runCatching { prefs.getString(ANSWERED, null) }.getOrNull()

    /** It has been answered for the pattern of now. Looking at other patterns and coming back does not change that. */
    val isAnswered: Boolean get() = answered == held.value.pattern.name

    /** Cached once lazily for low-RAM detection; never queried for NONE or STILL movement. */
    internal val isSmall: Boolean by lazy { runCatching { isSmallDevice(app) }.getOrDefault(false) }

    /** Stamp of this OS build + app version + verdict version, read once with the other preferences. */
    private val stamp: String = lookStampProvider()

    private val stillHeld = MutableStateFlow(loadStillPatterns(stamp))

    /** Patterns whose measured or tracker-lowered verdict on this device is STILL, readable without EGL or disk I/O. */
    internal val stillPatterns: StateFlow<Set<LookPattern>> = stillHeld.asStateFlow()

    /** True when [pattern] has a valid GL-free STILL verdict for this OS build and app version. */
    internal fun isStill(pattern: LookPattern): Boolean = pattern in stillHeld.value

    private fun loadStillPatterns(stamp: String): Set<LookPattern> {
        val out = LinkedHashSet<LookPattern>()
        for (pattern in LookPattern.entries) {
            if (!pattern.usesLive) continue
            val saved = runCatching { prefs.getString(STILL + pattern.name, null) }.getOrNull()
            if (saved == stamp) out += pattern
        }
        return out
    }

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

    /**
     * Stores [level] under the GL-keyed [what]/[device] slot and updates the GL-free STILL verdict for [pattern].
     * Call only after a real GPU measurement or [LookQualityTracker] downgrade — never on transient EGL/OOM failures.
     */
    internal fun keepLevel(pattern: LookPattern, what: String, device: String, level: LookLevel?) {
        val isStill = level == LookLevel.STILL && pattern.usesLive
        prefs.edit {
            if (level == null) remove(LEVEL + what) else putString(LEVEL + what, "${level.name} $device")
            if (pattern.usesLive) {
                if (isStill) putString(STILL + pattern.name, stamp) else remove(STILL + pattern.name)
            }
        }
        if (pattern.usesLive) {
            stillHeld.update { current -> if (isStill) current + pattern else current - pattern }
        }
    }

    private companion object {
        const val SPEED = "speed_"
        const val LEVEL = "level_"
        const val STILL = "still_"
        const val ANSWERED = "answered_for"
        const val INTRODUCTION = "introduction_seen"
    }
}
