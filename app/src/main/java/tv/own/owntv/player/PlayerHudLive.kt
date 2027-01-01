package tv.own.owntv.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import tv.own.owntv.R
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.StageColors

/**
 * What the HUD needs to say how far a live channel is behind and to bring it back: [behindLiveMs] is the
 * player's own measured delay (null = at the live edge, or unknown), [leaveRewind] ends a rewind into the
 * archive or the saved copy, [jump] moves the playing stream to its live edge.
 */
class HudGoLive(
    val behindLiveMs: Flow<Long?>,
    val leaveRewind: () -> Unit,
    val jump: () -> Unit,
)

/** The measured delay. Asked only while this is composed, which is while the controls are on screen; a new
 *  [goLive] starts from "unknown" again. */
@Composable
internal fun collectBehindLive(goLive: HudGoLive?): State<Long?> = key(goLive) {
    (goLive?.behindLiveMs ?: emptyFlow()).collectAsStateWithLifecycle(null)
}

/** The state at the end of the live bar: the rewind's own counter while rewound, "12s behind live" when the
 *  stream itself fell behind, else LIVE. Never two of them. */
@Composable
internal fun LiveDelayBadge(rewindOffsetSec: Int?, behindLiveMs: State<Long?>) {
    val behind = behindLiveMs.value
    if (rewindOffsetSec != null || behind == null) {
        LiveStateBadge(rewindOffsetSec)
        return
    }
    val sec = (behind / 1000).toInt()
    LiveStateText(
        stringResource(
            R.string.player_live_offset,
            if (sec < 60) stringResource(R.string.settings_live_buffer_seconds, sec) else mmss(sec),
        ),
        StageColors.Warn,
    )
}

/**
 * Whether "Go live" is drawn: while there is something to go back to. It goes by itself once the picture is
 * live again, and one frame late: [leaving] runs first and moves the focus off it, so focus is never lost.
 */
@Composable
internal fun rememberGoLiveShown(rewindOffsetSec: () -> Int?, behindLiveMs: State<Long?>, leaving: () -> Unit): Boolean {
    // Only whether it is behind, so the counting seconds do not redraw the buttons.
    val rewound by rememberUpdatedState(rewindOffsetSec)
    val needed by remember(behindLiveMs) {
        derivedStateOf {
            val offset = rewound()
            (offset ?: 0) > 1 || (offset == null && behindLiveMs.value != null)
        }
    }
    var shown by remember { mutableStateOf(needed) }
    LaunchedEffect(needed) {
        if (!needed) leaving()
        shown = needed
    }
    return needed || shown
}

/** Clearing rewind starts a tune. Only pulse after seeing archive playback give way to a playing live engine. */
@Composable
internal fun ReturnToLiveBadge(
    player: PlaybackEngine,
    playingCleanly: Boolean,
    channel: DirectTuneChannelInfo?,
    offset: Int?,
    behind: State<Long?>,
) = key(channel) {
    var archive by remember { mutableStateOf(false) }
    val scale = remember { Animatable(1f) }
    val ms = pageMotionMs(280)
    val error by player.error.collectAsStateWithLifecycle()
    val live = player.isLiveContent
    val ready = live && playingCleanly && behind.value == null
    LaunchedEffect(live, playingCleanly, ready, offset == null, (offset ?: 0) > 1, ms, error) {
        scale.snapTo(1f)
        if (error != null || ms == 0) {
            archive = false
        } else if (!live && playingCleanly && (offset ?: 0) > 1) {
            archive = true
        } else if (archive && offset == null && ready && player.isPlaying.value &&
            !player.buffering.value && player.error.value == null && player.stalledSinceMs.value == null
        ) {
            archive = false
            scale.animateTo(1.12f, tween(ms / 3))
            scale.animateTo(1f, tween(ms * 2 / 3))
        }
    }
    Box(Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }) {
        LiveDelayBadge(offset, behind)
    }
}
