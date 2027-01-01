package tv.own.owntv.features.home

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.download.DownloadDestination
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.core.metadata.MetadataCast
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.model.ContentMenu
import tv.own.owntv.features.epg.GuideMenuHost
import tv.own.owntv.features.movies.MovieViewModel
import tv.own.owntv.features.series.SeriesViewModel
import tv.own.owntv.features.settings.ConfirmDialog
import tv.own.owntv.features.shell.components.MediaDetailsScreen
import tv.own.owntv.features.shell.components.MediaDetailsUi
import tv.own.owntv.features.shell.components.VodGroupDetails
import tv.own.owntv.features.shell.components.VodGroupLibrary
import tv.own.owntv.features.shell.components.VodGroupWatch
import tv.own.owntv.features.shell.components.VodOptionsMenu
import tv.own.owntv.ui.components.FAVOURITE_ACTION
import tv.own.owntv.ui.components.InAppToastState
import tv.own.owntv.ui.components.MenuAction
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.TrailerPlayerScreen
import tv.own.owntv.ui.components.arranged
import tv.own.owntv.ui.components.favouriteFirst
import tv.own.owntv.ui.components.rememberFavouriteToast
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.stage.StageMenuItem
import tv.own.owntv.ui.theme.mpx

/** Where the menus of Home stand, in the 1920 of the screen: at the end, beside most of what they are for. */
private const val MENU_X = 1300f

/**
 * The menu of a channel on Home, in the order the user gave the Live TV menu. It has what can be done from here;
 * the rest is on the channel in Live TV. [onDetails] is null where the program page cannot be opened.
 */
@Composable
internal fun HomeChannelMenu(
    channel: ChannelEntity,
    onNow: OnNow?,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onDetails: (() -> Unit)?,
    onHide: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val locale = Locale.current.platformLocale
    val groups = listOf(R.string.content_menu_group_channel, R.string.content_menu_group_details).map { stringResource(it).uppercase(locale) }
    val actions = buildList {
        add(MenuAction(FAVOURITE_ACTION, stringResource(if (favorite) R.string.content_remove_favourite else R.string.content_add_favourite), OwnTVIcon.FAVORITE, group = 0, onClick = onFavorite))
        add(MenuAction("hide", stringResource(R.string.content_hide_channel), OwnTVIcon.EYE_OFF, group = 0, onClick = onHide))
        if (onDetails != null) add(MenuAction("programme_details", stringResource(R.string.content_programme_details), OwnTVIcon.INFO, group = 1, onClick = onDetails))
    }
    GuideMenuHost(x = MENU_X, top = 64.mpx, width = 540.mpx, onDismiss = onDismiss) {
        StageMenuHeader(title = channel.shownName(), subtitle = onNow?.title, leading = { ChannelPlate(channel, Modifier.size(84.mpx, 60.mpx)) })
        val menu = arranged(ContentMenu.LIVE, actions).favouriteFirst()
        var group: Int? = null
        val first = menu.actions.indexOfFirst { it.key == FAVOURITE_ACTION }.coerceAtLeast(0)
        menu.actions.forEachIndexed { i, action ->
            if (menu.headings && action.key != FAVOURITE_ACTION) {
                if (action.group != group) StageGroupLabel(groups[action.group])
                group = action.group
            }
            StageMenuItem(
                text = action.label, icon = action.icon, iconFilled = action.key == FAVOURITE_ACTION && favorite,
                onClick = action.onClick, modifier = if (i == first) Modifier.focusRequester(focus) else Modifier,
            )
        }
    }
}

/** What is open over Home for a title of Trending or another TMDB list. */
@Stable
internal class HomeTitlePages {
    var menu by mutableStateOf<TrendingHomeItem?>(null)
    var trailer by mutableStateOf<TrendingHomeItem?>(null)
    var details by mutableStateOf<Details?>(null)
    val open: Boolean get() = menu != null || trailer != null || details != null

    class Details(val item: TrendingHomeItem, val metadata: MetadataCacheEntity?, val tmdbWins: Boolean)
}

