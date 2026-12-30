package tv.own.owntv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.recording.RecordingActivityTracker
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.AnimationLevel
import tv.own.owntv.ui.components.MARK_STEP_MS
import tv.own.owntv.ui.components.STANDS_STILL
import tv.own.owntv.ui.components.rememberSteppedMillis
import tv.own.owntv.ui.components.swing
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * "REC", over the picture, for as long as anything is being recorded.
 *
 * The status pill carries recordings everywhere else in the app, but the shell hides the pill
 * during fullscreen playback — so this is the only thing standing between a user and an hour of
 * recording they had no idea was happening. It renders nothing at all when nothing is recording.
 *
 * It does not say *what* is recording. The programme title would be a second line over the picture,
 * and the question this badge answers is "is my provider's connection busy right now?", which needs
 * no title. The Recordings screen has the details.
 */
@Composable
fun RecordingBadge(modifier: Modifier = Modifier) {
    val tracker: RecordingActivityTracker = koinInject()
    // Only whether anything is recording: byte counts tick twice a second and the badge never shows them.
    val recording by remember(tracker) {
        tracker.active.map { it.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = tracker.active.value.isNotEmpty())
    if (!recording) return

    val settings: SettingsRepository = koinInject()

    val animation by settings.animationLevel.collectAsStateWithLifecycle(initialValue = AnimationLevel.FULL)

    // The pulse is what makes a red dot read as "recording" rather than as an error marker — but with
    // Animations off nothing runs at all.
    //
    // The time is read only while drawing the dot's own layer, and moves in steps. Read during composition, it
    // rebuilt the badge on every frame, over playing video, for as long as something was recording.
    val elapsed = if (animation == AnimationLevel.OFF) null else rememberSteppedMillis(MARK_STEP_MS)

    Row(
        modifier = modifier
            .padding(top = StageFrame.HeadTop, end = StageFrame.End)
            .stageGlass(StageRadii.Pill, overContent = true)
            .padding(horizontal = 16.mpx, vertical = 8.mpx),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.mpx),
    ) {
        Box(
            Modifier
                .size(14.mpx)
                // Standing still it is lit: the end of the pulse is its dimmest moment.
                .graphicsLayer { alpha = elapsed?.longValue?.takeIf { it != STANDS_STILL }?.let { lerp(1f, 0.25f, swing(it, PULSE_MS)) } ?: 1f }
                .clip(CircleShape)
                .background(RecordingRed),
        )
        Text(
            text = stringResource(R.string.recording_badge),
            style = stageText(24, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The same warning red the rest of the app uses for a failure, which is also what a REC dot is. */
private val RecordingRed = Color(0xFFEF4444)

private const val PULSE_MS = 900
