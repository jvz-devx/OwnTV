package tv.own.owntv.features.series

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.content.AirDate
import tv.own.owntv.core.content.EpisodeOrder
import tv.own.owntv.core.database.dao.LinkedSubtitle
import tv.own.owntv.core.database.entity.EpisodeEntity
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.jellyfin.isJellyfinCatalogItem
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.menu.CHECK_THEINTRODB_ACTION
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.model.ContentMenu
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.epg.GuideMenuHost
import tv.own.owntv.features.settings.BrowseSettings
import tv.own.owntv.features.settings.TheIntroDbCheckRequests
import tv.own.owntv.features.shell.components.DetailsAction
import tv.own.owntv.features.shell.components.MediaDetailsScreen
import tv.own.owntv.features.shell.components.MediaDetailsUi
import tv.own.owntv.features.shell.components.VodGroupDetails
import tv.own.owntv.features.shell.components.VodGroupLibrary
import tv.own.owntv.features.shell.components.VodGroupWatch
import tv.own.owntv.features.shell.components.VodOptionsMenu
import tv.own.owntv.features.shell.components.vodRuntime
import tv.own.owntv.features.subtitles.SubtitleDeletePopup
import tv.own.owntv.features.vod.GridMove
import tv.own.owntv.features.vod.KeepInList
import tv.own.owntv.features.vod.POSTER_GAP
import tv.own.owntv.features.vod.ScrolledByFocus
import tv.own.owntv.features.vod.VodListFocus
import tv.own.owntv.features.vod.VodTitleWindows
import tv.own.owntv.features.vod.VodViews
import tv.own.owntv.features.vod.VodWindow
import tv.own.owntv.features.vod.factParts
import tv.own.owntv.features.vod.gridItem
import tv.own.owntv.features.vod.resumePosition
import tv.own.owntv.features.vod.vodViewLabels
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.InAppToast
import tv.own.owntv.ui.components.MenuAction
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.PosterImage
import tv.own.owntv.ui.components.ResumeDialog
import tv.own.owntv.ui.components.ShownTitles
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.components.onDpadLeft
import tv.own.owntv.ui.components.rememberFavouriteToast
import tv.own.owntv.ui.components.rememberInAppToast
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.format.forOneLine
import tv.own.owntv.ui.format.localizedInteger
import tv.own.owntv.ui.format.rememberAirDateFormatter
import tv.own.owntv.ui.format.rememberLocalizedIntegerFormatter
import tv.own.owntv.ui.look.LookTint
import tv.own.owntv.ui.stage.listChange
import tv.own.owntv.ui.stage.InTurn
import tv.own.owntv.ui.stage.LocalPageTurns
import tv.own.owntv.ui.stage.LocalPictureFocus
import tv.own.owntv.ui.stage.POSTER_ROW_GLIDE_MS
import tv.own.owntv.ui.stage.PosterGlide
import tv.own.owntv.ui.stage.ROW_GLIDE_MS
import tv.own.owntv.ui.stage.ScenePicture
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageEpisode
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageMenuChoice
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.stage.StageMenuItem
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageRow
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTitleArt
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.stage.placeholderIconColor
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** How long the focus rests on a season before it opens, as in the column of the groups. */
private const val SEASON_REST_MS = 250L

/** How long the page waits for the episodes before it says that there are none. */
private const val NO_EPISODES_MS = 700L

/** How long the name of the show takes to become its logo. */
private const val LOGO_MS = 240

private const val EPISODE_COLUMNS = 4
private val SeasonRow = 52.mpx
private val SeasonGap = 2.mpx

/** The poster under the seasons. A long list of seasons scrolls above it, as long as so many of them are in sight. */
private val ShowPosterHeight = 372.mpx
private const val SEASONS_OVER_POSTER = 4

/** The wide picture of the show: behind the header and gone where the episodes begin. */
private val SceneWidth = 1180.mpx
private val SceneHeight = 470.mpx

/** The clock lies on the brightest part of it, so the picture is a little darker up there; lighter in the light theme. */
private val ClockShade = 170.mpx

/** The logo stands on the line of the title, and may be higher than that. */
private val LogoTop = 30.mpx
private val LogoHeight = 84.mpx
private val LogoWidth = 460.mpx

/** The header from there on: the facts and the plot, the buttons, the name of the season, the episodes. */
private val FactsTop = 128.mpx
private val ButtonsTop = 256.mpx
private val SeasonTop = 346.mpx
private val EpisodesTop = 402.mpx

/** The text stays on the part of the picture that has faded into the page. */
private val PlotWidth = 840.mpx

/** The windows of an episode, and the menu for the order of the episodes. */
private sealed interface EpisodeWindow {
    data object Order : EpisodeWindow
    data class Menu(val episode: EpisodeEntity) : EpisodeWindow
    data class Details(val episode: EpisodeEntity) : EpisodeWindow
    data class Subtitles(val episode: EpisodeEntity) : EpisodeWindow
    data class Resume(val episode: EpisodeEntity, val positionMs: Long) : EpisodeWindow
}

/**
 * The page of a show, in the frame of the other screens: the seasons in the column, and beside them the show, its
 * buttons and the episodes of the open season. Only the episodes scroll.
 */
