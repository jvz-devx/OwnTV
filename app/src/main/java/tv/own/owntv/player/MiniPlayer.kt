package tv.own.owntv.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/**
 * The docked mini-player (dock-to-corner model). The mpv surface is rendered behind this by the shell;
 * this adds the title, a progress line and one solid panel with the buttons and the name of the focused one.
 * Go to it with the D-pad to use it; expand returns to fullscreen.
 */
@Composable
fun MiniPlayer(
    player: PlaybackEngine,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onCycleSize: () -> Unit = {},
    onCyclePosition: () -> Unit = {},
    onAudioMode: () -> Unit = {},
    /** Focus target for "enter the mini player" (the rail's Now Playing item, long-press Back). */
    entryFocusRequester: FocusRequester? = null,
    /** Back while the mini player holds focus — the shell returns focus to wherever it came from. */
    onBack: (() -> Unit)? = null,
) {
    val meta by player.currentMeta.collectAsStateWithLifecycle()
    val volume by player.volume.collectAsStateWithLifecycle()
    // Held as State and read only in the hairline's draw lambda, so the once-a-second tick redraws
    // that line instead of recomposing the whole window.
    val positionState = player.position.collectAsStateWithLifecycle()
    val duration by player.duration.collectAsStateWithLifecycle()

    // Show the title + controls only while the mini-player has D-pad focus; otherwise fade to just the
    // video. The controls stay composed (and focusable) even when hidden, so pressing toward the
    // mini-player lands focus on a button and reveals them.
    var focused by remember { mutableStateOf(false) }
    // Read only by the layers, so the fade does not compose the window again on each frame.
    val controlsAlpha = animateFloatAsState(if (focused) 1f else 0f, label = "miniControls")
    // Back from inside the window hands focus back to the control the user came from — without this
    // entering the mini player stranded you, which is half of why it was unreachable in the first place.
    if (focused && onBack != null) BackHandler { onBack() }
    // Small windows show the four verbs that matter and park the window ones behind the "more" tile.
    var windowCluster by remember { mutableStateOf(false) }
    var named by remember { mutableStateOf("") }
    val accent = stageAccent.accent
    val track = StageColors.Line

    BoxWithConstraints(modifier = modifier.onFocusChanged { focused = it.hasFocus }.focusGroup()) {
        // The panel carries eight buttons at full width. Below this the window cannot hold them without
        // scrolling, so collapse first and let the scroll stay as the backstop it always was.
        val compact = maxWidth < 300.dp
        // The smallest windows keep the picture instead of naming the button.
        val roomForName = maxWidth >= 200.dp

        Text(
            meta.shownTitle(player.isLiveContent, rememberShownTitles()).orEmpty(),
            style = stageText(24, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().graphicsLayer { alpha = controlsAlpha.value }
                .background(StageColors.Panel).padding(horizontal = 18.mpx, vertical = 10.mpx)
                .then(if (focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
        )

        // Progress along the top edge: the bottom belongs to the buttons. A live stream has no duration,
        // so the line simply isn't there.
        if (duration > 0L) {
            Box(
                Modifier.align(Alignment.TopStart).fillMaxWidth().height(5.mpx)
                    .background(track)
                    .drawBehind {
                        val frac = (positionState.value.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                        val w = size.width * frac
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
                        drawRect(accent, topLeft = Offset(x, 0f), size = Size(w, size.height))
                    },
            )
        }

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().graphicsLayer { alpha = controlsAlpha.value }
                .background(StageColors.Panel).padding(horizontal = 8.mpx, vertical = 8.mpx),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.mpx),
        ) {
            if (roomForName) {
                Text(named, style = stageText(22, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.mpx),
            ) {
                val playing = rememberPlayRequested(player)
                MiniButton(
                    if (playing) OwnTVIcon.PAUSE else OwnTVIcon.PLAY,
                    stringResource(if (playing) R.string.content_downloads_pause else R.string.content_play),
                    { named = it },
                    entryFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier,
                    onClick = player::togglePlayPause,
                )
                // Volume is a plain mute here on purpose: the steps belong to the full player, where there
                // is room to show which one you are on.
                if (!compact || !windowCluster) {
                    MiniButton(
                        if (volume <= 0) OwnTVIcon.VOLUME_MUTE else OwnTVIcon.VOLUME_HIGH,
                        stringResource(if (volume <= 0) R.string.player_unmute else R.string.player_mute),
                        { named = it }, onClick = player::toggleMute,
                    )
                }
                if (!compact || windowCluster) {
                    MiniButton(OwnTVIcon.HEADPHONES, stringResource(R.string.player_tool_audio_only), { named = it }, onClick = onAudioMode)
                    MiniButton(OwnTVIcon.ZOOM, stringResource(R.string.player_mini_size), { named = it }, onClick = onCycleSize)
                    MiniButton(OwnTVIcon.PIP, stringResource(R.string.settings_position), { named = it }, onClick = onCyclePosition)
                }
                if (!compact || !windowCluster) {
                    MiniButton(OwnTVIcon.EXPAND, stringResource(R.string.player_pip_expand), { named = it }, onClick = onExpand)
                    MiniButton(OwnTVIcon.CLOSE, stringResource(R.string.content_close), { named = it }, onClick = onClose)
                }
                if (compact) {
                    MiniButton(OwnTVIcon.MORE, stringResource(R.string.common_nav_more), { named = it }, on = windowCluster) { windowCluster = !windowCluster }
                }
            }
        }

        // The window itself says it holds the focus, in the colour every focused thing has. Drawn last, so
        // the panels cannot cover it.
        if (focused) Box(Modifier.matchParentSize().border(5.mpx, stageAccent.focus, RoundedCornerShape(14.dp)))
    }
}

/** One square button. There is no room for a word on it, so [onNamed] shows [label] above the row while it has the focus. */
@Composable
private fun MiniButton(
    icon: OwnTVIcon,
    label: String,
    onNamed: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** The button shows a second set of controls that is open now. */
    on: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Also when the word changes under the focus: Pause becomes Play.
    LaunchedEffect(focused, label) { if (focused) onNamed(label) }
    StageSurface(
        onClick = onClick,
        radius = StageRadii.Pill,
        modifier = modifier.size(56.mpx).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
        idle = Modifier.background(StageColors.Raised, RoundedCornerShape(StageRadii.Pill)),
        contentAlignment = Alignment.Center,
    ) {
        OwnTVIcon(
            icon,
            tint = if (on) stageAccent.accent else StageColors.Text,
            filled = true,
            modifier = Modifier.size(28.mpx),
        )
    }
}
