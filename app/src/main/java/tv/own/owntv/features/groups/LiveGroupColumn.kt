package tv.own.owntv.features.groups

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
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.displayLabel
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.shell.components.RailCategoryMenu
import tv.own.owntv.ui.components.InAppToastState
import tv.own.owntv.ui.components.MoveOrderOverlay
import tv.own.owntv.ui.stage.PlaylistMark

/**
 * The shared [GroupColumn] for Live TV's groups (Home, Watch back), wired with CH+/CH− paging, the group
 * menu (favourite, move, hide, lock, restore), the move overlay and the PIN prompts. Moving or editing a
 * group goes through [vm], so it changes the one order shared across Live TV, the guide, Home and Watch back.
 */
@Composable
internal fun LiveGroupColumn(
    title: String,
    vm: LiveViewModel,
    column: GroupColumnState,
    groups: List<LiveRailItem>,
    openKey: LiveKey?,
    counts: Map<LiveKey, Int>,
    onEnterOpen: (LiveKey) -> Unit,
    toast: InAppToastState,
    modifier: Modifier = Modifier,
    /** Null where resting on a group opens nothing (Home). */
    onOpen: ((LiveRailItem) -> Unit)? = null,
    /** Called before the PIN prompt opens when entering a sealed group. */
    onEnterSealed: ((LiveKey) -> Unit)? = null,
    /** What Right does instead of entering the group (Home). */
    onRight: (() -> Unit)? = null,
    /** Handles a PIN prompt opened outside the column (e.g. an Enter PIN button in the list). Return true if handled. */
    onPinClosed: ((key: LiveKey, opened: Boolean) -> Boolean)? = null,
    marks: Map<Long, PlaylistMark> = emptyMap(),
    query: String,
    onQueryChange: ((String) -> Unit)?,
) {
    val lockVm: CategoryLockViewModel = koinViewModel()
    val browseSettings: BrowseSettings = koinInject()
    val chNavEnabled by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()
    val move by vm.categoryMoveState.collectAsStateWithLifecycle()
    val moveTargets by vm.moveTargets.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<LiveRailItem?>(null) }
    /** The group a PIN was asked for on the way in. */
    var openAfterPin by remember { mutableStateOf<LiveKey?>(null) }

    GroupColumn(
        title = title,
        groups = groups,
        openKey = openKey,
        counts = counts,
        state = column,
        onOpen = onOpen,
        onEnter = { item ->
            if (item.sealed) {
                openAfterPin = item.key
                onEnterSealed?.invoke(item.key)
                lockVm.open(MediaType.LIVE, item.key)
            } else onEnterOpen(item.key)
        },
        onMenu = { menuFor = it },
        onRight = onRight,
        marks = marks,
        query = query,
        onQueryChange = onQueryChange,
        modifier = modifier.groupColumnPaging(column, chNavEnabled, chNavUpSkip, chNavDownSkip),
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
        if (onPinClosed?.invoke(key, opened) == true) return@CategoryLockPrompts
        column.release()
        if (opened && entering) onEnterOpen(key)
    }
}
