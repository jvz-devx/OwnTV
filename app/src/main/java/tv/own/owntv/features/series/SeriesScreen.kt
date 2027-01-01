package tv.own.owntv.features.series

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.download.DownloadDestination
import tv.own.owntv.core.menu.CHECK_THEINTRODB_ACTION
import tv.own.owntv.core.metadata.MetadataCast
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.model.ContentMenu
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.settings.ConfirmDialog
import tv.own.owntv.features.settings.TheIntroDbCheckRequests
import tv.own.owntv.features.shell.components.DetailsAction
import tv.own.owntv.features.shell.components.VodGroupDetails
import tv.own.owntv.features.shell.components.VodGroupLibrary
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.features.shell.components.cinematicQualityBadges
import tv.own.owntv.features.vod.VodBrowse
import tv.own.owntv.features.vod.VodKind
import tv.own.owntv.features.vod.jsonStrings
import tv.own.owntv.features.vod.vodDetails
import tv.own.owntv.ui.components.FailedPictures
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.MenuAction
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.rememberInAppToast
import tv.own.owntv.ui.stage.ArrivingPage
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.PosterGlide
import tv.own.owntv.ui.stage.pageMotionMs

/** Series: the posters of the open group, or the page of the show the user opened. */
@Composable
fun SeriesScreen(
    onFullscreen: () -> Unit,
    onChildFocused: () -> Unit,
    modifier: Modifier = Modifier,
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
    /** Hands the shell the way in from the menu: the open group, or the open season. */
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
) {
    val vm: SeriesViewModel = koinViewModel()
    val browseSettings: BrowseSettings = koinInject()
    val rememberPlaces by browseSettings.rememberLastSeries.collectAsStateWithLifecycle()
    val opened by vm.openedSeries.collectAsStateWithLifecycle()
    val ask by vm.bulkDownloadAsk.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (!restoreFocus && opened == null) vm.onOpened() }

    // The page of a show takes the posters away. After it the focus goes back to the poster it was opened from.
    var fromShow by remember { mutableStateOf(false) }
    LaunchedEffect(opened) { if (opened != null) fromShow = true }

    val show = opened
    val moves = pageMotionMs(PageMotion.PAGE_MS) > 0
    val glide = remember { PosterGlide() }
    Box(modifier) {
        ArrivingPage(page = show?.id, place = if (show == null) 0 else 1, modifier = Modifier.fillMaxSize()) {
            if (show != null) {
                SeriesPage(
                    series = show,
                    vm = vm,
                    downloadAsked = ask != null,
                    onFullscreen = onFullscreen,
                    onChildFocused = onChildFocused,
                    restoreFocus = restoreFocus,
                    onRestored = onRestored,
                    onEntryHook = onEntryHook,
                    poster = glide,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                VodBrowse(
                    vm = vm,
                    kind = seriesKind(vm) { series, close ->
                        listOf(DetailsAction(stringResource(R.string.home_trending_open_episodes), OwnTVIcon.LIST, tinted = true) { close(); vm.openSeries(series) })
                    },
                    toast = rememberInAppToast(),
                    rememberPlaces = rememberPlaces,
                    onOpen = { series, spot -> if (moves) glide.take(spot); vm.openSeries(series) },
                    screenWindow = ask != null,
                    onChildFocused = onChildFocused,
                    restoreFocus = restoreFocus || fromShow,
                    onRestored = { fromShow = false; if (restoreFocus) onRestored() },
                    onEntryHook = onEntryHook,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        glide.Over(show?.id, moves = moves, Modifier.fillMaxSize())
    }

    ask?.let {
        ConfirmDialog(
            title = pluralStringResource(R.plurals.content_download_episodes_confirm, it.episodes, it.episodes),
            message = koinInject<DownloadDestination>().locationLabel.collectAsStateWithLifecycle(initialValue = null).value?.let { label ->
                stringResource(R.string.download_to_title) + stringResource(R.string.content_epg_bits_separator) +
                    label.ifBlank { stringResource(R.string.files_folder_unavailable) }
            } ?: stringResource(R.string.content_download_episodes_confirm_message),
            onConfirm = { vm.answerBulkDownload(true) },
            onDismiss = { vm.answerBulkDownload(false) },
            confirmLabel = R.string.content_download,
        )
    }
}

/** What is particular to a show in the menu of a title and on its details page. */
@Composable
internal fun seriesKind(vm: SeriesViewModel, pageActions: @Composable (SeriesEntity, close: () -> Unit) -> List<DetailsAction>) = VodKind<SeriesEntity>(
    type = MediaType.SERIES,
    menu = ContentMenu.SERIES,
    icon = OwnTVIcon.SERIES,
    poster = { PosterTitle.series(it) },
    info = ::seriesTitleInfo,
    details = { series, meta, tmdbWins -> vodDetails(remember(series, meta, tmdbWins) { seriesTitleInfo(series, meta, tmdbWins) }, PosterTitle.series(series)) },
    pageActions = pageActions,
    menuActions = { series, close ->
        listOf(
            MenuAction("download", stringResource(R.string.content_download_all_episodes), OwnTVIcon.DOWNLOADS, group = VodGroupLibrary) { vm.askBulkDownload(series, null); close() },
            MenuAction(CHECK_THEINTRODB_ACTION, stringResource(R.string.content_check_theintrodb), OwnTVIcon.SKIP_NEXT, group = VodGroupDetails) { close(); TheIntroDbCheckRequests.series(series) },
        )
    },
)

/**
 * What is known of [series], with the precedence of the source mode: the playlist first and TMDB filling the
 * gaps, or the other way round when the source mode is TMDB only. A show has no runtime of its own.
 */
internal fun seriesTitleInfo(series: SeriesEntity, meta: MetadataCacheEntity?, tmdbWins: Boolean): VodTitleInfo {
    val providerPlot = series.plot?.takeIf { it.isNotBlank() }
    val providerPoster = series.posterUrl?.takeIf { it.isNotBlank() && it !in FailedPictures.shared }
    val tmdbPoster = MetadataImages.poster(meta?.posterPath)
    return VodTitleInfo(
        title = series.name,
        logoUrl = MetadataImages.logo(meta?.logoPath),
        backdropUrl = MetadataImages.backdrop(meta?.backdropPath, size = "w1280") ?: series.backdropUrl?.takeIf { it.isNotBlank() },
        posterUrl = if (tmdbWins) tmdbPoster ?: providerPoster else providerPoster ?: tmdbPoster,
        year = if (tmdbWins) meta?.year ?: series.year else series.year ?: meta?.year,
        genres = jsonStrings(meta?.genresJson),
        runtimeSecs = null,
        rating = if (tmdbWins) meta?.rating?.takeIf { it > 0 } ?: series.rating?.takeIf { it > 0 }
            else series.rating?.takeIf { it > 0 } ?: meta?.rating?.takeIf { it > 0 },
        tags = cinematicQualityBadges(series.qualityRank, series.advertisedCapabilities),
        plot = if (tmdbWins) meta?.overview ?: providerPlot else providerPlot ?: meta?.overview,
        cast = MetadataCast.parse(meta?.castJson),
    )
}
