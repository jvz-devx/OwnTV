package tv.own.owntv.features.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import tv.own.owntv.ui.stage.pageMotionMs
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.player.ZoomMode
import tv.own.owntv.player.videoZoom
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** Static illustrations only. The settings list keeps D-pad focus and no player is started. */
@Composable
internal fun PlaybackPreview(group: VideoGroup, vm: SettingsViewModel, modifier: Modifier) {
    if (group == VideoGroup.DIAGNOSTICS) return
    Column(
        modifier.clip(RoundedCornerShape(16.mpx)).background(StageColors.Raised).padding(16.mpx),
        verticalArrangement = Arrangement.spacedBy(12.mpx, Alignment.CenterVertically),
    ) {
        when (group) {
            VideoGroup.PLAYER -> {
                val live by vm.liveEnginePreference.collectAsStateWithLifecycle()
                val vod by vm.vodEnginePreference.collectAsStateWithLifecycle()
                EngineLane(OwnTVIcon.LIVE_TV, stringResource(R.string.settings_live_tv_player), engineLabel(live))
                Spacer(Modifier.fillMaxWidth().height(1.mpx).background(StageColors.Line))
                EngineLane(OwnTVIcon.PLAY, stringResource(R.string.settings_movies_series_player), engineLabel(vod))
            }
            VideoGroup.PICTURE -> {
                val name by vm.defaultZoom.collectAsStateWithLifecycle()
                val zoom = ZoomMode.entries.firstOrNull { it.name == name } ?: ZoomMode.FIT
                BoxWithConstraints(
                    Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.mpx)).background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    // A small 4:3 source makes native size, crop and letterboxing visible.
                    val native = with(LocalDensity.current) { 160.mpx.roundToPx() to 120.mpx.roundToPx() }
                    Box(Modifier.videoZoom(zoom, 4f / 3f, native, maxWidth, maxHeight).clipToBounds()) {
                        // Keep the same centre crop of the 16:9 drawing when the surface stretches.
                        Image(
                            painterResource(R.drawable.look_scene_haven),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 4f / 3f },
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                }
                Caption(stringResource(R.string.playback_example_frame), stringResource(zoom.labelRes))
            }
            VideoGroup.SOUND -> {
                val volume by vm.defaultVolume.collectAsStateWithLifecycle()
                SubtitlePreview(
                    enabled = vm.subtitleStyleEnabled.collectAsStateWithLifecycle().value,
                    scaleExo = vm.subtitleScaleExo.collectAsStateWithLifecycle().value,
                    scaleMpv = vm.subtitleScaleMpv.collectAsStateWithLifecycle().value,
                    font = vm.subtitleFont.collectAsStateWithLifecycle().value,
                    color = vm.subtitleColor.collectAsStateWithLifecycle().value,
                    position = vm.subtitlePosition.collectAsStateWithLifecycle().value,
                    bgOpacity = vm.subtitleBgOpacity.collectAsStateWithLifecycle().value,
                    height = 152.mpx,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
                    Speaker(volume > 0)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.mpx)) {
                        repeat(30) { i ->
                            val tint = if (i * 5 < volume) stageAccent.accent else StageColors.LineStrong
                            Spacer(Modifier.weight(1f).height(22.mpx).background(tint, RoundedCornerShape(2.mpx)))
                        }
                    }
                    Label(stringResource(R.string.player_percent, volume))
                }
            }
            VideoGroup.LIVE -> {
                val numbered by vm.directTune.collectAsStateWithLifecycle()
                val preview by vm.livePreviewEnabled.collectAsStateWithLifecycle()
                val audio by vm.livePreviewAudio.collectAsStateWithLifecycle()
                Label(stringResource(R.string.playback_example_channels), StageColors.Muted)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.mpx)) {
                        listOf(R.string.ap_quiz, R.string.ap_harbour, R.string.ap_nature).forEachIndexed { index, res ->
                            val title = stringResource(res)
                            val active = index == 1
                            val fill = if (active) stageAccent.accent else StageColors.Line
                            Box(Modifier.fillMaxWidth().background(fill, RoundedCornerShape(8.mpx)).padding(10.mpx)) {
                                Label(
                                    if (numbered) stringResource(R.string.playback_example_number, index + 1, title) else title,
                                    if (active) stageAccent.onAccent else StageColors.Text,
                                )
                            }
                        }
                    }
                    if (preview) {
                        Box(Modifier.width(172.mpx).aspectRatio(16f / 9f).clip(RoundedCornerShape(9.mpx))) {
                            Scene(R.drawable.look_scene_haven, Modifier.fillMaxSize())
                            Box(Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .7f)).padding(5.mpx)) {
                                Speaker(audio, Color.White)
                            }
                        }
                    }
                }
            }
            VideoGroup.WATCHING -> {
                val step by vm.seekStepSec.collectAsStateWithLifecycle()
                val rewind by vm.liveRewindStepSec.collectAsStateWithLifecycle()
                // In the example the viewer skips forward from the first third of a two-minute excerpt.
                val progress by animateFloatAsState(
                    (1f / 3f + step / 120f).coerceIn(0f, 1f), tween(pageMotionMs(260)), label = "seekStep",
                )
                Scene(R.drawable.look_scene_polder, Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.mpx)))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.mpx)) {
                    OwnTVIcon(OwnTVIcon.PLAY, StageColors.Text, Modifier.size(24.mpx))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        Spacer(Modifier.fillMaxWidth().height(6.mpx).background(StageColors.LineStrong))
                        Box(Modifier.fillMaxWidth(progress), contentAlignment = Alignment.CenterEnd) {
                            Spacer(Modifier.fillMaxWidth().height(6.mpx).background(stageAccent.accent))
                            Spacer(Modifier.size(16.mpx).background(stageAccent.accent, RoundedCornerShape(50)))
                        }
                    }
                    Label(stringResource(R.string.playback_example_seek_step, stringResource(R.string.settings_live_buffer_seconds, step)))
                }
                Caption(stringResource(R.string.playback_example_seek), stringResource(R.string.ap_film))
                Caption(stringResource(R.string.settings_live_rewind_step), stringResource(R.string.settings_live_buffer_seconds, rewind))
            }
            VideoGroup.DIAGNOSTICS -> Unit
        }
    }
}

@Composable
private fun Scene(art: Int, modifier: Modifier) {
    Image(painterResource(art), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
}

@Composable
private fun Speaker(on: Boolean, color: Color = StageColors.Text) {
    OwnTVIcon(if (on) OwnTVIcon.VOLUME_HIGH else OwnTVIcon.VOLUME_MUTE, color, Modifier.size(26.mpx))
}

@Composable
private fun EngineLane(icon: OwnTVIcon, title: String, order: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
        Box(Modifier.size(60.mpx).background(StageColors.Line, RoundedCornerShape(14.mpx)), contentAlignment = Alignment.Center) {
            OwnTVIcon(icon, stageAccent.accent, Modifier.size(34.mpx))
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.mpx)) {
            Label(title, StageColors.Muted)
            Label(order)
        }
    }
}

@Composable
private fun Caption(title: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Label(title, StageColors.Muted) }
        Label(value)
    }
}

@Composable
private fun Label(text: String, color: Color = StageColors.Text) {
    Text(text, style = stageText(21, 500), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