/** The menu of a title of Trending or another TMDB list, and the trailer and the details it opens. */
@Composable
internal fun HomeTitlePages(
    pages: HomeTitlePages,
    vm: HomeViewModel,
    movieVm: MovieViewModel,
    seriesVm: SeriesViewModel,
    favorite: (TrendingHomeItem) -> Boolean,
    toast: InAppToastState,
    onAllVersions: (TrendingHomeItem) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sayFavourite = rememberFavouriteToast(toast)
    val downloads by movieVm.downloadStates.collectAsStateWithLifecycle()
    val alreadyDownloaded = stringResource(R.string.content_already_downloaded)
    val unavailable = stringResource(R.string.home_trending_unavailable)

    pages.trailer?.let { TrailerPlayerScreen(videoKey = it.snapshot.trailerKey.orEmpty(), title = it.snapshot.localizedTitle) { pages.trailer = null } }
    pages.details?.let { MediaDetailsScreen(details = it.item.toDetailsUi(it.metadata, it.tmdbWins), onExit = { pages.details = null }) }
    pages.menu?.let { item ->
        val isMovie = item is TrendingHomeItem.Movie
        val title = item.snapshot.localizedTitle
        val isFavorite = favorite(item)
        val actions = buildList {
            if (!item.snapshot.trailerKey.isNullOrBlank()) {
                add(MenuAction("play_trailer", stringResource(R.string.content_play_trailer), OwnTVIcon.PLAY_CIRCLE, group = VodGroupWatch) {
                    pages.menu = null
                    pages.trailer = item
                })
            }
            add(MenuAction(FAVOURITE_ACTION, stringResource(if (isFavorite) R.string.content_remove_favourite else R.string.content_add_favourite), OwnTVIcon.FAVORITE, group = VodGroupLibrary) {
                sayFavourite(title, !isFavorite)
                vm.toggleTrendingFavorite(item)
                pages.menu = null
            })
            add(MenuAction("download", stringResource(if (isMovie) R.string.content_download else R.string.content_download_all_episodes), OwnTVIcon.DOWNLOADS, group = VodGroupLibrary) {
                pages.menu = null
                when (item) {
                    is TrendingHomeItem.Movie -> if (downloads[item.movie.id] != null) toast.show(alreadyDownloaded) else movieVm.download(item.movie)
                    is TrendingHomeItem.Series -> seriesVm.askBulkDownload(item.series, null)
                }
            })
            add(MenuAction("tmdb_details", stringResource(if (isMovie) R.string.content_movie_details else R.string.content_series_details), OwnTVIcon.INFO, group = VodGroupDetails) {
                pages.menu = null
                scope.launch {
                    val current = vm.revalidateTrendingItem(item) ?: return@launch toast.show(unavailable)
                    val found = vm.resolveTrendingDetails(current)
                    pages.details = HomeTitlePages.Details(current, found.cache, found.tmdbWins)
                }
            })
            // The user's menu order does not know this one, so it comes last wherever it is put.
            add(MenuAction("all_versions", stringResource(R.string.home_trending_all_versions), OwnTVIcon.LAYERS, group = VodGroupDetails) {
                pages.menu = null
                onAllVersions(item)
            })
        }
        VodOptionsMenu(
            title = title, subtitle = null, posterUrl = item.poster, posterTitle = item.posterTitle, x = MENU_X,
            menu = if (isMovie) ContentMenu.MOVIE else ContentMenu.SERIES,
            actions = actions, disabled = emptySet(), onDismiss = { pages.menu = null },
        )
    }
    // "Download all episodes" asks first, as it does on the Series page.
    seriesVm.bulkDownloadAsk.collectAsStateWithLifecycle().value?.let { ask ->
        ConfirmDialog(
            title = pluralStringResource(R.plurals.content_download_episodes_confirm, ask.episodes, ask.episodes),
            message = koinInject<DownloadDestination>().locationLabel.collectAsStateWithLifecycle(initialValue = null).value?.let { label ->
                stringResource(R.string.download_to_title) + stringResource(R.string.content_epg_bits_separator) +
                    label.ifBlank { stringResource(R.string.files_folder_unavailable) }
            } ?: stringResource(R.string.content_download_episodes_confirm_message),
            onConfirm = { seriesVm.answerBulkDownload(true) },
            onDismiss = { seriesVm.answerBulkDownload(false) },
            confirmLabel = R.string.content_download,
        )
    }
}

@Composable
internal fun TrendingHomeItem.toDetailsUi(meta: MetadataCacheEntity?, tmdbWins: Boolean): MediaDetailsUi {
    val snapshot = snapshot
    val providerBackdrop = when (this) {
        is TrendingHomeItem.Movie -> movie.backdropUrl
        is TrendingHomeItem.Series -> series.backdropUrl
    }
    val providerPlot = when (this) {
        is TrendingHomeItem.Movie -> movie.plot?.takeIf { it.isNotBlank() }
        is TrendingHomeItem.Series -> series.plot?.takeIf { it.isNotBlank() }
    }
    val tmdbPlot = meta?.overview?.takeIf { it.isNotBlank() } ?: snapshot.overview
    val backdrop = MetadataImages.backdrop(meta?.backdropPath ?: snapshot.backdropPath, size = "w1280") ?: providerBackdrop?.takeIf { it.isNotBlank() }
    return MediaDetailsUi(
        title = rememberShownTitles().of(name),
        subtitle = stringResource(if (this is TrendingHomeItem.Movie) R.string.home_trending_movie else R.string.home_trending_series),
        backdropUrl = backdrop,
        posterUrl = if (tmdbWins) {
            MetadataImages.poster(meta?.posterPath ?: snapshot.posterPath, size = "w500") ?: poster
        } else {
            poster ?: MetadataImages.poster(meta?.posterPath ?: snapshot.posterPath, size = "w500")
        },
        posterTitle = posterTitle,
        metaLine = listOfNotNull(snapshot.year?.toString(), snapshot.rating?.let { stringResource(R.string.content_rating, it) }).joinToString(stringResource(R.string.content_epg_bits_separator)),
        genres = trendingJsonList(meta?.genresJson),
        plot = if (tmdbWins) tmdbPlot ?: providerPlot else providerPlot ?: tmdbPlot,
        cast = MetadataCast.parse(meta?.castJson),
        logoUrl = MetadataImages.logo(meta?.logoPath),
        asScene = true,
    )
}

private fun trendingJsonList(json: String?): List<String> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = org.json.JSONArray(json)
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())
}
