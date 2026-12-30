package tv.own.owntv.features.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.ui.components.ChannelLogoTile
import tv.own.owntv.ui.components.ChannelNamePlate
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii

/**
 * A channel logo in a small frame, transparent unless it would be unreadable ([ChannelLogoTile]); the
 * channel's name in short when it has no logo ([ChannelNamePlate]).
 */
@Composable
fun ChannelPlate(channel: ChannelEntity, modifier: Modifier = Modifier) {
    ChannelLogoTile(
        logoUrl = channel.displayLogoUrl,
        modifier = modifier.clip(RoundedCornerShape(StageRadii.Plate)),
        fill = StageColors.ControlFill,
    ) { ChannelNamePlate(channel.name, Modifier.fillMaxSize()) }
}
