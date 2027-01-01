package tv.own.owntv.features.vod

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ContentOrderEntity
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.ContentMenu
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.customize.MoveToCategoryDialog
import tv.own.owntv.features.shell.components.DetailsAction
import tv.own.owntv.features.shell.components.MediaDetailsScreen
import tv.own.owntv.features.shell.components.MediaDetailsUi
import tv.own.owntv.features.shell.components.VodGroupDetails
import tv.own.owntv.features.shell.components.VodGroupLibrary
import tv.own.owntv.features.shell.components.VodGroupOrganise
import tv.own.owntv.features.shell.components.VodGroupWatch
import tv.own.owntv.features.shell.components.VodOptionsMenu
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.FAVOURITE_ACTION
import tv.own.owntv.ui.components.InAppToastState
import tv.own.owntv.ui.components.MenuAction
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.SetTmdbNameDialog
import tv.own.owntv.ui.components.TextInputDialog
import tv.own.owntv.ui.components.TrailerPlayerScreen
import tv.own.owntv.ui.components.rememberFavouriteToast
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.PosterSpot

/** What differs between Movies and Series in [VodBrowse]. */
internal class VodKind<T : Any>(
    val type: MediaType,
    val menu: ContentMenu,
    val icon: OwnTVIcon,
    /** What a missing poster of a title is looked up with. */
    val poster: (title: T) -> PosterTitle,
    /** A title with what TMDB knows of it, for the line above the posters. */
    val info: (title: T, meta: MetadataCacheEntity?, tmdbWins: Boolean) -> VodTitleInfo,
    /** The same for its details page. */
    val details: @Composable (title: T, meta: MetadataCacheEntity?, tmdbWins: Boolean) -> MediaDetailsUi,
    /** The buttons of the details page. The favourite goes behind the first, the trailer behind the last. */
    val pageActions: @Composable (title: T, close: () -> Unit) -> List<DetailsAction>,
    /** What the menu of a title has besides the actions both have. */
    val menuActions: @Composable (title: T, close: () -> Unit) -> List<MenuAction>,
    /** The keys of [menuActions] that can do nothing for this title now. */
    val disabledActions: @Composable (title: T) -> Set<String> = { emptySet() },
) {
    val series get() = type == MediaType.SERIES
}

/** A window over the list. One at a time: each closes the one before it. */
internal sealed interface VodWindow<out T> {
    data object ListMenu : VodWindow<Nothing>
    data class Menu<T>(val title: T) : VodWindow<T>

    /** [poster] is that of the card it was opened from. It flies to the page, but only the first time: not after a trailer. */
    data class Details<T>(val title: T, val poster: PosterSpot? = null, val fliesIn: Boolean = true) : VodWindow<T>

    /** [back] is the page the trailer was started from, which comes back after it. */
    data class Trailer<T>(val video: String, val name: String, val back: VodWindow<T>?) : VodWindow<T>
    data class TmdbName<T>(val title: T) : VodWindow<T>
    data class MoveTo<T>(val title: T, val from: String, val fromName: String?, val naming: Boolean = false) : VodWindow<T>
}

