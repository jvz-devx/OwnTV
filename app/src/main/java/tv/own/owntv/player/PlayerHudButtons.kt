package tv.own.owntv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.ui.components.OwnTVIcon

/** One control of the player, as the row of buttons or the More panel shows it. */
internal class HudButton(
    val action: HudAction,
    val label: String,
    val icon: OwnTVIcon,
    /** What OK does, for the line of key hints. */
    val hint: String = label,
    /** The current setting, on the right in the More panel. */
    val value: String? = null,
    /** On right now: a running timer, the open info, a picked quality. */
    val active: Boolean = false,
    /** The longest label this button can get, so the row does not reflow when it changes. */
    val longestLabel: String = label,
    /** The More panel stays open, for what is pressed more than once. */
    val staysOpen: Boolean = false,
    /** OK held, in the More panel. In the row a held OK opens that panel. */
    val onHold: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

/** What the controls call. A null one has no button: the channel, the film or the settings do not offer it. */
internal class HudCalls(
    val open: (HudDialog) -> Unit,
    val favourite: (() -> Unit)? = null,
    val goLive: (() -> Unit)? = null,
    val fromStart: (() -> Unit)? = null,
    val channels: (() -> Unit)? = null,
    val rewindLive: (() -> Unit)? = null,
    val forwardLive: (() -> Unit)? = null,
    val catchUp: (() -> Unit)? = null,
    val previousChannel: (() -> Unit)? = null,
    val otherChannels: (() -> Unit)? = null,
    val hasSources: Boolean = false,
    val engine: (() -> Unit)? = null,
    val pip: (() -> Unit)? = null,
    val audioOnly: (() -> Unit)? = null,
    val multiview: (() -> Unit)? = null,
    val record: (() -> Unit)? = null,
    val info: () -> Unit,
    val report: () -> Unit,
)

/** What the controls show about themselves. */
internal class HudShown(
    val favorite: Boolean,
    val isLive: Boolean,
    val timeshifting: Boolean,
    val catchUpIsArchive: Boolean,
    val otherChannelsCount: Int,
    val onExo: Boolean,
    val recording: Boolean,
    val infoOn: Boolean,
)

/** Every control there is for what plays now, by action. Which go where is [splitHudActions]' business. */
@Composable
internal fun hudButtons(player: PlaybackEngine, calls: HudCalls, shown: HudShown): Map<HudAction, HudButton> {
    val nav by player.nav.collectAsStateWithLifecycle()
    val volume by player.volume.collectAsStateWithLifecycle()
    val speed by player.speed.collectAsStateWithLifecycle()
    val zoomMode by player.zoomMode.collectAsStateWithLifecycle()
    val seekStep by player.seekStepMs.collectAsStateWithLifecycle()
    val qualities by player.videoQualities.collectAsStateWithLifecycle()
    val qualityPick by player.videoQualityPick.collectAsStateWithLifecycle()
    val subCount by player.subCount.collectAsStateWithLifecycle()
    val audioCount by player.audioCount.collectAsStateWithLifecycle()
    // Only whether one runs: the countdown itself ticks every second, and the buttons must not.
    val sleepLeft = koinInject<SleepTimer>().remainingMs.collectAsStateWithLifecycle()
    val sleepRunning by remember { derivedStateOf { sleepLeft.value != null } }

    val buttons = mutableListOf<HudButton>()
    val play = stringResource(R.string.content_play)
    val pause = stringResource(R.string.home_trending_pause)
    val playing = rememberPlayRequested(player)
    buttons += HudButton(
        HudAction.PLAY_PAUSE, if (playing) pause else play, if (playing) OwnTVIcon.PAUSE else OwnTVIcon.PLAY,
        longestLabel = if (pause.length > play.length) pause else play,
    ) { player.togglePlayPause() }
    calls.favourite?.let { toggle ->
        val add = stringResource(R.string.content_epg_add_favourite)
        buttons += HudButton(
            HudAction.FAVOURITE,
            label = if (shown.favorite) stringResource(R.string.player_tool_favorite) else add,
            icon = OwnTVIcon.FAVORITE,
            hint = if (shown.favorite) stringResource(R.string.content_epg_remove_favourite) else add,
            active = shown.favorite, longestLabel = add, onClick = toggle,
        )
    }
    calls.goLive?.let { buttons += HudButton(HudAction.GO_LIVE, stringResource(R.string.player_go_live), OwnTVIcon.LIVE_DOT, onClick = it) }
    calls.fromStart?.let {
        buttons += HudButton(
            HudAction.FROM_START, stringResource(R.string.player_bar_from_start), OwnTVIcon.SKIP_PREVIOUS,
            hint = stringResource(R.string.content_play_from_start), onClick = it,
        )
    }
    calls.channels?.let {
        buttons += HudButton(
            HudAction.CHANNELS, stringResource(R.string.content_channel_overlay_title), OwnTVIcon.LIST,
            hint = stringResource(R.string.player_hint_channels), onClick = it,
        )
    }

    // A live channel rewinds into its archive or its saved copy; anything else seeks in the file.
    val rewind = calls.rewindLive ?: if (shown.isLive) null else ({ player.seekBy(-seekStep) })
    val forward = when {
        calls.rewindLive != null -> calls.forwardLive?.takeIf { shown.timeshifting }
        shown.isLive -> null
        else -> ({ player.seekBy(seekStep) })
    }
    rewind?.let { buttons += HudButton(HudAction.REWIND, stringResource(R.string.settings_remote_button_rewind), OwnTVIcon.REWIND, staysOpen = true, onClick = it) }
    forward?.let { buttons += HudButton(HudAction.FORWARD, stringResource(R.string.player_skip_forward), OwnTVIcon.FORWARD, staysOpen = true, onClick = it) }
    if (nav.hasPrev) buttons += HudButton(HudAction.PREVIOUS_ITEM, stringResource(R.string.settings_remote_button_previous), OwnTVIcon.SKIP_PREVIOUS) { player.previous() }
    if (nav.hasNext) buttons += HudButton(HudAction.NEXT_ITEM, stringResource(R.string.settings_remote_button_next), OwnTVIcon.SKIP_NEXT) { player.next() }

    buttons += HudButton(HudAction.VOLUME, stringResource(R.string.player_tool_volume), volumeIcon(volume), value = stringResource(R.string.player_percent, volume)) { calls.open(HudDialog.VOLUME) }
    buttons += HudButton(HudAction.SPEED, stringResource(R.string.player_tool_speed), OwnTVIcon.CLOCK, value = formatSpeed(speed), active = speed != 1.0) { calls.open(HudDialog.SPEED) }
    buttons += HudButton(
        HudAction.SUBTITLES, stringResource(R.string.player_tool_subtitles), OwnTVIcon.SUBTITLE,
        hint = stringResource(R.string.player_hint_subtitles),
        value = subCount.takeIf { it > 0 }?.let { stringResource(R.string.common_number_grouped, it) },
    ) { calls.open(HudDialog.SUBS) }
    buttons += HudButton(
        HudAction.AUDIO, stringResource(R.string.player_tool_audio), OwnTVIcon.AUDIO,
        hint = stringResource(R.string.player_hint_audio),
        value = audioCount.takeIf { it > 1 }?.let { stringResource(R.string.common_number_grouped, it) },
    ) { calls.open(HudDialog.AUDIO) }
    calls.catchUp?.let {
        buttons += HudButton(HudAction.CATCH_UP, stringResource(if (shown.catchUpIsArchive) R.string.content_channel_archive else R.string.player_tool_catchup), OwnTVIcon.CATCHUP, onClick = it)
    }
    calls.previousChannel?.let { buttons += HudButton(HudAction.PREVIOUS_CHANNEL, stringResource(R.string.player_previous_channel), OwnTVIcon.HISTORY, onClick = it) }
    calls.otherChannels?.let {
        buttons += HudButton(HudAction.OTHER_CHANNELS, stringResource(R.string.sports_other_channels), OwnTVIcon.SPORTS, value = stringResource(R.string.common_number_grouped, shown.otherChannelsCount), onClick = it)
    }
    if (calls.hasSources) buttons += HudButton(HudAction.SOURCES, stringResource(R.string.player_tool_sources), OwnTVIcon.PLAYLIST) { calls.open(HudDialog.SOURCES) }
    calls.engine?.let {
        buttons += HudButton(HudAction.ENGINE, stringResource(R.string.player_tool_engine), OwnTVIcon.SWAP, value = stringResource(if (shown.onExo) R.string.player_engine_exo else R.string.player_engine_mpv), onClick = it)
    }
    // A press steps to the next mode and the row says where it landed; OK held opens the whole list.
    buttons += HudButton(
        HudAction.ASPECT, stringResource(R.string.player_tool_aspect), OwnTVIcon.ASPECT,
        value = stringResource(zoomMode.labelRes), active = zoomMode != ZoomMode.FIT, staysOpen = true,
        onHold = { calls.open(HudDialog.ZOOM) },
    ) { player.setZoomModeByUser(ZoomMode.entries[(zoomMode.ordinal + 1) % ZoomMode.entries.size]) }
    if (qualities.isNotEmpty()) {
        buttons += HudButton(
            HudAction.QUALITY, stringResource(R.string.player_tool_quality), OwnTVIcon.VIDEO, active = qualityPick != null,
            value = qualityPick?.let { stringResource(R.string.settings_video_quality_lines, it) } ?: stringResource(R.string.settings_auto),
        ) { calls.open(HudDialog.QUALITY) }
    }
    calls.pip?.let { buttons += HudButton(HudAction.MINI_PLAYER, stringResource(R.string.player_bar_mini), OwnTVIcon.PIP, onClick = it) }
    calls.audioOnly?.let { buttons += HudButton(HudAction.AUDIO_ONLY, stringResource(R.string.player_tool_audio_only), OwnTVIcon.HEADPHONES, onClick = it) }
    calls.multiview?.let { buttons += HudButton(HudAction.MULTIVIEW, stringResource(R.string.multiview_button), OwnTVIcon.MULTIVIEW, onClick = it) }
    calls.record?.let {
        buttons += HudButton(HudAction.RECORD, stringResource(if (shown.recording) R.string.recording_stop else R.string.recording_record), OwnTVIcon.REC, active = shown.recording, onClick = it)
    }
    buttons += HudButton(HudAction.SLEEP_TIMER, stringResource(R.string.player_sleep_timer), OwnTVIcon.BEDTIME, active = sleepRunning) { calls.open(HudDialog.SLEEP_TIMER) }
    buttons += HudButton(HudAction.INFO, stringResource(R.string.player_bar_stream_info), OwnTVIcon.INFO, active = shown.infoOn, onClick = calls.info)
    // Only while the info is open: a report is about what it shows.
    if (shown.infoOn) buttons += HudButton(HudAction.REPORT, stringResource(R.string.player_bar_report), OwnTVIcon.SHARE, onClick = calls.report)
    return buttons.associateBy { it.action }
}

private fun volumeIcon(volume: Int): OwnTVIcon = when {
    volume == 0 -> OwnTVIcon.VOLUME_MUTE
    volume < 50 -> OwnTVIcon.VOLUME_LOW
    else -> OwnTVIcon.VOLUME_HIGH
}
