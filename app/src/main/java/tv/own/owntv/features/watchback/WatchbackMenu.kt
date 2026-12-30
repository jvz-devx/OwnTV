package tv.own.owntv.features.watchback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.features.epg.EpgViewModel
import tv.own.owntv.features.epg.guideProgrammeActions
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.focusWhenThere
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.format.rememberBestDateFormatter
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption

private const val MOST_TEXT = 700

/** Holding OK on a program: the whole text, and what else there is to do with it. */
@Composable
internal fun WatchbackMenu(
    vm: EpgViewModel,
    channel: WatchbackChannel,
    programme: EpgProgrammeEntity,
    now: Long,
    onPlay: () -> Unit,
    onWatchLive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusWhenThere(focus) }
    val time = rememberSystemTimeFormatter()
    val day = rememberBestDateFormatter("EEEdMMM")
    val actions = guideProgrammeActions(
        vm, channel.channel, programme, now,
        onWatch = onWatchLive, onPlayFromStart = onPlay, onPickEpg = {}, onEpgOffset = {}, autoMatch = false,
    )
    // One that is over comes from the past of the channel, one that is on now is recorded as it goes.
    val record = actions.onRecordFromCatchup ?: actions.onRecord
    StagePopup(
        onDismiss = onDismiss,
        // It opens under a key that is still down.
        modifier = Modifier.longPressMenuGuard(),
        title = programme.title,
        eyebrow = listOf(
            channel.name, day(programme.startMs),
            stringResource(R.string.content_live_time_range_plain, time(programme.startMs), time(programme.stopMs)),
        ).joinToString(" · "),
        // The popup has room for this much above what can be chosen.
        body = descriptionOf(vm, programme)?.let { if (it.length > MOST_TEXT) it.take(MOST_TEXT).trimEnd() + "…" else it },
    ) {
        StagePopupOption(
            title = stringResource(R.string.content_epg_watch_start), onClick = onPlay, modifier = Modifier.focusRequester(focus),
            leading = { StagePopupIcon(OwnTVIcon.PLAY) },
        )
        StagePopupOption(
            title = actions.recordLabel, enabled = record != null, onClick = { record?.invoke(); onDismiss() },
            leading = { StagePopupIcon(OwnTVIcon.REC) },
        )
        StagePopupOption(title = stringResource(R.string.content_epg_watch_channel), onClick = onWatchLive, leading = { StagePopupIcon(OwnTVIcon.LIVE_TV) })
    }
}
