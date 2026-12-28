package tv.own.owntv.features.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.groups.rememberGroupColumnState
import tv.own.owntv.features.live.LiveRailItem

/**
 * The group column of Live TV over the player, for picking the group a Multiview tile gets its channel from.
 * It has the user's own names, order and hidden groups. OK or Right on a group calls [onSelect]. Back and
 * Left leave it without a choice. The focus starts on the group of [currentKey].
 */
@Composable
fun CategoryBrowserOverlay(
    railItems: List<LiveRailItem>,
    railCounts: Map<LiveKey, Int>,
    currentKey: LiveKey?,
    onSelect: (LiveKey) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Before the column, whose search has a Back of its own.
    BackHandler { onDismiss() }
    Box(modifier.fillMaxSize()) {
        OverlayGroupColumn(
            state = rememberGroupColumnState(MediaType.LIVE),
            railItems = railItems,
            railCounts = railCounts,
            openKey = currentKey,
            onEnter = { onSelect(it.key) },
            onStart = onDismiss,
        )
    }
}
