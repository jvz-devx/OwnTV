package tv.own.owntv.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * "Audio only" plate, drawn over the (black) video surface while the playing item carries no video track
 * of its own — a radio channel in a TV playlist, a music-only file filed under Movies.
 *
 * **Why it exists.** The player deliberately does NOT treat a missing video track as a failure: the
 * stream is healthy and the sound is correct. But sound over a black screen is indistinguishable from a
 * broken player, so with nothing on screen the honest outcome looks exactly like the bug and gets
 * reported as one. This says which it is, and it stays up — a toast would vanish and leave the same
 * black screen behind it for whoever walks in two minutes later.
 *
 * **Hardware overlay.** Composing anything over the video SurfaceView costs mpv's direct scan-out
 * path (4K drops to a slideshow). That is why this is mounted only while
 * [PlaybackEngine.audioOnlyMedia] is true: an item with no video has no scan-out to lose, so the
 * invariant holds by construction.
 *
 * [compact] drops the text for the docked mini-player, where a sentence would be unreadable anyway.
 */
@Composable
fun AudioOnlyBadge(modifier: Modifier = Modifier, compact: Boolean = false) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.mpx),
            modifier = Modifier
                .widthIn(max = 900.mpx)
                .stageGlass(StageRadii.Menu, overContent = true)
                .padding(horizontal = if (compact) 26.mpx else 60.mpx, vertical = if (compact) 26.mpx else 44.mpx),
        ) {
            OwnTVIcon(icon = OwnTVIcon.AUDIO, tint = StageColors.Text, modifier = Modifier.size(if (compact) 54.mpx else 84.mpx))
            if (!compact) {
                Text(
                    stringResource(R.string.player_audio_only_title), style = stageText(40, 700), color = StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.player_audio_only_body), style = stageText(26, 500), color = StageColors.Muted,
                    textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
