package tv.own.owntv.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.ui.components.ChannelLogoTile
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * A channel with what is on, as the Favorites page of Library draws it: the logo, the name, and the programme
 * and the time left, on one line with [oneLine] ("Resident Evil · 1 h 23 min left").
 */
@Composable
internal fun OnNowCard(
    channel: ChannelEntity,
    programme: EpgProgrammeEntity?,
    now: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 336.mpx,
    oneLine: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    StageSurface(
        onClick = onClick,
        radius = StageRadii.Row,
        modifier = modifier.size(width, 132.mpx),
        onLongClick = onLongClick,
        focusStyle = StageFocus.FX,
        idle = Modifier.background(StageColors.Ink.copy(alpha = 0.05f), RoundedCornerShape(StageRadii.Row)),
        contentAlignment = Alignment.TopStart,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 18.mpx, vertical = 14.mpx),
            horizontalArrangement = Arrangement.spacedBy(16.mpx),
        ) {
            ChannelPlate(channel, Modifier.size(84.mpx, 60.mpx))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Text(channel.name, style = stageText(22, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (programme != null) {
                    val left = timeLeftText(((programme.stopMs - now).coerceAtLeast(0L) + 59_999L) / 60_000L)
                    val lines = if (oneLine) listOf(programme.title + stringResource(R.string.content_epg_bits_separator) + left) else listOf(programme.title, left)
                    lines.forEach { Text(it, style = stageText(18, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Spacer(Modifier.height(8.mpx))
                    StageProgress(OnNow(programme.title, programme.startMs, programme.stopMs).progress(now), Modifier.fillMaxWidth(), flat = true)
                }
            }
        }
    }
}

/**
 * A channel logo in a small frame, transparent unless it would be unreadable ([ChannelLogoTile]); the
 * channel's number or initial when it has no logo.
 */
@Composable
fun ChannelPlate(channel: ChannelEntity, modifier: Modifier = Modifier) {
    ChannelLogoTile(
        logoUrl = channel.displayLogoUrl,
        modifier = modifier.clip(RoundedCornerShape(StageRadii.Plate)),
        fill = StageColors.ControlFill,
    ) { ChannelInitial(channel, 26) }
}
