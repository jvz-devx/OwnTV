package tv.own.owntv.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.own.owntv.R
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.groups.GroupColumnState
import tv.own.owntv.features.groups.LiveGroupColumn
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.ui.components.InAppToastState

/**
 * The groups of Live TV beside Home. None of them is open here: OK goes to the group in Live TV ([onOpenGroup]),
 * Right goes back to the page ([onRight]). The menu of a group, moving it and its PIN are those of Live TV.
 * [counted] waits with the numbers behind the groups, a heavy read, until Home itself is there.
 */
@Composable
internal fun HomeGroupColumn(
    vm: LiveViewModel,
    column: GroupColumnState,
    groups: List<LiveRailItem>,
    counted: Boolean,
    onOpenGroup: (LiveKey) -> Unit,
    onRight: () -> Unit,
    toast: InAppToastState,
) {
    val counts = if (counted) vm.railCounts.collectAsStateWithLifecycle().value else emptyMap()
    val query by vm.categoryQuery.collectAsStateWithLifecycle()
    LiveGroupColumn(
        title = stringResource(R.string.common_nav_home),
        vm = vm,
        column = column,
        groups = groups,
        openKey = null,
        counts = counts,
        onEnterOpen = onOpenGroup,
        onRight = onRight,
        query = query,
        onQueryChange = vm::setCategoryQuery,
        toast = toast,
    )
}
