package tv.own.owntv.features.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.ProviderName
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.stage.StagePlaylistMark
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The size of a channel list: the row with its heart is this wide, and the rows are this far apart. */
internal val ChannelRowWidth = 824.mpx
internal val ChannelRowHeight = 78.mpx
internal val ChannelRowGap = 8.mpx

/**
 * A channel in Live TV and in the lists over the player, with its heart beside it.
 *
 * The channel and the heart are two stops of the focus. The arrows to the side go from one to the other here
 * ([rowMove]). Past them the list decides: [onStart] and [onEnd]. Those two need a new press, so a held arrow
 * stops at the channel or the heart and does not run out of the list. [rowModifier] and [heartModifier] take
 * the list's focus requesters, [modifier] the keys that mean the same on both.
 *
 * While the heart has the focus the channel's name is in the accent, so it stays clear whose heart it is.
 * [playing] marks the channel on screen in the lists over the player. [trailing] replaces the time left.
 */
@Composable
internal fun LiveChannelRow(
    channel: ChannelEntity,
    name: ProviderName,
    now: XtEpgEntry?,
    nowMs: Long,
    favorite: Boolean,
    showNumber: Boolean,
    mark: PlaylistMark?,
    onFocus: (RowPart) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    rowModifier: Modifier = Modifier,
    heartModifier: Modifier = Modifier,
    /** Null leaves the heart out. */
    onToggleFavorite: (() -> Unit)?,
    /** The programme's title where the rest of it is not known. */
    nowTitle: String? = null,
    playing: Boolean = false,
    trailing: String? = null,
) {
    val layoutDirection = LocalLayoutDirection.current
    val rowFocus = remember { FocusRequester() }
    val heartFocus = remember { FocusRequester() }
    var onChannel by remember { mutableStateOf(false) }
    var onHeart by remember { mutableStateOf(false) }
    val accent = stageAccent.accent
    val shape = RoundedCornerShape(StageRadii.Row)
    Row(
        modifier.fillMaxWidth().height(ChannelRowHeight).onPreviewKeyEvent { e ->
            val direction = e.key.horizontalDirection(layoutDirection) ?: return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) {
                val again = e.nativeKeyEvent.repeatCount > 0
                when (rowMove(direction, if (onHeart) RowPart.HEART else RowPart.CHANNEL, onToggleFavorite != null)) {
                    RowMove.TO_HEART -> runCatching { heartFocus.requestFocus() }
                    RowMove.TO_CHANNEL -> runCatching { rowFocus.requestFocus() }
                    RowMove.OUT_START -> if (!again) onStart()
                    RowMove.OUT_END -> if (!again) onEnd()
                }
            }
            true
        },
        horizontalArrangement = Arrangement.spacedBy(8.mpx),
    ) {
        StageSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            radius = StageRadii.Row,
            idle = Modifier
                .then(if (onHeart) Modifier.background(StageColors.Raised, shape) else Modifier)
                .then(if (playing) Modifier.stageSelectedBar(accent, 18.mpx) else Modifier),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(rowModifier)
                .focusRequester(rowFocus)
                .onFocusChanged {
                    onChannel = it.hasFocus
                    if (it.hasFocus) onFocus(RowPart.CHANNEL)
                },
        ) {
            val marked = onHeart || playing
            Row(Modifier.fillMaxWidth().padding(end = 20.mpx), verticalAlignment = Alignment.CenterVertically) {
                if (showNumber) ChannelNumber(channel.number, marked) else Spacer(Modifier.width(14.mpx))
                LivePlate(channel.displayLogoUrl, 96.mpx, 60.mpx, StageRadii.Plate)
                Column(Modifier.weight(1f).padding(start = 18.mpx)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name.name, style = stageText(31, 600).copy(lineHeight = 38.mpxSp),
                            color = if (marked) stageAccent.accent else StageColors.Text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        name.tags.forEach { StageTag(it) }
                        if (channel.catchup) OwnTVIcon(OwnTVIcon.REWIND, StageColors.Dim, Modifier.size(22.mpx))
                        mark?.let { StagePlaylistMark(it) }
                    }
                    (now?.title ?: nowTitle)?.let {
                        Text(
                            it, style = stageText(24, 500).copy(lineHeight = 30.mpxSp), color = StageColors.Muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                when {
                    trailing != null -> Text(
                        trailing, style = stageText(24, 500), color = if (playing) stageAccent.accent else StageColors.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                        modifier = Modifier.padding(start = 20.mpx).widthIn(max = 260.mpx),
                    )
                    now != null -> Column(Modifier.padding(start = 20.mpx).width(150.mpx)) {
                        Text(
                            timeLeftInRowText(minutesLeft(now, nowMs)), style = stageText(24, 500).copy(lineHeight = 28.mpxSp),
                            color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(7.mpx))
                        StageProgress(progressOf(now, nowMs), Modifier.fillMaxWidth(), flat = true)
                    }
                }
            }
        }
        if (onToggleFavorite != null) StageHeartCell(
            favorite = favorite,
            label = stringResource(if (favorite) R.string.content_remove_favourite else R.string.content_add_favourite),
            onToggle = onToggleFavorite,
            visible = onChannel || favorite,
            modifier = heartModifier
                .focusRequester(heartFocus)
                .onFocusChanged {
                    onHeart = it.hasFocus
                    if (it.hasFocus) onFocus(RowPart.HEART)
                },
        )
    }
}

