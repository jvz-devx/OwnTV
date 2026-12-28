package tv.own.owntv.features.vod

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.intl.Locale
import tv.own.owntv.R
import tv.own.owntv.core.settings.SettingsRepository.SortMode
import tv.own.owntv.core.settings.SettingsRepository.VodViewMode
import tv.own.owntv.features.epg.GuideMenuHost
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StageMenuChoice
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.stage.StageMenuItem
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.theme.mpx

/** The sort orders as the menu lists them, with the line each shows while it is not the current one. */
private val Sorts = listOf(
    Triple(SortMode.PLAYLIST, R.string.content_sort_provider_order, R.string.content_sort_provider_order_hint),
    Triple(SortMode.ALPHA, R.string.settings_sort_alpha, null),
    Triple(SortMode.RATING, R.string.settings_sort_rating, R.string.content_sort_rating_hint),
    Triple(SortMode.DATE_ADDED, R.string.settings_sort_date_added, R.string.content_sort_date_added_hint),
)

/** The view choices, in the order they are drawn. */
internal val VodViews = listOf(VodViewMode.GRID, VodViewMode.LIST)

@Composable
internal fun vodViewLabels(): List<String> = listOf(stringResource(R.string.settings_view_grid), stringResource(R.string.settings_view_list))

/**
 * "A to Z ▾": the order and the view of the list. Favorites and History have an order of their own, so there it
 * shows the view, the only thing left to choose.
 */
@Composable
internal fun VodListTool(sort: SortMode, view: VodViewMode, fixedOrder: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    StageTool(
        text = null,
        icon = if (!fixedOrder) OwnTVIcon.SORT else if (view == VodViewMode.LIST) OwnTVIcon.LIST else OwnTVIcon.GRID,
        value = if (fixedOrder) vodViewLabels()[VodViews.indexOf(view)] else stringResource(Sorts.first { it.first == sort }.second),
        trailingIcon = OwnTVIcon.CHEVRON_DOWN,
        onClick = onClick,
        modifier = modifier,
    )
}

/** The menu of [VodListTool]. It opens on the current order, or on the view where the order is fixed. */
@Composable
internal fun VodListMenu(
    title: String,
    sort: SortMode,
    view: VodViewMode,
    fixedOrder: Boolean,
    x: Float,
    onSort: (SortMode) -> Unit,
    onView: (VodViewMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val locale = Locale.current.platformLocale
    GuideMenuHost(x = x, top = 110.mpx, width = 560.mpx, onDismiss = onDismiss) {
        if (!fixedOrder) {
            StageMenuHeader(title, stringResource(R.string.content_sort_applies_hint))
            Sorts.forEach { (mode, label, hint) ->
                val on = mode == sort
                StageMenuItem(
                    text = stringResource(label), icon = OwnTVIcon.SORT,
                    value = if (on) null else hint?.let { stringResource(it) }, checked = on,
                    onClick = { onSort(mode); onDismiss() },
                    modifier = if (on) Modifier.focusRequester(focus) else Modifier,
                )
            }
        }
        StageGroupLabel(stringResource(R.string.content_menu_group_view).uppercase(locale))
        StageMenuChoice(
            options = vodViewLabels(),
            selected = VodViews.indexOf(view),
            onSelect = { onView(VodViews[it]); onDismiss() },
            focusRequester = focus.takeIf { fixedOrder },
        )
    }
}
