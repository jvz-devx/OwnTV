package tv.own.owntv.features.movies

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.dao.LinkedSubtitle
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.jellyfin.isJellyfinCatalogItem
import tv.own.owntv.core.menu.CHECK_THEINTRODB_ACTION
import tv.own.owntv.core.metadata.MetadataCast
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.model.ContentMenu
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.settings.TheIntroDbCheckRequests
import tv.own.owntv.features.shell.components.DetailsAction
import tv.own.owntv.features.shell.components.VodGroupDetails
import tv.own.owntv.features.shell.components.VodGroupLibrary
import tv.own.owntv.features.shell.components.VodGroupWatch
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.features.shell.components.cinematicQualityBadges
import tv.own.owntv.features.shell.components.vodRuntime
import tv.own.owntv.features.subtitles.SubtitleDeletePopup
import tv.own.owntv.features.vod.VodBrowse
import tv.own.owntv.features.vod.VodKind
import tv.own.owntv.features.vod.jsonStrings
import tv.own.owntv.features.vod.resumePosition
import tv.own.owntv.features.vod.vodDetails
import tv.own.owntv.ui.components.FailedPictures
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.MenuAction
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.rememberInAppToast
import tv.own.owntv.ui.components.rememberShownTitles

/** Movies: the posters of the open group. OK opens the page of a film, which plays it. */
@Composable
fun MoviesScreen(
    onFullscreen: () -> Unit,
    onChildFocused: () -> Unit,
    modifier: Modifier = Modifier,
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
    /** Hands the shell the way in from the menu: the open group. */
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
    /** False when a search result opened Movies: Back returns to Search, not to the groups. */
    backToGroups: Boolean = true,
) {
    val vm: MovieViewModel = koinViewModel()
    val browseSettings: BrowseSettings = koinInject()
    val rememberPlaces by browseSettings.rememberLastMovies.collectAsStateWithLifecycle()
    val resumeMode by vm.resumeMode.collectAsStateWithLifecycle()
    val progress by vm.movieProgress.collectAsStateWithLifecycle()
    val toast = rememberInAppToast()
    val alreadyDownloaded = stringResource(R.string.content_already_downloaded)
    // The film whose downloaded subtitles are listed for deleting.
    var subtitlesOf by remember { mutableStateOf<MovieEntity?>(null) }

    LaunchedEffect(Unit) { if (!restoreFocus) vm.onOpened() }

    fun play(movie: MovieEntity, fromMs: Long) {
        vm.play(movie, fromMs)
        // An external player shows the film itself: the one in the app would only start for nothing.
        if (!vm.externalPlayerOn.value || isJellyfinCatalogItem(movie.streamUrl)) onFullscreen()
    }

    val kind = VodKind<MovieEntity>(
        type = MediaType.MOVIE,
        menu = ContentMenu.MOVIE,
        icon = OwnTVIcon.MOVIES,
        poster = { PosterTitle.movie(it) },
        info = ::movieTitleInfo,
        details = { movie, meta, tmdbWins -> vodDetails(remember(movie, meta, tmdbWins) { movieTitleInfo(movie, meta, tmdbWins) }, PosterTitle.movie(movie)) },
        pageActions = { movie, close ->
            val seen = progress[movie.id]?.takeUnless { vm.isMovieCompleted(it) }
            val resumeAt = resumePosition(seen?.positionMs ?: 0, resumeMode)
            val playLabel = stringResource(R.string.content_play)
            if (seen == null || resumeAt == 0L) {
                listOf(DetailsAction(playLabel, OwnTVIcon.PLAY, tinted = true) { close(); play(movie, 0) })
            } else {
                val left = stringResource(R.string.home_time_left, vodRuntime(((seen.durationMs - seen.positionMs) / 1000).toInt().coerceAtLeast(60)))
                listOf(
                    DetailsAction(stringResource(R.string.common_resume), OwnTVIcon.PLAY, trailing = "· $left", tinted = true) { close(); play(movie, resumeAt) },
                    DetailsAction(stringResource(R.string.content_play_from_start), OwnTVIcon.REFRESH) { close(); play(movie, 0) },
                )
            }
        },
        menuActions = { movie, close ->
            val watched = progress[movie.id]?.let { vm.isMovieCompleted(it) } == true
            // Followed while the menu is open: only a press on Download asks for it.
            val downloads by vm.downloadStates.collectAsStateWithLifecycle()
            buildList {
                // Once, whatever the setting says. A Jellyfin film has no address another player could open.
                if (!isJellyfinCatalogItem(movie.streamUrl)) {
                    add(MenuAction("play_external", stringResource(R.string.content_play_external_short), OwnTVIcon.EXTERNAL, group = VodGroupWatch) { close(); vm.playExternal(movie) })
                }
                add(MenuAction("mark_watched", stringResource(if (watched) R.string.content_mark_unwatched else R.string.content_mark_watched), OwnTVIcon.CHECK, group = VodGroupLibrary) {
                    if (watched) vm.markMovieUnwatched(movie) else vm.markMovieWatched(movie)
                    close()
                })
                add(MenuAction("download", stringResource(R.string.content_download), OwnTVIcon.DOWNLOADS, group = VodGroupLibrary) {
                    if (movie.id in downloads) toast.show(alreadyDownloaded) else vm.download(movie)
                    close()
                })
                add(MenuAction(CHECK_THEINTRODB_ACTION, stringResource(R.string.content_check_theintrodb), OwnTVIcon.SKIP_NEXT, group = VodGroupDetails) { close(); TheIntroDbCheckRequests.movie(movie) })
                add(MenuAction("delete_subtitles", stringResource(R.string.settings_delete_subtitles), OwnTVIcon.SUBTITLE, group = VodGroupDetails) { subtitlesOf = movie; close() })
            }
        },
        disabledActions = { movie ->
            val hasSubtitles by produceState(false, movie.id) { value = runCatching { vm.downloadedSubtitles(movie).isNotEmpty() }.getOrDefault(false) }
            if (hasSubtitles) emptySet() else setOf("delete_subtitles")
        },
    )

    VodBrowse(
        vm = vm,
        kind = kind,
        toast = toast,
        rememberPlaces = rememberPlaces,
        onOpen = null,
        screenWindow = subtitlesOf != null,
        onChildFocused = onChildFocused,
        restoreFocus = restoreFocus,
        onRestored = onRestored,
        onEntryHook = onEntryHook,
        modifier = modifier,
        backToGroups = backToGroups,
    )

    subtitlesOf?.let { movie ->
        var subtitles by remember(movie.id) { mutableStateOf<List<LinkedSubtitle>?>(null) }
        LaunchedEffect(movie.id) { subtitles = runCatching { vm.downloadedSubtitles(movie) }.getOrDefault(emptyList()) }
        // Closes by itself once the last one is deleted.
        LaunchedEffect(subtitles) { if (subtitles?.isEmpty() == true) subtitlesOf = null }
        subtitles?.takeIf { it.isNotEmpty() }?.let { items ->
            SubtitleDeletePopup(
                contentTitle = rememberShownTitles().of(movie.name),
                items = items,
                onDelete = { sub -> vm.deleteSubtitle(sub.cacheId); subtitles = items.filterNot { it.cacheId == sub.cacheId } },
                onDismiss = { subtitlesOf = null },
            )
        }
    }
}