@Composable
internal fun SeriesPage(
    series: SeriesEntity,
    vm: SeriesViewModel,
    /** The question whether to download a whole season is on screen. */
    downloadAsked: Boolean,
    onFullscreen: () -> Unit,
    onChildFocused: () -> Unit,
    restoreFocus: Boolean,
    onRestored: () -> Unit,
    onEntryHook: (((() -> Boolean)?) -> Unit)?,
    /** The poster that flies here from the list. */
    poster: PosterGlide,
    modifier: Modifier = Modifier,
) {
    val episodes by vm.episodes.collectAsStateWithLifecycle()
    val loading by vm.episodesLoading.collectAsStateWithLifecycle()
    val failure by vm.episodesFailure.collectAsStateWithLifecycle()
    val selectedSeason by vm.selectedSeason.collectAsStateWithLifecycle()
    val lastPlayedId by vm.lastPlayedEpisodeId.collectAsStateWithLifecycle()
    val order by vm.seriesOrder.collectAsStateWithLifecycle()
    val hideWatched by vm.hideWatched.collectAsStateWithLifecycle()
    val completed by vm.completedEpisodeIds.collectAsStateWithLifecycle()
    val progress by vm.episodeProgress.collectAsStateWithLifecycle()
    val nextUpId by vm.nextUpEpisodeId.collectAsStateWithLifecycle()
    val favourites by vm.favoriteIds.collectAsStateWithLifecycle()
    val downloadsAllowed by vm.downloadsAllowed.collectAsStateWithLifecycle()
    val resumeMode by vm.resumeMode.collectAsStateWithLifecycle()
    val externalPlayerOn by vm.externalPlayerOn.collectAsStateWithLifecycle()
    val metadataMode by vm.metadataMode.collectAsStateWithLifecycle()
    val showMeta by vm.selectedMeta.collectAsStateWithLifecycle()
    val seasonMeta by vm.seasonEpisodeMeta.collectAsStateWithLifecycle()
    val groups by vm.railItems.collectAsStateWithLifecycle()
    val asList = vm.episodeViewMode.collectAsStateWithLifecycle().value == SettingsRepository.VodViewMode.LIST
    val browseSettings: BrowseSettings = koinInject()
    val chNavEnabled by browseSettings.chNavEnabled.collectAsStateWithLifecycle()
    val chNavUpSkip by browseSettings.chNavUpSkip.collectAsStateWithLifecycle()
    val chNavDownSkip by browseSettings.chNavDownSkip.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val toast = rememberInAppToast()
    val sayFavourite = rememberFavouriteToast(toast)

    // The details of the show are looked up for the title in focus, and a show opened from Home never was that.
    LaunchedEffect(series.id) { vm.onTitleFocused(series) }
    val known = showMeta?.takeIf { it.titleId == series.id }?.cache
    // Reads the stored genres and cast of TMDB, so not again for each step through the episodes.
    val info = remember(series, known, metadataMode.tmdbWins) { seriesTitleInfo(series, known, metadataMode.tmdbWins) }

    val seasons = remember(episodes, order.seasonsDescending) { seasonsOf(episodes, order.seasonsDescending) }
    val season = openSeason(seasons, selectedSeason)
    val ofSeason = remember(episodes, season, order.episodesDescending) { episodesOf(episodes, season, order.episodesDescending) }
    val shown = remember(ofSeason, hideWatched, completed) { if (hideWatched) ofSeason.filterNot { it.id in completed } else ofSeason }
    val latestShown by rememberUpdatedState(shown)
    val latestSeason by rememberUpdatedState(season)
    val titles = rememberShownTitles()
    val seriesName = remember(titles, series.name) { titles.of(series.name) }
    val names = rememberEpisodeNames(series, titles, metadataMode.tmdbWins)
    val times = remember(series.id) { EpisodeTimes() }.also { it.update(progress, completed) }

    // The parts the focus moves between: the seasons, the buttons, the order of the episodes, the episodes.
    val room = with(LocalDensity.current) { StageFrame.PosterInset.roundToPx() }
    val seasonGlideMs = pageMotionMs(ROW_GLIDE_MS)
    val episodeGlideMs = pageMotionMs(if (asList) ROW_GLIDE_MS else POSTER_ROW_GLIDE_MS)
    val latestSeasons by rememberUpdatedState(seasons)
    val seasonFocus = remember { VodListFocus(scope, { latestSeasons.size }, { true }) }
    seasonFocus.also { it.grid = rememberLazyGridState(); it.wraps = true; it.glideMs = seasonGlideMs }
    val episodeFocus = remember { VodListFocus(scope, { latestShown.size }, { true }) }
    episodeFocus.also { it.grid = rememberLazyGridState(); it.columns = if (asList) 1 else EPISODE_COLUMNS; it.room = room; it.glideMs = episodeGlideMs }
    val waiting = remember { FocusRequester() }
    val firstButton = remember { FocusRequester() }
    val downloadButton = remember { FocusRequester() }
    val optionsButton = remember { FocusRequester() }
    val orderTool = remember { FocusRequester() }
    var otherFocused by remember { mutableStateOf(false) }

    val turns = LocalPageTurns.current
    episodeFocus.complete = { turns?.finish() }
    fun toButtons() {
        // They come a moment after the page.
        turns?.finish()
        runCatching { firstButton.requestFocus() }
    }
    fun toSeasons(): Boolean {
        if (latestSeasons.isEmpty()) return false
        seasonFocus.moveTo(latestSeasons.indexOf(latestSeason))
        return true
    }
    /** To episode [id], else to the one the list was left on. */
    fun toEpisode(id: Long?) {
        val list = latestShown
        val at = id?.let { wanted -> list.indexOfFirst { it.id == wanted } } ?: -1
        when {
            at >= 0 -> episodeFocus.moveTo(at)
            list.isNotEmpty() -> episodeFocus.moveTo(episodeFocus.index)
            // Every episode is hidden, and this is where they can be shown again.
            latestSeason in latestSeasons -> runCatching { orderTool.requestFocus() }
            else -> toButtons()
        }
    }

    // OK and the arrow to the end open a season at once and go on to its episodes.
    var opening by remember { mutableStateOf<Job?>(null) }
    fun restOn(number: Int) {
        opening?.cancel()
        if (number != latestSeason) opening = scope.launch { delay(SEASON_REST_MS); vm.selectSeason(number) }
    }
    fun enter(number: Int) {
        opening?.cancel()
        vm.selectSeason(number)
        opening = scope.launch {
            snapshotFlow { latestSeason }.first { it == number }
            withFrameNanos { }
            toEpisode(null)
        }
    }
    // Another season starts at the episode watched last, or at its first one.
    LaunchedEffect(season) {
        episodeFocus.stop()
        episodeFocus.index = shown.indexOfFirst { it.id == lastPlayedId }.coerceAtLeast(0)
        if (shown.isNotEmpty()) episodeFocus.show(episodeFocus.index)
    }

    var landed by remember { mutableStateOf(false) }
    var walkedOff by remember { mutableStateOf(false) }

    // In the menu Back is the menu's own.
    var pageFocused by remember { mutableStateOf(false) }
    BackHandler(enabled = pageFocused) { vm.closeSeries() }
    DisposableEffect(onEntryHook) {
        onEntryHook?.invoke { toSeasons() || runCatching { (if (landed) firstButton else waiting).requestFocus() }.getOrDefault(false) }
        onDispose { onEntryHook?.invoke(null) }
    }

    // While the episodes load the focus waits on nothing you can press by accident. Then it goes to the episode
    // watched last, else to the first one. After the player it goes to the episode the player stopped at, which
    // can be in the next season.
    LaunchedEffect(Unit) { withFrameNanos { }; if (!landed) runCatching { waiting.requestFocus() } }
    LaunchedEffect(loading, episodes.isEmpty(), restoreFocus) {
        if (landed && !restoreFocus || loading) return@LaunchedEffect
        // The episodes come in just after the loading is done. This starts again once they are here.
        if (episodes.isEmpty() && failure == null) delay(NO_EPISODES_MS)
        // The user went to the menu in the meantime, and stays there.
        if (walkedOff && !restoreFocus) { landed = true; return@LaunchedEffect }
        val last = vm.lastPlayedEpisodeId.value
        episodes.firstOrNull { it.id == last }?.seasonNumber?.takeIf { it != latestSeason && restoreFocus }?.let { played ->
            vm.selectSeason(played)
            snapshotFlow { latestSeason }.first { it == played }
        }
        withFrameNanos { }
        toEpisode(last)
        snapshotFlow { episodeFocus.hasFocus || otherFocused }.first { it }
        landed = true
        if (restoreFocus) onRestored()
    }

    var window by remember { mutableStateOf<VodWindow<SeriesEntity>?>(null) }
    var episodeWindow by remember { mutableStateOf<EpisodeWindow?>(null) }
    // Where the focus goes once every window is closed again: to what opened the first one.
    var returnTo by remember { mutableStateOf<() -> Unit>({}) }
    val covered = window != null || episodeWindow != null || downloadAsked
    var wasCovered by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (covered) wasCovered = true
        else if (wasCovered) { wasCovered = false; withFrameNanos { }; returnTo() }
    }
    fun openEpisodeWindow(w: EpisodeWindow, episode: EpisodeEntity) { returnTo = { toEpisode(episode.id) }; episodeWindow = w }

    episodeFocus.KeepInList(
        content = { shown },
        empty = shown.isEmpty(),
        covered = covered,
        elsewhere = { seasonFocus.hasFocus || otherFocused },
        onLost = { toEpisode(null) },
    )

    fun play(episode: EpisodeEntity, fromMs: Long) {
        vm.playEpisode(episode, fromMs)
        // An external player shows the episode itself: the one in the app would only start for nothing.
        if (!externalPlayerOn || isJellyfinCatalogItem(episode.streamUrl)) onFullscreen()
    }
    // OK on an episode follows the resume setting: go on, ask, or always from the start.
    fun start(episode: EpisodeEntity) {
        scope.launch {
            val saved = vm.savedPositionMs(episode)
            when {
                resumeMode == SettingsRepository.ResumeMode.ASK && saved >= 10_000 -> openEpisodeWindow(EpisodeWindow.Resume(episode, saved), episode)
                resumeMode == SettingsRepository.ResumeMode.AUTO && saved > 0 -> play(episode, saved)
                else -> play(episode, 0)
            }
        }
    }

    // What the main button plays: the episode that is next, else the first one.
    val target = nextUpId?.let { id -> episodes.firstOrNull { it.id == id } } ?: episodes.minWithOrNull(EpisodeOrder.episodes)
    val resumeAt = target?.takeUnless { it.id in completed }?.let { resumePosition(progress[it.id]?.positionMs ?: 0, resumeMode) } ?: 0L
    val direction = LocalLayoutDirection.current

    // The page behind it takes the hue of the show for as long as this is there.
    var hue by remember(series.id) { mutableStateOf<Color?>(null) }
    LookTint(hue)

    BoxWithConstraints(modifier.fillMaxSize().onFocusChanged { pageFocused = it.hasFocus; if (it.hasFocus) onChildFocused() }) {
        ScenePicture(info.backdropUrl, Modifier.align(Alignment.TopEnd).size(SceneWidth, SceneHeight), onHue = { hue = it })
        if (info.backdropUrl != null) {
            val page = StageColors.Page
            val shade = remember(page) { Brush.verticalGradient(listOf(page.copy(alpha = 0.6f), page.copy(alpha = 0.4f), page.copy(alpha = 0f))) }
            Box(Modifier.align(Alignment.TopEnd).size(SceneWidth, ClockShade).background(shade))
        }
        StageColumn(stringResource(R.string.content_seasons)) {
            val free = this@BoxWithConstraints.maxHeight - StageFrame.BodyTop - StageFrame.HintBottom - ShowPosterHeight - 24.mpx
            val hasPoster = free >= (SeasonRow + SeasonGap) * minOf(seasons.size, SEASONS_OVER_POSTER)
            SeasonList(
                seasons = seasons,
                episodes = episodes,
                open = season,
                focus = seasonFocus,
                onFocused = ::restOn,
                onEnter = ::enter,
                modifier = (if (hasPoster) Modifier.height(free) else Modifier).listChange(order.seasonsDescending),
            )
            if (hasPoster) {
                DisposableEffect(poster) { onDispose { poster.shown() } }
                PosterImage(
                    info.posterUrl, remember(series) { PosterTitle.series(series) },
                    onSuccess = { poster.shown() },
                    onLost = { poster.shown() },
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 28.mpx, bottom = StageFrame.HintBottom)
                        .size(248.mpx, ShowPosterHeight).then(poster.asTarget()).clip(RoundedCornerShape(StageRadii.Poster)).background(StageColors.Raised),
                ) { tv.own.owntv.ui.components.TitleCover(seriesName) }
            }
        }

        ShowTitle(seriesName, info.logoUrl)
        Column(Modifier.padding(start = StageFrame.Main, end = StageFrame.End, top = FactsTop).height(116.mpx).fillMaxWidth()) {
            // Specials are not counted as a season, as on Home.
            val seasonCount = seasons.count { it > 0 }
            val facts = factParts(info.year, null, info.rating) + info.genres.take(3) +
                listOfNotNull(if (seasonCount > 0) pluralStringResource(R.plurals.home_trending_seasons, seasonCount, seasonCount) else null) + info.tags
            Text(facts.joinToString(" · "), style = stageText(26, 500), color = StageColors.ItemText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            info.plot?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it, style = stageText(24, 400).copy(lineHeight = 34.mpxSp), color = if (info.backdropUrl != null) StageColors.Body else StageColors.Muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.mpx).then(if (info.backdropUrl != null) Modifier.widthIn(max = PlotWidth) else Modifier),
                )
            }
        }

        val stayInRow = Modifier.focusProperties {
            onExit = { if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange() }
        }.focusGroup()
        Box(Modifier.onFocusChanged { otherFocused = it.hasFocus }) {
            // The focus goes to an episode first, so these need not be in the frame of the key press.
            InTurn(Modifier.padding(start = StageFrame.Main, end = StageFrame.End, top = ButtonsTop).fillMaxWidth().height(72.mpx), enabled = !restoreFocus) {
                Row(
                    Modifier.fillMaxWidth()
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionUp -> true
                                Key.DirectionDown -> { if (seasons.isNotEmpty()) toEpisode(shown.getOrNull(episodeFocus.index)?.id); true }
                                else -> false
                            }
                        }
                        .then(stayInRow)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.mpx),
                ) {
                    val first = Modifier.focusRequester(firstButton).onDpadLeft({ seasons.isNotEmpty() }) { toSeasons() }
                    if (target != null) {
                        val code = stringResource(R.string.content_season_episode, target.seasonNumber, target.episodeNumber)
                        StageButton(
                            text = stringResource(if (resumeAt > 0) R.string.content_resume_episode else R.string.content_play_episode, code),
                            trailing = if (resumeAt > 0) times.secondsLeft(target)?.let { "· " + stringResource(R.string.home_time_left, vodRuntime(it)) } else null,
                            onClick = { play(target, resumeAt) },
                            icon = OwnTVIcon.PLAY, iconFilled = true, tinted = true, height = 72.mpx, textSize = 28, modifier = first,
                        )
                    }
                    val favourite = series.id in favourites
                    StageButton(
                        text = stringResource(if (favourite) R.string.content_favorited else R.string.content_favorite),
                        onClick = { sayFavourite(seriesName, !favourite); vm.toggleFavorite(series) },
                        icon = OwnTVIcon.FAVORITE, iconFilled = favourite, height = 72.mpx, textSize = 28, modifier = if (target == null) first else Modifier,
                    )
                    if (downloadsAllowed && ofSeason.isNotEmpty()) {
                        StageButton(
                            text = stringResource(R.string.content_download_season),
                            onClick = { returnTo = { runCatching { downloadButton.requestFocus() } }; vm.askBulkDownload(series, season) },
                            icon = OwnTVIcon.DOWNLOADS, height = 72.mpx, textSize = 28, modifier = Modifier.focusRequester(downloadButton),
                        )
                    }
                    StageButton(
                        text = stringResource(R.string.content_key_options),
                        onClick = { returnTo = { runCatching { optionsButton.requestFocus() } }; window = VodWindow.Menu(series) },
                        icon = OwnTVIcon.MORE, height = 72.mpx, textSize = 28, modifier = Modifier.focusRequester(optionsButton),
                    )
                }
            }

            if (seasons.isNotEmpty()) {
                Row(
                    Modifier.padding(start = StageFrame.Main, end = StageFrame.End, top = SeasonTop).fillMaxWidth().height(52.mpx),
                    horizontalArrangement = Arrangement.spacedBy(20.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(seasonName(season), style = stageText(30, 600), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(pluralStringResource(R.plurals.vod_episode_count, ofSeason.size, ofSeason.size), style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    StageTool(
                        text = null, icon = OwnTVIcon.SORT,
                        value = stringResource(if (order.episodesDescending) R.string.content_newest_first else R.string.content_oldest_first),
                        trailingIcon = OwnTVIcon.CHEVRON_DOWN,
                        onClick = { returnTo = { runCatching { orderTool.requestFocus() } }; episodeWindow = EpisodeWindow.Order },
                        modifier = Modifier.focusRequester(orderTool).onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionUp -> { toButtons(); true }
                                Key.DirectionDown -> { if (shown.isNotEmpty()) toEpisode(shown.getOrNull(episodeFocus.index)?.id); true }
                                else -> when (e.key.horizontalDirection(direction)) {
                                    HorizontalDirection.START -> toSeasons()
                                    HorizontalDirection.END -> true
                                    null -> false
                                }
                            }
                        },
                    )
                }
            }
        }

        val body = Modifier.padding(start = StageFrame.Main - StageFrame.RowInset, end = StageFrame.End - StageFrame.RowInset, top = EpisodesTop, bottom = StageFrame.BodyBottom).fillMaxSize()
        if (!landed) {
            // Left still goes to the menu; the other arrows have nowhere to go yet.
            Box(
                body.focusRequester(waiting)
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val side = e.key.horizontalDirection(direction)
                        if (side == HorizontalDirection.START) walkedOff = true
                        side == HorizontalDirection.END || e.key == Key.DirectionUp || e.key == Key.DirectionDown
                    }
                    .onFocusChanged { if (it.isFocused) walkedOff = false }
                    .focusable(),
            )
        }
        when {
            episodes.isEmpty() && (loading || !landed) -> Box(body, contentAlignment = Alignment.Center) { OwnTVSpinner(sizeDp = 48) }
            episodes.isEmpty() -> Text(
                failure?.let { stringResource(R.string.content_episodes_load_failed, it) } ?: stringResource(R.string.content_no_episodes),
                style = stageText(28, 500), color = StageColors.Muted, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = body.padding(StageFrame.RowInset),
            )
            else -> EpisodeList(
                series = series,
                episodes = shown,
                meta = seasonMeta,
                names = names,
                times = times,
                completed = completed,
                tmdbWins = metadataMode.tmdbWins,
                asList = asList,
                width = (maxWidth - StageFrame.Main - StageFrame.End) / 1.mpx,
                focus = episodeFocus,
                // With every episode hidden there are no rows to wait for.
                inTurns = !restoreFocus && shown.isNotEmpty(),
                onFocused = vm::onEpisodeFocused,
                onLeave = { if (it == GridMove.Up) runCatching { orderTool.requestFocus() } else toSeasons(); true },
                onPlay = ::start,
                onMenu = { openEpisodeWindow(EpisodeWindow.Menu(it), it) },
                // The room for the still in focus comes out of that around the grid.
                modifier = Modifier
                    .padding(start = StageFrame.Main - StageFrame.RowInset, end = StageFrame.End - StageFrame.RowInset, top = EpisodesTop + StageFrame.RowInset - StageFrame.PosterInset, bottom = StageFrame.BodyBottom + StageFrame.RowInset - StageFrame.PosterInset)
                    .fillMaxSize()
                    .listChange(Triple(season, order.episodesDescending, asList to hideWatched))
                    .onFocusChanged { episodeFocus.hasFocus = it.hasFocus }
                    .chNavPaging(
                        enabled = chNavEnabled,
                        upSkip = chNavUpSkip,
                        downSkip = chNavDownSkip,
                        isFocused = { episodeFocus.hasFocus },
                        lastIndex = { latestShown.lastIndex },
                        currentTargetIndex = { episodeFocus.target ?: episodeFocus.index },
                        onJumpToIndex = episodeFocus::moveTo,
                    ),
            )
        }

        PageHints(seasonFocus, episodeFocus)
    }

    window?.let { open ->
        VodTitleWindows(
            vm = vm,
            kind = seriesKind(vm) { _, close -> listOf(DetailsAction(stringResource(R.string.home_trending_open_episodes), OwnTVIcon.LIST, tinted = true, onClick = close)) },
            window = open,
            openGroup = LiveKey.All,
            openGroupName = null,
            categoryName = { id -> groups.firstOrNull { it.key == LiveKey.Folder(id) }?.title?.let { ProviderTags.parse(it).name } },
            toast = toast,
            organise = false,
            onWindow = { window = it },
        )
    }

    when (val w = episodeWindow) {
        null -> Unit
        EpisodeWindow.Order -> OrderMenu(
            order = order, asList = asList, hideWatched = hideWatched,
            onOrder = vm::setSeriesOrder, onView = vm::setEpisodeViewMode, onHideWatched = vm::setHideWatched,
            onDismiss = { episodeWindow = null },
        )
        is EpisodeWindow.Menu -> EpisodeMenu(
            vm = vm, series = series, seriesName = seriesName, episode = w.episode, name = names.of(w.episode, seasonMeta[w.episode.id]), still = episodeStillUrl(w.episode, seasonMeta[w.episode.id], series, "w300"),
            watched = w.episode.id in completed, enrich = metadataMode.enrich, say = toast::show,
            onPlay = { play(w.episode, 0) },
            onWindow = { episodeWindow = it },
        )
        is EpisodeWindow.Details -> {
            val meta by vm.selectedEpisodeMeta.collectAsStateWithLifecycle()
            MediaDetailsScreen(
                details = episodeDetails(w.episode, names, meta?.takeIf { it.episodeId == w.episode.id }?.cache, metadataMode.tmdbWins),
                onExit = { episodeWindow = null },
            )
        }
        is EpisodeWindow.Subtitles -> {
            var subtitles by remember(w) { mutableStateOf<List<LinkedSubtitle>?>(null) }
            LaunchedEffect(w) { subtitles = runCatching { vm.downloadedSubtitles(w.episode) }.getOrDefault(emptyList()) }
            // Closes by itself once the last one is deleted.
            LaunchedEffect(subtitles) { if (subtitles?.isEmpty() == true) episodeWindow = null }
            subtitles?.takeIf { it.isNotEmpty() }?.let { items ->
                SubtitleDeletePopup(
                    contentTitle = stringResource(R.string.content_season_episode_title, w.episode.seasonNumber, w.episode.episodeNumber, names.of(w.episode, null)),
                    items = items,
                    onDelete = { sub -> vm.deleteSubtitle(sub.cacheId); subtitles = items.filterNot { it.cacheId == sub.cacheId } },
                    onDismiss = { episodeWindow = null },
                )
            }
        }
        is EpisodeWindow.Resume -> ResumeDialog(
            positionMs = w.positionMs,
            onResume = { episodeWindow = null; play(w.episode, w.positionMs) },
            onStartOver = { episodeWindow = null; play(w.episode, 0) },
            onDismiss = { episodeWindow = null },
        )
    }

    InAppToast(toast)
}