/** The number in the middle of its place. Five digits take a wider one, so they do not touch the logo. */
@Composable
private fun ChannelNumber(number: Int?, marked: Boolean) {
    val text = number?.toString().orEmpty()
    Box(Modifier.width(if (text.length > 4) 78.mpx else 56.mpx), contentAlignment = Alignment.Center) {
        Text(
            text, style = stageText(if (text.length > 3) 22 else 24, 500).copy(fontFeatureSettings = "tnum"),
            color = if (marked) stageAccent.accent else StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "31 min left", "4 h left". */
@Composable
private fun timeLeftInRowText(minutes: Long): String = when (val left = timeLeftInRow(minutes)) {
    is TimeLeft.Minutes -> stringResource(R.string.home_time_left, stringResource(R.string.player_duration_minutes, left.minutes))
    is TimeLeft.Hours -> stringResource(R.string.live_hours_left, left.hours)
}

/** What an empty Favorites list says: how a channel gets there. */
@Composable
internal fun NoFavorites(modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 660.mpx), verticalArrangement = Arrangement.spacedBy(14.mpx)) {
        Text(
            stringResource(R.string.live_favorites_empty_title), style = stageText(36, 700), color = StageColors.Text,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(R.string.live_favorites_empty_text), style = stageText(28, 500).copy(lineHeight = 40.mpxSp), color = StageColors.Muted,
            maxLines = 6, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The keys on a channel's row or on its heart, for the hint line. */
@Composable
internal fun channelRowHints(
    part: RowPart,
    favorite: Boolean,
    /** What the arrow towards the start does on the channel, and the one towards the end on the heart. */
    start: String?,
    end: String?,
    back: String,
    hold: String? = null,
    /** What OK does on the channel, where that is not watching it. */
    okOnChannel: String? = null,
): List<Pair<String, String>> {
    val layoutDirection = LocalLayoutDirection.current
    val toStart = HorizontalDirection.START.arrow(layoutDirection)
    val toEnd = HorizontalDirection.END.arrow(layoutDirection)
    val ok = stringResource(R.string.common_ok)
    return if (part == RowPart.CHANNEL) listOfNotNull(
        ok to (okOnChannel ?: stringResource(R.string.content_key_watch)),
        toEnd to stringResource(R.string.live_key_to_heart),
        hold?.let { stringResource(R.string.content_key_hold_ok) to it },
        start?.let { toStart to it },
    ) else listOfNotNull(
        ok to stringResource(if (favorite) R.string.content_remove_favourite else R.string.content_add_favourite),
        end?.let { toEnd to it },
        toStart to back,
    )
}
