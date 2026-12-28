package tv.own.owntv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.features.live.LiveViewModel

/** What the sheet says about the picture: a programme and, where the guide knows them, its times. */
internal data class HudProgramme(val title: String, val startMs: Long, val stopMs: Long, val description: String? = null) {
    /** How far it is at [atMs], 0 to 1. */
    fun progressAt(atMs: Long): Float = ((atMs - startMs).toFloat() / (stopMs - startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
}

/**
 * The programme on screen. Rewound by [offsetSec], the timeline's own list answers first: it knows the
 * programme at the watched moment at once, while [guide] follows only when the archive has loaded there.
 */
internal fun programmeOnScreen(guide: EpgNowNext?, timeline: List<LiveProgramme>, nowMs: Long, offsetSec: Int): HudProgramme? {
    val now = guide?.now?.takeIf { it.title.isNotBlank() }
    if (offsetSec > 1) {
        programmeAt(timeline, nowMs, offsetSec)?.let { p ->
            return HudProgramme(p.title, p.startMs, p.stopMs, now?.takeIf { it.startMs == p.startMs }?.description)
        }
    }
    return now?.let { HudProgramme(it.title, it.startMs, it.stopMs, it.description?.takeIf(String::isNotBlank)) }
}

/**
 * The guide of the channel on screen, at the watched moment: the archive's own programmes while an older
 * moment plays, else what is on now. Collected here and not handed in, so only the sheet redraws with it.
 */
@Composable
internal fun rememberWatchedGuide(vm: LiveViewModel = koinViewModel()): EpgNowNext? {
    // Empty for the moment between a zap and the new channel's guide, never the previous channel's.
    val live by vm.zapGuide.collectAsStateWithLifecycle()
    val archive by vm.archiveNowNext.collectAsStateWithLifecycle()
    // The watched moment advances every second; only whether there is one matters here.
    val watching = vm.watchingWallMs.collectAsStateWithLifecycle()
    val inArchive by remember { derivedStateOf { watching.value != null } }
    return if (inArchive) archive else live
}
