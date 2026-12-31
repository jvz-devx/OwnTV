package tv.own.owntv.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.categorylock.CategoryLockPrompts
import tv.own.owntv.features.categorylock.CategoryLockViewModel
import tv.own.owntv.features.groups.GroupColumn
import tv.own.owntv.features.groups.GroupColumnState
import tv.own.owntv.features.groups.groupColumnPaging
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.displayLabel
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.shell.components.RailCategoryMenu
import tv.own.owntv.ui.components.InAppToastState
import tv.own.owntv.ui.components.MoveOrderOverlay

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
    val lockVm: CategoryLockViewModel = koinViewModel()
    val browseSettings: BrowseSettings = koinInject()
    val chNavEnabled by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()
    val counts = if (counted) vm.railCounts.collectAsStateWithLifecycle().value else emptyMap()
    val query by vm.categoryQuery.collectAsStateWithLifecycle()
    val move by vm.categoryMoveState.collectAsStateWithLifecycle()
    val moveTargets by vm.moveTargets.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<LiveRailItem?>(null) }
    /** The group a PIN was asked for on the way in. */
    var openAfterPin by remember { mutableStateOf<LiveKey?>(null) }

    GroupColumn(
        title = stringResource(R.string.common_nav_home),
        groups = groups,
        openKey = null,
        counts = counts,
        state = column,
        onEnter = { item ->
            if (item.sealed) {
                openAfterPin = item.key
                lockVm.open(MediaType.LIVE, item.key)
            } else onOpenGroup(item.key)
        },
        onMenu = { menuFor = it },
        onRight = onRight,
        query = query,
        onQueryChange = vm::setCategoryQuery,
        modifier = Modifier.groupColumnPaging(column, chNavEnabled, chNavUpSkip, chNavDownSkip),
    )

    // The menu and the move list are windows over the column. Once both are gone the focus is on the row they
    // came from. A PIN prompt that follows them does this itself.
    val busy = menuFor != null || move != null
    var wasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) wasBusy = true
        else if (wasBusy) {
            wasBusy = false
            withFrameNanos { }
            if (!lockVm.prompting) column.release()
        }
    }
    // Gone in the same frame the move list opens, so two popups never hold the focus at once.
    LaunchedEffect(move != null) { if (move != null) menuFor = null }
    move?.let {
        MoveOrderOverlay(
            title = stringResource(R.string.content_move),
            itemNames = it.items,
            activeIndex = it.activeIndex,
            onMove = vm::moveCategory,
            onCommit = vm::commitCategoryMove,
            onCancel = vm::cancelCategoryMove,
        )
    }
    menuFor?.takeIf { move == null }?.let { item ->
        RailCategoryMenu(
            item, ProviderTags.parse(item.displayLabel()).name, vm::categoryRestorePlan,
            onHide = vm::hideCategory, onMove = vm::enterCategoryMoveMode, onRestore = vm::restoreCategory,
            onToggleLock = { lockVm.toggleLock(MediaType.LIVE, it) },
            onSealedAction = { key, action -> lockVm.open(MediaType.LIVE, key, action) },
            linkTargets = moveTargets, onNewCategory = vm::createCustomCategory, onLinkFolder = vm::linkFolder,
            onToggleFavourite = vm::toggleFavouriteGroup, toast = toast,
            onClose = { menuFor = null },
        )
    }
    CategoryLockPrompts(
        MediaType.LIVE,
        onAction = { key, action -> action.run(key, vm::hideCategory, vm::enterCategoryMoveMode, vm::restoreCategory) },
    ) { key, opened ->
        val entering = openAfterPin == key
        openAfterPin = null
        column.release()
        if (opened && entering) onOpenGroup(key)
    }
}
