package tv.own.owntv.features.look.intro

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import tv.own.owntv.core.settings.SettingsRepository.LiveView
import tv.own.owntv.core.settings.StartupMode
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookPattern

/**
 * The introduction there is now. A later version with something new to show makes this one higher, and then it opens once
 * more. It is not the version of the app: most updates have nothing to choose.
 */
internal const val LOOK_INTRODUCTION = 1

/** What has to be true at a start for the introduction to open; [seen] is the last one the user saw or skipped. */
internal fun introductionOpens(
    seen: Int,
    /** An older database is being changed: that has a screen of its own. */
    isUpgrading: Boolean,
    /** Somebody chose a film or a channel on the home screen of the television, and wants that. */
    hasLink: Boolean,
    /** Something plays, in a small window for instance, and comes back with the app. */
    isPlaying: Boolean,
    current: Int = LOOK_INTRODUCTION,
): Boolean = seen < current && !isUpgrading && !hasLink && !isPlaying

/** What a profile opens on. */
internal fun introEndOf(startup: StartupMode, liveView: LiveView, hasFavoritesOnHome: Boolean): IntroEnd = when (startup) {
    StartupMode.HOME -> if (hasFavoritesOnHome) IntroEnd.HOME else IntroEnd.HOME_PLAIN
    StartupMode.FAVORITES, StartupMode.LAST_CHANNEL_LIVE -> if (liveView == LiveView.LIST) IntroEnd.LIVE else IntroEnd.OTHER
    StartupMode.LAST_CHANNEL_GUIDE -> IntroEnd.OTHER
    StartupMode.LAST_CHANNEL, StartupMode.SPECIFIC_CHANNEL -> IntroEnd.PLAYER
}

/**
 * Whether the introduction is open, and why. It decides once at a start and then keeps to it, also when the screen is made
 * again; it can be opened from Settings at any time.
 */
@Stable
internal class IntroGate(situation: IntroSituation? = null, var isDecided: Boolean = false, private var saved: IntroSaved? = null) {
    var situation by mutableStateOf(situation)
        private set

    /** Another one for every time it opens. */
    var turn by mutableIntStateOf(0)
        private set

    /** The one on the screen, for the keys. */
    var open: Introduction? = null
    var clock: IntroRunner? = null

    /** The start knows enough. [opens] is only asked the first time. */
    fun decide(isFirst: Boolean, opens: () -> Boolean) {
        if (isDecided) return
        isDecided = true
        if (opens()) situation = if (isFirst) IntroSituation.FIRST else IntroSituation.UPDATE
    }

    fun openFromSettings() {
        if (situation != null) return
        turn++
        situation = IntroSituation.SETTINGS
    }

    /** What was on the screen before it was made again. Only once. */
    fun takeSaved(): IntroSaved? = saved.also { saved = null }

    fun close() {
        situation = null
        open = null
        clock = null
    }

    companion object {
        /** An answer that was given does not come back, also when the ending was not over yet. */
        val Saver = listSaver<IntroGate, String>(
            save = { gate ->
                val now = gate.open?.saved ?: gate.saved
                val situation = gate.situation?.takeIf { gate.open == null || now != null || gate.open?.mode == Introduction.Mode.OPENING }
                listOf(gate.isDecided.toString(), situation?.name.orEmpty()) + if (now == null || situation == null) emptyList() else
                    listOf(now.isColor.toString(), now.pattern.name, now.hue?.name.orEmpty())
            },
            restore = { all ->
                IntroGate(
                    situation = IntroSituation.entries.firstOrNull { it.name == all[1] },
                    isDecided = all[0].toBoolean(),
                    saved = if (all.size < 5) null else IntroSaved(
                        all[2].toBoolean(), LookPattern.entries.firstOrNull { it.name == all[3] } ?: LookPattern.SILK, LookHue.entries.firstOrNull { it.name == all[4] },
                    ),
                )
            },
        )
    }
}