/** The windows of a title: its menu, its details page and what those open. */
@Composable
internal fun <T : Any> VodTitleWindows(
    vm: VodBrowseModel<T>,
    kind: VodKind<T>,
    window: VodWindow<T>,
    openGroup: LiveKey,
    openGroupName: String?,
    categoryName: (Long) -> String?,
    toast: InAppToastState,
    /** Off on the page of a show, which is in no group to move or hide it in. */
    organise: Boolean = true,
    onWindow: (VodWindow<T>?) -> Unit,
) {
    val selected by vm.selectedTitle.collectAsStateWithLifecycle()
    val selectedMeta by vm.selectedMeta.collectAsStateWithLifecycle()
    val mode by vm.metadataMode.collectAsStateWithLifecycle()
    val favourites by vm.favoriteIds.collectAsStateWithLifecycle()
    val close = { onWindow(null) }
    val sayFavourite = rememberFavouriteToast(toast)
    val researching = stringResource(R.string.content_researching_tmdb)
    val shownTitles = rememberShownTitles()

    when (window) {
        VodWindow.ListMenu -> Unit
        is VodWindow.Menu -> {
            val title = window.title
            val card = vm.card(title)
            val name = shownTitles.of(card.name)
            val meta = selectedMeta?.takeIf { it.titleId == card.id }?.cache
            val trailer = meta?.trailerKey?.takeIf { mode.enrich }
            val refetching = stringResource(R.string.content_refetching_tmdb)
            val inHistory by produceState(openGroup == LiveKey.History, card.id) { value = vm.isInHistory(title) }
            val posters by vm.cachedPosters.collectAsStateWithLifecycle()
            val origin = when (openGroup) {
                is LiveKey.Folder -> vm.folderKey(openGroup.id)
                is LiveKey.Custom -> openGroup.id
                LiveKey.Favorites -> ContentOrderEntity.FAV_CONTEXT
                else -> null
            }
            val canMove = organise && (openGroup is LiveKey.Folder || openGroup is LiveKey.Custom || openGroup == LiveKey.Favorites)
            val actions = buildList {
                add(MenuAction("play_trailer", stringResource(R.string.content_play_trailer), OwnTVIcon.PLAY_CIRCLE, group = VodGroupWatch) {
                    trailer?.let { onWindow(VodWindow.Trailer(it, name, back = null)) }
                })
                add(MenuAction(FAVOURITE_ACTION, stringResource(if (card.id in favourites) R.string.content_remove_favourite else R.string.content_add_favourite), OwnTVIcon.FAVORITE, group = VodGroupLibrary) {
                    sayFavourite(name, card.id !in favourites); vm.toggleFavorite(title); close()
                })
                add(MenuAction("remove_history", stringResource(R.string.content_remove_history), OwnTVIcon.HISTORY, group = VodGroupLibrary) {
                    vm.removeFromHistory(card.id); close()
                })
                if (canMove) {
                    add(MenuAction("move", stringResource(R.string.content_move), OwnTVIcon.MOVE, group = VodGroupOrganise) { close(); vm.enterMoveMode(title, openGroup) })
                    add(MenuAction("move_to_category", stringResource(R.string.content_move_to_category), OwnTVIcon.FOLDER, group = VodGroupOrganise) {
                        onWindow(origin?.let { VodWindow.MoveTo(title, it, openGroupName) })
                    })
                }
                if (organise) add(MenuAction("hide", stringResource(R.string.common_hide), OwnTVIcon.EYE_OFF, group = VodGroupOrganise) { vm.hide(title); close() })
                add(MenuAction("tmdb_details", stringResource(if (kind.series) R.string.content_series_details else R.string.content_movie_details), OwnTVIcon.INFO, group = VodGroupDetails) {
                    onWindow(VodWindow.Details(title))
                })
                if (mode.enrich) {
                    add(MenuAction("refetch_tmdb", stringResource(R.string.content_refetch_tmdb), OwnTVIcon.REFRESH, group = VodGroupDetails) {
                        toast.show(refetching); vm.refetchMeta(title); close()
                    })
                    add(MenuAction("set_tmdb_name", stringResource(R.string.content_set_tmdb_name), OwnTVIcon.PENCIL, group = VodGroupDetails) { onWindow(VodWindow.TmdbName(title)) })
                }
                addAll(kind.menuActions(title, close))
            }
            VodOptionsMenu(
                title = name,
                subtitle = listOfNotNull(card.year?.toString(), card.categoryId?.let(categoryName)).joinToString(" · ").ifBlank { null },
                posterUrl = posters[card.id] ?: card.posterUrl?.takeIf { it.isNotBlank() },
                posterTitle = kind.poster(title),
                x = 1320f,
                menu = kind.menu,
                actions = actions,
                disabled = kind.disabledActions(title) + setOfNotNull(
                    "play_trailer".takeIf { trailer == null },
                    "remove_history".takeIf { !inHistory },
                ),
                onDismiss = close,
            )
        }

        is VodWindow.Details -> {
            // The list may have filled in this title since the page was opened: a plot asked for separately.
            val title = selected?.takeIf { vm.card(it).id == vm.card(window.title).id } ?: window.title
            val card = vm.card(title)
            val name = shownTitles.of(card.name)
            val meta = selectedMeta?.takeIf { it.titleId == card.id }?.cache
            val favourite = card.id in favourites
            val own = kind.pageActions(title, close)
            val heart = DetailsAction(stringResource(if (favourite) R.string.content_favorited else R.string.content_favorite), OwnTVIcon.FAVORITE, iconFilled = favourite) {
                sayFavourite(name, !favourite); vm.toggleFavorite(title)
            }
            val trailer = meta?.trailerKey?.takeIf { mode.enrich }?.let { video ->
                DetailsAction(stringResource(R.string.home_trending_trailer), OwnTVIcon.PLAY_CIRCLE) { onWindow(VodWindow.Trailer(video, name, back = window.copy(fliesIn = false))) }
            }
            MediaDetailsScreen(
                details = kind.details(title, meta, mode.tmdbWins),
                onExit = close,
                actions = own.take(1) + heart + own.drop(1) + listOfNotNull(trailer),
                from = window.poster,
                fliesIn = window.fliesIn,
            )
        }

        is VodWindow.Trailer -> TrailerPlayerScreen(videoKey = window.video, title = window.name, onExit = { onWindow(window.back) })

        is VodWindow.TmdbName -> {
            var prefill by remember(window) { mutableStateOf<TmdbNamePrefill?>(null) }
            LaunchedEffect(window) { prefill = vm.tmdbNamePrefill(window.title) }
            prefill?.let { p ->
                SetTmdbNameDialog(
                    initialTitle = p.title,
                    initialYear = p.year,
                    hasOverride = p.hasOverride,
                    onSave = { name, year -> vm.setTmdbName(window.title, name, year); toast.show(researching); close() },
                    onClear = { vm.clearTmdbName(window.title); toast.show(researching); close() },
                    onDismiss = close,
                )
            }
        }

        is VodWindow.MoveTo -> if (window.naming) {
            TextInputDialog(
                title = stringResource(R.string.settings_customize_new_category_title),
                hint = stringResource(R.string.settings_customize_new_category_description),
                confirmLabel = stringResource(R.string.common_create),
                allowBlank = false,
                onConfirm = { vm.createCustomCategory(it); onWindow(window.copy(naming = false)) },
                onDismiss = { onWindow(window.copy(naming = false)) },
            )
        } else {
            val targets by vm.moveTargets.collectAsStateWithLifecycle()
            MoveToCategoryDialog(
                moveTargets = targets.filterNot { it.id == window.from },
                originName = window.fromName ?: stringResource(R.string.settings_customize_this_category),
                onNewCategory = { onWindow(window.copy(naming = true)) },
                onMove = { target, keep ->
                    vm.moveToCategory(vm.customizeKey(window.title), vm.card(window.title).id, window.from, target, keep)
                    close()
                },
                onDismiss = close,
            )
        }
    }
}