/**
 * The name of the show on the line of the clock, or its logo in the same place once that is there. The logo has no room of its
 * own, so nothing moves when it comes; without one, or when it fails, the name just stays.
 */
@Composable
private fun ShowTitle(name: String, logoUrl: String?) {
    var hasLogo by remember(logoUrl) { mutableStateOf(false) }
    val ms = pageMotionMs(LOGO_MS)
    val logo = remember(logoUrl) { Animatable(0f) }
    LaunchedEffect(logo, hasLogo) { if (hasLogo) logo.animateTo(1f, tween(ms)) else logo.snapTo(0f) }
    // Each part fades by itself: a logo or a line of text needs no picture of its own for that.
    StageHeader(
        name,
        Modifier.padding(start = StageFrame.Main).graphicsLayer {
            alpha = 1f - logo.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
        large = true,
    )
    if (logoUrl == null) return
    StageTitleArt(
        url = logoUrl,
        contentDescription = name,
        alignment = Alignment.BottomStart,
        onFailed = { hasLogo = false },
        // It has no width until it is loaded.
        modifier = Modifier.padding(start = StageFrame.Main, top = LogoTop).height(LogoHeight).widthIn(max = LogoWidth)
            .onSizeChanged { hasLogo = it.width > 0 }
            .graphicsLayer {
                alpha = logo.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    )
}

/** The seasons in the order the user chose. Specials (season 0) always come last. */
internal fun seasonsOf(episodes: List<EpisodeEntity>, descending: Boolean): List<Int> =
    episodes.map { it.seasonNumber }.distinct().let { if (descending) it.sortedDescending() else it.sorted() }.sortedBy { it == 0 }

/** The season to show. A show that has no season [selected], such as one that starts at 2, opens on its first. */
internal fun openSeason(seasons: List<Int>, selected: Int): Int = if (selected in seasons) selected else EpisodeOrder.openingSeason(seasons) ?: 1

/** The episodes of [season] in the order the user chose. */
internal fun episodesOf(episodes: List<EpisodeEntity>, season: Int, descending: Boolean): List<EpisodeEntity> =
    episodes.filter { it.seasonNumber == season }.let { list -> if (descending) list.sortedByDescending { it.episodeNumber } else list.sortedBy { it.episodeNumber } }

@Composable
private fun seasonName(season: Int): String =
    if (season == 0) stringResource(R.string.content_season_specials) else stringResource(R.string.content_season, season)

/** The keys of the part that has the focus. Apart from the page, because it changes with every move between them. */
@Composable
private fun BoxScope.PageHints(seasons: VodListFocus, episodes: VodListFocus) {
    val start = HorizontalDirection.START.arrow(LocalLayoutDirection.current)
    val ok = stringResource(R.string.common_ok)
    val back = stringResource(R.string.common_back) to stringResource(R.string.common_nav_series)
    val hints = when {
        seasons.hasFocus -> listOf(ok to stringResource(R.string.content_episodes), start to stringResource(R.string.content_key_menu), back)
        episodes.hasFocus -> listOf(
            ok to stringResource(R.string.content_play),
            stringResource(R.string.content_key_hold_ok) to stringResource(R.string.content_key_options),
            start to stringResource(R.string.content_seasons),
            back,
        )
        else -> listOf(ok to stringResource(R.string.content_key_select), start to stringResource(R.string.content_seasons), back)
    }
    StageHintLine(hints, Modifier.padding(start = StageFrame.Main))
}

/** The seasons in the column, with how many episodes each has. */
@Composable
private fun SeasonList(
    seasons: List<Int>,
    episodes: List<EpisodeEntity>,
    open: Int,
    focus: VodListFocus,
    onFocused: (Int) -> Unit,
    onEnter: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val counts = remember(episodes) { episodes.groupingBy { it.seasonNumber }.eachCount() }
    val number = rememberLocalizedIntegerFormatter(grouping = false)
    val accent = stageAccent.accent
    // An open season out of sight is one the player went on to, or the one a show was left in.
    LaunchedEffect(open, seasons.size) { if (!focus.hasFocus && open in seasons) { withFrameNanos { }; focus.show(seasons.indexOf(open)) } }
    ScrolledByFocus {
        LazyVerticalGrid(
            state = focus.grid,
            columns = GridCells.Fixed(1),
            verticalArrangement = Arrangement.spacedBy(SeasonGap),
            contentPadding = PaddingValues(bottom = 40.mpx),
            modifier = modifier.fillMaxSize().onFocusChanged { focus.hasFocus = it.hasFocus },
        ) {
            itemsIndexed(seasons, key = { _, season -> season }) { index, season ->
                val isOpen = season == open
                Box(Modifier.fillMaxWidth().height(SeasonRow).then(if (isOpen) Modifier.stageSelectedBar(accent, 9.mpx) else Modifier)) {
                    StageSurface(
                        onClick = { onEnter(season) },
                        radius = StageRadii.Row,
                        modifier = Modifier.padding(horizontal = 12.mpx).fillMaxSize().gridItem(
                            focus, index, seasons.size,
                            onFocused = { onFocused(season) },
                            // Left is not used here, so it goes to the menu.
                            onLeave = { false },
                            onEnd = { onEnter(season) },
                        ),
                    ) { focused ->
                        val color = if (isOpen && !focused) accent else StageColors.Text
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
                            Text(seasonName(season), style = stageText(28, 600), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(number(counts[season] ?: 0), style = stageText(24, 500), color = if (isOpen && !focused) accent else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** The episodes of the open season, as stills or as rows with the start of the plot. */
@Composable
private fun EpisodeList(
    series: SeriesEntity,
    episodes: List<EpisodeEntity>,
    meta: Map<Long, MetadataCacheEntity>,
    names: EpisodeNames,
    times: EpisodeTimes,
    completed: Set<Long>,
    tmdbWins: Boolean,
    asList: Boolean,
    width: Float,
    focus: VodListFocus,
    /** The rows after the first one may come a few frames later. */
    inTurns: Boolean,
    onFocused: (EpisodeEntity) -> Unit,
    onLeave: (GridMove) -> Boolean,
    onPlay: (EpisodeEntity) -> Unit,
    onMenu: (EpisodeEntity) -> Unit,
    modifier: Modifier,
) {
    val stillWidth = (width - POSTER_GAP * (EPISODE_COLUMNS - 1)) / EPISODE_COLUMNS
    // One for all of them: it takes long to make.
    val number = rememberLocalizedIntegerFormatter(grouping = false)
    val gap = if (asList) 6.mpx else POSTER_GAP.mpx
    // A still has two lines of text under it.
    val row = if (asList) 128.mpx else (stillWidth * 9f / 16f + 10f).mpx + with(LocalDensity.current) { 60.mpxSp.toDp() }
    ScrolledByFocus {
        LazyVerticalGrid(
            state = focus.grid,
            columns = GridCells.Fixed(if (asList) 1 else EPISODE_COLUMNS),
            horizontalArrangement = Arrangement.spacedBy(POSTER_GAP.mpx),
            verticalArrangement = Arrangement.spacedBy(gap),
            contentPadding = PaddingValues(horizontal = if (asList) 0.mpx else StageFrame.RowInset, vertical = StageFrame.PosterInset),
            // Once per page and not per season: nothing covers the list while another season takes its place.
            modifier = modifier.inTurns(focus.grid, first = row + StageFrame.PosterInset * 2, step = row + gap, enabled = inTurns),
        ) {
            itemsIndexed(episodes, key = { _, episode -> episode.id }) { index, episode ->
                val known = meta[episode.id]
                val name = remember(names, episode, known) { names.of(episode, known) }
                val watched = episode.id in completed
                val aired = airDateLabel(episode, known)
                val item = Modifier.gridItem(focus, index, episodes.size, onFocused = { onFocused(episode) }, onLeave = onLeave, onMenu = { onMenu(episode) })
                if (!asList) {
                    StageEpisode(
                        title = name,
                        line = episodeLine(aired, times.duration(episode), times.secondsLeft(episode), watched = false),
                        number = number(episode.episodeNumber),
                        watched = watched,
                        progress = times.fraction(episode),
                        onClick = { onPlay(episode) },
                        onLongClick = { onMenu(episode) },
                        width = stillWidth.mpx, height = (stillWidth * 9f / 16f).mpx,
                        artworkUsesFocusPalette = false,
                        modifier = item,
                    ) { filter -> EpisodeStill(episodeStillUrl(episode, known, series, "w780"), filter) }
                } else {
                    StageRow(
                        onClick = { onPlay(episode) }, onLongClick = { onMenu(episode) }, height = 128.mpx, horizontalPadding = 12.mpx, gap = 24.mpx, modifier = item.fillMaxWidth(),
                        picture = { Box(Modifier.size(184.mpx, 104.mpx).clip(RoundedCornerShape(StageRadii.Plate))) { EpisodeStill(episodeStillUrl(episode, known, series, "w300"), null) } },
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.mpx)) {
                            Text(
                                stringResource(R.string.content_episode_numbered, number(episode.episodeNumber), name),
                                style = stageText(28, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val line = episodeLine(aired, times.duration(episode), times.secondsLeft(episode), watched)
                            if (line.isNotEmpty()) Text(line, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            episodePlot(episode, known, tmdbWins)?.let { Text(it.forOneLine(), style = stageText(22, 400), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        val fraction = if (watched) null else times.fraction(episode)
                        if (fraction != null && fraction > 0f) StageProgress(fraction, Modifier.width(160.mpx), flat = true)
                        if (watched) OwnTVIcon(OwnTVIcon.CHECK, StageColors.Muted, Modifier.size(28.mpx))
                    }
                }
            }
        }
    }
}

/** The order of seasons and episodes for this show, how they are drawn, and whether watched ones are listed. It stays open, so all can be set in one visit. */
@Composable
private fun OrderMenu(
    order: SeriesViewModel.SeriesOrder,
    asList: Boolean,
    hideWatched: Boolean,
    onOrder: (seasonsDescending: Boolean, episodesDescending: Boolean) -> Unit,
    onView: (SettingsRepository.VodViewMode) -> Unit,
    onHideWatched: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val locale = Locale.current.platformLocale
    val choices = listOf(stringResource(R.string.content_oldest_first), stringResource(R.string.content_newest_first))
    GuideMenuHost(x = 980f, top = 200.mpx, width = 520.mpx, onDismiss = onDismiss) {
        StageMenuHeader(stringResource(R.string.content_episode_order), stringResource(R.string.content_episode_order_hint))
        StageGroupLabel(stringResource(R.string.content_seasons).uppercase(locale))
        StageMenuChoice(choices, if (order.seasonsDescending) 1 else 0, { onOrder(it == 1, order.episodesDescending) })
        StageGroupLabel(stringResource(R.string.content_episodes).uppercase(locale))
        StageMenuChoice(choices, if (order.episodesDescending) 1 else 0, { onOrder(order.seasonsDescending, it == 1) }, focusRequester = focus)
        StageGroupLabel(stringResource(R.string.content_menu_group_view).uppercase(locale))
        StageMenuChoice(vodViewLabels(), if (asList) 1 else 0, { onView(VodViews[it]) })
        StageGroupLabel(stringResource(R.string.content_menu_group_show).uppercase(locale))
        StageMenuItem(
            text = stringResource(R.string.content_hide_watched_episodes), icon = OwnTVIcon.EYE_OFF,
            value = stringResource(if (hideWatched) R.string.common_on else R.string.common_off),
            onClick = { onHideWatched(!hideWatched) },
        )
    }
}

/** What holding OK on an episode offers, in the order of Settings, Long-press menus. */
@Composable
private fun EpisodeMenu(
    vm: SeriesViewModel,
    series: SeriesEntity,
    seriesName: String,
    episode: EpisodeEntity,
    name: String,
    still: String?,
    watched: Boolean,
    enrich: Boolean,
    say: (String) -> Unit,
    onPlay: () -> Unit,
    onWindow: (EpisodeWindow?) -> Unit,
) {
    val downloads by vm.episodeDownloads.collectAsStateWithLifecycle()
    val selectedMeta by vm.selectedEpisodeMeta.collectAsStateWithLifecycle()
    val hasDetails = enrich && selectedMeta?.takeIf { it.episodeId == episode.id }?.cache != null
    val hasSubtitles by produceState(false, episode.id) { value = runCatching { vm.downloadedSubtitles(episode).isNotEmpty() }.getOrDefault(false) }
    val alreadyDownloaded = stringResource(R.string.content_already_downloaded)
    val refetching = stringResource(R.string.content_refetching_tmdb)
    val close = { onWindow(null) }
    val actions = buildList {
        add(MenuAction("play_start", stringResource(R.string.content_play_from_start), OwnTVIcon.PLAY, group = VodGroupWatch) { close(); onPlay() })
        // A Jellyfin episode has no address another player could open.
        if (!isJellyfinCatalogItem(episode.streamUrl)) {
            add(MenuAction("play_external", stringResource(R.string.content_play_external_short), OwnTVIcon.EXTERNAL, group = VodGroupWatch) { close(); vm.playEpisodeExternal(episode) })
        }
        add(MenuAction("download", stringResource(R.string.content_download), OwnTVIcon.DOWNLOADS, group = VodGroupLibrary) {
            if (episode.id in downloads) say(alreadyDownloaded) else vm.downloadEpisode(episode)
            close()
        })
        add(MenuAction("mark_watched", stringResource(if (watched) R.string.content_mark_unwatched else R.string.content_mark_watched), OwnTVIcon.CHECK, group = VodGroupLibrary) {
            if (watched) vm.markEpisodeUnwatched(episode) else vm.markEpisodeWatched(episode)
            close()
        })
        add(MenuAction("tmdb_details", stringResource(R.string.content_episode_details), OwnTVIcon.INFO, group = VodGroupDetails) { onWindow(EpisodeWindow.Details(episode)) })
        if (enrich) {
            // This also looks the show up again: an episode is only found through its show.
            add(MenuAction("refetch_tmdb", stringResource(R.string.content_refetch_tmdb), OwnTVIcon.REFRESH, group = VodGroupDetails) { say(refetching); vm.refetchEpisodeMeta(series, episode); close() })
        }
        add(MenuAction(CHECK_THEINTRODB_ACTION, stringResource(R.string.content_check_theintrodb), OwnTVIcon.SKIP_NEXT, group = VodGroupDetails) { close(); TheIntroDbCheckRequests.series(series, episode) })
        add(MenuAction("delete_subtitles", stringResource(R.string.settings_delete_subtitles), OwnTVIcon.SUBTITLE, group = VodGroupDetails) { onWindow(EpisodeWindow.Subtitles(episode)) })
    }
    VodOptionsMenu(
        title = stringResource(R.string.content_episode_numbered, localizedInteger(episode.episodeNumber, grouping = false), name),
        subtitle = seriesName + " · " + seasonName(episode.seasonNumber),
        posterUrl = still,
        posterTitle = null,
        x = 1320f,
        menu = ContentMenu.EPISODE,
        actions = actions,
        disabled = setOfNotNull("tmdb_details".takeIf { !hasDetails }, "delete_subtitles".takeIf { !hasSubtitles }),
        onDismiss = close,
        artWidth = 112.mpx, artHeight = 63.mpx, firstFocusKey = "download",
    )
}

/** What an episode is called: the name of the playlist without the show in front of it, or that of TMDB, or its number. */
private class EpisodeNames(private val show: String, private val titles: ShownTitles, private val tmdbWins: Boolean, private val numbered: (Int) -> String) {
    fun of(episode: EpisodeEntity, meta: MetadataCacheEntity?): String {
        val tmdb = meta?.title?.takeIf { it.isNotBlank() }
        val own = titles.episode(episode.name, show)
        return (if (tmdbWins) tmdb ?: own else own ?: tmdb) ?: numbered(episode.episodeNumber)
    }
}

@Composable
private fun rememberEpisodeNames(series: SeriesEntity, titles: ShownTitles, tmdbWins: Boolean): EpisodeNames {
    val resources = LocalResources.current
    return remember(series.name, titles, tmdbWins, resources) { EpisodeNames(series.name, titles, tmdbWins) { resources.getString(R.string.player_episode_number, it) } }
}

@Composable
private fun airDateLabel(episode: EpisodeEntity, meta: MetadataCacheEntity?): String? =
    AirDate.of(episode.airDateMs, meta?.airDate)?.let { rememberAirDateFormatter()(it) }

private fun episodePlot(episode: EpisodeEntity, meta: MetadataCacheEntity?, tmdbWins: Boolean): String? {
    val own = episode.plot?.takeIf { it.isNotBlank() }
    val tmdb = meta?.overview?.takeIf { it.isNotBlank() }
    return if (tmdbWins) tmdb ?: own else own ?: tmdb
}

@Composable
private fun episodeDetails(episode: EpisodeEntity, names: EpisodeNames, meta: MetadataCacheEntity?, tmdbWins: Boolean) = MediaDetailsUi(
    title = names.of(episode, meta),
    subtitle = stringResource(R.string.content_season_episode, episode.seasonNumber, episode.episodeNumber),
    backdropUrl = MetadataImages.backdrop(meta?.backdropPath ?: meta?.posterPath) ?: episode.imageUrl?.takeIf { it.isNotBlank() },
    metaLine = listOfNotNull(airDateLabel(episode, meta)).plus(factParts(meta?.year.takeIf { airDateLabel(episode, meta) == null }, null, meta?.rating)).joinToString(" · "),
    plot = episodePlot(episode, meta, tmdbWins),
)

/**
 * The picture of an episode: TMDB's still, else the one of the playlist, else the backdrop of the show, which is
 * as wide, else its poster.
 */
private fun episodeStillUrl(episode: EpisodeEntity, meta: MetadataCacheEntity?, series: SeriesEntity, size: String): String? =
    MetadataImages.backdrop(meta?.backdropPath, size = size)
        ?: episode.imageUrl?.takeIf { it.isNotBlank() }
        ?: series.backdropUrl?.takeIf { it.isNotBlank() } ?: series.posterUrl?.takeIf { it.isNotBlank() }

@Composable
private fun EpisodeStill(url: String?, filter: ColorFilter?) {
    Box(Modifier.fillMaxSize().background(StageColors.Raised), contentAlignment = Alignment.Center) {
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, colorFilter = filter, modifier = Modifier.fillMaxSize())
        } else {
            EpisodeStillFallback()
        }
    }
}

/** Isolated so reading [LocalPictureFocus] on focus moves only recomposes missing episode stills. */
@Composable
private fun EpisodeStillFallback() {
    val tint = placeholderIconColor(LocalStagePalette.current, LocalPictureFocus.current.value)
    OwnTVIcon(OwnTVIcon.SERIES, tint, Modifier.size(40.mpx))
}

/** "Jan 21, 2024 · 24 min · 12 min left", as far as it is known. */
@Composable
private fun episodeLine(aired: String?, durationSecs: Int?, secondsLeft: Int?, watched: Boolean): String = listOfNotNull(
    aired,
    durationSecs?.let { vodRuntime(it) },
    secondsLeft?.let { stringResource(R.string.home_time_left, vodRuntime(it)) },
    if (watched) stringResource(R.string.content_episode_watched) else null,
).joinToString(" · ")