/**
 * What is known of [movie], with the precedence of the source mode: the playlist first and TMDB filling the
 * gaps, or the other way round when the source mode is TMDB only. Genres, cast and title art are TMDB's.
 */
internal fun movieTitleInfo(movie: MovieEntity, meta: MetadataCacheEntity?, tmdbWins: Boolean): VodTitleInfo {
    val providerPlot = movie.plot?.takeIf { it.isNotBlank() }
    val providerPoster = movie.posterUrl?.takeIf { it.isNotBlank() && it !in FailedPictures.shared }
    val tmdbPoster = MetadataImages.poster(meta?.posterPath)
    return VodTitleInfo(
        title = movie.name,
        logoUrl = MetadataImages.logo(meta?.logoPath),
        backdropUrl = MetadataImages.backdrop(meta?.backdropPath, size = "w1280") ?: movie.backdropUrl?.takeIf { it.isNotBlank() },
        posterUrl = if (tmdbWins) tmdbPoster ?: providerPoster else providerPoster ?: tmdbPoster,
        year = if (tmdbWins) meta?.year ?: movie.year else movie.year ?: meta?.year,
        genres = jsonStrings(meta?.genresJson),
        runtimeSecs = movie.durationSecs?.takeIf { it > 0 },
        rating = if (tmdbWins) meta?.rating?.takeIf { it > 0 } ?: movie.rating?.takeIf { it > 0 }
            else movie.rating?.takeIf { it > 0 } ?: meta?.rating?.takeIf { it > 0 },
        tags = cinematicQualityBadges(movie.qualityRank, movie.advertisedCapabilities),
        plot = if (tmdbWins) meta?.overview ?: providerPlot else providerPlot ?: meta?.overview,
        cast = MetadataCast.parse(meta?.castJson),
    )
}
